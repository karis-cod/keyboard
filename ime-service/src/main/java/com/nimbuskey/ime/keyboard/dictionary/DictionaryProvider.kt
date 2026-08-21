package com.nimbuskey.ime.keyboard.dictionary

/**
 * A single dictionary entry: a word paired with its corpus frequency
 * (Phase 3 Part 1 — Suggestion Engine Reconstruction).
 *
 * [frequency] is an arbitrary positive weight, not a normalized
 * probability — [LocalSuggestionProvider][com.nimbuskey.ime.keyboard.LocalSuggestionProvider]
 * only relies on relative ordering between entries, so any consistent
 * weighting scheme (raw corpus counts, log-scaled counts, a 1–1000
 * hand-tuned scale, etc.) is a valid source, as long as more common
 * words are given a larger [frequency] than rarer ones.
 */
data class DictionaryEntry(
    val word: String,
    val frequency: Int
)

/**
 * Supplies the base vocabulary [LocalSuggestionProvider][com.nimbuskey.ime.keyboard.LocalSuggestionProvider]
 * is seeded with at startup.
 *
 * This is a deliberate seam between the suggestion *engine* (trie
 * construction, ranking, fuzzy correction, bigram learning — none of
 * which know or care where a word came from) and the suggestion
 * *data* (which words exist, and how common each one is).
 *
 * Swapping the on-device dictionary for a larger or higher-quality one
 * (e.g. a proper frequency-ranked corpus dropped into `assets/`) is
 * exclusively a matter of providing a new [DictionaryProvider]
 * implementation — no change to [LocalSuggestionProvider][com.nimbuskey.ime.keyboard.LocalSuggestionProvider]
 * is required, per the AI Development Guide's "avoid unnecessary
 * abstractions... [introduce them] where genuine swap-ability" is
 * needed.
 */
interface DictionaryProvider {
    /**
     * Loads the full base vocabulary. Suspends because the source is
     * typically an on-device asset file read off the main thread; may
     * be called more than once (e.g. a future "reload dictionary"
     * Settings action) and must be safe to call repeatedly.
     *
     * Returns an empty list — never throws — if no dictionary source
     * is available, so callers can treat "no base vocabulary" and
     * "small base vocabulary" identically.
     */
    suspend fun loadEntries(): List<DictionaryEntry>
}
