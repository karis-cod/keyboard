package com.nimbuskey.ime.translation.core

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 2C-2A's only registered [TranslationEngine].
 *
 * This phase builds the translation *architecture* only — no offline
 * model (SRS §7, Phase 3), online service (SRS §8, Phase 4), or
 * third-party translation API is wired in yet, and this class must not
 * pretend otherwise. It reports no language-pair support and always
 * resolves a request to [TranslationError.ENGINE_UNAVAILABLE], so
 * [TranslationCoordinator]'s validation, dispatch, and failure-handling
 * paths are all fully exercisable and testable end-to-end before any real
 * engine exists, without ever fabricating a translation.
 *
 * This is a deliberate, fully-implemented stand-in — not a `TODO` — and
 * is expected to be replaced (via [com.nimbuskey.ime.translation.core.di.TranslationEngineModule])
 * once a real engine is introduced in a later roadmap phase; no other
 * class in this phase depends on it being the *only* engine, only on
 * *some* [TranslationEngine] being bound.
 */
@Singleton
class UnavailableTranslationEngine @Inject constructor() : TranslationEngine {

    override val engineId: String = "unavailable"

    override fun supportsLanguagePair(
        sourceLanguageCode: String,
        targetLanguageCode: String
    ): Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        return TranslationResult.Failure(
            request = request,
            error = TranslationError.ENGINE_UNAVAILABLE,
            message = "No translation engine is installed yet (Phase 2C-2A: architecture only)."
        )
    }
}
