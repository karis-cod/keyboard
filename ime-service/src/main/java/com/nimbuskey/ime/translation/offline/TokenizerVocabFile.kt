package com.nimbuskey.ime.translation.offline

import kotlinx.serialization.Serializable

/**
 * On-disk schema for a language pack's `tokenizer.json` (SRS §7.2 bundle:
 * `{model.onnx, tokenizer.json, manifest.json}`).
 *
 * Engineering Decision: this is a NimbusKey-owned vocabulary schema — a
 * flat token -> id map plus explicit special-token ids and a max sequence
 * length — rather than an attempt to parse the considerably more complex
 * Hugging Face `tokenizers` library JSON format (which encodes a
 * normalizer, pre-tokenizer, BPE merge rules, and post-processor as
 * separate nested configurations). Rationale: SRS §4.2 explicitly leaves
 * "Offline model family... not fixed in this SRS — selected during Track
 * B model evaluation," and correspondingly does not mandate a specific
 * tokenizer file format either; packaging/runtime format is this
 * codebase's decision to make (SRS §7.1's own Engineering Decision makes
 * exactly this distinction for the model container format). A greedy
 * longest-match WordPiece-style tokenizer ([LanguagePackTokenizer]) over
 * this flat vocabulary is sufficient to make the encode -> infer -> decode
 * pipeline in [OnnxOfflineTranslationEngine] correct and testable today.
 *
 * TODO(post-3B quality pass): once Track B selects a real model family
 * (SRS §4.2), replace this tokenizer with a proper SentencePiece/BPE
 * implementation matching that model's actual training-time tokenizer if
 * translation quality against the PRD §3.21/§13.1 bar requires it — this
 * schema and [LanguagePackTokenizer] are the swappable seam that change
 * would go through ([Tokenizer] is an interface for exactly this reason).
 */
@Serializable
data class TokenizerVocabFile(
    /** Token text -> token id. No implied ordering; [id] is authoritative. */
    val vocab: Map<String, Int>,
    val specialTokens: SpecialTokenIds,
    val maxSequenceLength: Int
)

@Serializable
data class SpecialTokenIds(
    val beginningOfSequence: Int,
    val endOfSequence: Int,
    val padding: Int,
    val unknown: Int
)
