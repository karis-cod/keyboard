package com.nimbuskey.ime.translation.domain

import com.nimbuskey.ime.translation.core.TranslationError

/**
 * The closed, immutable lifecycle state of a translation carried out
 * through the domain layer — [TranslationRepository]'s and
 * [TranslationUseCase]'s counterpart to
 * [com.nimbuskey.ime.translation.TranslationRequestState].
 *
 * Deliberately a *separate* type from that UI-layer sealed interface
 * rather than a reuse of it, mirroring the same "clearly separated
 * responsibilities" boundary [com.nimbuskey.ime.translation.core.TranslationError]'s
 * own doc already draws between coordinator-level and UI-facing
 * vocabularies (AI Development Guide): [TranslationPanelViewModel] renders
 * UI from `TranslationRequestState`; this type is what the domain layer
 * (repository/use-case) — which has no Compose or panel-lifecycle
 * concerns — exposes and stores instead. A later phase may choose to map
 * one onto the other; this phase keeps them independent so neither layer
 * depends on the other's shape.
 *
 * Also carried as [TranslationSession.state], so a session's current
 * lifecycle position is always a single, unambiguous value rather than a
 * set of independently-updatable flags.
 */
sealed interface TranslationState {

    /** The session exists but no translation has been requested yet, or
     * its most recent request was cleared. */
    data object Idle : TranslationState

    /** A translation request is in flight for the owning session. */
    data object InProgress : TranslationState

    /**
     * The most recent request succeeded. [translatedText] and [engineId]
     * mirror [com.nimbuskey.ime.translation.core.TranslationResult.Success]'s
     * fields — the domain layer does not re-derive or reinterpret them,
     * only re-exposes them under this layer's own vocabulary.
     */
    data class Completed(
        val translatedText: String,
        val engineId: String
    ) : TranslationState

    /**
     * The most recent request failed. Reuses
     * [com.nimbuskey.ime.translation.core.TranslationError] rather than
     * introducing a parallel domain-level error enum: that type is
     * already the closed, coordinator-level vocabulary for "why a
     * translation didn't happen" (see its own doc), and duplicating it
     * here would only create a second enum every failure mode would need
     * to be kept in sync with.
     */
    data class Failed(
        val error: TranslationError,
        val message: String
    ) : TranslationState
}
