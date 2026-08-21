package com.nimbuskey.ime.translation.offline

import kotlinx.serialization.Serializable

/**
 * On-disk schema for a language pack's `tokenizer.json` when that pack's
 * [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType]
 * is [TokenizerFactory.TOKENIZER_TYPE_SENTENCEPIECE] (Phase C — MarianMT/
 * OPUS-MT genuine-gap closure; see [TokenizerVocabFile]'s own "not the HF
 * `tokenizers` JSON format, a NimbusKey-owned schema instead" Engineering
 * Decision, which this file follows the same reasoning for).
 *
 * A MarianMT/OPUS-MT checkpoint's `source.spm`/`target.spm` files are
 * trained SentencePiece **unigram** language models (not BPE, and not the
 * WordPiece-style greedy split [LanguagePackTokenizer] performs) —
 * encoding is a Viterbi search for the highest-total-log-probability
 * segmentation of the input into vocabulary pieces, which
 * [SentencePieceTokenizer] implements directly against this schema's
 * [pieces] rather than depending on a native SentencePiece library
 * on-device (no such library ships with ONNX Runtime Mobile, and pulling
 * in Google's C++ `sentencepiece` via JNI for this alone is exactly the
 * kind of dependency the AI Development Guide's "avoid unnecessary
 * abstractions"/"low operational complexity" principles argue against
 * when a from-vocabulary reimplementation is tractable — it is, here;
 * SentencePiece unigram decoding is a small, well-defined algorithm, see
 * [SentencePieceTokenizer.encode]).
 *
 * Produced by `tools/marianmt-export/nimbuskey_marianmt_pipeline.py`'s
 * `export` command from the Hugging Face `source.spm` + `vocab.json`
 * files — see that script for exactly how [pieces] is derived, and its
 * top-of-file doc comment for why `source.spm` (not `target.spm`) is the
 * scoring model used, given [Tokenizer] is a single shared instance for
 * both encode (source) and decode (target) per
 * [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine.runGreedyDecode].
 */
@Serializable
data class SentencePieceVocabFile(
    /** Every vocabulary piece. [SentencePieceTokenizer] always reads
     * [SentencePieceEntry.id] explicitly rather than assuming
     * `pieces[i].id == i` — the export script writes them in id order
     * purely for human-readable diffs of the raw JSON, not as a load-time
     * contract. */
    val pieces: List<SentencePieceEntry>,
    val specialTokens: SpecialTokenIds,
    val maxSequenceLength: Int
)

/**
 * One SentencePiece vocabulary entry.
 *
 * @property piece The literal piece text, using SentencePiece's own `▁`
 * (U+2581, LOWER ONE EIGHTH BLOCK) convention to mark a piece that begins
 * a new whitespace-delimited word — never a plain space character,
 * matching the source `.spm` file's own convention exactly so no
 * additional mapping step sits between export and on-device use.
 * @property id The token id this piece decodes to/from — this is
 * `vocab.json`'s id space (MarianTokenizer's shared source/target
 * vocabulary for a non-`separate_vocabs` checkpoint), not `source.spm`'s
 * own internal piece ordering.
 * @property score The unigram model's log probability for this piece,
 * used as the Viterbi path score in [SentencePieceTokenizer.encode] — a
 * *less negative* (higher) score is a more probable/preferred piece,
 * matching SentencePiece's own convention exactly. A piece present in
 * `vocab.json` but absent from `source.spm` (e.g. `<pad>`/`</s>`/`<unk>`,
 * which MarianTokenizer adds outside the trained piece inventory)
 * carries a very low sentinel score from the export script — encode()
 * will effectively never select it via substring match, which is
 * correct: those ids only ever need to be *producible* (for decode), not
 * *matchable* (for encode).
 */
@Serializable
data class SentencePieceEntry(
    val piece: String,
    val id: Int,
    val score: Float
)
