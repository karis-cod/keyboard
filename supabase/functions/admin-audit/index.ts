// NimbusKey — `admin-audit` Edge Function (Phase 6 — Admin Endpoints).
//
// Source: SRS v1.1 §12.5 (Admin Endpoints). Implements the device-
// management actions in scope so far:
//   GET    /v1/admin/devices                (list/search/filter — added
//                                             for the Pending Requests
//                                             screen; see listDevices.ts)
//   POST   /v1/admin/devices/{id}/approve
//   POST   /v1/admin/devices/{id}/reject
//   POST   /v1/admin/devices/{id}/disable
//   POST   /v1/admin/devices/{id}/enable
//   POST   /v1/admin/devices/{id}/revoke
//   POST   /v1/admin/devices/{id}/reactivate
//   DELETE /v1/admin/devices/{id}          (see deleteDevice.ts — flagged,
//                                            requires a schema decision
//                                            before deploy)
//   POST   /v1/admin/devices/bulk-approve
//   POST   /v1/admin/devices/bulk-revoke
//
// Out of scope for this phase (not requested, not implemented): the
// remaining read-only endpoints in SRS §12.5 — `GET /v1/admin/devices/{id}`
// (single-device detail + full state history), `GET /v1/admin/capacity`,
// `GET /v1/admin/audit-log` (+ `/export`), `GET/POST /v1/admin/roles`,
// `GET /v1/admin/bulk-operations/{id}`.
//
// Deployed at /functions/v1/admin-audit/... — routing strips the
// `functions`/`v1`/`admin-audit`/`admin` path segments, following the
// same convention as `licensing/index.ts`.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";
import { handleCorsPreflight } from "../_shared/cors.ts";
import { errorResponse } from "./responses.ts";
import { handleListDevices } from "./listDevices.ts";
import { handleApprove } from "./approve.ts";
import { handleReject } from "./reject.ts";
import { handleDisable } from "./disable.ts";
import { handleEnable } from "./enable.ts";
import { handleRevoke } from "./revoke.ts";
import { handleReactivate } from "./reactivate.ts";
import { handleDelete } from "./deleteDevice.ts";
import { handleBulkApprove } from "./bulkApprove.ts";
import { handleBulkRevoke } from "./bulkRevoke.ts";

Deno.serve(async (req: Request) => {
  const preflight = handleCorsPreflight(req);
  if (preflight) return preflight;

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");

  if (!supabaseUrl || !serviceRoleKey) {
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "admin-audit function is missing its Supabase service configuration.",
      503,
    );
  }

  const supabase: SupabaseClient = createClient(supabaseUrl, serviceRoleKey);
  const url = new URL(req.url);

  const segments = url.pathname
    .split("/")
    .filter((segment) =>
      segment.length > 0 &&
      segment !== "functions" &&
      segment !== "v1" &&
      segment !== "admin-audit" &&
      segment !== "admin"
    );

  try {
    // GET /devices (?state=&query=&model=)
    if (segments.length === 1 && segments[0] === "devices") {
      if (req.method !== "GET") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleListDevices(supabase, req);
    }

    // POST /devices/bulk-approve
    if (segments.length === 2 && segments[0] === "devices" && segments[1] === "bulk-approve") {
      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleBulkApprove(supabase, req);
    }

    // POST /devices/bulk-revoke
    if (segments.length === 2 && segments[0] === "devices" && segments[1] === "bulk-revoke") {
      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleBulkRevoke(supabase, req);
    }

    // DELETE /devices/{id}
    if (segments.length === 2 && segments[0] === "devices") {
      const deviceId = segments[1];
      if (req.method !== "DELETE") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleDelete(supabase, req, deviceId);
    }

    // POST /devices/{id}/{approve|reject|disable|enable|revoke|reactivate}
    if (segments.length === 3 && segments[0] === "devices") {
      const deviceId = segments[1];
      const action = segments[2];

      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }

      switch (action) {
        case "approve":
          return await handleApprove(supabase, req, deviceId);
        case "reject":
          return await handleReject(supabase, req, deviceId);
        case "disable":
          return await handleDisable(supabase, req, deviceId);
        case "enable":
          return await handleEnable(supabase, req, deviceId);
        case "revoke":
          return await handleRevoke(supabase, req, deviceId);
        case "reactivate":
          return await handleReactivate(supabase, req, deviceId);
        default:
          return errorResponse("NOT_FOUND", "No route matches this path.", 404);
      }
    }

    return errorResponse("NOT_FOUND", "No route matches this path.", 404);
  } catch (unexpected) {
    console.error("admin-audit function error:", unexpected);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      unexpected instanceof Error ? unexpected.message : "An unexpected error occurred.",
      500,
    );
  }
});
