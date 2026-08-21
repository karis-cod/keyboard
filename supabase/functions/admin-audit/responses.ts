// NimbusKey — `admin-audit` Edge Function response helpers.
//
// Matches the uniform error envelope already established by
// `translate`/`language-packs`/`licensing` (SRS §12.1): { error: { code,
// message, correlationId } }.

import { corsHeaders } from "../_shared/cors.ts";

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json",
    },
  });
}

export function errorResponse(code: string, message: string, status: number): Response {
  return jsonResponse(
    {
      error: {
        code,
        message,
        correlationId: crypto.randomUUID(),
      },
    },
    status,
  );
}
