package com.nimbuskey.ime.keyboard.settings

/**
 * User-configurable keyboard preferences (PRD §6.1.14 Settings, roadmap
 * Phase 1 "Settings" deliverable).
 *
 * Deliberately scoped to the typing-experience preferences the keyboard
 * foundation actually has something to configure today — language
 * selection, offline model management, and account/authorization status
 * (the rest of PRD §6.1.14) are introduced by their own owning phases
 * (Phase 2+ per the roadmap) rather than stubbed out here.
 *
 * Read by [com.nimbuskey.ime.keyboard.KeyboardViewModel] (via
 * [KeyboardPreferencesRepository]) to drive live keyboard behavior, and
 * written by the companion app's Settings screen — both sides of the same
 * installed application, sharing the same private [android.content.SharedPreferences]
 * file (SRS §13.1 Secure Storage: on-device only, never transmitted).
 *
 * @param hapticFeedbackEnabled Whether a key press triggers
 * [android.view.HapticFeedbackConstants.KEYBOARD_TAP] on the underlying view.
 * @param soundFeedbackEnabled Whether a key press triggers
 * [android.media.AudioManager.FX_KEYPRESS_STANDARD].
 * @param keyPreviewPopupEnabled Whether pressing a letter/digit/symbol key
 * shows an enlarged preview bubble above it (special keys — Shift,
 * Backspace, Space, Enter, mode-switch — never show a preview, matching
 * standard Android keyboard conventions).
 */
data class KeyboardPreferences(
    val hapticFeedbackEnabled: Boolean = true,
    val soundFeedbackEnabled: Boolean = false,
    val keyPreviewPopupEnabled: Boolean = true,
    val numberRowEnabled: Boolean = false,
    val autoClipboardEnabled: Boolean = true,
    val autoTranslateEnabled: Boolean = true,
    val suggestionStripEnabled: Boolean = true
)
