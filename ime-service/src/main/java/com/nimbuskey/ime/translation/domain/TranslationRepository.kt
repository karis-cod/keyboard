package com.nimbuskey.ime.translation.domain

import kotlinx.coroutines.flow.StateFlow

/**
 * Domain-layer contract for translation *session and history*
 * bookkeeping (Phase 3A: Translation Domain Layer) — the repository-
 * pattern counterpart, one layer up, from
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator].
 *
 * Deliberately a distinct responsibility from `TranslationCoordinator`,
 * not a replacement for it (AI Development Guide: "Clearly separated
 * responsibilities"): `TranslationCoordinator` owns *how a single
 * request is dispatched and validated* (SRS §6, §8.1) and remains, per
 * its own doc, the single entry point every translation request goes
 * through. This interface owns a different concern — *grouping requests
 * into a session, and remembering completed ones as history* — which
 * `TranslationCoordinator` has no reason to know about. A
 * [TranslationRepository] implementation is expected to delegate the
 * actual per-request translation work to a `TranslationCoordinator`
 * internally (see [DefaultTranslationRepository]), not duplicate it.
 *
 * Phase 3A scope: this interface, its implementation, and its Hilt
 * binding exist and are fully callable, but nothing outside this domain
 * layer invokes [translate] yet — [com.nimbuskey.ime.translation.TranslationPanelViewModel]
 * continues to send every actual translation request straight through
 * `TranslationCoordinator` as before (Phase 2C-2B), and only integrates
 * with this repository for session start/end bookkeeping. Wiring the
 * panel's live translation requests through this layer is a later
 * phase's task — see [TranslationPanelViewModel]'s own doc.
 */
interface TranslationRepository {

    /** The most recently started [TranslationSession] that has not yet
     * been ended via [endSession], or `null` if none is active. Session
     * transitions applied by [translate] are reflected here as they
     * happen, so a collector always sees the active session's current
     * [TranslationSession.state] without a separate query. */
    val activeSession: StateFlow<TranslationSession?>

    /** Completed translations recorded by [translate], most-recent first,
     * bounded to a fixed number of entries (PRD §6.2.1 domain-layer
     * foundation — see [TranslationHistory]'s own doc). */
    val history: StateFlow<List<TranslationHistory>>

    /**
     * Looks up the tracked [TranslationSession] with id [sessionId],
     * regardless of whether it is the current [activeSession] (Phase
     * 4.2.1). Exists so a caller that only has a `sessionId` — notably
     * [com.nimbuskey.ime.translation.core.TranslationCoordinator] — can
     * resolve that session's actual *pinned* [TranslationSession.sourceLanguageCode]/
     * [TranslationSession.targetLanguageCode] instead of substituting
     * whatever language pair happens to be currently selected elsewhere,
     * which is not necessarily the same pair the session was started
     * with. Returns `null` if [sessionId] does not match any tracked
     * session (unknown, or already ended via [endSession]) — callers
     * should treat that the same as "session not found" and fall back to
     * their own default, exactly as [translate] already does internally.
     */
    fun getSession(sessionId: String): TranslationSession?

    /**
     * Starts a new [TranslationSession] for the given language pair and
     * marks it as [activeSession]. Does not end any previously active
     * session automatically — callers that mean to replace the active
     * session should call [endSession] first with the prior session's id.
     */
    suspend fun startSession(
        sourceLanguageCode: String,
        targetLanguageCode: String,
        mode: TranslationMode = TranslationMode.AUTOMATIC,
        source: TranslationSource = TranslationSource.TYPED,
        target: TranslationTarget = TranslationTarget.TRANSLATION_PANEL
    ): TranslationSession

    /**
     * Ends the session identified by [sessionId]. If it is the current
     * [activeSession], that flow emits `null` next. A no-op (not an
     * error) if [sessionId] does not match any tracked session — ending
     * an already-ended or unknown session is treated as already
     * satisfied, not exceptional.
     */
    suspend fun endSession(sessionId: String)

    /**
     * Requests a translation against the session identified by
     * [sessionId], transitioning its [TranslationSession.state] through
     * [TranslationState.InProgress] to a terminal
     * [TranslationState.Completed] or [TranslationState.Failed] — and, on
     * success, appending a [TranslationHistory] entry. Returns the
     * terminal [TranslationState] directly, in addition to it being
     * reflected on [activeSession] if [sessionId] is currently active.
     *
     * Returns [TranslationState.Failed] immediately, without dispatching
     * anything, if [sessionId] does not match a session started via
     * [startSession] (and not since ended via [endSession]).
     *
     * Bug fix (direction bug — translation only ever flowing
     * source→target, even when the user is actively typing in the
     * *target* card): a [TranslationSession] pins one fixed
     * [TranslationSession.sourceLanguageCode]/[TranslationSession.targetLanguageCode]
     * pair for its whole lifetime (by design — see that class's own
     * doc), but which card the user is *currently typing in* can flip
     * per keystroke without a new session ever being started (that only
     * happens on an explicit language-pair change/swap). Previously this
     * method always dispatched using the session's pinned codes
     * as-is, so editing the target card directly silently ran a
     * source→target translation on target-language text instead of the
     * target→source translation the user actually triggered.
     * [reversed] lets a caller declare "translate using this session's
     * codes swapped" for this one call, without pinning a second
     * session or mutating the tracked one — see
     * [com.nimbuskey.ime.translation.TranslationPanelViewModel.requestTranslation]
     * for the call site that sets it based on which card was just
     * edited.
     */
    suspend fun translate(sessionId: String, sourceText: String, reversed: Boolean = false): TranslationState

    /** Clears every recorded [history] entry (PRD §6.2.1 "users can clear
     * history at any time" — domain-layer foundation for that future
     * user-facing action). */
    suspend fun clearHistory()
}
