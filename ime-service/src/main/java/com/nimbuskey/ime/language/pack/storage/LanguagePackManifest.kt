package com.nimbuskey.ime.language.pack.storage

import kotlinx.serialization.Serializable

/**
 * On-device `manifest.json` written alongside `model.onnx`/`tokenizer.json`
 * once a pack's download has been checksum-verified (SRS §7.2: "Each pack
 * is stored as a signed bundle: `{model.onnx, tokenizer.json,
 * manifest.json}`, where `manifest.json` contains `packVersion`,
 * `sourceLang`, `targetLang`, `modelChecksum (SHA-256)`, and
 * `minAppVersion`").
 *
 * Read by [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine]
 * before loading a pack's ONNX session, so a pack whose files exist on
 * disk but whose manifest is missing/unreadable/mismatched is treated as
 * [com.nimbuskey.ime.language.pack.LanguagePackDownloadState.Invalid]
 * rather than silently loaded (PRD §10.7 "Offline model corrupted").
 *
 * @property tokenizerType Phase C addition. Which
 * [com.nimbuskey.ime.translation.offline.Tokenizer] implementation this
 * pack's `tokenizer.json` requires — either `"wordpiece"` (this
 * codebase's original placeholder schema, [com.nimbuskey.ime.translation.offline.TokenizerVocabFile])
 * or `"sentencepiece"` (the real MarianMT/OPUS-MT unigram schema,
 * [com.nimbuskey.ime.translation.offline.SentencePieceVocabFile]),
 * selected by [com.nimbuskey.ime.translation.offline.TokenizerFactory].
 * Defaults to `"wordpiece"` so a pack downloaded before Phase C — whose
 * manifest predates this field — keeps loading with exactly the tokenizer
 * behavior it already had; this literal must stay in sync with
 * [com.nimbuskey.ime.translation.offline.TokenizerFactory.TOKENIZER_TYPE_WORDPIECE]
 * (see that object's own doc for why it's a duplicated literal, not a
 * shared constant, across the two packages).
 */
@Serializable
data class LanguagePackManifest(
    val packVersion: String,
    val sourceLang: String,
    val targetLang: String,
    val modelChecksum: String,
    val minAppVersion: String,
    val tokenizerType: String = "wordpiece"
)
