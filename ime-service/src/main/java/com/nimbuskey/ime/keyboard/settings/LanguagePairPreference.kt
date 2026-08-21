package com.nimbuskey.ime.keyboard.settings

/**
 * The persisted form of the active source/target language selection (PRD
 * §3.17, §6.1.2; Phase 2C-1 integration).
 *
 * Deliberately plain [String] language codes (e.g. "en", "nl") rather than
 * [com.nimbuskey.ime.language.Language]/[com.nimbuskey.ime.language.LanguagePair]
 * themselves: this `keyboard.settings` package is the shared, on-device
 * storage layer (SRS §13.1 Secure Storage — plain [android.content.SharedPreferences]
 * here, matching [KeyboardPreferencesRepository]'s existing storage
 * mechanism) and has no reason to depend on the `language` package's
 * domain model. [com.nimbuskey.ime.language.LanguageRepository] — the
 * owner of that domain model — is responsible for resolving a persisted
 * code back to a full `Language` via
 * [com.nimbuskey.ime.language.SupportedLanguages.findByCode], and for
 * falling back to the PRD §3.17 default pair if a code is missing or no
 * longer recognized.
 *
 * Kept as a *separate* flow from [KeyboardPreferences]/[KeyboardPreferencesRepository.preferences]
 * — rather than adding fields to that data class — so that a language
 * change never triggers a [com.nimbuskey.ime.keyboard.KeyboardViewModel]
 * recomposition of the keyboard surface it has no bearing on (SRS §5.4,
 * §5.6: "three independently recomposable Compose regions... a Translation
 * Panel state change never forces a full keyboard-surface recomposition").
 * Both flows are still backed by the same underlying SharedPreferences
 * file (SRS §11.1-style "one file, multiple independent keys"), so this
 * remains "the existing preferences repository," not a second one.
 */
data class LanguagePairPreference(
    val sourceLanguageCode: String,
    val targetLanguageCode: String
)
