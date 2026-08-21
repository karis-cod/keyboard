package com.nimbuskey.ime.translation.offline

/**
 * Registry of languages and pairs supported by the offline engine (Phase 3B).
 */
interface LanguageRegistry {
    /** Returns all languages supported by the offline provider. */
    fun getSupportedLanguages(): List<SupportedLanguage>

    /** Returns all source-target pairs supported by the offline provider. */
    fun getSupportedPairs(): List<LanguagePair>

    /** Checks if a specific language code is supported. */
    fun isLanguageSupported(code: String): Boolean

    /** Checks if a specific source -> target pair is supported. */
    fun isPairSupported(sourceCode: String, targetCode: String): Boolean
}
