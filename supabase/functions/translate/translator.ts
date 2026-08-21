// NimbusKey — `translate` Edge Function provider abstraction.
//
// Source: SRS v1.1 §8.1 (Provider Abstraction — `TranslationProvider`
// interface, "selects a provider via an injected, ordered list rather
// than hardcoded if/else branching"), §8.9 (Future Provider
// Replacement), §4.2 (online inference serving — CTranslate2, model
// family "selected during Track B evaluation... e.g. MarianMT-...
// family"). PRD §5.5 (provider-agnostic architecture; "No commercial
// provider is contracted or required for V1").
//
// This phase's explicit instruction: no DeepL / Google Translate /
// OpenAI integration. Instead, the provider abstraction below is built
// so a real MarianMT-backed inference service (self-hosted, per SRS
// §4.2/§8.2) can be plugged in later with a single adapter change and
// zero changes to index.ts, requestValidator.ts, or responseBuilder.ts —
// mirroring exactly how the Android client's own `TranslationProvider`
// interface (SRS §8.1) already keeps `HttpOnlineTranslationProvider`
// swappable without touching `TranslationCoordinator`.

import type { NormalizedTranslateRequest, ProviderOutcome } from "./types.ts";

export interface TranslationProvider {
  readonly id: string;
  supports(sourceLang: string, targetLang: string): boolean;
  translate(request: NormalizedTranslateRequest): Promise<ProviderOutcome>;
}

/**
 * Placeholder adapter for a self-hosted MarianMT/CTranslate2 inference
 * service (SRS §4.2 "Online inference serving... CTranslate2 behind a
 * lightweight HTTPS service"). No such backend is deployed yet — see
 * OUTSTANDING_ISSUES_REPORT.md #2/#3 and
 * MARIANMT_IMPLEMENTATION_GUIDE.md — so `translate()` deliberately
 * returns `{ kind: "unavailable" }` here rather than fabricating a
 * translation result.
 *
 * This is the one place a real call to a deployed MarianMT service gets
 * wired in during Phase C: replace the body of `translate()` with a
 * `fetch()` to that service (per SRS §8.2's Request Lifecycle), reading
 * its URL from an environment variable (e.g. `MARIANMT_INFERENCE_URL`,
 * set as an Edge Function secret per SRS §13.13 — never hardcoded). No
 * other file in this function needs to change for that to work.
 */
export class MarianMTProvider implements TranslationProvider {
  readonly id = "marian-mt";

  supports(sourceLang: string, targetLang: string): boolean {
    // MarianMT/OPUS models are packaged per language pair (SRS §7.1).
    // Until real model endpoints exist, this reports support for any
    // syntactically valid pair so request validation and provider
    // dispatch can be exercised end-to-end today, without gating
    // behavior on infrastructure that doesn't exist yet.
    //
    // TODO(Phase C — MarianMT deployment): replace this with a real
    // per-pair capability check — e.g. against the `language_packs`
    // registry (SRS §11.8) once that table is seeded with LAUNCH_READY
    // MarianMT-backed pairs — so `supports()` reflects what is actually
    // deployed rather than "any pair."
    return sourceLang.trim().length > 0 && targetLang.trim().length > 0;
  }

  translate(_request: NormalizedTranslateRequest): Promise<ProviderOutcome> {
    // TODO(Phase C — MarianMT deployment): replace this stub with a
    // real call to the deployed inference service, e.g.:
    //
    //   const inferenceUrl = Deno.env.get("MARIANMT_INFERENCE_URL");
    //   const response = await fetch(inferenceUrl, {
    //     method: "POST",
    //     headers: { "Content-Type": "application/json" },
    //     body: JSON.stringify({
    //       text: request.sourceText,
    //       source: request.sourceLang,
    //       target: request.targetLang,
    //     }),
    //   });
    //   const body = await response.json();
    //   return { kind: "success", translatedText: body.translatedText };
    //
    // Left unimplemented here per this phase's explicit instruction to
    // expose, not speculatively build, the MarianMT integration point —
    // matching MARIANMT_IMPLEMENTATION_GUIDE.md's own precedent of not
    // implementing the SentencePiece tokenizer follow-up speculatively.
    return Promise.resolve({
      kind: "unavailable",
      reason:
        "No MarianMT inference backend is deployed yet. This adapter is wired and " +
        "ready to receive one — see MARIANMT_IMPLEMENTATION_GUIDE.md for the " +
        "remaining deployment steps.",
    });
  }
}

/**
 * ⚠️ STOPGAP ADAPTER — NOT the SRS §4.2/§8.2 architecture. ⚠️
 *
 * PRD §5.5 states the open-source/self-hosted translation architecture
 * is "firm and final ahead of SRS generation" and that "no commercial
 * provider is contracted or required for V1." PRD §9.1 additionally
 * promises that text sent for online translation stays on
 * NimbusKey-controlled, self-hosted infrastructure and is never
 * retained beyond the request.
 *
 * MyMemory (https://mymemory.translated.net) is a free, third-party,
 * publicly hosted translation API — not infrastructure NimbusKey
 * controls, and not covered by the retention guarantee above. This
 * adapter exists **only** because no MarianMT inference backend is
 * deployed yet (see `MarianMTProvider` above and
 * MARIANMT_IMPLEMENTATION_GUIDE.md), and it is registered *after*
 * `MarianMTProvider` in `PROVIDERS` below specifically so that the
 * moment a real MarianMT backend is deployed and `MarianMTProvider`
 * starts returning `{ kind: "success" }`, this class is never called
 * again — `dispatchTranslation` already stops at the first provider
 * that succeeds.
 *
 * **Remove this class and its `PROVIDERS` entry once a real MarianMT
 * backend ships.** Until then, every response this adapter produces is
 * documented as coming from a third party — this comment is the single
 * source of truth for that fact; do not let it go stale.
 *
 * No API key is required for anonymous use (≈5,000 words/day, shared
 * across the whole anonymous IP pool — not per-NimbusKey-user). An
 * optional contact email can be supplied via the `MYMEMORY_CONTACT_EMAIL`
 * Edge Function secret to raise MyMemory's own daily quota; this is
 * never required and never defaults to a real address in source (SRS
 * §13.13 — no secret material embedded in code).
 */
export class MyMemoryProvider implements TranslationProvider {
  readonly id = "mymemory-stopgap";

  supports(sourceLang: string, targetLang: string): boolean {
    // MyMemory expects short ISO 639-1-style codes (e.g. "en", "nl") in
    // its `langpair=SOURCE|TARGET` query param. This adapter does not
    // maintain its own supported-pair list — it reports support for any
    // syntactically plausible pair and lets MyMemory itself reject an
    // unsupported one via a non-200 `responseStatus` (handled in
    // `translate()` below), consistent with `MarianMTProvider.supports()`
    // above not gating on infrastructure this function can't verify
    // ahead of time.
    return sourceLang.trim().length > 0 && targetLang.trim().length > 0;
  }

  async translate(request: NormalizedTranslateRequest): Promise<ProviderOutcome> {
    const controller = new AbortController();
    // Server-side safety net only. The Android client's own hard
    // timeout (HttpOnlineTranslationProvider, 1200ms per SRS §6.12)
    // will already have moved on to its offline fallback well before
    // this fires — this just stops an abandoned request from hanging
    // this Edge Function invocation indefinitely.
    const timeout = setTimeout(() => controller.abort(), 8000);

    try {
      const email = Deno.env.get("MYMEMORY_CONTACT_EMAIL")?.trim();
      const url = new URL("https://api.mymemory.translated.net/get");
      url.searchParams.set("q", request.sourceText);
      url.searchParams.set(
        "langpair",
        `${request.sourceLang.toLowerCase()}|${request.targetLang.toLowerCase()}`,
      );
      if (email) {
        url.searchParams.set("de", email);
      }

      const response = await fetch(url.toString(), {
        method: "GET",
        signal: controller.signal,
      });

      if (!response.ok) {
        return {
          kind: "unavailable",
          reason: `MyMemory request failed with HTTP ${response.status}.`,
        };
      }

      const body = await response.json().catch(() => null) as MyMemoryResponseBody | null;
      if (!body) {
        return { kind: "unavailable", reason: "MyMemory returned a malformed response." };
      }

      // MyMemory's `responseStatus` is inconsistently typed (number in
      // some responses, numeric string in others) and is the primary
      // quota/error signal — a captured/quota-exhausted request often
      // still returns HTTP 200 with `responseStatus: 403` (or similar)
      // in the body itself, not as the HTTP status code.
      const status = Number(body.responseStatus);
      if (Number.isFinite(status) && status !== 200) {
        return {
          kind: "unavailable",
          reason: body.responseDetails
            ? String(body.responseDetails)
            : `MyMemory reported a non-success status (${status}).`,
        };
      }

      const translatedText = body.responseData?.translatedText;
      if (typeof translatedText !== "string" || translatedText.trim().length === 0) {
        return { kind: "unavailable", reason: "MyMemory returned an empty translation." };
      }

      // MyMemory occasionally embeds an error/quota message directly in
      // `translatedText` with an otherwise-200 status (a known quirk of
      // the public API, not something its own status field always
      // catches) — treat those as failures rather than surfacing them
      // to the user as a real translation.
      if (/MYMEMORY WARNING|QUERY LENGTH LIMIT EXCEEDED|INVALID (SOURCE|TARGET) LANGUAGE/i.test(translatedText)) {
        return { kind: "unavailable", reason: translatedText };
      }

      const match = Number(body.responseData?.match);
      return {
        kind: "success",
        translatedText,
        confidence: Number.isFinite(match) ? match : undefined,
      };
    } catch (error) {
      const isAbort = error instanceof DOMException && error.name === "AbortError";
      return {
        kind: "unavailable",
        reason: isAbort
          ? "MyMemory request timed out."
          : `MyMemory request failed: ${error instanceof Error ? error.message : String(error)}`,
      };
    } finally {
      clearTimeout(timeout);
    }
  }
}

interface MyMemoryResponseBody {
  responseData?: { translatedText?: string; match?: number };
  responseStatus?: number | string;
  responseDetails?: string;
}

/**
 * Ordered provider list (SRS §8.1). `MarianMTProvider` is tried first —
 * once a real MarianMT backend is deployed and it starts succeeding,
 * `MyMemoryProvider` (a clearly-labeled third-party stopgap, see its own
 * doc comment above) is never reached. Remove `MyMemoryProvider` from
 * this list entirely once that happens. Any future adapter (a different
 * self-hosted model, or another commercial provider explicitly approved
 * later) is added here as a new list entry — never by editing
 * `dispatchTranslation`'s control flow (SRS §8.9 "no changes to the
 * rest of the architecture").
 */
const PROVIDERS: readonly TranslationProvider[] = [
  new MarianMTProvider(),
  new MyMemoryProvider(),
];

export type DispatchResult =
  | {
      kind: "success";
      providerId: string;
      translatedText: string;
      confidence?: number;
      detectedLanguage?: string;
    }
  | {
      kind: "unavailable";
      reason: string;
    };

/**
 * Selects the first provider that supports the requested pair — honoring
 * `request.requestedProvider` if the caller named one and it is
 * registered — and dispatches to it. Mirrors the Android client's
 * `CompositeTranslationEngine` ordered-candidate-list shape (SRS §8.1)
 * on the server side, so registering a second provider later is a
 * one-line addition to `PROVIDERS`, not a rewrite of this function.
 */
export async function dispatchTranslation(
  request: NormalizedTranslateRequest,
): Promise<DispatchResult> {
  const named = request.requestedProvider
    ? PROVIDERS.filter((provider) => provider.id === request.requestedProvider)
    : [];

  // An explicitly-named-but-unknown provider falls back to the full
  // ordered list rather than hard-failing — the Android client never
  // sends `provider` today, so this only affects manual/testing calls,
  // and failing softly here is more useful than a dead end.
  const pool = named.length > 0 ? named : PROVIDERS;
  const supporting = pool.filter((provider) =>
    provider.supports(request.sourceLang, request.targetLang)
  );

  if (supporting.length === 0) {
    return {
      kind: "unavailable",
      reason: "No configured translation provider supports this language pair.",
    };
  }

  // Tracks the most recent provider-reported reason so it can be
  // surfaced to the caller if every candidate ends up unavailable —
  // fixes a defect caught during review where this function discarded
  // each provider's specific `outcome.reason` (e.g. `MarianMTProvider`'s
  // "This adapter is wired and ready... see
  // MARIANMT_IMPLEMENTATION_GUIDE.md") in favor of an uninformative
  // generic string. Falls back to a generic message only if the loop
  // somehow never runs (`supporting` was already checked non-empty
  // above, so this fallback is defensive, not expected to be reached).
  let lastReason = "No configured translation provider is currently available.";

  for (const provider of supporting) {
    const outcome = await provider.translate(request);
    if (outcome.kind === "success") {
      return {
        kind: "success",
        providerId: provider.id,
        translatedText: outcome.translatedText,
        confidence: outcome.confidence,
        detectedLanguage: outcome.detectedLanguage,
      };
    }
    lastReason = outcome.reason;
  }

  return {
    kind: "unavailable",
    reason: lastReason,
  };
}
