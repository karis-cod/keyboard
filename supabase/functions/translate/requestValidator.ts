// NimbusKey — `translate` Edge Function request validation.
//
// Source: SRS v1.1 §12.3 ("Validation: sourceText length <= 2,000
// characters per request... long-message batching is a client-side
// concern, not this endpoint's"), §12.6 (standard error codes).

import type { NormalizedTranslateRequest, TranslateRequestBody } from "./types.ts";

/** SRS §12.3 `sourceText` length ceiling. */
export const MAX_SOURCE_TEXT_LENGTH = 2000;

export type ValidationResult =
  | { ok: true; request: NormalizedTranslateRequest }
  | { ok: false; code: string; message: string; status: number };

interface RawFields {
  sourceText: unknown;
  sourceLang: unknown;
  targetLang: unknown;
  sessionContextId: unknown;
  requestedProvider: unknown;
  offlinePreferred: unknown;
}

/**
 * Accepts either the canonical `TranslateRequestDto` shape the Android
 * client actually sends (`sourceText`/`sourceLang`/`targetLang`) or the
 * `text`/`sourceLanguage`/`targetLanguage` alias shape, so this endpoint
 * is easy to exercise manually (curl, Supabase Studio) without altering
 * the real client contract. Canonical fields win if both happen to be
 * present in the same body.
 */
function normalizeRequestBody(body: TranslateRequestBody): RawFields {
  return {
    sourceText: body.sourceText ?? body.text,
    sourceLang: body.sourceLang ?? body.sourceLanguage,
    targetLang: body.targetLang ?? body.targetLanguage,
    sessionContextId: body.sessionContextId ?? null,
    requestedProvider: body.provider ?? null,
    offlinePreferred: body.offlinePreferred ?? false,
  };
}

function invalid(code: string, message: string, status = 400): ValidationResult {
  return { ok: false, code, message, status };
}

export function validateTranslateRequest(raw: unknown): ValidationResult {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return invalid("VALIDATION_ERROR", "Request body must be a JSON object.");
  }

  const fields = normalizeRequestBody(raw as TranslateRequestBody);

  if (typeof fields.sourceText !== "string" || fields.sourceText.trim().length === 0) {
    return invalid(
      "VALIDATION_ERROR",
      '"sourceText" (or "text") is required and must be a non-empty string.',
    );
  }

  const sourceText = fields.sourceText.trim();
  if (sourceText.length > MAX_SOURCE_TEXT_LENGTH) {
    return invalid(
      "VALIDATION_ERROR",
      `"sourceText" must not exceed ${MAX_SOURCE_TEXT_LENGTH} characters.`,
    );
  }

  if (typeof fields.sourceLang !== "string" || fields.sourceLang.trim().length === 0) {
    return invalid(
      "VALIDATION_ERROR",
      '"sourceLang" (or "sourceLanguage") is required and must be a non-empty string.',
    );
  }

  if (typeof fields.targetLang !== "string" || fields.targetLang.trim().length === 0) {
    return invalid(
      "VALIDATION_ERROR",
      '"targetLang" (or "targetLanguage") is required and must be a non-empty string.',
    );
  }

  const sourceLang = fields.sourceLang.trim();
  const targetLang = fields.targetLang.trim();

  if (sourceLang.toLowerCase() === targetLang.toLowerCase()) {
    // SRS §12.3 error list: 422 UNSUPPORTED_LANGUAGE_PAIR.
    return invalid(
      "UNSUPPORTED_LANGUAGE_PAIR",
      '"sourceLang" and "targetLang" must be different.',
      422,
    );
  }

  if (fields.sessionContextId !== null && typeof fields.sessionContextId !== "string") {
    return invalid("VALIDATION_ERROR", '"sessionContextId" must be a string when provided.');
  }

  if (fields.requestedProvider !== null && typeof fields.requestedProvider !== "string") {
    return invalid("VALIDATION_ERROR", '"provider" must be a string when provided.');
  }

  if (typeof fields.offlinePreferred !== "boolean") {
    return invalid("VALIDATION_ERROR", '"offlinePreferred" must be a boolean when provided.');
  }

  return {
    ok: true,
    request: {
      sourceText,
      sourceLang,
      targetLang,
      sessionContextId: fields.sessionContextId as string | null,
      requestedProvider: fields.requestedProvider as string | null,
      offlinePreferred: fields.offlinePreferred,
    },
  };
}
