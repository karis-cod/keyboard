package com.nimbuskey.ime.translation.core

import android.util.Log
import com.nimbuskey.ime.language.LanguageRepository
import com.nimbuskey.ime.translation.domain.TranslationState
import com.nimbuskey.ime.translation.domain.TranslationUseCase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * Single entry point for requesting a translation (SRS §6 Translation
 * Pipeline, §8.1). Owns all translation-request business logic — request
 * validation, language-pair validation, engine dispatch, and failure
 * handling — so no caller (the future Translation Suggestion Engine, a
 * ViewModel, a test) needs to duplicate any of it (AI Development Guide:
 * "Keep all business logic inside the coordinator").
 *
 * Deliberately does **not** hold its own language-pair state. Per this
 * phase's repository-integration requirement, it reuses the existing
 * [LanguageRepository] Hilt [Singleton] as the single source of truth for
 * the currently selected [com.nimbuskey.ime.language.LanguagePair] (via
 * [translateCurrentPair]) rather than caching a second copy that could
 * drift out of sync with the Language Selection screen and Translation
 * Panel, which both already read that same repository (SRS §1.3
 * "layered isolation over shared mutable state").
 *
 * Phase 2C-2A scope: this class is fully wired for dependency injection
 * and unit-testable in isolation, but nothing in this phase calls it yet
 * — no keyboard, panel, or UI integration is added here (that is a later
 * phase's task).
 */
@Singleton
class TranslationCoordinator @Inject constructor(
    private val translationUseCase: TranslationUseCase,
    private val languageRepository: LanguageRepository
) {

    /**
     * Translates [sourceText] within an existing session identified by [sessionId].
     * Coordinates the domain-layer execution and maps the result back to a
     * coordinator-level [TranslationResult] (Phase 3C).
     *
     * Phase 4.1.2: runs through the same [validate] rules as [translate], so
     * this entry point — the one [com.nimbuskey.ime.translation.TranslationPanelViewModel]
     * actually calls whenever a session is already active — can no longer
     * diverge from [translate]'s validation behavior. Previously this method
     * skipped [validate] entirely, which contradicted this class's own
     * contract of owning "all translation-request business logic... so no
     * caller needs to duplicate any of it": two public entry points into the
     * same coordinator were enforcing two different rule sets for what
     * should be one closed, coordinator-level validation vocabulary
     * (SRS §17.3).
     *
     * Phase 4.2.1: the [TranslationRequest] carried on the returned
     * [TranslationResult] (for both validation and success/failure
     * reporting) is now resolved from the session's own *pinned*
     * [com.nimbuskey.ime.translation.domain.TranslationSession.sourceLanguageCode]/
     * `targetLanguageCode` via [TranslationUseCase.getSession], not from
     * whichever language pair happens to be currently selected in
     * [languageRepository]. Those two can genuinely differ — e.g. a
     * language-pair swap or a new pair selection that hasn't yet
     * triggered a session restart — and [DefaultTranslationRepository.translate]
     * always dispatches against the session's pinned codes regardless, so
     * the previous behavior could report/validate against a different
     * pair than the one actually used to produce the result. Falls back
     * to the currently-selected pair only when [sessionId] does not
     * resolve to a tracked session — the same fallback this method always
     * used, preserved for that (already-failing) case.
     */
    suspend fun translateWithSession(
        sessionId: String,
        sourceText: String,
        reversed: Boolean = false
    ): TranslationResult {
        Log.d("NimbusKey", "Coordinator: Translating with session $sessionId (reversed=$reversed)")
        val session = translationUseCase.getSession(sessionId)
        // Bug fix (direction bug — see TranslationRepository.translate's
        // doc): the *reported/validated* request must mirror whichever
        // codes are actually used to dispatch the translation, so when
        // [reversed] is set (the user is typing in the session's target
        // card, not its source card) the validation/result-reporting
        // request swaps the session's pinned codes exactly the same way
        // TranslationUseCase.execute -> TranslationRepository.translate
        // will for the real dispatch.
        val validationRequest = if (session != null) {
            TranslationRequest(
                sourceText = sourceText,
                sourceLanguageCode = if (reversed) session.targetLanguageCode else session.sourceLanguageCode,
                targetLanguageCode = if (reversed) session.sourceLanguageCode else session.targetLanguageCode
            )
        } else {
            val pair = languageRepository.languagePair.value
            TranslationRequest(
                sourceText = sourceText,
                sourceLanguageCode = if (reversed) pair.target.code else pair.source.code,
                targetLanguageCode = if (reversed) pair.source.code else pair.target.code
            )
        }
        validate(validationRequest)?.let { failure -> return failure }

        return try {
            when (val state = translationUseCase.execute(sessionId, sourceText, reversed)) {
                is TranslationState.Completed -> TranslationResult.Success(
                    request = validationRequest,
                    translatedText = state.translatedText,
                    engineId = state.engineId
                )
                is TranslationState.Failed -> TranslationResult.Failure(
                    request = validationRequest,
                    error = state.error,
                    message = state.message
                )
                else -> TranslationResult.Failure(
                    request = validationRequest,
                    error = TranslationError.ENGINE_FAILURE,
                    message = "Unexpected terminal translation state: $state"
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Throwable) {
            TranslationResult.Failure(
                request = validationRequest,
                error = TranslationError.ENGINE_FAILURE,
                message = unexpected.message ?: "Pipeline execution failed unexpectedly."
            )
        }
    }

    /**
     * Translates an explicit [request] by starting a temporary one-off
     * session, then delegating to the session-aware pipeline ([translateWithSession]).
     *
     * Phase 4.2.3 (Translation Pipeline – Validation & Stabilization):
     * corrected this doc — it previously described this method as
     * "preserved for compatibility with existing tests or callers that
     * haven't migrated to session-based translation yet," which reads as
     * legacy/removable. It is neither: [TranslationPanelViewModel][com.nimbuskey.ime.translation.TranslationPanelViewModel]'s
     * [com.nimbuskey.ime.translation.TranslationPanelViewModel.requestTranslation]
     * calls this method today, on every request, whenever its tracked
     * `activeDomainSessionId` is momentarily `null` — specifically the
     * window between [restartDomainSession][com.nimbuskey.ime.translation.TranslationPanelViewModel.restartDomainSession]
     * ending the previous session and the new one's id landing
     * (asynchronously) after a language-pair change. Removing this method
     * would leave that window with no working translation path at all.
     */
    suspend fun translate(request: TranslationRequest): TranslationResult {
        // Validation remains the first step.
        validate(request)?.let { failure -> return failure }

        // Delegates to the session-aware pipeline via a temporary one-off
        // session, so every translation — regardless of entry point —
        // moves through the same domain-layer execution path (Phase 3C #10).
        return try {
            val session = translationUseCase.startSession(
                sourceLanguageCode = request.sourceLanguageCode,
                targetLanguageCode = request.targetLanguageCode
            )
            translateWithSession(session.id, request.sourceText)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Throwable) {
            TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = unexpected.message ?: "One-off translation failed."
            )
        }
    }

    /**
     * Validates [request] against standard rules: non-blank source text
     * and non-blank language codes. Language-pair support validation is 
     * deferred to the engine layer (Phase 3C).
     */
    private fun validate(request: TranslationRequest): TranslationResult.Failure? {
        if (request.sourceText.isBlank()) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.EMPTY_SOURCE_TEXT,
                message = "Source text must not be blank."
            )
        }
        if (request.sourceLanguageCode.isBlank()) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.EMPTY_SOURCE_LANGUAGE,
                message = "Source language code must not be blank."
            )
        }
        if (request.targetLanguageCode.isBlank()) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.EMPTY_TARGET_LANGUAGE,
                message = "Target language code must not be blank."
            )
        }
        if (request.sourceLanguageCode.equals(request.targetLanguageCode, ignoreCase = true)) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.IDENTICAL_LANGUAGE_PAIR,
                message = "Source and target language codes must differ."
            )
        }
        return null
    }
}
