package com.nimbuskey.ime.language

/**
 * Every user intent Language Selection can produce (PRD §3.19 language
 * indicators + swap button, §6.1.2 quick-switch). Mirrors
 * [com.nimbuskey.ime.keyboard.KeyboardAction]'s sealed-interface shape.
 */
sealed interface LanguageSelectionAction {

    /** Sets the source language. See
     * [LanguageRepository.selectSourceLanguage] for same-language handling. */
    data class SelectSourceLanguage(val language: Language) : LanguageSelectionAction

    /** Sets the target language. See
     * [LanguageRepository.selectTargetLanguage] for same-language handling. */
    data class SelectTargetLanguage(val language: Language) : LanguageSelectionAction

    /** One-tap reverse of source/target (PRD §3.19 Language swap button). */
    data object SwapLanguages : LanguageSelectionAction
}
