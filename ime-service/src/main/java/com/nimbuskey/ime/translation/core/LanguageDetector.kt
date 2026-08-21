package com.nimbuskey.ime.translation.core

/**
 * Provider-agnostic contract for detecting the language of a piece of
 * text (PRD §6.2.4 Auto Language Detection, P1) — the language-detection
 * counterpart to [TranslationEngine], deliberately mirroring its shape
 * (an `id` property plus a single suspend entry point returning a closed
 * result type) so a future real implementation (an on-device heuristic,
 * an ONNX-based classifier, or a self-hosted service) slots in the same
 * way a real [TranslationEngine] already does: a new class implementing
 * this interface, plus a Hilt binding change, with no change to any
 * caller (SRS §8.1 "adding a provider is a DI-graph change, not a
 * `translation-core` code change").
 *
 * Phase 4.3.1 scope: this interface and its sole implementation
 * ([UnavailableLanguageDetector]) establish the architecture only — no
 * real detection logic exists yet. Deliberately kept minimal (no
 * `supportsLanguagePair`-equivalent, no `estimatedLatencyMs`): unlike
 * translation, detection has exactly one registered implementation and
 * no provider-selection logic yet to consume such metadata (AI
 * Development Guide: "Avoid unnecessary abstractions... not
 * speculatively elsewhere"). Those fields are additive here, exactly as
 * [TranslationEngine]'s own doc describes for its
 * `pathway`/`estimatedLatencyMs` fields, if/when a second detector and a
 * reason to choose between them exist.
 *
 * Phase 4.3.2 update: [com.nimbuskey.ime.translation.domain.DetectLanguageUseCase]
 * now depends on this interface being callable, and is in turn called by
 * [com.nimbuskey.ime.translation.TranslationPanelViewModel] on every
 * translation request — so, although [UnavailableLanguageDetector]
 * remains the only bound implementation, this is no longer inert,
 * unreferenced scaffolding.
 */
interface LanguageDetector {

    /**
     * A short, stable identifier for this detector implementation (e.g.
     * `"unavailable"`, and later something like `"heuristic-ngram"` or
     * `"onnx-langid"`), surfaced on
     * [LanguageDetectionResult.Detected.detectorId] so a caller can tell
     * which detector actually produced a given result.
     */
    val detectorId: String

    /**
     * Attempts to detect the language of [text]. Implementations should
     * prefer returning [LanguageDetectionResult.NotDetected] or
     * [LanguageDetectionResult.Unavailable] over throwing for
     * expected/recoverable cases, matching [TranslationEngine.translate]'s
     * own documented preference — any future caller of this method is
     * expected to apply the same "guard every call so an unexpected
     * thrown exception is still converted into a graceful result" pattern
     * [TranslationCoordinator] already applies for translation (SRS
     * §17.3), once a caller exists.
     */
    suspend fun detect(text: String): LanguageDetectionResult
}
