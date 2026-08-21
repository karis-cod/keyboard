package com.nimbuskey.licensing.device

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire shape for `POST /licensing/devices/register`'s request body,
 * matching the deployed Edge Function's `RegisterRequestBody`
 * (`supabase/functions/licensing/types.ts`) field-for-field, including
 * `organizationId` — a flagged deviation from SRS §12.2's literal
 * `{ deviceModel, osVersion, appVersion }` shape (see
 * `DeviceRegistrationApi`'s doc for why it's required here).
 */
@Serializable
data class RegisterRequestDto(
    val deviceModel: String? = null,
    val osVersion: String? = null,
    val appVersion: String? = null,
    val organizationId: String
)

/** Matches the Edge Function's `RegisterResponseDto`. `state` is always
 * `"PENDING"` on a successful registration (SRS §9.2, §9.4 step 1). */
@Serializable
data class RegisterResponseDto(
    val deviceId: String,
    val state: String
)

/** Matches the uniform error envelope every NimbusKey Edge Function
 * returns (SRS §12.1): `{ error: { code, message, correlationId } }`. */
@Serializable
data class ErrorEnvelopeDto(
    val error: ErrorBodyDto
)

@Serializable
data class ErrorBodyDto(
    val code: String,
    val message: String,
    @SerialName("correlationId") val correlationId: String? = null
)
