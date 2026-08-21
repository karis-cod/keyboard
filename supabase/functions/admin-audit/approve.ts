// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/approve.
//
// Source: SRS v1.1 §9.4 step 3 (Activation Flow — admin transitions
// PENDING → PENDING, still locked, but issues an Approval Code), §9.5
// (Approval Code Design — 10-char Crockford base32, single-use, 72h
// default validity, stored only as a keyed hash), §12.5.
//
// `approveOneDevice` holds the actual business logic and is exported so
// `bulkApprove.ts` can call it once per device id without duplicating it;
// `handleApprove` is the thin single-device HTTP wrapper used by the
// router.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin, type AdminIdentity } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { generateApprovalCode, hashApprovalCode } from "../_shared/approvalCode.ts";
import { UUID_PATTERN, type DeviceActionWithCodeResponseDto, type DeviceRow } from "./types.ts";

// SRS §9.5: "a configurable validity window (default 72 hours)."
const APPROVAL_CODE_VALIDITY_HOURS = 72;

export interface ApproveResult {
  ok: boolean;
  status: number;
  code?: string;
  message?: string;
  dto?: DeviceActionWithCodeResponseDto;
}

export async function approveOneDevice(
  supabase: SupabaseClient,
  admin: AdminIdentity,
  deviceId: string,
): Promise<ApproveResult> {
  if (!UUID_PATTERN.test(deviceId)) {
    return { ok: false, status: 404, code: "NOT_FOUND", message: "deviceId must be a UUID." };
  }

  const { data: deviceRow, error: deviceError } = await supabase
    .from("devices")
    .select("id, organization_id, state")
    .eq("id", deviceId)
    .eq("organization_id", admin.organizationId) // SRS §12.5: scoped to caller's org
    .maybeSingle();

  if (deviceError) {
    return { ok: false, status: 503, code: "SERVICE_UNAVAILABLE", message: deviceError.message };
  }
  if (!deviceRow) {
    return {
      ok: false,
      status: 404,
      code: "NOT_FOUND",
      message: "No device with this id in your organization.",
    };
  }

  const device = deviceRow as Pick<DeviceRow, "id" | "organization_id" | "state">;
  if (device.state !== "PENDING") {
    return {
      ok: false,
      status: 409,
      code: "CONFLICT",
      message: `Device must be PENDING to approve (current state: ${device.state}).`,
    };
  }

  // Defensive cleanup: void any stray ISSUED code for this device before
  // issuing a new one, so a repeated approve call is idempotent rather
  // than failing on approval_codes' partial unique index
  // (uq_approval_codes_one_issued_per_device, migration 0005).
  const { error: voidError } = await supabase
    .from("approval_codes")
    .update({ status: "VOID" })
    .eq("device_id", deviceId)
    .eq("status", "ISSUED");
  if (voidError) {
    return { ok: false, status: 503, code: "SERVICE_UNAVAILABLE", message: voidError.message };
  }

  const plaintextCode = generateApprovalCode();
  let codeHash: string;
  try {
    codeHash = await hashApprovalCode(plaintextCode);
  } catch (e) {
    console.error("admin-audit/approve: hashApprovalCode failed:", e);
    return {
      ok: false,
      status: 503,
      code: "SERVICE_UNAVAILABLE",
      message: "Server is not configured to issue approval codes.",
    };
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
  if (insertError) {
    return { ok: false, status: 503, code: "SERVICE_UNAVAILABLE", message: insertError.message };
  }

  await recordTransition(supabase, {
    deviceId,
    fromState: "PENDING",
    toState: "PENDING",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason: "Approved by admin; approval code issued",
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_APPROVE",
    targetDeviceId: deviceId,
    metadata: { expiresAt },
  });

  return {
    ok: true,
    status: 200,
    dto: { deviceId, state: "PENDING", approvalCode: plaintextCode, expiresAt },
  };
}

export async function handleApprove(
  supabase: SupabaseClient,
  req: Request,
  deviceId: string,
): Promise<Response> {
  const authResult = await requireAdmin(supabase, req, "ADMIN");
  if (!authResult.ok) {
    return errorResponse(authResult.code, authResult.message, authResult.status);
  }

  const result = await approveOneDevice(supabase, authResult.admin, deviceId);
  if (!result.ok) {
    return errorResponse(result.code!, result.message!, result.status);
  }
  return jsonResponse(result.dto, 200);
}
