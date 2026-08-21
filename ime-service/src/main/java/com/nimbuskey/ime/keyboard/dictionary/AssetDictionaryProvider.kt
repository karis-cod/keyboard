package com.nimbuskey.ime.keyboard.dictionary

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [DictionaryProvider] backed by a plain-text asset file (Phase 3 Part 1 —
 * Suggestion Engine Reconstruction).
 *
 * Expected (target) file format, one entry per line:
 *
 * ```
 * word,frequency
 * ```
 *
 * e.g.:
 *
 * ```
 * the,23135851162
 * be,12545825859
 * and,10741073908
 * ```
 *
 * `frequency` must parse as a positive integer; larger values rank
 * higher. Internally, ranking is done with 32-bit [Int] weights (see
 * `LocalSuggestionProvider`), so a raw corpus count larger than
 * [Int.MAX_VALUE] (as in the example above — real n-gram corpora
 * routinely count "the" in the billions) is *coerced down* to
 * [Int.MAX_VALUE] rather than dropped, so extremely common words are
 * never silently excluded for having "too accurate" a count; relative
 * ordering among the handful of words that clip to the ceiling is
 * inconsequential since they already dominate every ranking. Lines
 * are otherwise free-form: blank lines and lines starting with `#`
 * (comments) are skipped, and surrounding whitespace is trimmed.
 *
 * **Backward compatibility:** the current `english_dictionary.txt`
 * asset predates this format — it is a legacy plain word list with no
 * comma and no frequency column. Any line without a comma is still
 * accepted and treated as a bare word, seeded at [LEGACY_ENTRY_FREQUENCY]
 * (a low, uniform weight below every real corpus frequency), so the
 * engine degrades gracefully rather than discarding the whole file.
 * This keeps the current build working today without pretending the
 * legacy list carries real frequency information it doesn't have.
 *
 * To upgrade suggestion quality, replace (or add) an asset file in the
 * `word,frequency` format above — no other code in this module needs
 * to change. A future, larger corpus is expected to be supplied this
 * way rather than generated or fetched by this codebase.
 */
@Singleton
class AssetDictionaryProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : DictionaryProvider {

    override suspend fun loadEntries(): List<DictionaryEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<DictionaryEntry>()
        for (assetName in ASSET_CANDIDATES) {
            try {
                context.assets.open(assetName).bufferedReader().useLines { lines ->
                    lines.forEach { rawLine ->
                        parseLine(rawLine)?.let { entries.add(it) }
                    }
                }
                // First readable asset wins; later candidates exist only
                // as a fallback if an expected asset is absent.
                return@withContext entries
            } catch (_: IOException) {
                // Asset not present under this name — try the next
                // candidate rather than failing the whole load.
            }
        }
        entries
    }

    private fun parseLine(rawLine: String): DictionaryEntry? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return null

        val commaIndex = line.indexOf(',')
        if (commaIndex == -1) {
            // Legacy plain-word-list format (no frequency column).
            val word = line.lowercase()
            if (word.isEmpty()) return null
            return DictionaryEntry(word, LEGACY_ENTRY_FREQUENCY)
        }

        val word = line.substring(0, commaIndex).trim().lowercase()
        val frequencyText = line.substring(commaIndex + 1).trim()
        // Parsed as Long first: a raw n-gram corpus count for a very
        // common word (e.g. "the") can exceed Int.MAX_VALUE, and such a
        // word must never be silently dropped from the dictionary just
        // because its exact count doesn't fit in 32 bits.
        val rawFrequency = frequencyText.toLongOrNull()

        if (word.isEmpty() || rawFrequency == null || rawFrequency <= 0L) {
            // Malformed row (missing/non-numeric/non-positive frequency
            // column) — skip rather than corrupt ranking with a
            // nonsense weight, and don't fail the rest of the file over
            // one bad line.
            return null
        }

        val frequency = rawFrequency.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return DictionaryEntry(word, frequency)
    }

    private companion object {
        /**
         * Checked in order; the first asset that exists is used. Lets a
         * future `word,frequency` corpus (e.g. "english_frequency_dictionary.txt")
         * be dropped in and take priority, while the legacy list keeps
         * working as a fallback if it hasn't been added yet.
         */
        val ASSET_CANDIDATES = listOf(
            "english_frequency_dictionary.txt",
            "english_dictionary.txt"
        )

        /**
         * Uniform weight assigned to every word loaded from a legacy
         * (frequency-less) dictionary asset. Deliberately low relative to
         * the frequency scale a real corpus would use (hundreds to
         * billions), and deliberately *uniform*, so:
         *  - user-learned words (§learnWord) and bigram-context words
         *    always outrank untouched legacy entries, and
         *  - ties between legacy entries are broken by
         *    [com.nimbuskey.ime.keyboard.LocalSuggestionProvider]'s
         *    length-based tiebreak rather than by file order (which
         *    happened to be alphabetical for the shipped asset).
         */
        const val LEGACY_ENTRY_FREQUENCY = 1
    }
}
