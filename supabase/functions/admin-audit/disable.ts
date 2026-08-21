// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/disable.
//
// Source: SRS v1.1 §17.2 (Disable — "Temporarily suspend an Active
// device's translation functionality without fully revoking its
// registration"), §9.13 (DISABLED devices continue to consume capacity —
// no capacity release here, unlike revoke), §12.5.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { UUID_PATTERN, type DeviceActionResponseDto, type DeviceRow } from "./types.ts";

export async function handleDisable(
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
  if (device.state !== "ACTIVE") {
    return errorResponse(
      "CONFLICT",
      `Device must be ACTIVE to disable (current state: ${device.state}).`,
      409,
    );
  }

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ state: "DISABLED" })
    .eq("id", deviceId)
    .eq("state", "ACTIVE")
    .select("id");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("CONFLICT", "Device state changed before this request completed. Retry.", 409);
  }

  await recordTransition(supabase, {
    deviceId,
    fromState: "ACTIVE",
    toState: "DISABLED",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason: "Disabled by admin",
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_DISABLE",
    targetDeviceId: deviceId,
  });

  const responseBody: DeviceActionResponseDto = { deviceId, state: "DISABLED" };
  return jsonResponse(responseBody, 200);
}
