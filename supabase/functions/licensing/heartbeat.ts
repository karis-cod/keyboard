// NimbusKey — `licensing` Edge Function: POST /devices/{deviceId}/heartbeat.
//
// Source: SRS v1.1 §9.7 (Revocation — "updates `last_seen_at`"), §12.2
// (Device Endpoints — "Purpose: updates last_seen_at (PRD §17.5)").

import type { SupabaseClient } from "@supabase/supabase-js";
import { corsHeaders } from "../_shared/cors.ts";
import { errorResponse } from "./responses.ts";
import { extractBearerToken, verifyDeviceSessionToken } from "./auth.ts";

const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export async function handleHeartbeat(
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

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ last_seen_at: new Date().toISOString() })
    .eq("id", deviceId)
    .select("id");

  if (updateError) return errorResponse("SERVICE_UNAVAILABLE", updateError.message, 503);
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("DEVICE_NOT_FOUND", "No device with this id.", 404);
  }

  // SRS §12.2: Response `204` — no body.
  return new Response(null, { status: 204, headers: corsHeaders });
}
