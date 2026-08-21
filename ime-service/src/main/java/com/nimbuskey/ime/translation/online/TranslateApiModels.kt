package com.nimbuskey.ime.translation.online

import kotlinx.serialization.Serializable

/** `POST /v1/translate` request body (SRS §12.3). [sessionContextId] is
 * optional — omitted for a one-off request that has no session to anchor
 * to (see [com.nimbuskey.ime.translation.core.TranslationCoordinator.translate]'s
 * temporary-session behavior). */
@Serializable
data class TranslateRequestDto(
    val sourceText: String,
    val sourceLang: String,
    val targetLang: String,
    val sessionContextId: String? = null
)

/** `POST /v1/translate` success response body (SRS §12.3). [pathway] and
 * [confidence] are accepted but not currently consumed beyond logging —
 * [HttpOnlineTranslationProvider] already knows the pathway is `ONLINE`
 * from its own [OnlineTranslationProvider.pathway], and no caller yet
 * consumes a confidence score (kept optional so a future caller can
 * without a DTO/contract change). */
@Serializable
data class TranslateResponseDto(
    val translatedText: String,
    val pathway: String? = null,
    val latencyMs: Int? = null,
    val confidence: Double? = null
)

/** Uniform backend error envelope (SRS §12.1), matching the shape
 * [com.nimbuskey.ime.language.pack.data.remote.ErrorEnvelopeDto] already
 * defines for the `language-packs` Edge Function. Kept as its own copy
 * here rather than a shared/reused type: the two Edge Functions are
 * independently versioned per SRS §12.7 ("Each Edge Function route is
 * versioned independently... a breaking change to the Translation
 * Endpoint does not force a version bump on the Device Endpoints"), so
 * their client-side DTOs should not be coupled to a shared type either. */
@Serializable
data class TranslateErrorEnvelopeDto(
    val error: TranslateErrorBodyDto
)

@Serializable
data class TranslateErrorBodyDto(
    val code: String,
    val message: String,
    val correlationId: String? = null
)
