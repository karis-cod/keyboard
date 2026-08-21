package com.nimbuskey.ime.translation.offline

/**
 * Greedy, longest-match subword tokenizer over a [TokenizerVocabFile]'s
 * flat vocabulary (see that class's doc for why this schema/algorithm
 * pairing was chosen for V1 rather than a full BPE/SentencePiece
 * implementation).
 *
 * Continuation pieces (a subword that continues the previous one rather
 * than starting a new word) are looked up with a `"##"` prefix, matching
 * the widely-understood WordPiece convention — a pack's `tokenizer.json`
 * vocabulary is expected to contain both bare tokens (`"trans"`) and their
 * `"##"`-prefixed continuations (`"##lation"`) where applicable, which
 * [decode] strips back out when reassembling text.
 */
class LanguagePackTokenizer(private val vocabFile: TokenizerVocabFile) : Tokenizer {

    private val idByToken: Map<String, Int> = vocabFile.vocab
    private val tokenById: Map<Int, String> = vocabFile.vocab.entries.associate { (token, id) -> id to token }

    override val beginningOfSequenceId: Int get() = vocabFile.specialTokens.beginningOfSequence
    override val endOfSequenceId: Int get() = vocabFile.specialTokens.endOfSequence
    override val maxSequenceLength: Int get() = vocabFile.maxSequenceLength

    private val paddingId: Int get() = vocabFile.specialTokens.padding
    private val unknownId: Int get() = vocabFile.specialTokens.unknown

    override fun encode(text: String): IntArray {
        val ids = mutableListOf<Int>()
        for (word in splitIntoWords(text)) {
            ids.addAll(encodeWord(word))
        }
        return ids.toIntArray()
    }

    override fun decode(ids: IntArray): String {
        val builder = StringBuilder()
        for (id in ids) {
            if (id == beginningOfSequenceId || id == endOfSequenceId || id == paddingId) continue

            val token = tokenById[id] ?: continue
            if (token.startsWith(CONTINUATION_PREFIX)) {
                builder.append(token.removePrefix(CONTINUATION_PREFIX))
            } else {
                if (builder.isNotEmpty()) builder.append(' ')
                builder.append(token)
            }
        }
        return builder.toString().trim()
    }

    /** Splits on whitespace, additionally separating out leading/trailing
     * punctuation from each whitespace-delimited chunk so punctuation
     * gets its own vocabulary lookup rather than being fused into an
     * adjacent word (a common source of unnecessary [unknownId] fallback
     * in a naive whitespace-only split). */
    private fun splitIntoWords(text: String): List<String> =
        text.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .flatMap { chunk -> WORD_SPLIT_REGEX.findAll(chunk).map { it.value }.toList() }

    /** Greedy longest-match over [idByToken] for a single [word], falling
     * back to [unknownId] and advancing one character when no vocabulary
     * entry matches at the current position at all — this bounds the loop
     * even against text containing characters absent from the vocabulary
     * entirely (e.g. an emoji, per PRD §3.17 "emoji pass through
     * untranslated by default" — here they simply become [unknownId]
     * rather than looping forever). */
    private fun encodeWord(word: String): List<Int> {
        val ids = mutableListOf<Int>()
        var start = 0
        var isFirstPiece = true

        while (start < word.length) {
            var end = word.length
            var matchedId: Int? = null
            var matchedLength = 0

            while (end > start) {
                val candidate = word.substring(start, end)
                val lookupKey = if (isFirstPiece) candidate else "$CONTINUATION_PREFIX$candidate"
                val id = idByToken[lookupKey]
                if (id != null) {
                    matchedId = id
                    matchedLength = candidate.length
                    break
                }
                end--
            }

            if (matchedId == null) {
                ids.add(unknownId)
                start += 1
                isFirstPiece = false
            } else {
                ids.add(matchedId)
                start += matchedLength
                isFirstPiece = false
            }
        }

        return ids
    }

    private companion object {
        const val CONTINUATION_PREFIX = "##"
        val WORD_SPLIT_REGEX = Regex("[\\p{L}\\p{N}]+|[^\\p{L}\\p{N}\\s]")
    }
}
