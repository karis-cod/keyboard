// NimbusKey — `translate` Edge Function shared types.
//
// Source: SRS v1.1 §12.3 (Translation Endpoint), §8.1 (Provider
// Abstraction — `TranslationProvider` interface), PRD §5.5
// (Provider-agnostic translation architecture).
//
// IMPORTANT — contract precedence: the canonical wire shape below
// mirrors the Android client's already-shipped `TranslateRequestDto` /
// `TranslateResponseDto` exactly
// (ime-service/src/main/java/com/nimbuskey/ime/translation/online/TranslateApiModels.kt),
// field-for-field:
//
//   Request:  { sourceText, sourceLang, targetLang, sessionContextId? }
//   Response: { translatedText, pathway?, latencyMs?, confidence? }
//
// This function is written to match that existing, already-completed
// client — not the reverse — per this phase's own instruction ("Ensure
// the Edge Function matches exactly what ime-service expects") and the
// AI Development Guide / PROJECT_RULES.md's "never introduce breaking
// API changes to completed work" rule. `sourceText`/`sourceLang`/
// `targetLang` are therefore the fields this function actually relies
// on; `text`/`sourceLanguage`/`targetLanguage`/`provider`/
// `offlinePreferred` are accepted as request-body *aliases* purely for
// manual/curl testing convenience (see requestValidator.ts) — the
// Android client never sends those alternate names, and nothing here
// requires them.

/** Raw, not-yet-validated request body shape. All fields optional here;
 * requestValidator.ts is the single place that enforces what is
 * actually required. */
export interface TranslateRequestBody {
  // Canonical fields — what TranslateRequestDto actually sends.
  sourceText?: unknown;
  sourceLang?: unknown;
  targetLang?: unknown;
  sessionContextId?: unknown;

  // Accepted aliases (testing convenience only).
  text?: unknown;
  sourceLanguage?: unknown;
  targetLanguage?: unknown;
  provider?: unknown;
  offlinePreferred?: unknown;
}

/** Validated, normalized request — always uses the canonical field
 * names internally regardless of which alias the caller used. */
export interface NormalizedTranslateRequest {
  sourceText: string;
  sourceLang: string;
  targetLang: string;
  sessionContextId: string | null;
  /** Optional explicit provider id (e.g. `"marian-mt"`) to restrict
   * dispatch to. `null` means "let the provider list decide" — the
   * normal case for the Android client, which never sends this. */
  requestedProvider: string | null;
  offlinePreferred: boolean;
}

/**
 * `POST /translate` success response body.
 *
 * `translatedText`, `pathway`, `latencyMs`, and `confidence` are the
 * exact fields `TranslateResponseDto` decodes (field name and type both
 * matter for the Android client). `provider` and `detectedLanguage` are
 * additive fields the Android client's
 * `Json { ignoreUnknownKeys = true }` decoder already tolerates — kept
 * because they carry real diagnostic value for anyone calling this
 * endpoint directly.
 */
export interface TranslateResponseDto {
  translatedText: string;
  pathway: "ONLINE";
  latencyMs: number;
  confidence?: number;
  provider: string;
  detectedLanguage?: string;
}

/** SRS §12.1 uniform error envelope — matches
 * `TranslateErrorEnvelopeDto`/`TranslateErrorBodyDto` on the Android
 * side and the shape `language-packs/index.ts` already established. */
export interface ErrorEnvelope {
  error: {
    code: string;
    message: string;
    correlationId: string;
  };
}

/** A single provider's outcome for one request. Never thrown — always
 * returned — matching SRS §17.3's "no raw exception... surfaced"
 * discipline already enforced client-side, applied here server-side. */
export type ProviderOutcome =
  | {
      kind: "success";
      translatedText: string;
      confidence?: number;
      detectedLanguage?: string;
    }
  | {
      kind: "unavailable";
      reason: string;
    };
