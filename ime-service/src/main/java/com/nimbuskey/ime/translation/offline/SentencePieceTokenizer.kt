package com.nimbuskey.ime.translation.offline

import java.text.Normalizer

/**
 * SentencePiece **unigram** [Tokenizer] over a [SentencePieceVocabFile]'s
 * flat piece list (Phase C — closes the one genuine architectural gap
 * flagged in `MARIANMT_IMPLEMENTATION_GUIDE.md` §5 / the Phase 4.8.2
 * Technical Debt Report item #1: "WordPiece-style placeholder tokenizer
 * instead of SentencePiece").
 *
 * [LanguagePackTokenizer] is left completely unmodified for any
 * non-MarianMT pack — this is a sibling implementation, selected per pack
 * by [TokenizerFactory] based on
 * [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType],
 * exactly the "swappable seam" [Tokenizer]'s own doc comment describes.
 *
 * ## Encoding algorithm
 * SentencePiece unigram encoding is not a deterministic greedy split — it
 * is the Viterbi-optimal segmentation of the (normalized) input into
 * vocabulary pieces, maximizing total piece log-probability
 * ([SentencePieceEntry.score]). [encode] runs a standard forward-DP /
 * backtrack Viterbi over character positions:
 *
 * - `bestScore[i]` = the highest total score of any valid segmentation of
 *   the first `i` characters of the normalized text.
 * - For each end position, every start position within
 *   [maxPieceLength] characters back is tried; if the substring between
 *   them is a known piece, `bestScore[start] + piece.score` is a
 *   candidate for `bestScore[end]`.
 * - If no known piece reaches a position at all (an out-of-vocabulary
 *   character), a single-character fallback to [Tokenizer]'s implicit
 *   unknown id keeps the algorithm total rather than throwing — this
 *   mirrors [LanguagePackTokenizer]'s own "fallback to unknownId" trade,
 *   not a novel one this class introduces.
 *
 * This is O(n · [maxPieceLength]) in the normalized text length, which
 * for a keyboard-typed message (at most a few hundred characters) is
 * negligible next to the ONNX inference cost it feeds
 * ([OnnxOfflineTranslationEngine.runGreedyDecode] already runs this off
 * the main thread via `Dispatchers.Default`, per SRS §5.3 — this class
 * adds no threading concern of its own).
 *
 * ## Normalization (documented, intentional approximation)
 * SentencePiece's real, trained normalizer (`nmt_nfkc` for these
 * checkpoints) is reimplemented here only to the extent that matters for
 * typed, mostly-ASCII/Latin keyboard input: NFKC normalization, whitespace
 * collapse, and a leading dummy-prefix space (SentencePiece's
 * `add_dummy_prefix`, on by default) before the space→`▁` substitution.
 * Exotic Unicode edge cases the full trained normalizer additionally
 * handles are out of scope for V1, matching the AI Development Guide's
 * "avoid premature optimization" — this is a defined, not silent,
 * limitation.
 */
class SentencePieceTokenizer(private val vocabFile: SentencePieceVocabFile) : Tokenizer {

    private data class ScoredPiece(val id: Int, val score: Float)

    private val pieceByText: Map<String, ScoredPiece> =
        vocabFile.pieces.associate { it.piece to ScoredPiece(it.id, it.score) }
    private val pieceById: Map<Int, String> =
        vocabFile.pieces.associate { it.id to it.piece }
    private val maxPieceLength: Int =
        vocabFile.pieces.maxOfOrNull { it.piece.length } ?: 1

    override val beginningOfSequenceId: Int get() = vocabFile.specialTokens.beginningOfSequence
    override val endOfSequenceId: Int get() = vocabFile.specialTokens.endOfSequence
    override val maxSequenceLength: Int get() = vocabFile.maxSequenceLength

    private val paddingId: Int get() = vocabFile.specialTokens.padding
    private val unknownId: Int get() = vocabFile.specialTokens.unknown

    override fun encode(text: String): IntArray {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return IntArray(0)

        val n = normalized.length
        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val bestId = IntArray(n + 1) { -1 }
        val backPointer = IntArray(n + 1) { -1 }
        bestScore[0] = 0.0

        for (end in 1..n) {
            val earliestStart = maxOf(0, end - maxPieceLength)
            for (start in earliestStart until end) {
                if (bestScore[start] == Double.NEGATIVE_INFINITY) continue
                val candidatePiece = pieceByText[normalized.substring(start, end)] ?: continue
                val candidateScore = bestScore[start] + candidatePiece.score
                if (candidateScore > bestScore[end]) {
                    bestScore[end] = candidateScore
                    bestId[end] = candidatePiece.id
                    backPointer[end] = start
                }
            }
            // Out-of-vocabulary single character: fall back to unknownId
            // so a Viterbi "dead end" never makes the whole segmentation
            // impossible (matches LanguagePackTokenizer's own unknownId
            // fallback intent, applied at the algorithm level SentencePiece
            // unigram decoding actually uses).
            if (bestScore[end] == Double.NEGATIVE_INFINITY) {
                val previous = end - 1
                if (bestScore[previous] != Double.NEGATIVE_INFINITY) {
                    bestScore[end] = bestScore[previous] + UNKNOWN_FALLBACK_PENALTY
                    bestId[end] = unknownId
                    backPointer[end] = previous
                }
            }
        }

        val ids = mutableListOf<Int>()
        var position = n
        while (position > 0) {
            val start = backPointer[position]
            if (start < 0) break // Safety: should be unreachable given the fallback above.
            ids.add(bestId[position])
            position = start
        }
        ids.reverse()
        return ids.toIntArray()
    }

    override fun decode(ids: IntArray): String {
        val builder = StringBuilder()
        for (id in ids) {
            if (id == beginningOfSequenceId || id == endOfSequenceId || id == paddingId) continue
            builder.append(pieceById[id] ?: continue)
        }
        return builder.toString()
            .replace(SENTENCEPIECE_SPACE, ' ')
            .trim()
    }

    private fun normalize(text: String): String {
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val collapsed = nfkc.trim().replace(WHITESPACE_RUN, " ")
        val withDummyPrefix = if (collapsed.startsWith(" ") || collapsed.isEmpty()) collapsed else " $collapsed"
        return withDummyPrefix.replace(' ', SENTENCEPIECE_SPACE)
    }

    private companion object {
        const val SENTENCEPIECE_SPACE = '\u2581' // "▁"
        val WHITESPACE_RUN = Regex("\\s+")

        // A small, fixed penalty (not negative infinity) so a run of
        // several consecutive out-of-vocabulary characters degrades
        // gracefully (each still contributes to bestScore, so Viterbi
        // still picks the best surrounding real pieces) rather than one
        // OOV character making every longer segmentation containing it
        // impossible to compare against alternatives.
        const val UNKNOWN_FALLBACK_PENALTY = -50.0
    }
}
