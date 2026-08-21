// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/enable.
//
// Source: SRS v1.1 §12.5 ("Reverse Disable"), §17.2 ("re-enabling ... must
// not require re-issuing an Approval Code, whereas reactivating a Revoked
// device does" — §9.3's Engineering Decision). No approval code is
// issued and no capacity change occurs here: a DISABLED device never
// released its slot (SRS §9.13), so re-enabling does not need to
// reserve a new one.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { UUID_PATTERN, type DeviceActionResponseDto, type DeviceRow } from "./types.ts";

export async function handleEnable(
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
  if (device.state !== "DISABLED") {
    return errorResponse(
      "CONFLICT",
      `Device must be DISABLED to enable (current state: ${device.state}).`,
      409,
    );
  }

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ state: "ACTIVE" })
    .eq("id", deviceId)
    .eq("state", "DISABLED")
    .select("id");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("CONFLICT", "Device state changed before this request completed. Retry.", 409);
  }

  await recordTransition(supabase, {
    deviceId,
    fromState: "DISABLED",
    toState: "ACTIVE",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason: "Re-enabled by admin",
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_ENABLE",
    targetDeviceId: deviceId,
  });

  const responseBody: DeviceActionResponseDto = { deviceId, state: "ACTIVE" };
  return jsonResponse(responseBody, 200);
}
