package com.nimbuskey.ime.translation.offline

/**
 * Metadata about an offline translation model (Phase 3B).
 *
 * @property modelId Unique identifier for the model.
 * @property pair The language pair this model supports.
 * @property sizeBytes Estimated size of the model file in bytes.
 * @property availability Current status of the model on the device.
 * @property packVersion Phase 4.7.1: the backing [com.nimbuskey.ime.language.pack.LanguagePack.packVersion]
 * (SRS §7.4 version tracking), so a caller can tell *which* version of a
 * pair's model is currently installed/available without a second lookup
 * against [com.nimbuskey.ime.language.pack.LanguagePackManager]. Defaults
 * to an empty string only for source compatibility with any future
 * synthetic/test [TranslationModelInfo] that has no real backing pack;
 * every instance [DefaultModelLoader] produces sets a real value.
 */
data class TranslationModelInfo(
    val modelId: String,
    val pair: LanguagePair,
    val sizeBytes: Long,
    val availability: ModelAvailability,
    val packVersion: String = ""
)
