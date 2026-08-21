// NimbusKey — `licensing` Edge Function (Phase 5).
//
// Source: SRS v1.1 §12.2 (Device Endpoints), §9.2–§9.10 (Device Licensing
// System). Implements exactly the four endpoints in this phase's scope:
//   POST   /v1/devices/register
//   POST   /v1/devices/{deviceId}/redeem
//   GET    /v1/devices/{deviceId}/status
//   POST   /v1/devices/{deviceId}/heartbeat
//
// Admin-side endpoints (SRS §12.5, `admin-audit` Edge Function) are out of
// scope for this phase per PROJECT_RULES.md's one-phase-at-a-time rule.
//
// Two deviations from the literal SRS text are used by handlers in this
// function — both flagged in full in the phase writeup delivered
// alongside this code, and summarized here:
//   1. register.ts requires `organizationId` in the request body.
//      SRS §12.2's documented request shape does not include it, but
//      `devices.organization_id` is NOT NULL (SRS §11.3) and no
//      enrollment mechanism is defined anywhere in the docs.
//   2. auth.ts issues `sessionToken` as a self-signed HS256 JWT (a new
//      `DEVICE_SESSION_JWT_SECRET` Edge Function secret), not a
//      Supabase-Authentication-issued RS256 JWT (SRS §8.3's literal
//      mechanism) — short-lived and server-re-validated either way, but
//      Supabase Authentication itself is not involved in issuing it.
//
// Routing follows the same convention as `language-packs/index.ts`:
// strip the `functions`/`v1`/`licensing` path segments (this function is
// deployed at /functions/v1/licensing/...) and match what remains.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";
import { handleCorsPreflight } from "../_shared/cors.ts";
import { errorResponse } from "./responses.ts";
import { handleRegister } from "./register.ts";
import { handleRedeem } from "./redeem.ts";
import { handleStatus } from "./status.ts";
import { handleHeartbeat } from "./heartbeat.ts";

Deno.serve(async (req: Request) => {
  const preflight = handleCorsPreflight(req);
  if (preflight) return preflight;

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");

  if (!supabaseUrl || !serviceRoleKey) {
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "licensing function is missing its Supabase service configuration.",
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
      segment !== "licensing"
    );

  try {
    // POST /devices/register
    if (segments.length === 2 && segments[0] === "devices" && segments[1] === "register") {
      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleRegister(supabase, req);
    }

    // POST /devices/{id}/redeem
    if (segments.length === 3 && segments[0] === "devices" && segments[2] === "redeem") {
      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleRedeem(supabase, req, segments[1]);
    }

    // GET /devices/{id}/status
    if (segments.length === 3 && segments[0] === "devices" && segments[2] === "status") {
      if (req.method !== "GET") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleStatus(supabase, req, segments[1]);
    }

    // POST /devices/{id}/heartbeat
    if (segments.length === 3 && segments[0] === "devices" && segments[2] === "heartbeat") {
      if (req.method !== "POST") {
        return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
      }
      return await handleHeartbeat(supabase, req, segments[1]);
    }

    return errorResponse("NOT_FOUND", "No route matches this path.", 404);
  } catch (unexpected) {
    console.error("licensing function error:", unexpected);
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      unexpected instanceof Error ? unexpected.message : "An unexpected error occurred.",
      500,
    );
  }
});
