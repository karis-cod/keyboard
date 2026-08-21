package com.nimbuskey.ime.language

/**
 * The active source -> target language selection (PRD §3.19 Language
 * indicators, e.g. "EN -> NL").
 */
data class LanguagePair(
    val source: Language,
    val target: Language
) {
    /** Reverses source and target (PRD §3.19 Language swap button). */
    fun swapped(): LanguagePair = LanguagePair(source = target, target = source)
}
