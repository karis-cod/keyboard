// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/reactivate.
//
// Source: SRS v1.1 §9.9 (Renewal/Reactivation — "always issues a new
// Approval Code (never reuses an old one, even if unexpired at time of
// revocation) and transitions the device back to PENDING"), §12.5
// ("Re-issue Approval Code for Rejected/Expired/Revoked device").
//
// Reactivating a DISABLED device is intentionally NOT handled here —
// that is `enable.ts` (SRS §17.2 distinguishes the two explicitly: a
// disabled device's reversal must not require a new Approval Code).

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { generateApprovalCode, hashApprovalCode } from "../_shared/approvalCode.ts";
import { UUID_PATTERN, type DeviceActionWithCodeResponseDto, type DeviceRow } from "./types.ts";

const APPROVAL_CODE_VALIDITY_HOURS = 72; // SRS §9.5 default validity window
const REACTIVATABLE_STATES = ["REJECTED", "EXPIRED", "REVOKED"] as const;

export async function handleReactivate(
  supabase: SupabaseClient,
  req: Request,
  deviceId: string,
): Promise<Response> {
  const authResult = await requireAdmin(supabase, req, "ADMIN");
  if (!authResult.ok) {
    return errorResponse(authResult.code, authResult.message, authResult.status);
  }
  const { admin } = authResult;

  if (!UUID_PATTERN.test(deviceId)) {
    return errorResponse("NOT_FOUND", "deviceId must be a UUID.", 404);
  }

  const { data: deviceRow, error: deviceError } = await supabase
    .from("devices")
    .select("id, organization_id, state")
    .eq("id", deviceId)
    .eq("organization_id", admin.organizationId)
    .maybeSingle();

  if (deviceError) return errorResponse("SERVICE_UNAVAILABLE", deviceError.message, 503);
  if (!deviceRow) {
    return errorResponse("NOT_FOUND", "No device with this id in your organization.", 404);
  }

  const device = deviceRow as Pick<DeviceRow, "id" | "organization_id" | "state">;
  if (!REACTIVATABLE_STATES.includes(device.state as (typeof REACTIVATABLE_STATES)[number])) {
    return errorResponse(
      "CONFLICT",
      `Device must be REJECTED, EXPIRED, or REVOKED to reactivate (current state: ${device.state}).`,
      409,
    );
  }

  const priorState = device.state;

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ state: "PENDING" })
    .eq("id", deviceId)
    .eq("state", priorState)
    .select("id");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("CONFLICT", "Device state changed before this request completed. Retry.", 409);
  }

  // SRS §9.9: "always issues a new Approval Code (never reuses an old
  // one, even if unexpired)." Void any stray ISSUED row first so the
  // insert below can never collide with
  // uq_approval_codes_one_issued_per_device (migration 0005).
  const { error: voidError } = await supabase
    .from("approval_codes")
    .update({ status: "VOID" })
    .eq("device_id", deviceId)
    .eq("status", "ISSUED");
  if (voidError) return errorResponse("SERVICE_UNAVAILABLE", voidError.message, 503);

  const plaintextCode = generateApprovalCode();
  let codeHash: string;
  try {
    codeHash = await hashApprovalCode(plaintextCode);
  } catch (e) {
    console.error("admin-audit/reactivate: hashApprovalCode failed:", e);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "Server is not configured to issue approval codes.",
      503,
    );
  }

  const expiresAt = new Date(
    Date.now() + APPROVAL_CODE_VALIDITY_HOURS * 60 * 60 * 1000,
  ).toISOString();

  const { error: insertError } = await supabase.from("approval_codes").insert({
    device_id: deviceId,
    code_hash: codeHash,
    status: "ISSUED",
    expires_at: expiresAt,
  });
  if (insertError) return errorResponse("SERVICE_UNAVAILABLE", insertError.message, 503);

  await recordTransition(supabase, {
    deviceId,
    fromState: priorState,
    toState: "PENDING",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason: "Reactivated by admin; new approval code issued",
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_REACTIVATE",
    targetDeviceId: deviceId,
    metadata: { priorState, expiresAt },
  });

  const responseBody: DeviceActionWithCodeResponseDto = {
    deviceId,
    state: "PENDING",
    approvalCode: plaintextCode,
    expiresAt,
  };
  return jsonResponse(responseBody, 200);
}
