package com.nimbuskey.ime.keyboard

import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardEntity

/**
 * Every key press the keyboard surface can produce.
 */
sealed interface KeyboardAction {

    /** A letter/digit/symbol key. */
    data class Character(val char: Char) : KeyboardAction

    data object Space : KeyboardAction

    /** Either inserts a newline or triggers the active field's declared editor action. */
    data object Enter : KeyboardAction

    /** Deletes one character. */
    data object Backspace : KeyboardAction

    /** Tap: toggle Lowercase <-> Uppercase. */
    data object ToggleShift : KeyboardAction

    /** Long-press on the Shift key: locks into CAPS_LOCK. */
    data object ActivateCapsLock : KeyboardAction

    /** Switches the visible keyboard layout — Alphabet / Numbers / Symbols. */
    data class SwitchMode(val mode: KeyboardMode) : KeyboardAction

    /** Commits arbitrary text (e.g. Emoji) directly. */
    data class CommitText(val text: String) : KeyboardAction

    /** Opens/toggles the Emoji panel. */
    data object ToggleEmojiPanel : KeyboardAction

    /** Opens/toggles the Clipboard panel. */
    data object OpenClipboard : KeyboardAction

    /** Opens the Settings screen. */
    data object OpenSettings : KeyboardAction

    /** Toggles the keyboard toolbar between suggestions and tools. */
    data object ToggleToolbar : KeyboardAction

    /** Inserts a suggestion into the active field. */
    data class InsertSuggestion(val text: String) : KeyboardAction

    /** Commits only the translated text from the panel. */
    data object SendTranslation : KeyboardAction

    // --- Productivity Features ---

    /** Clipboard management */
    data class ToggleClipboardPin(val entity: ClipboardEntity) : KeyboardAction
    data class DeleteClipboardItem(val entity: ClipboardEntity) : KeyboardAction
    data object ClearClipboardHistory : KeyboardAction
    data class PasteFromClipboard(val text: String) : KeyboardAction

    /** Text Editing */
    data object SelectAll : KeyboardAction
    data object Copy : KeyboardAction
    data object Cut : KeyboardAction
    data object Paste : KeyboardAction
    data object Undo : KeyboardAction
    data object Redo : KeyboardAction
    data object ToggleEditingPanel : KeyboardAction

    /** Cursor Control */
    data class MoveCursor(val direction: CursorDirection) : KeyboardAction
    
    /** Gestures */
    data object DeleteWord : KeyboardAction
    
    /** Toolbar extras */
    data object VoiceInput : KeyboardAction
    data object ToggleTheme : KeyboardAction
}

enum class CursorDirection {
    LEFT, RIGHT, UP, DOWN
}
