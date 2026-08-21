package com.nimbuskey.ime.translation.offline

/**
 * Converts between raw text and the integer token id sequences an ONNX
 * translation model's encoder/decoder graphs consume and produce (SRS §7
 * Offline Translation Architecture).
 *
 * A per-language-pack instance: [encode]/[decode] are only meaningful
 * relative to the vocabulary a specific [LanguagePackTokenizer] (this
 * interface's sole implementation) was loaded from — there is no global,
 * shared tokenizer.
 */
interface Tokenizer {

    /** The token id [encode]/[decode] treat as "beginning of sequence" —
     * the first entry [OnnxOfflineTranslationEngine] seeds the decoder
     * with. */
    val beginningOfSequenceId: Int

    /** The token id that signals decoding is complete. */
    val endOfSequenceId: Int

    /** Maximum source/target token length this tokenizer's owning pack
     * was built for (SRS §12.3 `sourceText` length ceiling is a separate,
     * character-level online-pathway concern; this is the offline
     * pathway's token-level equivalent). */
    val maxSequenceLength: Int

    /** Encodes [text] into token ids, in vocabulary order, *not*
     * including [beginningOfSequenceId] or [endOfSequenceId] — callers
     * add those explicitly where the model's expected input shape
     * requires them, so this method has exactly one responsibility. */
    fun encode(text: String): IntArray

    /** Decodes a sequence of generated token [ids] back into text.
     * Implementations strip [beginningOfSequenceId]/[endOfSequenceId]/pad
     * tokens themselves — a caller should never need to filter special
     * tokens out of [ids] before calling this. */
    fun decode(ids: IntArray): String
}
