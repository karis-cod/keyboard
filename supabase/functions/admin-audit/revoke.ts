// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/{id}/revoke.
//
// Source: SRS v1.1 §9.7 (Revocation), §9.13 (REVOKED frees capacity —
// both ACTIVE and DISABLED devices were consuming a slot), §12.5.
//
// DEVIATION (flagged): SRS §9.7 also calls for immediately invalidating
// any outstanding device-scoped session tokens via a server-side
// revocation list. `licensing`'s device tokens are short-lived (15 min,
// see licensing/auth.ts) self-issued HS256 JWTs with no revocation-list
// mechanism implemented in that phase. Building one is a cross-cutting
// change touching `licensing` as well as this function, out of scope for
// "admin-facing Edge Functions" — flagging this gap rather than silently
// leaving it unaddressed. In the interim, a revoked device's exposure
// window is bounded by the existing 15-minute token TTL plus this
// endpoint's immediate `state = REVOKED` write, which every server-side
// authorization check (SRS §9.6) re-validates per request going forward.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin, type AdminIdentity } from "./adminAuth.ts";
import { recordTransition, recordAuditLog } from "./deviceHistory.ts";
import { releaseCapacitySlot } from "../_shared/capacity.ts";
import { UUID_PATTERN, type DeviceActionResponseDto, type DeviceRow } from "./types.ts";

const REVOCABLE_STATES = ["ACTIVE", "DISABLED"] as const;

export interface RevokeResult {
  ok: boolean;
  status: number;
  code?: string;
  message?: string;
  dto?: DeviceActionResponseDto;
}

export async function revokeOneDevice(
  supabase: SupabaseClient,
  admin: AdminIdentity,
  deviceId: string,
): Promise<RevokeResult> {
  if (!UUID_PATTERN.test(deviceId)) {
    return { ok: false, status: 404, code: "NOT_FOUND", message: "deviceId must be a UUID." };
  }

  const { data: deviceRow, error: deviceError } = await supabase
    .from("devices")
    .select("id, organization_id, state")
    .eq("id", deviceId)
    .eq("organization_id", admin.organizationId)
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
  if (!REVOCABLE_STATES.includes(device.state as (typeof REVOCABLE_STATES)[number])) {
    return {
      ok: false,
      status: 409,
      code: "CONFLICT",
      message: `Device must be ACTIVE or DISABLED to revoke (current state: ${device.state}).`,
    };
  }

  const priorState = device.state;

  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ state: "REVOKED" })
    .eq("id", deviceId)
    .eq("state", priorState)
    .select("id");

  if (updateError) {
    return { ok: false, status: 503, code: "SERVICE_UNAVAILABLE", message: updateError.message };
  }
  if (!updatedRows || updatedRows.length === 0) {
    return {
      ok: false,
      status: 409,
      code: "CONFLICT",
      message: "Device state changed before this request completed. Retry.",
    };
  }

  // SRS §9.13: REVOKED frees capacity (both ACTIVE and DISABLED were
  // consuming a slot).
  const releaseResult = await releaseCapacitySlot(supabase, device.organization_id);
  if (!releaseResult.ok) {
    console.error(
      `admin-audit/revoke: failed to release capacity slot for org ${device.organization_id}:`,
      releaseResult.message,
    );
  }

  // Defensive cleanup: void any outstanding ISSUED code.
  const { error: voidError } = await supabase
    .from("approval_codes")
    .update({ status: "VOID" })
    .eq("device_id", deviceId)
    .eq("status", "ISSUED");
  if (voidError) {
    console.error("admin-audit/revoke: failed to void outstanding approval code:", voidError);
  }

  await recordTransition(supabase, {
    deviceId,
    fromState: priorState,
    toState: "REVOKED",
    actorType: "ADMIN",
    actorId: admin.adminId,
    reason: "Revoked by admin",
  });

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_REVOKE",
    targetDeviceId: deviceId,
  });

  return { ok: true, status: 200, dto: { deviceId, state: "REVOKED" } };
}

export async function handleRevoke(
  supabase: SupabaseClient,
  req: Request,
  deviceId: string,
): Promise<Response> {
  const authResult = await requireAdmin(supabase, req, "ADMIN");
  if (!authResult.ok) {
    return errorResponse(authResult.code, authResult.message, authResult.status);
  }

  const result = await revokeOneDevice(supabase, authResult.admin, deviceId);
  if (!result.ok) {
    return errorResponse(result.code!, result.message!, result.status);
  }
  return jsonResponse(result.dto, 200);
}
