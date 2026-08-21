package com.nimbuskey.ime.translation

/**
 * One-off (non-state) events emitted by [TranslationPanelViewModel] via a
 * `SharedFlow`, for consumers that need to react to a transition happening
 * — not just observe the resulting state.
 *
 * Kept distinct from [TranslationPanelUiState] deliberately: state is
 * something the UI *renders*; events are something a collector *reacts to
 * once* (e.g. a future analytics hook, PRD §6.2.7, or a future haptic
 * confirmation on open/close). Nothing in Phase 2A collects these yet
 * beyond the panel's own instrumentation-friendly surface — this class
 * exists now so later phases have a stable extension point rather than
 * needing to retrofit an event channel onto an already-shipped
 * ViewModel.
 */
sealed interface TranslationPanelEvent {
    data object PanelOpened : TranslationPanelEvent
    data object PanelClosed : TranslationPanelEvent
    data object PanelExpanded : TranslationPanelEvent
    data object PanelCollapsed : TranslationPanelEvent

    /** A [TranslationRequestState.Success] result was committed into the
     * active field via [com.nimbuskey.ime.keyboard.KeyboardInputConnector]
     * (Phase 2C-2B, PRD §3.3 step 5). Carried as an event — not just a
     * state change — so a future analytics hook (PRD §6.2.7) or haptic
     * confirmation can react to the moment of insertion itself, not just
     * the resulting (unchanged) panel state. */
    data object TranslationInserted : TranslationPanelEvent

    /** [TranslationPanelAction.UndoLastInsertion] successfully reversed the
     * most recent [TranslationInserted] (Phase 4.6.1). Not emitted for a
     * no-op undo (nothing to undo) — see that action's doc. */
    data object TranslationUndone : TranslationPanelEvent
}
