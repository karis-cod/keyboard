package com.nimbuskey.ime.translation.core

/**
 * Stable, closed set of reasons a [TranslationRequest] can fail to produce
 * a [TranslationResult.Success], as decided by [TranslationCoordinator]
 * (request/language-pair validation) or reported back by a
 * [TranslationEngine] implementation.
 *
 * Deliberately a small, coordinator-level vocabulary rather than a direct
 * reuse of the SRS §17.2 Error Catalogue: that catalogue maps failures to
 * *user-facing* panel states once the Translation Panel is wired to real
 * translation (a later phase's concern). This enum only needs to describe
 * *why the coordinator did not return a translation*, which
 * [com.nimbuskey.ime.translation.TranslationPanelViewModel] (or whatever
 * later replaces it) can map onto SRS §17.2 codes when that integration
 * happens.
 */
enum class TranslationError {

    /** [TranslationRequest.sourceText] was blank. */
    EMPTY_SOURCE_TEXT,

    /** [TranslationRequest.sourceLanguageCode] was blank. */
    EMPTY_SOURCE_LANGUAGE,

    /** [TranslationRequest.targetLanguageCode] was blank. */
    EMPTY_TARGET_LANGUAGE,

    /** Source and target language codes were the same (case-insensitive). */
    IDENTICAL_LANGUAGE_PAIR,

    /** No available [TranslationEngine] reports support for the requested
     * source/target language pair (SRS §8.1 `supportsPair`). */
    UNSUPPORTED_LANGUAGE_PAIR,

    /** No [TranslationEngine] implementation is available yet (Phase
     * 2C-2A: [com.nimbuskey.ime.translation.core.UnavailableTranslationEngine]
     * is the only registered engine until Phase 3/4 add real ones). */
    ENGINE_UNAVAILABLE,

    /** The selected [TranslationEngine] failed while producing a result —
     * either by returning [TranslationResult.Failure] itself, or by
     * throwing, which [TranslationCoordinator] catches and maps to this
     * value (SRS §17.3 "no raw exception... is ever rendered"). */
    ENGINE_FAILURE,

    /** Phase 4.5 (Online Translation): the online pathway could not be
     * reached because the device currently has no usable connectivity
     * (SRS §17.2 `NET_OFFLINE`/`ONLINE_SVC_UNAVAILABLE`). Reported
     * without attempting a network call, so
     * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
     * can fall back to an offline engine (if one supports the pair)
     * immediately rather than waiting out a timeout first. */
    NETWORK_UNAVAILABLE,

    /** Phase 4.5: an online translation request exceeded its hard
     * timeout budget (SRS §6.12) without a response. Distinct from
     * [ENGINE_FAILURE] so a caller can tell "the service is slow" apart
     * from "the service returned an error." */
    REQUEST_TIMEOUT,

    /** Phase 4.5: a request was not sent because the client-side rate
     * limiter (SRS §12.3 rate-limiting preparation) is currently
     * throttling this engine to stay well under the server's per-device
     * limit — never surfaced as a hard failure the panel should alarm
     * on, since the coordinator/composite engine can retry shortly or
     * fall back to another pathway. */
    RATE_LIMITED
}
