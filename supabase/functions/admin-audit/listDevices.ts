// NimbusKey — `admin-audit` Edge Function: GET /admin/devices.
//
// Source: SRS v1.1 §12.5 (`GET /v1/admin/devices | GET | AUDITOR | List/
// search/filter devices`), §10.3 (Device Management UI ↔ API mapping —
// "View/Search/Filter" → "Device Roster view" →
// `GET /v1/admin/devices?query=&state=&model=`), §10.6 (Search and
// Filtering — Device ID exact/prefix, associated user identifier,
// current state, device model), PRD §17.2 ("View Device IDs... Search
// Device IDs").
//
// ADDED: this endpoint was specified in the SRS but not implemented in
// the phase that shipped approve.ts/reject.ts/etc — index.ts's header
// comment listed it under "Out of scope for this phase." It is added
// here as its own file so approve.ts, reject.ts, and adminAuth.ts did
// not need to change; only index.ts's router gained one new route (see
// that file's diff).
//
// Role: AUDITOR is sufficient (read-only), matching every other
// read-only row in the SRS §12.5 endpoint table — listing devices does
// not require the ADMIN role that approve/reject/disable/etc require.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import type { DeviceRow, DeviceState } from "./types.ts";

const VALID_STATES: readonly DeviceState[] = [
  "PENDING",
  "ACTIVE",
  "REJECTED",
  "EXPIRED",
  "REVOKED",
  "DISABLED",
];

// SRS §12.5 does not define a pagination contract for this endpoint yet.
// A fixed cap keeps the query bounded without inventing an unspecified
// pagination scheme; revisit if/when the full Device Roster view (PRD
// §17.2, out of scope for this screen) needs paging.
const MAX_RESULTS = 200;

export interface DeviceListItemDto {
  deviceId: string;
  deviceModel: string | null;
  osVersion: string | null;
  appVersion: string | null;
  requestingUserRef: string | null;
  state: DeviceState;
  registeredAt: string;
  lastSeenAt: string | null;
}

export interface DeviceListResponseDto {
  devices: DeviceListItemDto[];
}

function toDto(row: DeviceRow): DeviceListItemDto {
  return {
    deviceId: row.id,
    deviceModel: row.device_model,
    osVersion: row.os_version,
    appVersion: row.app_version,
    requestingUserRef: row.requesting_user_ref,
    state: row.state,
    registeredAt: row.registered_at,
    lastSeenAt: row.last_seen_at,
  };
}

// PostgREST `.or()` filter strings are comma/paren-delimited; strip
// characters that would let a search term escape its intended clause
// rather than trying to escape them correctly inline.
function sanitizeSearchTerm(raw: string): string {
  return raw.replace(/[,()%]/g, "").trim();
}

export async function handleListDevices(
  supabase: SupabaseClient,
  req: Request,
): Promise<Response> {
  // AUDITOR is the minimum role for every read-only endpoint in SRS
  // §12.5's table; approve/reject/etc separately require ADMIN.
  const authResult = await requireAdmin(supabase, req, "AUDITOR");
  if (!authResult.ok) {
    return errorResponse(authResult.code, authResult.message, authResult.status);
  }
  const { admin } = authResult;

  const url = new URL(req.url);
  const stateParam = url.searchParams.get("state");
  const queryParam = url.searchParams.get("query");
  const modelParam = url.searchParams.get("model");

  if (stateParam !== null && !VALID_STATES.includes(stateParam as DeviceState)) {
    return errorResponse(
      "VALIDATION_ERROR",
      `state must be one of: ${VALID_STATES.join(", ")}.`,
      400,
    );
  }

  let dbQuery = supabase
    .from("devices")
    .select(
      "id, device_model, os_version, app_version, requesting_user_ref, state, registered_at, last_seen_at",
    )
    .eq("organization_id", admin.organizationId) // SRS §12.5: scoped to caller's org
    // Oldest-first: PRD §17.2/§13.3 treat pending requests as a queue an
    // admin works through in arrival order (5-minute turnaround target
    // is measured from when a request *appears*, not from today).
    .order("registered_at", { ascending: true })
    .limit(MAX_RESULTS);

  if (stateParam !== null) {
    dbQuery = dbQuery.eq("state", stateParam);
  }

  if (modelParam !== null && modelParam.trim().length > 0) {
    const term = sanitizeSearchTerm(modelParam);
    if (term.length > 0) {
      dbQuery = dbQuery.ilike("device_model", `%${term}%`);
    }
  }

  if (queryParam !== null && queryParam.trim().length > 0) {
    const term = sanitizeSearchTerm(queryParam);
    // SRS §10.6: Device ID (exact/prefix), associated user identifier,
    // device model.
    if (term.length > 0) {
      dbQuery = dbQuery.or(
        `id.ilike.${term}%,requesting_user_ref.ilike.%${term}%,device_model.ilike.%${term}%`,
      );
    }
  }

  const { data, error } = await dbQuery;
  if (error) {
    return errorResponse("SERVICE_UNAVAILABLE", error.message, 503);
  }

  const responseBody: DeviceListResponseDto = {
    devices: ((data ?? []) as DeviceRow[]).map(toDto),
  };
  return jsonResponse(responseBody, 200);
}
