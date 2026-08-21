package com.nimbuskey.ime.translation.domain

import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * Application-layer entry point into the translation domain layer (Phase
 * 3A) — the intended call site for a ViewModel-equivalent like
 * [com.nimbuskey.ime.translation.TranslationPanelViewModel], mirroring
 * the "keep business logic inside a single class other layers call into"
 * shape [com.nimbuskey.ime.translation.core.TranslationCoordinator]
 * already establishes one layer down.
 *
 * A thin, stateless pass-through to [TranslationRepository] by design
 * (AI Development Guide: "avoid unnecessary abstractions... not
 * speculatively elsewhere") — it exists as its own class rather than
 * having callers depend on [TranslationRepository] directly so that a
 * future phase can introduce real use-case-level policy (e.g.
 * coordinating [TranslationMode] selection, or enforcing a maximum
 * concurrent-session count) without changing every call site's
 * dependency type, exactly as `TranslationRepository`'s own doc describes
 * for engine swap-ability one layer down.
 *
 * No `@Singleton`: this class holds no state of its own — every field it
 * exposes is a direct forward of [translationRepository]'s own (singleton-
 * scoped) flows — so Hilt is free to construct a fresh, cheap instance at
 * each injection site without changing any observed behavior.
 */
class TranslationUseCase @Inject constructor(
    private val translationRepository: TranslationRepository
) {

    /** Forwards [TranslationRepository.activeSession]. */
    val activeSession: StateFlow<TranslationSession?>
        get() = translationRepository.activeSession

    /** Forwards [TranslationRepository.history]. */
    val history: StateFlow<List<TranslationHistory>>
        get() = translationRepository.history

    /** Starts a new translation session. See
     * [TranslationRepository.startSession]. */
    suspend fun startSession(
        sourceLanguageCode: String,
        targetLanguageCode: String,
        mode: TranslationMode = TranslationMode.AUTOMATIC,
        source: TranslationSource = TranslationSource.TYPED,
        target: TranslationTarget = TranslationTarget.TRANSLATION_PANEL
    ): TranslationSession = translationRepository.startSession(
        sourceLanguageCode = sourceLanguageCode,
        targetLanguageCode = targetLanguageCode,
        mode = mode,
        source = source,
        target = target
    )

    /** Ends a previously started translation session. See
     * [TranslationRepository.endSession]. */
    suspend fun endSession(sessionId: String) {
        translationRepository.endSession(sessionId)
    }

    /** Looks up a tracked session by id. See
     * [TranslationRepository.getSession]. */
    fun getSession(sessionId: String): TranslationSession? =
        translationRepository.getSession(sessionId)

    /** Executes a translation against an existing session. See
     * [TranslationRepository.translate]. Named `execute` rather than
     * `translate` to read naturally as a use-case invocation at call
     * sites (`translationUseCase.execute(...)`), distinct from
     * [com.nimbuskey.ime.translation.core.TranslationCoordinator.translate]
     * one layer down. [reversed] forwards to
     * [TranslationRepository.translate]'s own [reversed] parameter — see
     * its doc for why a pinned session sometimes needs its codes swapped
     * for a single call (direction bug fix). */
    suspend fun execute(sessionId: String, sourceText: String, reversed: Boolean = false): TranslationState =
        translationRepository.translate(sessionId, sourceText, reversed)

    /** Clears recorded translation history. See
     * [TranslationRepository.clearHistory]. */
    suspend fun clearHistory() {
        translationRepository.clearHistory()
    }
}
