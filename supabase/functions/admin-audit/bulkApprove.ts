// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/bulk-approve.
//
// Source: SRS v1.1 §17.3 (Bulk Operations — "one audit log entry per
// affected device ... per-device success/failure summary"), §10.4,
// §12.5.
//
// DEVIATION (flagged): SRS §12.5 documents this endpoint as returning
// `{ bulkOperationId }` immediately, with the caller polling
// `GET /v1/admin/bulk-operations/{id}` for the per-device result (§10.4:
// "processed asynchronously within Supabase... the API returns a
// bulkOperationId immediately"). That polling contract requires a
// `bulk_operations` table and a background execution model that is not
// defined anywhere in the SRS/PRD schema sections (§11) — building it is
// a real design decision out of scope for "admin-facing Edge Functions"
// as requested. This implementation instead processes every device
// sequentially within the single HTTP request/response cycle and returns
// the complete per-device result array directly. This still satisfies
// §17.3's actual requirement (one audit_log row per affected device, a
// per-device success/failure summary) — only the response *shape*
// differs from §12.5's literal `bulkOperationId` + polling pattern.
// Flagging this as a candidate follow-up (an async job-backed version)
// rather than silently building the polling infrastructure or silently
// keeping the synchronous shape without calling it out.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { approveOneDevice } from "./approve.ts";
import type { BulkOperationResponseDto, BulkResultItem } from "./types.ts";

// Not specified by SRS §12.5; chosen as a conservative bound so one HTTP
// request can't be used to run an unbounded, slow, sequential loop.
const MAX_BULK_SIZE = 200;

interface BulkApproveRequestBody {
  deviceIds?: unknown;
}

export async function handleBulkApprove(supabase: SupabaseClient, req: Request): Promise<Response> {
  const authResult = await requireAdmin(supabase, req, "ADMIN");
  if (!authResult.ok) {
    return errorResponse(authResult.code, authResult.message, authResult.status);
  }
  const { admin } = authResult;

  let raw: unknown;
  try {
    raw = await req.json();
  } catch {
    return errorResponse("VALIDATION_ERROR", "Request body must be valid JSON.", 400);
  }
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return errorResponse("VALIDATION_ERROR", "Request body must be a JSON object.", 400);
  }

  const body = raw as BulkApproveRequestBody;
  if (!Array.isArray(body.deviceIds) || body.deviceIds.length === 0) {
    return errorResponse("VALIDATION_ERROR", '"deviceIds" must be a non-empty array.', 400);
  }
  if (body.deviceIds.some((id) => typeof id !== "string")) {
    return errorResponse("VALIDATION_ERROR", 'Every entry in "deviceIds" must be a string.', 400);
  }
  if (body.deviceIds.length > MAX_BULK_SIZE) {
    return errorResponse(
      "VALIDATION_ERROR",
      `A maximum of ${MAX_BULK_SIZE} deviceIds per request is supported.`,
      400,
    );
  }

  const deviceIds = body.deviceIds as string[];
  const results: BulkResultItem[] = [];

  // Sequential, not Promise.all: each iteration performs its own
  // compare-and-swap against device_capacity (SRS §9.13, `_shared/
  // capacity.ts`). Running these concurrently would only multiply CAS
  // contention/retries for no benefit at admin-bulk-action scale.
  for (const deviceId of deviceIds) {
    const result = await approveOneDevice(supabase, admin, deviceId);
    if (result.ok && result.dto) {
      results.push({ deviceId, success: true, state: result.dto.state });
    } else {
      results.push({
        deviceId,
        success: false,
        errorCode: result.code,
        errorMessage: result.message,
      });
    }
  }

  const responseBody: BulkOperationResponseDto = { results };
  return jsonResponse(responseBody, 200);
}
