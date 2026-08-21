package com.nimbuskey.ime.translation

import androidx.compose.ui.text.TextRange
import com.nimbuskey.ime.language.LanguagePair
import com.nimbuskey.ime.language.SupportedLanguages
import com.nimbuskey.ime.translation.core.LanguageDetectionResult
import com.nimbuskey.ime.translation.core.TranslationError

/**
 * UI state for the Translation Panel (Phase 3E: Bidirectional Workflow).
 *
 * Phase 3B (keyboard-foundation hardening): [sourceSelection]/[targetSelection]
 * track each card's cursor/selection position independently of [sourceText]/
 * [targetText]. This is what lets synthetic keystrokes from the custom
 * on-screen keyboard (there is no real system IME feeding these fields —
 * NimbusKey *is* the keyboard) insert/delete at the correct caret position
 * instead of always appending to/trimming from the end of the string.
 */
data class TranslationPanelUiState(
    val isOpen: Boolean = true,
    val isExpanded: Boolean = true,
    /**
     * Phase 4.8.1 (Production Readiness) fix: `true` whenever the host
     * app's currently-focused field is a password/secure input field, per
     * [android.view.inputmethod.EditorInfo.inputType] as inspected by
     * [com.nimbuskey.ime.NimbusKeyImeService.onStartInputView]. This is
     * the client-side implementation of PRD §9.1 "Never store
     * passwords"/§10.6's permanent security boundary and SRS §5.7's
     * password/secure-field exclusion: "the Translation Suggestion Engine
     * is not invoked at all for that field — not merely hidden in the
     * UI — and no text from that field is ever read into
     * `translation-core`." [TranslationPanelViewModel.setSecureField]
     * forces the panel closed (clearing any typed text) whenever this
     * becomes `true`, and [TranslationPanelViewModel]'s open/translate
     * entry points refuse to act while it stays `true`, so this field is
     * a defense-in-depth signal rather than the sole enforcement point.
     */
    val isSecureField: Boolean = false,
    val languagePair: LanguagePair = LanguagePair(
        source = SupportedLanguages.DEFAULT_SOURCE,
        target = SupportedLanguages.DEFAULT_TARGET
    ),
    val sourceText: String = "",
    val targetText: String = "",
    val sourceSelection: TextRange = TextRange.Zero,
    val targetSelection: TextRange = TextRange.Zero,
    val activeDirection: TranslationDirection = TranslationDirection.LEFT_TO_RIGHT,
    val sourceRequestState: TranslationRequestState = TranslationRequestState.Idle,
    val targetRequestState: TranslationRequestState = TranslationRequestState.Idle,
    val focusedSide: TranslationSide? = null,
    /**
     * The most recent [LanguageDetectionResult] for whichever text the user
     * is actively typing (Phase 4.3.2: Language Detection – Integration).
     * `null` means no detection has been attempted yet for the current
     * text (panel just opened, or the field was just cleared) — distinct
     * from [LanguageDetectionResult.Unavailable], which means detection
     * *was* attempted but no detector capable of a real result exists yet.
     *
     * Informational only as of this phase: nothing reads this field to
     * change [languagePair] or any other behavior. Wiring this state to
     * actually switch languages (PRD §6.2.4 "Auto Language Detection," a
     * P1 feature explicitly deferred past V1) is out of scope here and
     * left to a later phase — see [TranslationPanelViewModel]'s detection
     * call site for the full rationale.
     */
    val inputLanguageDetection: LanguageDetectionResult? = null,
    /**
     * The most recent translation successfully committed into the host
     * field via [TranslationPanelAction.InsertTranslation] (Phase 4.6.1:
     * Translation UX & Keyboard Integration), kept only long enough for
     * [TranslationPanelAction.UndoLastInsertion] to safely reverse it —
     * see [TranslationPanelViewModel]'s undo-window handling. `null` means
     * either nothing has been inserted yet this session, the undo window
     * has expired, the host field has since changed (see
     * [TranslationPanelViewModel.onHostTextChanged]), or the field itself
     * was left (the same [TranslationPanelViewModel.cancelInFlightTranslation]
     * lifecycle call site that already exists for in-flight requests also
     * invalidates this, since undo is only meaningful for the field the
     * text was actually inserted into).
     */
    val lastInsertion: InsertedTranslation? = null
) {
    val isContentVisible: Boolean
        get() = isOpen && isExpanded

    /**
     * Text that is currently being "translated from".
     */
    val currentInput: String
        get() = if (activeDirection == TranslationDirection.LEFT_TO_RIGHT) sourceText else targetText
}

/**
 * Records exactly what was committed into the host field by the most
 * recent [TranslationPanelAction.InsertTranslation], so
 * [TranslationPanelAction.UndoLastInsertion] can reverse precisely that
 * many characters via the same [com.nimbuskey.ime.keyboard.KeyboardInputConnector.deleteCharactersBeforeCursor]
 * call already used by Suggestion Strip word-replacement (Phase 3G) —
 * no new `InputConnection` capability is introduced for this.
 */
data class InsertedTranslation(
    val text: String,
    val insertedAtMillis: Long
)

/**
 * Direction of the active translation flow.
 */
enum class TranslationDirection {
    /** Left card (source language) translates to Right card (target language). */
    LEFT_TO_RIGHT,
    /** Right card (target language) translates to Left card (source language). */
    RIGHT_TO_LEFT
}

/** Represents a side of the translation panel (Phase 3E). */
enum class TranslationSide {
    LEFT, RIGHT
}

/**
 * The immutable, closed set of states a translation request can be in.
 */
sealed interface TranslationRequestState {
    data object Idle : TranslationRequestState
    data object Translating : TranslationRequestState
    data class Success(
        val translatedText: String,
        val engineId: String
    ) : TranslationRequestState
    data class Error(
        val error: TranslationError,
        val message: String
    ) : TranslationRequestState
}
