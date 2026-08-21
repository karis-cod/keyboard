package com.nimbuskey.licensing.device

import kotlinx.serialization.Serializable

/**
 * Matches the Edge Function's `StatusResponseDto`
 * (`supabase/functions/licensing/status.ts`, SRS §12.2, §9.10) field for
 * field. `state` is decoded here as the raw wire string on purpose — the
 * DTO layer stays a dumb mirror of the wire shape; mapping it to the
 * closed [DeviceState] enum is the caller's job (see [DeviceState.fromWire]),
 * the same "DTO vs. domain type" split [DeviceRegistrationApiModels]'s
 * `RegisterResponseDto.state` already uses.
 *
 * Public, not `internal`, for the same reason as [DeviceState]: it appears
 * in [DeviceStatusRepository]'s public, cross-module return type.
 */
@Serializable
data class StatusResponseDto(
    val state: String,
    val lastSyncAt: String? = null,
    val entitlementReason: String? = null
)
