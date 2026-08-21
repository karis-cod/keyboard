package com.nimbuskey.ime.translation.core

/**
 * The outcome of a [LanguageDetector.detect] call (Phase 4.3.1: Language
 * Detection – Assessment & Foundation).
 *
 * PRD §6.2.4 (Auto Language Detection, P1) requires detection to
 * "correctly identify the source language... with high confidence" and to
 * "fall back gracefully to manual selection when detection confidence is
 * low." A bare nullable `String` (this phase's prior placeholder shape —
 * see [com.nimbuskey.ime.translation.domain.DetectLanguageUseCase]'s
 * history) cannot represent that: it conflates "no detector is installed
 * yet," "the detector ran but found no confident match," and "the
 * detector ran and is confident" into a single `null`/non-`null` signal,
 * with no way to carry the confidence value the PRD's fallback behavior
 * depends on.
 *
 * A sealed interface of three immutable variants rather than a data class
 * with nullable/optional fields — the same "impossible states
 * unrepresentable" rationale already documented on [TranslationResult] —
 * so a caller must handle every outcome explicitly rather than trusting
 * an implicit convention (e.g. "confidence == 0f means not detected").
 *
 * Phase 4.3.1 scope: this is an architectural/type-only addition. Nothing
 * in this phase constructs [Detected] or [NotDetected] — the only
 * concrete [LanguageDetector] bound so far
 * ([UnavailableLanguageDetector]) always returns [Unavailable]. Wiring a
 * real detector, and consuming its result to influence
 * [com.nimbuskey.ime.language.LanguageRepository] or
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator] (PRD §6.2.4
 * "automatic language switching"), is explicitly out of scope for this
 * phase and left to a later one.
 */
sealed interface LanguageDetectionResult {

    /**
     * The detector identified [languageCode] (matching
     * [com.nimbuskey.ime.language.Language.code]) with [confidence] in the
     * closed `0f..1f` range, where `1f` is maximal confidence. [detectorId]
     * identifies which [LanguageDetector] produced this result, mirroring
     * [TranslationResult.Success.engineId]'s "never inferred client-side"
     * rationale.
     */
    data class Detected(
        val languageCode: String,
        val confidence: Float,
        val detectorId: String
    ) : LanguageDetectionResult

    /**
     * The detector ran but could not identify the language with
     * sufficient confidence to report a result (PRD §6.2.4 "falls back
     * gracefully to manual selection when detection confidence is low") —
     * distinct from [Unavailable], which means no detector capable of
     * attempting detection was even invoked.
     */
    data object NotDetected : LanguageDetectionResult

    /**
     * No [LanguageDetector] capable of producing a real result is
     * available. [reason] is a short, developer-facing (not
     * end-user-facing) description, matching
     * [TranslationResult.Failure.message]'s own "never a raw exception
     * surfaced to a UI" convention (SRS §17.3). This is the only variant
     * [UnavailableLanguageDetector] — the sole registered detector as of
     * this phase — ever returns.
     */
    data class Unavailable(val reason: String) : LanguageDetectionResult
}
