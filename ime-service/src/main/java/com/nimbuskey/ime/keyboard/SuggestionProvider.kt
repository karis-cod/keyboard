package com.nimbuskey.ime.keyboard

/**
 * Interface for providing word suggestions (Phase 3E).
 */
interface SuggestionProvider {
    /** Returns a list of suggestions for the given [currentWord] and optional [prevWord] context. */
    suspend fun getSuggestions(currentWord: String, prevWord: String? = null): List<String>

    /** Learns a single [word] to improve future suggestions (Phase 3G). */
    fun learnWord(word: String)

    /** Learns a [next] word following [prev] to improve context-aware
     * predictions (Phase 3G). */
    fun learnBigram(prev: String, next: String)
}
