package com.nimbuskey.ime.translation.offline

import kotlinx.serialization.json.Json

/**
 * Selects and constructs the [Tokenizer] implementation a language pack's
 * `tokenizer.json` requires, based on
 * [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType]
 * (Phase C).
 *
 * This is the one real seam [Tokenizer] exists as an interface for
 * ([Tokenizer.kt]'s own doc comment: "exists as an interface specifically
 * so a different tokenizer... can be substituted"). [OnnxSessionCache] is
 * this factory's sole caller — kept a plain top-level object rather than
 * an injected class, since it has no state and no dependencies to inject
 * (AI Development Guide "avoid unnecessary abstractions").
 *
 * Deliberately duplicates its two string constants' *values* (not the
 * constants themselves) against
 * [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest]'s
 * `tokenizerType` default rather than sharing a constant across packages:
 * `translation.offline` already depends on `language.pack.*`
 * ([OnnxSessionCache] imports [com.nimbuskey.ime.language.pack.storage.LanguagePackStorage]),
 * so a manifest -> this-package reference would be a circular package
 * dependency. Both call sites carry a comment pointing at the other.
 */
object TokenizerFactory {

    /** Must match [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest]'s
     * `tokenizerType` default literal exactly — see this object's own doc
     * for why the value, not a shared constant, is what's kept in sync. */
    const val TOKENIZER_TYPE_WORDPIECE = "wordpiece"
    const val TOKENIZER_TYPE_SENTENCEPIECE = "sentencepiece"

    /**
     * @param tokenizerType [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType],
     * or `null` if no manifest could be read at all. Falls back to
     * [TOKENIZER_TYPE_WORDPIECE] — this codebase's pre-Phase-C default —
     * in both the `null` case and any unrecognized value, so a pack whose
     * manifest predates this field, or a manifest read failure, degrades
     * to exactly the tokenizer behavior that already existed rather than
     * a new failure mode.
     * @param tokenizerJsonText the pack's raw `tokenizer.json` contents,
     * parsed here against whichever schema [tokenizerType] selects —
     * [TokenizerVocabFile] and [SentencePieceVocabFile] are structurally
     * different files, not two readings of the same one.
     * @throws kotlinx.serialization.SerializationException if
     * [tokenizerJsonText] does not match the schema [tokenizerType]
     * selects. Propagates to [OnnxSessionCache.loadFromDisk]'s existing
     * catch-all, which already treats any such failure as "pack
     * unavailable" (PRD §10.7 "Offline model corrupted") — this factory
     * introduces no new failure handling of its own.
     */
    fun create(tokenizerType: String?, tokenizerJsonText: String, json: Json): Tokenizer =
        when (tokenizerType) {
            TOKENIZER_TYPE_SENTENCEPIECE ->
                SentencePieceTokenizer(json.decodeFromString(SentencePieceVocabFile.serializer(), tokenizerJsonText))
            else ->
                LanguagePackTokenizer(json.decodeFromString(TokenizerVocabFile.serializer(), tokenizerJsonText))
        }
}
