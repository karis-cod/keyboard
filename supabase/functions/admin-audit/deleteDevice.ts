// NimbusKey — `admin-audit` Edge Function: DELETE /admin/devices/{id}.
//
// Source: SRS v1.1 §17.2 ("Delete: Permanently remove a device's record
// from the organization's roster (distinct from revoke/disable — this is
// a data-cleanup action, not an access-control action)"), §12.5.
//
// *** DO NOT DEPLOY THIS FILE UNTIL YOU HAVE READ THIS NOTE AND DECIDED. ***
//
// This handler is written against a `devices.deleted_at timestamptz`
// column that DOES NOT YET EXIST in any applied migration (0001–0005).
// It is intentionally NOT applied automatically by this phase — see the
// phase writeup for the full explanation. Summary:
//
// `device_state_transitions.device_id`, `approval_codes.device_id`, and
// `audit_log.target_device_id` all reference `devices(id)` with no
// `ON DELETE` clause (SRS §11.4–§11.7), which defaults to `NO ACTION` in
// Postgres. A literal `DELETE FROM devices WHERE id = ...` fails with a
// foreign-key violation for any device that has ANY history row — which
// every device does, since `register` already writes one (SRS §9.2/
// §12.2). Changing those FKs to `ON DELETE CASCADE` would let the delete
// succeed, but would silently destroy `device_state_transitions` and
// `audit_log` rows that SRS §11.9 requires be "retained indefinitely" —
// directly contradicting §17.6's audit-integrity intent.
//
// Proposed resolution (soft delete): add `devices.deleted_at
// timestamptz`, and have this handler set it rather than issuing a SQL
// DELETE. History rows stay intact and attributable; "permanently remove
// ... from the organization's roster" is satisfied for roster/list views
// (which would filter `WHERE deleted_at IS NULL`), while
// `device_state_transitions` and `audit_log` remain queryable by Device
// ID for compliance review, per §11.9. The corresponding migration is
// included alongside this code as `PROPOSED_CHANGES/
// 0006_devices_soft_delete.sql` — deliberately kept OUTSIDE
// `supabase/migrations/` so it is never picked up by an automated
// migration run before you've reviewed it. Applying it also requires
// adding a `deleted_at IS NULL` filter to `licensing/register.ts`'s org
// lookup and any future device-listing query — flagged as follow-up
// work, not done silently here.
//
// This file is included so you can review all nine endpoints together as
// requested. Against the CURRENT schema it will return 503
// SERVICE_UNAVAILABLE at runtime (the `deleted_at` column does not
// exist) rather than corrupt data or crash unpredictably.

import type { SupabaseClient } from "@supabase/supabase-js";
import { corsHeaders } from "../_shared/cors.ts";
import { errorResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { recordAuditLog } from "./deviceHistory.ts";
import { releaseCapacitySlot } from "../_shared/capacity.ts";
import { UUID_PATTERN, type DeviceRow } from "./types.ts";

const CAPACITY_CONSUMING_STATES = ["ACTIVE", "DISABLED"] as const;

export async function handleDelete(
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

  if (CAPACITY_CONSUMING_STATES.includes(device.state as (typeof CAPACITY_CONSUMING_STATES)[number])) {
    const releaseResult = await releaseCapacitySlot(supabase, device.organization_id);
    if (!releaseResult.ok) {
      console.error(
        `admin-audit/delete: failed to release capacity slot for org ${device.organization_id}:`,
        releaseResult.message,
      );
    }
  }

  // Soft delete — see the deployment-blocker note at the top of this
  // file. This UPDATE will fail against the current (0001–0005) schema
  // until the proposed 0006 migration is applied.
  const { data: updatedRows, error: updateError } = await supabase
    .from("devices")
    .update({ deleted_at: new Date().toISOString() })
    .eq("id", deviceId)
    .is("deleted_at", null)
    .select("id");

  if (updateError) {
    console.error("admin-audit/delete: soft-delete update failed:", updateError);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "Device deletion is not yet available: the required schema change " +
        "(devices.deleted_at) has not been applied. See this file's header comment.",
      503,
    );
  }
  if (!updatedRows || updatedRows.length === 0) {
    return errorResponse("NOT_FOUND", "No device with this id in your organization.", 404);
  }

  await recordAuditLog(supabase, {
    organizationId: admin.organizationId,
    actorAdminId: admin.adminId,
    action: "DEVICE_DELETE",
    targetDeviceId: deviceId,
    metadata: { priorState: device.state },
  });

  return new Response(null, { status: 204, headers: corsHeaders });
}
