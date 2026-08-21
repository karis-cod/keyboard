package com.nimbuskey.ime.language

/**
 * UI state for Language Selection (PRD §6.1.2; SRS §14.1 "Language Setup /
 * Selection" — Android app + IME quick-switch entry points).
 *
 * Combines [LanguageRepository]'s static catalogue with its current
 * [LanguagePair] into a single state object, the same shape
 * [com.nimbuskey.ime.keyboard.KeyboardUiState] uses to fold in
 * [com.nimbuskey.ime.keyboard.settings.KeyboardPreferences].
 *
 * Phase 2B-1 scope: no screen is built against this yet (state-management
 * foundation only) — it exists so [LanguageSelectionViewModel] has a
 * single, stable type ready for the Language Setup screen and keyboard
 * quick-switch control introduced in a later phase.
 */
data class LanguageSelectionUiState(
    val availableLanguages: List<Language> = emptyList(),
    val languagePair: LanguagePair = LanguagePair(
        source = SupportedLanguages.DEFAULT_SOURCE,
        target = SupportedLanguages.DEFAULT_TARGET
    )
)
