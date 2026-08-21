package com.nimbuskey.ime.language.pack.data.remote

import kotlinx.serialization.Serializable

/** `GET /language-packs` response body (SRS §12.4). */
@Serializable
data class LanguagePackListResponseDto(
    val packs: List<LanguagePackDto>
)

/** A single pack as returned by the Edge Function — only `LAUNCH_READY`
 * rows are ever included (SRS §11.8, enforced server-side). */
@Serializable
data class LanguagePackDto(
    val id: String,
    val sourceLang: String,
    val targetLang: String,
    val packVersion: String,
    val sizeBytes: Long,
    val checksum: String,
    val status: String,
    /** Phase C: which on-device
     * [com.nimbuskey.ime.translation.offline.Tokenizer] implementation
     * this pack requires — see
     * [com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType]
     * for the full explanation; this field is that same value, sourced
     * from the catalogue instead of a locally-written manifest. Defaults
     * to `"wordpiece"` so an older `language-packs` Edge Function
     * deployment that hasn't rolled out this field yet still parses. */
    val tokenizerType: String = "wordpiece",
    /** Phase D: `true` if this pack has no single downloadable object and
     * must instead be fetched via [LanguagePackFileDto] entries from
     * `GET /language-packs/{id}/files` (see that endpoint's doc on
     * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi.listFiles]
     * for why: Supabase Free Storage caps a single uploaded object at
     * 50MB, and this pipeline's model.onnx already exceeds that alone).
     * Defaults to `false` so a pre-Phase-D `language-packs` Edge Function
     * deployment that hasn't rolled out this field yet still parses,
     * mirroring [tokenizerType]'s own default-value rationale. */
    val isMultipart: Boolean = false
)

/** `GET /language-packs/{id}/download` response body (SRS §12.4 "signed,
 * time-limited Supabase Storage URL"). Only valid for a pack whose
 * [LanguagePackDto.isMultipart] is `false`; a multipart pack has no
 * single downloadable object (Phase D — see [LanguagePackFileDto]). */
@Serializable
data class LanguagePackDownloadResponseDto(
    val downloadUrl: String,
    val expiresInSeconds: Int
)

/** Phase D. A single downloadable part of a multipart pack, as returned
 * by `GET /language-packs/{id}/files`. [role] is either `"MODEL"` or
 * `"TOKENIZER"`; [partIndex] is 0-based and, for `"MODEL"`, indicates the
 * byte-concatenation order [com.nimbuskey.ime.language.pack.storage.LanguagePackStorage.installMultipart]
 * must reassemble parts in to reproduce `model.onnx` exactly. */
@Serializable
data class LanguagePackFileDto(
    val role: String,
    val partIndex: Int,
    val sizeBytes: Long,
    val checksumSha256: String
)

/** `GET /language-packs/{id}/files` response body (Phase D). */
@Serializable
data class LanguagePackFilesResponseDto(
    val files: List<LanguagePackFileDto>
)

/** Uniform backend error envelope (SRS §12.1). */
@Serializable
data class ErrorEnvelopeDto(
    val error: ErrorEnvelopeBodyDto
)

@Serializable
data class ErrorEnvelopeBodyDto(
    val code: String,
    val message: String,
    val correlationId: String
)
