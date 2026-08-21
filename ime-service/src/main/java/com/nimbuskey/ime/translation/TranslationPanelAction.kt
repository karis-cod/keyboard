package com.nimbuskey.ime.translation

/**
 * Every user-originated intent the Translation Panel's Compose UI can
 * dispatch into [TranslationPanelViewModel] — the panel's counterpart to
 * [com.nimbuskey.ime.keyboard.KeyboardAction].
 *
 * Deliberately kept separate from `KeyboardAction`: per that sealed
 * interface's own doc, translation-related actions "originate from the
 * (future) Translation Panel, not from a physical key press," and
 * [com.nimbuskey.ime.translation.ui.TranslationPanelHost] is a sibling
 * Compose region to [com.nimbuskey.ime.ui.KeyboardRoot] (SRS §5.6), not a
 * child of it.
 */
sealed interface TranslationPanelAction {

    /** Opens the panel (docks it above the keyboard), expanded by default. */
    data object OpenPanel : TranslationPanelAction

    /** Closes the panel entirely and resets its content back to
     * [TranslationRequestState.Idle] with an empty [TranslationPanelUiState.inputText],
     * so a future re-open starts from a clean state rather than resuming
     * stale content. */
    data object ClosePanel : TranslationPanelAction

    /** Toggles between the panel's expanded (header + content area) and
     * collapsed (header only) presentation. No-op while the panel is
     * closed. */
    data object ToggleExpandCollapse : TranslationPanelAction

    /**
     * The panel's editable source card (PRD §3.19 "Source text panel") has
     * new text — the real replacement for Phase 2A/2B's static
     * `PreviewPlaceholderTranslation` affordance. Every dispatch updates
     * [TranslationPanelUiState.inputText] and (debounced, SRS §6.2) sends
     * a translation request through
     * [com.nimbuskey.ime.translation.core.TranslationCoordinator] for the
     * currently selected language pair.
     */
    data class UpdateInputText(val text: String) : TranslationPanelAction

    /**
     * Confirms the current [TranslationRequestState.Success] output for
     * insertion into the active field (PRD §3.3 step 5 "the user confirms
     * the suggestion"; SRS §6.9 "an explicit user action"). No-op unless
     * [TranslationPanelUiState.translationState] is currently
     * [TranslationRequestState.Success] — this is what keeps insertion
     * from ever firing automatically (PRD §3.20 "No simple paste"... more
     * precisely here: no *unconfirmed* insertion at all).
     */
    data object InsertTranslation : TranslationPanelAction

    /**
     * Cuts the current selection in the focused card to the clipboard.
     * Phase 1 UX requirement: "Copy, cut and paste must work correctly."
     */
    data object Cut : TranslationPanelAction

    /**
     * Phase 3B UI Polish: one-tap reverse of the panel's source/target
     * languages (PRD §3.19 Language swap button; UI/UX Design System
     * "one-tap swap languages"), fired from the header's redesigned swap
     * icon button. Delegates to the already-existing
     * [com.nimbuskey.ime.language.LanguageRepository.swapLanguages] — no
     * new swap logic is introduced here; this action only gives the
     * Translation Panel's own Compose UI a way to reach that existing
     * capability, mirroring how [com.nimbuskey.ime.language.LanguageSelectionAction.SwapLanguages]
     * already does the same for the (separate) Language Selection screen.
     */
    data object SwapLanguages : TranslationPanelAction

    /**
     * Phase 3B UI Polish: the header's redesigned swap button (above) only
     * reverses the *existing* pair; this action backs the new quick
     * language row (UI/UX Design System — "premium language selector
     * chips... English, Dutch, French, Spanish"), letting the user jump
     * straight to a target language in one tap. Delegates to the
     * already-existing [com.nimbuskey.ime.language.LanguageRepository.selectTargetLanguage]
     * — same same-language swap-guard behavior as every other language
     * selection path in the app, no new selection logic introduced here.
     */
    data class SelectQuickLanguage(val language: com.nimbuskey.ime.language.Language) :
        TranslationPanelAction

    /**
     * Phase 4.6.1 (Translation UX & Keyboard Integration): reverses the
     * most recent [InsertTranslation], if one is still within its undo
     * window (see [com.nimbuskey.ime.translation.TranslationPanelViewModel]'s
     * `UNDO_WINDOW_MS`). No-op if [TranslationPanelUiState.lastInsertion]
     * is already `null` — the window expired, the host field changed
     * since insertion, or nothing has been inserted yet.
     */
    data object UndoLastInsertion : TranslationPanelAction

    /**
     * Phase 4.6.2 (Translation UX — Validation, Polish & Finalization):
     * manually re-issues the failed request currently held in whichever
     * side's [com.nimbuskey.ime.translation.TranslationRequestState] is
     * [com.nimbuskey.ime.translation.TranslationRequestState.Error] — the
     * user-facing counterpart to the automatic single retry
     * [com.nimbuskey.ime.translation.online.HttpOnlineTranslationProvider]
     * already performs on transient network failures (SRS §6.11) *before*
     * ever surfacing an [com.nimbuskey.ime.translation.TranslationRequestState.Error]
     * to the panel in the first place. No-op if neither side is currently
     * in an error state.
     */
    data object RetryTranslation : TranslationPanelAction

    /**
     * Bug fix (header row overlap — Copy/Paste removed and replaced with
     * a single cancel/retry-style icon): cancels whichever side's
     * translation request is currently [TranslationRequestState.Translating],
     * reverting it to [TranslationRequestState.Idle] without touching the
     * typed text itself. The same icon slot dispatches
     * [RetryTranslation] instead once a request has settled into
     * [TranslationRequestState.Error] — this action only ever applies
     * while a request is still in flight.
     */
    data object CancelTranslation : TranslationPanelAction
}
