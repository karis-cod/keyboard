// NimbusKey — `translate` Edge Function (SRS v1.1 §12.3, §8.2, §3.1/§3.2).
//
// Implements `POST /translate`, deployed at `/functions/v1/translate` —
// exactly the URL the Android client's `TranslateApi` already builds
// from `BuildConfig.SUPABASE_FUNCTIONS_BASE_URL` (`NIMBUSKEY_SUPABASE_FUNCTIONS_URL`
// + `/translate`), and exactly the request/response contract
// `TranslateRequestDto`/`TranslateResponseDto` already encode/decode
// (ime-service/src/main/java/com/nimbuskey/ime/translation/online/).
// This function is written to match that existing, already-shipped
// client — per this phase's own instruction ("Ensure the Edge Function
// matches exactly what ime-service expects") — not the reverse; see
// types.ts's contract-precedence note for the one deliberate,
// backward-compatible exception (accepted request-body aliases for
// manual testing).
//
// No MarianMT (or any) inference backend is deployed yet — see
// OUTSTANDING_ISSUES_REPORT.md #2 and MARIANMT_IMPLEMENTATION_GUIDE.md.
// This function is fully wired, validated, and production-shaped end to
// end regardless: `translator.ts`'s `MarianMTProvider` is the single,
// clearly marked place a real inference call plugs in later (Phase C),
// per SRS §8.9's provider-swap model. Until then, every otherwise-valid
// request resolves to a `503 SERVICE_UNAVAILABLE` response — never a
// fabricated translation — which the Android client's existing fallback
// chain (`HttpOnlineTranslationProvider` -> offline engine if a language
// pack is downloaded, else `UnavailableTranslationEngine`) already
// handles gracefully and exactly as designed (PRD §3.7 Automatic
// Fallback Behavior, SRS §17.3).
//
// This function intentionally has no Supabase/Postgres dependency: it
// never persists request or response text (PRD §9.1 "text sent for
// online translation is transient... not retained"), and today's
// `MarianMTProvider` stub needs no database lookups. A future real
// MarianMT deployment that wants to gate `supports()` against the
// `language_packs` registry (SRS §11.8) would add that lookup inside
// `translator.ts` at that time, not speculatively here.

import { handleCorsPreflight } from "../_shared/cors.ts";
import { validateTranslateRequest } from "./requestValidator.ts";
import { dispatchTranslation } from "./translator.ts";
import { buildErrorResponse, buildSuccessResponse } from "./responseBuilder.ts";

Deno.serve(async (req: Request) => {
  const preflight = handleCorsPreflight(req);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return buildErrorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
  }

  const startedAtMs = performance.now();

  let rawBody: unknown;
  try {
    rawBody = await req.json();
  } catch {
    return buildErrorResponse("VALIDATION_ERROR", "Request body must be valid JSON.", 400);
  }

  const validation = validateTranslateRequest(rawBody);
  if (!validation.ok) {
    return buildErrorResponse(validation.code, validation.message, validation.status);
  }

  try {
    const result = await dispatchTranslation(validation.request);
    const latencyMs = Math.round(performance.now() - startedAtMs);

    if (result.kind === "unavailable") {
      // SRS §12.6: 503 SERVICE_UNAVAILABLE — "Downstream dependency...
      // unavailable." The Android client's `TranslateApiResult.Failure.Kind.SERVER`
      // path maps this to `TranslationError.ENGINE_FAILURE`, which
      // `CompositeTranslationEngine` already falls back from (SRS §6.6).
      return buildErrorResponse("SERVICE_UNAVAILABLE", result.reason, 503);
    }

    return buildSuccessResponse({
      translatedText: result.translatedText,
      pathway: "ONLINE",
      latencyMs,
      confidence: result.confidence,
      provider: result.providerId,
      detectedLanguage: result.detectedLanguage,
    });
  } catch (unexpected) {
    console.error("translate function error:", unexpected);
    return buildErrorResponse(
      "SERVICE_UNAVAILABLE",
      "An unexpected error occurred while processing the request.",
      503,
    );
  }
});
