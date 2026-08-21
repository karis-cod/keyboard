// NimbusKey — `licensing` Edge Function: POST /devices/{deviceId}/redeem.
//
// Source: SRS v1.1 §9.4 step 4 (Activation Flow), §9.5 (Approval Code
// Design), §9.13 (Capacity Pool Management), §11.3–§11.5, §12.2.
//
// Ordering is deliberate: validate code -> reserve capacity -> redeem
// code (atomic, single-use) -> activate device -> record transition ->
// issue session token. Capacity is reserved BEFORE the code is consumed
// so a 423 DEVICE_LOCKED_CAPACITY response never burns a still-valid
// code. Every step after a successful capacity reservation that fails is
// compensated by releasing the reserved slot (see capacity.ts's note on
// why this is a compensating write rather than a transactional rollback).

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { hashApprovalCode } from "./crypto.ts";
import { issueDeviceSessionToken } from "./auth.ts";
import { reserveCapacitySlot, releaseCapacitySlot } from "./capacity.ts";
import type { ApprovalCodeRow, DeviceRow, RedeemRequestBody, RedeemResponseDto } from "./types.ts";

// SRS §12.2 validation: Crockford base32, 10 chars, no I/L/O/U.
const APPROVAL_CODE_PATTERN = /^[0-9A-HJKMNP-TV-Z]{10}$/;
const SESSION_TOKEN_TTL_SECONDS = 900; // SRS §8.3, §12.2 expiresIn
const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export async function handleRedeem(
  supabase: SupabaseClient,
  req: Request,
  deviceId: string,
): Promise<Response> {
  if (!UUID_PATTERN.test(deviceId)) {
    return errorResponse("DEVICE_NOT_FOUND", "deviceId must be a UUID.", 404);
  }

  let raw: unknown;
  try {
    raw = await req.json();
  } catch {
    return errorResponse("VALIDATION_ERROR", "Request body must be valid JSON.", 400);
  }

  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return errorResponse("VALIDATION_ERROR", "Request body must be a JSON object.", 400);
  }

  const body = raw as RedeemRequestBody;
  if (typeof body.approvalCode !== "string") {
    return errorResponse("VALIDATION_ERROR", '"approvalCode" is required and must be a string.', 400);
  }

  const normalizedCode = body.approvalCode.trim().toUpperCase();
  if (!APPROVAL_CODE_PATTERN.test(normalizedCode)) {
    return errorResponse("CODE_INVALID", "approvalCode is not a validly formatted code.", 409);
  }

  const { data: deviceRow, error: deviceError } = await supabase
    .from("devices")
    .select("id, organization_id, state")
    .eq("id", deviceId)
    .maybeSingle();

  if (deviceError) return errorResponse("SERVICE_UNAVAILABLE", deviceError.message, 503);
  if (!deviceRow) return errorResponse("DEVICE_NOT_FOUND", "No device with this id.", 404);

  const device = deviceRow as Pick<DeviceRow, "id" | "organization_id" | "state">;

  let codeHash: string;
  try {
    codeHash = await hashApprovalCode(normalizedCode);
  } catch (e) {
    console.error("licensing/redeem: hashApprovalCode failed:", e);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "Server is not configured to validate approval codes.",
      503,
    );
  }

  const { data: codeRows, error: codeLookupError } = await supabase
    .from("approval_codes")
    .select("id, device_id, code_hash, status, issued_at, expires_at, redeemed_at")
    .eq("device_id", deviceId)
    .eq("code_hash", codeHash)
    .order("issued_at", { ascending: false })
    .limit(1);

  if (codeLookupError) return errorResponse("SERVICE_UNAVAILABLE", codeLookupError.message, 503);

  const codeRow = (codeRows as ApprovalCodeRow[] | null)?.[0] ?? null;
  if (!codeRow) {
    return errorResponse("CODE_INVALID", "This code is not valid for this device.", 409);
  }

  if (codeRow.status === "REDEEMED" || codeRow.status === "VOID") {
    return errorResponse("CODE_INVALID", "This code has already been used or voided.", 409);
  }

  const nowMs = Date.now();
  const expiresAtMs = new Date(codeRow.expires_at).getTime();

  if (codeRow.status === "EXPIRED" || expiresAtMs <= nowMs) {
    if (codeRow.status === "ISSUED") {
      // Lazy transition — SRS §9.8's scheduled sweeper (expiration-sweeper)
      // is out of scope for this phase (§12.2 device endpoints only), so
      // this endpoint self-heals the row it just read to keep `status`
      // consistent for any other reader.
      const { error: expireUpdateError } = await supabase
        .from("approval_codes")
        .update({ status: "EXPIRED" })
        .eq("id", codeRow.id)
        .eq("status", "ISSUED");
      if (expireUpdateError) {
        console.error("licensing/redeem: failed to lazily mark code EXPIRED:", expireUpdateError);
      }
    }
    return errorResponse("CODE_EXPIRED", "This code has expired. Request a new one.", 409);
  }

  // --- Capacity reservation (SRS §9.13, §12.2 423 DEVICE_LOCKED_CAPACITY).
  // Reserved BEFORE the code is consumed so a capacity failure never burns
  // an otherwise-valid code. See capacity.ts for the optimistic-concurrency
  // implementation note.
  const capacityResult = await reserveCapacitySlot(supabase, device.organization_id);
  if (!capacityResult.ok) {
    if (capacityResult.reason === "EXHAUSTED" || capacityResult.reason === "NO_CAPACITY_RECORD") {
      return errorResponse(
        "DEVICE_LOCKED_CAPACITY",
        "Your organization's device limit has been reached. Contact your IT administrator.",
        423,
      );
    }
    console.error("licensing/redeem: capacity reservation error:", capacityResult.message);
    return errorResponse("SERVICE_UNAVAILABLE", "Could not verify device capacity.", 503);
  }

  // --- Atomic, single-use code redemption (SRS §9.5). The WHERE clause
  // re-checks status='ISSUED' so a concurrent redemption attempt (or a
  // replayed request) cannot double-redeem the same code — only one
  // concurrent caller's UPDATE can match this WHERE clause.
  const { data: redeemedRows, error: redeemError } = await supabase
    .from("approval_codes")
    .update({ status: "REDEEMED", redeemed_at: new Date().toISOString() })
    .eq("id", codeRow.id)
    .eq("status", "ISSUED")
    .select();

  if (redeemError) {
    await releaseCapacitySlot(supabase, device.organization_id);
    return errorResponse("SERVICE_UNAVAILABLE", redeemError.message, 503);
  }

  if (!redeemedRows || redeemedRows.length === 0) {
    // Lost a redemption race to a concurrent request.
    await releaseCapacitySlot(supabase, device.organization_id);
    return errorResponse("CODE_INVALID", "This code has already been used.", 409);
  }

  const { data: activatedRows, error: activateError } = await supabase
    .from("devices")
    .update({ state: "ACTIVE" })
    .eq("id", deviceId)
    .eq("state", "PENDING")
    .select();

  if (activateError) {
    await releaseCapacitySlot(supabase, device.organization_id);
    console.error("licensing/redeem: failed to activate device after code redemption:", activateError);
    return errorResponse("SERVICE_UNAVAILABLE", activateError.message, 503);
  }

  if (!activatedRows || activatedRows.length === 0) {
    // Device state changed between our earlier read and now (e.g. an
    // admin revoked it while the code was still valid) — rare, but the
    // code is already irreversibly consumed at this point. Release the
    // reserved capacity slot and surface the closest documented error
    // code for this endpoint (SRS §12.2 does not list a dedicated code
    // for "device no longer awaiting activation").
    await releaseCapacitySlot(supabase, device.organization_id);
    console.error(
      `licensing/redeem: device ${deviceId} was not in PENDING state at activation time; ` +
        `code ${codeRow.id} was already consumed.`,
    );
    return errorResponse(
      "CODE_INVALID",
      "This device is no longer awaiting activation. Contact your administrator.",
      409,
    );
  }

  const { error: transitionError } = await supabase.from("device_state_transitions").insert({
    device_id: deviceId,
    from_state: "PENDING",
    to_state: "ACTIVE",
    actor_type: "SYSTEM",
    actor_id: null,
    reason: "Approval code redeemed",
  });

  if (transitionError) {
    console.error("licensing/redeem: failed to record device_state_transitions row:", transitionError);
  }

  let sessionToken: string;
  try {
    sessionToken = await issueDeviceSessionToken(
      { deviceId, organizationId: device.organization_id, state: "ACTIVE" },
      SESSION_TOKEN_TTL_SECONDS,
    );
  } catch (e) {
    console.error("licensing/redeem: failed to issue session token:", e);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "Device activated, but session token issuance failed. Retry status check.",
      503,
    );
  }

  const responseBody: RedeemResponseDto = {
    state: "ACTIVE",
    sessionToken,
    expiresIn: SESSION_TOKEN_TTL_SECONDS,
  };
  return jsonResponse(responseBody, 200);
}
