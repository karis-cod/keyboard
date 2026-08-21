package com.nimbuskey.ime.language

/**
 * Foundation-phase sample language catalogue (PRD §3.17 Language
 * Strategy; SRS §11.8 Language Pack Registry is the eventual server-backed
 * source of truth — this object is a static, in-app placeholder for it
 * until the Language Pack Manager / registry exist).
 *
 * [ENGLISH] and [DUTCH] are [DEFAULT_SOURCE]/[DEFAULT_TARGET] per PRD
 * §3.17 ("V1 launch-priority pair: English <-> Dutch") and §6.1.2 ("English
 * <-> Dutch is pre-selected as the default pair at first launch"). The
 * remaining entries are representative "additional launch languages"
 * placeholders (PRD §3.17), not a finalized launch list.
 */
object SupportedLanguages {

    val ENGLISH = Language(code = "en", englishName = "English", nativeName = "English")
    val DUTCH = Language(code = "nl", englishName = "Dutch", nativeName = "Nederlands")
    val SPANISH = Language(code = "es", englishName = "Spanish", nativeName = "Español")
    val FRENCH = Language(code = "fr", englishName = "French", nativeName = "Français")
    val GERMAN = Language(code = "de", englishName = "German", nativeName = "Deutsch")
    val PORTUGUESE = Language(code = "pt", englishName = "Portuguese", nativeName = "Português")
    val ITALIAN = Language(code = "it", englishName = "Italian", nativeName = "Italiano")

    /** Sample RTL entry (PRD §3.17 "Right-to-left (RTL) languages"); not a
     * launch-scope commitment, just a placeholder so [Language.isRtl] has a
     * non-default example in the sample data. */
    val ARABIC = Language(code = "ar", englishName = "Arabic", nativeName = "العربية", isRtl = true)

    val ALL: List<Language> = listOf(
        ENGLISH, DUTCH, SPANISH, FRENCH, GERMAN, PORTUGUESE, ITALIAN, ARABIC
    )

    val DEFAULT_SOURCE: Language = ENGLISH
    val DEFAULT_TARGET: Language = DUTCH

    /**
     * Looks up a catalogue entry by its [Language.code] (e.g. "en", "nl").
     *
     * Used when restoring a persisted language pair (Phase 2C-1,
     * [com.nimbuskey.ime.language.LanguageRepository]): only the language
     * *code* is durable across app restarts
     * ([com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository]
     * stores plain strings, not [Language] instances), so the persisted
     * code must be resolved back to a full [Language] via this catalogue
     * on restore. Returns `null` for an unrecognized code (e.g. a pack
     * that existed in a previous build but was removed) so the caller can
     * fall back to [DEFAULT_SOURCE]/[DEFAULT_TARGET] instead of crashing.
     */
    fun findByCode(code: String): Language? = ALL.firstOrNull { it.code == code }
}
