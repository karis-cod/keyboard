package com.nimbuskey.ime.translation.domain

import android.util.Log
import com.nimbuskey.ime.translation.core.TranslationEngine
import com.nimbuskey.ime.translation.core.TranslationError
import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult
import com.nimbuskey.ime.translation.core.TranslationResultCache
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Phase 3A's only [TranslationRepository] implementation.
 *
 * Holds session and history bookkeeping in-memory only (a
 * [ConcurrentHashMap] of tracked sessions, plus two `MutableStateFlow`s)
 * — matching this phase's "repository methods may return placeholder
 * data" scope and [TranslationHistory]'s own doc on why no on-disk
 * persistence is introduced yet. As a Hilt [Singleton], this state
 * survives for the lifetime of the process, the same lifetime
 * [com.nimbuskey.ime.language.LanguageRepository] and
 * [TranslationCoordinator] already assume.
 *
 * [translate] is the one place this class actually produces a
 * translation result, and it dispatches through the injected
 * [TranslationEngine] — Hilt resolves that interface to
 * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
 * (see [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]),
 * which itself selects among every engine multibound into its
 * `Set<TranslationEngine>` (currently the offline ONNX provider, with
 * [com.nimbuskey.ime.translation.core.UnavailableTranslationEngine] as the
 * guaranteed fallback). Depending on the interface rather than a concrete
 * engine implementation is what keeps this class' behavior automatically
 * correct once a later phase (SRS §8, Phase 4) multibinds an online
 * engine alongside the offline one — no change to this class, or to
 * [TranslationCoordinator]/[TranslationUseCase] above it, is needed when
 * that happens (SRS §8.1 "adding a provider is a DI-graph change, not a
 * `translation-core` code change"). This class adds no second path to a
 * translation engine, no new validation rules, and no new failure
 * vocabulary (SRS §17.3, [TranslationState.Failed]'s own doc).
 *
 * Phase 4.4.2: [translate] now checks [resultCache] before dispatching to
 * [translationEngine], and writes a successful engine result back to it
 * (write-through) — this is the single chokepoint every translation
 * request already passes through (both
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator.translate]
 * and `.translateWithSession` ultimately call here via
 * [com.nimbuskey.ime.translation.domain.TranslationUseCase.execute]), so
 * caching lives in exactly one place rather than being duplicated at
 * every call site (SRS §6.7). [endSession] clears [resultCache] whenever
 * the session it is ending is the current [activeSession], matching SRS
 * §6.7's "evicted on field switch."
 */
@Singleton
class DefaultTranslationRepository @Inject constructor(
    private val translationEngine: TranslationEngine,
    private val resultCache: TranslationResultCache
) : TranslationRepository {

    /** Every session currently tracked, keyed by [TranslationSession.id],
     * regardless of whether it is the current [activeSession]. Kept
     * separate from [_activeSession] so a session started, then
     * superseded by a newer one, can still be resolved by
     * [translate]/[endSession] until it is explicitly ended. */
    private val sessions = ConcurrentHashMap<String, TranslationSession>()

    private val _activeSession = MutableStateFlow<TranslationSession?>(null)
    override val activeSession: StateFlow<TranslationSession?> = _activeSession.asStateFlow()

    private val _history = MutableStateFlow<List<TranslationHistory>>(emptyList())
    override val history: StateFlow<List<TranslationHistory>> = _history.asStateFlow()

    override suspend fun startSession(
        sourceLanguageCode: String,
        targetLanguageCode: String,
        mode: TranslationMode,
        source: TranslationSource,
        target: TranslationTarget
    ): TranslationSession {
        val session = TranslationSession(
            id = UUID.randomUUID().toString(),
            sourceLanguageCode = sourceLanguageCode,
            targetLanguageCode = targetLanguageCode,
            mode = mode,
            source = source,
            target = target,
            state = TranslationState.Idle,
            startedAt = System.currentTimeMillis()
        )
        sessions[session.id] = session
        _activeSession.value = session
        return session
    }

    override suspend fun endSession(sessionId: String) {
        sessions.remove(sessionId)
        val wasActiveSession = _activeSession.value?.id == sessionId
        _activeSession.update { current -> if (current?.id == sessionId) null else current }

        // Phase 4.4.2: a cached translation belongs to the session/field
        // that produced it, with no guaranteed relevance to whatever the
        // user switches to next (SRS §6.7 "evicted on field switch").
        // Only clear on the *active* session ending, not any tracked
        // session — an already-superseded session ending shouldn't wipe
        // cache entries the still-active session may still benefit from.
        if (wasActiveSession) {
            resultCache.clear()
        }
    }

    override fun getSession(sessionId: String): TranslationSession? = sessions[sessionId]

    override suspend fun translate(sessionId: String, sourceText: String, reversed: Boolean): TranslationState {
        Log.d("NimbusKey", "Repository: Requesting translation for session $sessionId (reversed=$reversed)")
        val session = sessions[sessionId]
            ?: return TranslationState.Failed(
                error = TranslationError.ENGINE_UNAVAILABLE,
                message = "No tracked TranslationSession with id '$sessionId'. " +
                    "Call startSession() before translate()."
            )

        // Bug fix (direction bug, see TranslationRepository.translate's
        // doc): resolve the *actual* source/target codes for this one
        // call from the session's pinned pair, swapped when [reversed]
        // — never mutating the tracked session itself, since a session
        // is deliberately immutable/pinned for its whole lifetime.
        val effectiveSourceLanguageCode = if (reversed) session.targetLanguageCode else session.sourceLanguageCode
        val effectiveTargetLanguageCode = if (reversed) session.sourceLanguageCode else session.targetLanguageCode

        updateSessionState(session.id, TranslationState.InProgress)

        val cacheKey = resultCache.keyFor(
            sourceText = sourceText,
            sourceLanguageCode = effectiveSourceLanguageCode,
            targetLanguageCode = effectiveTargetLanguageCode
        )

        // Phase 4.4.2: a cache hit is a substitute for the engine call
        // below, not a delayed side effect of one — on a hit,
        // translationEngine.translate() is never invoked at all (SRS §6.7
        // "serves repeated/incremental substrings without a new provider
        // call").
        val cached = resultCache.get(cacheKey)

        val terminalState = if (cached != null) {
            Log.d("NimbusKey", "Repository: Cache hit for session $sessionId")
            val cachedSuccess = TranslationResult.Success(
                request = TranslationRequest(
                    sourceText = sourceText,
                    sourceLanguageCode = effectiveSourceLanguageCode,
                    targetLanguageCode = effectiveTargetLanguageCode
                ),
                translatedText = cached.translatedText,
                engineId = cached.engineId
            )
            recordHistory(
                session = session,
                sourceText = sourceText,
                result = cachedSuccess,
                sourceLanguageCode = effectiveSourceLanguageCode,
                targetLanguageCode = effectiveTargetLanguageCode
            )
            TranslationState.Completed(
                translatedText = cached.translatedText,
                engineId = cached.engineId
            )
        } else {
            val result = translationEngine.translate(
                TranslationRequest(
                    sourceText = sourceText,
                    sourceLanguageCode = effectiveSourceLanguageCode,
                    targetLanguageCode = effectiveTargetLanguageCode
                )
            )

            when (result) {
                is TranslationResult.Success -> {
                    // Write-through: the cache is populated immediately
                    // after — never before — a real engine success, so a
                    // cache entry can only ever mirror something the
                    // engine actually produced.
                    resultCache.put(
                        cacheKey,
                        TranslationResultCache.Entry(
                            translatedText = result.translatedText,
                            engineId = result.engineId
                        )
                    )
                    recordHistory(
                        session = session,
                        sourceText = sourceText,
                        result = result,
                        sourceLanguageCode = effectiveSourceLanguageCode,
                        targetLanguageCode = effectiveTargetLanguageCode
                    )
                    TranslationState.Completed(
                        translatedText = result.translatedText,
                        engineId = result.engineId
                    )
                }

                is TranslationResult.Failure -> TranslationState.Failed(
                    error = result.error,
                    message = result.message
                )
            }
        }

        updateSessionState(session.id, terminalState)
        return terminalState
    }

    override suspend fun clearHistory() {
        _history.value = emptyList()
    }

    /** Applies [state] to the tracked session with id [sessionId] — both
     * in [sessions] (so a subsequent [translate]/[endSession] call for
     * this id sees the update) and, if it is the current session, on
     * [activeSession] (so panel/UI observers see it immediately). */
    private fun updateSessionState(sessionId: String, state: TranslationState) {
        sessions.computeIfPresent(sessionId) { _, session -> session.copy(state = state) }
        _activeSession.update { current ->
            if (current?.id == sessionId) current.copy(state = state) else current
        }
    }

    /** Appends a new [TranslationHistory] entry for a just-completed
     * [result], keeping only the [MAX_HISTORY_ENTRIES] most recent. */
    private fun recordHistory(
        session: TranslationSession,
        sourceText: String,
        result: TranslationResult.Success,
        sourceLanguageCode: String = session.sourceLanguageCode,
        targetLanguageCode: String = session.targetLanguageCode
    ) {
        val entry = TranslationHistory(
            id = UUID.randomUUID().toString(),
            sessionId = session.id,
            sourceText = sourceText,
            translatedText = result.translatedText,
            sourceLanguageCode = sourceLanguageCode,
            targetLanguageCode = targetLanguageCode,
            engineId = result.engineId,
            translatedAt = System.currentTimeMillis()
        )
        _history.update { current -> (listOf(entry) + current).take(MAX_HISTORY_ENTRIES) }
    }

    private companion object {
        /** Bounds in-memory history growth for the lifetime of the
         * process, matching SRS §6.7's "bounded... evicted" precedent for
         * the (separate) translation result cache. */
        const val MAX_HISTORY_ENTRIES = 50
    }
}
