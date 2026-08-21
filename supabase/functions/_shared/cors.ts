// NimbusKey — shared CORS helper for Supabase Edge Functions.
//
// The Android client (OkHttp, native) never enforces or needs CORS —
// browsers are the only caller class that do. These headers exist so
// `translate` can also be exercised directly from a browser-based tool
// (a future Admin Dashboard debug view, Supabase Studio's function
// tester, manual testing) without a bespoke CORS layer inside
// index.ts itself.
//
// Scope note: only `translate` imports this today. `language-packs`
// (Phase 3B) predates this shared helper and has no CORS handling of
// its own; it is left unmodified here per the AI Development Guide
// ("do not rewrite unrelated files") and PROJECT_RULES.md ("never
// regenerate completed files unless modification is required") — a
// future phase can adopt this helper for that function as a separate,
// explicitly-scoped change if browser access to it is ever needed.
//
// MODIFIED (Phase 5 — Licensing): "GET" was added to
// Access-Control-Allow-Methods. `licensing`'s `GET /devices/{id}/status`
// endpoint (SRS §12.2) needs it; `translate`'s existing POST-only usage
// is unaffected (adding an allowed method is additive/backward
// compatible — SRS §11.1's additive-migration principle applied here to
// a shared code file rather than a schema).

export const corsHeaders: HeadersInit = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
};

/**
 * Returns a `200 ok` preflight response for an `OPTIONS` request, or
 * `null` for any other method (caller continues with normal routing).
 */
export function handleCorsPreflight(req: Request): Response | null {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  return null;
}
