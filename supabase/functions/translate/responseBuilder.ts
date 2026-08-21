// NimbusKey — `translate` Edge Function response construction.
//
// Source: SRS v1.1 §12.1 (uniform JSON error envelope), §12.3
// (Translation Endpoint response shape). Mirrors the response-building
// style already established in `language-packs/index.ts`
// (`jsonResponse`/`errorResponse`), factored into their own file here
// per this phase's requested file layout.

import { corsHeaders } from "../_shared/cors.ts";
import type { ErrorEnvelope, TranslateResponseDto } from "./types.ts";

function jsonHeaders(): HeadersInit {
  return { "Content-Type": "application/json", ...corsHeaders };
}

/** `200` success response — field names match `TranslateResponseDto`
 * exactly (see types.ts's contract-precedence note). */
export function buildSuccessResponse(dto: TranslateResponseDto): Response {
  return new Response(JSON.stringify(dto), {
    status: 200,
    headers: jsonHeaders(),
  });
}

/** SRS §12.1 uniform error envelope, with a fresh correlation id per
 * response so a support/engineering investigation can trace a single
 * failure end-to-end (SRS §18.3), matching `language-packs/index.ts`'s
 * existing `errorResponse` shape. */
export function buildErrorResponse(code: string, message: string, status: number): Response {
  const body: ErrorEnvelope = {
    error: {
      code,
      message,
      correlationId: crypto.randomUUID(),
    },
  };
  return new Response(JSON.stringify(body), {
    status,
    headers: jsonHeaders(),
  });
}
