// NimbusKey — `admin-audit` Edge Function: POST /admin/devices/bulk-revoke.
//
// Source: SRS v1.1 §17.3 (Bulk Operations), §10.4, §12.5. See
// bulkApprove.ts's header note for the flagged deviation from SRS §12.5's
// literal `bulkOperationId` + polling response contract — the same
// reasoning applies here, unchanged.

import type { SupabaseClient } from "@supabase/supabase-js";
import { errorResponse, jsonResponse } from "./responses.ts";
import { requireAdmin } from "./adminAuth.ts";
import { revokeOneDevice } from "./revoke.ts";
import type { BulkOperationResponseDto, BulkResultItem } from "./types.ts";

const MAX_BULK_SIZE = 200;

interface BulkRevokeRequestBody {
  deviceIds?: unknown;
}

export async function handleBulkRevoke(supabase: SupabaseClient, req: Request): Promise<Response> {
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

  const body = raw as BulkRevokeRequestBody;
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

  // Sequential, not Promise.all — see bulkApprove.ts's identical note on
  // device_capacity CAS contention (SRS §9.13).
  for (const deviceId of deviceIds) {
    const result = await revokeOneDevice(supabase, admin, deviceId);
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
