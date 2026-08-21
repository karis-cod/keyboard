package com.nimbuskey.ime.translation.core

/**
 * The outcome of a [TranslationRequest], as produced by
 * [TranslationCoordinator] (SRS §6.3 `TranslateResult`, §17.3 "every
 * pipeline failure resolves to exactly one... variant").
 *
 * A sealed interface of two immutable data classes rather than a single
 * class with a nullable/optional error field: this makes an impossible
 * state (e.g. a "successful" result with no translated text, or a
 * "failed" result that also carries text) unrepresentable, and forces
 * every call site to handle both outcomes explicitly rather than trusting
 * an implicit convention.
 */
sealed interface TranslationResult {

    /**
     * [request] succeeded. [translatedText] is the engine's output;
     * [engineId] identifies which [TranslationEngine] produced it (SRS
     * §6.8 "never inferred client-side... a request can start online and
     * fall back mid-flight" — carrying the producing engine's identity is
     * what makes that eventually possible without guessing).
     */
    data class Success(
        val request: TranslationRequest,
        val translatedText: String,
        val engineId: String
    ) : TranslationResult

    /**
     * [request] did not produce a translation. [error] is the closed,
     * coordinator-level reason (see [TranslationError] doc); [message] is
     * a short, developer-facing (not end-user-facing) description for
     * logs — never a raw exception message surfaced to a UI (SRS §17.3).
     */
    data class Failure(
        val request: TranslationRequest,
        val error: TranslationError,
        val message: String
    ) : TranslationResult
}
