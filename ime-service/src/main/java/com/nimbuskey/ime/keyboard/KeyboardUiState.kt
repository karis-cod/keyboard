package com.nimbuskey.ime.keyboard

import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardEntity
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferences

/**
 * UI state for the standard typing keyboard surface.
 */
data class KeyboardUiState(
    val mode: KeyboardMode = KeyboardMode.ALPHABET,
    val shiftState: ShiftState = ShiftState.LOWERCASE,
    val preferences: KeyboardPreferences = KeyboardPreferences(),
    val activePanel: KeyboardPanel = KeyboardPanel.MAIN,
    val isToolbarExpanded: Boolean = false,
    val imeOptions: Int = 0,
    val suggestions: List<String> = emptyList(),
    val clipboardHistory: List<ClipboardEntity> = emptyList()
)

/** The top-level panel visible in the IME window. */
enum class KeyboardPanel {
    MAIN,
    EMOJI,
    CLIPBOARD,
    EDITING
}

/**
 * The three keyboard layers a user can switch between.
 */
enum class KeyboardMode {
    ALPHABET,
    NUMBERS,
    SYMBOLS
}

/**
 * Shift/case model.
 */
enum class ShiftState {
    LOWERCASE,
    UPPERCASE,
    CAPS_LOCK;

    /** Behavior for a normal tap on the Shift key. */
    fun tapToggled(): ShiftState = when (this) {
        LOWERCASE -> UPPERCASE
        UPPERCASE -> LOWERCASE
        CAPS_LOCK -> LOWERCASE
    }
}
