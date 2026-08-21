// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/reject.
//
// Source: SRS v1.1 §3.8 step 7 (Rejection path), §9.3 (REJECTED state),
// §12.5. Request body `{ reason?: string }` is optional (PRD §17.2:
// "Deny a pending request with an optional reason").

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { UUID_PATTERN, type DeviceActionResponseDto, type DeviceRow } from "./types.ts";

interface RejectRequestBody {
  reason?: unknown;
}

async function parseOptionalReason(req: Request): Promise<string> {
  const DEFAULT_REASON = "Rejected by admin";
  try {
    const raw = await req.json();
    if (raw && typeof raw === "object" && !Array.isArray(raw)) {
      const body = raw as RejectRequestBody;
      if (typeof body.reason === "string" && body.reason.trim().length > 0) {
        return body.reason.trim();
      }
    }
    return DEFAULT_REASON;
  } catch {
    // Body is optional for this endpoint — an empty or unparsable body
    // is treated as "no reason supplied", not a validation error.
    return DEFAULT_REASON;
  }
}

export async function handleReject(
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

  const reason = await parseOptionalReason(req);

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
  if (device.state !== "PENDING") {
    return errorResponse(
      "CONFLICT",
      `Device must be PENDING to reject (current state: ${device.state}).`,
      409,
    );
  }

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ state: "REJECTED" })
    .eq("id", deviceId)
    .eq("state", "PENDING")
    .select("id");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("CONFLICT", "Device state changed before this request completed. Retry.", 409);
  }

  // Defensive cleanup: void any outstanding ISSUED code — a rejected
  // device should not have a redeemable code in flight.
  const { error: voidError } = await supabase
    .from("approval_codes")
    .update({ status: "VOID" })
    .eq("device_id", deviceId)
    .eq("status", "ISSUED");
  if (voidError) {
    console.error("admin-audit/reject: failed to void outstanding approval code:", voidError);
  }

  await recordTransition(supabase, {
    deviceId,
    fromState: "PENDING",
    toState: "REJECTED",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason,
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_REJECT",
    targetDeviceId: deviceId,
    metadata: { reason },
  });

  const responseBody: DeviceActionResponseDto = { deviceId, state: "REJECTED" };
  return jsonResponse(responseBody, 200);
}
