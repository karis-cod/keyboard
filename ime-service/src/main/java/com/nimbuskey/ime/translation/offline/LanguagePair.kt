package com.nimbuskey.ime.translation.offline

/**
 * Represents a source-target language pair for offline translation (Phase 3B).
 *
 * @property source The source language.
 * @property target The target language.
 */
data class LanguagePair(
    val source: SupportedLanguage,
    val target: SupportedLanguage
)
