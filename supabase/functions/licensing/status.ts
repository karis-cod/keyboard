// NimbusKey — `licensing` Edge Function: GET /devices/{deviceId}/status.
//
// Source: SRS v1.1 §9.6 (License Validation), §9.10 (Synchronization),
// §12.2 (Device Endpoints).

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { extractBearerToken, verifyDeviceSessionToken } from "./auth.ts";
import type { StatusResponseDto } from "./types.ts";

const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export async function handleStatus(
  supabase: SupabaseClient,
  req: Request,
  deviceId: string,
): Promise<Response> {
  if (!UUID_PATTERN.test(deviceId)) {
    return errorResponse("DEVICE_NOT_FOUND", "deviceId must be a UUID.", 404);
  }

  const token = extractBearerToken(req);
  if (!token) {
    return errorResponse("UNAUTHENTICATED", "Missing bearer token.", 401);
  }

  const claims = await verifyDeviceSessionToken(token);
  if (!claims || claims.deviceId !== deviceId) {
    return errorResponse("UNAUTHENTICATED", "Invalid or expired session token.", 401);
  }

  const nowIso = new Date().toISOString();

  // SRS §9.10: a status call IS a sync ("Device status sync is a
  // lightweight GET .../status polling call"). Update last_seen_at as
  // part of serving it and return that same timestamp as lastSyncAt, so
  // the response reflects the sync that just happened rather than a
  // stale prior value.
  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ last_seen_at: nowIso })
    .eq("id", deviceId)
    .select("state, last_seen_at, entitlement_reason");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("DEVICE_NOT_FOUND", "No device with this id.", 404);
  }

  const device = updatedRows[0];
  const responseBody: StatusResponseDto = {
    state: device.state,
    lastSyncAt: device.last_seen_at,
    entitlementReason: device.entitlement_reason,
  };
  return jsonResponse(responseBody, 200);
}
