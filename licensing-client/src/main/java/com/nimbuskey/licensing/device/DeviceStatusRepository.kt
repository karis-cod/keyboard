package com.nimbuskey.licensing.device

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point for SRS §9.6 (License Validation) / §9.10
 * (Synchronization)'s status-check call. Scope for this phase only:
 * [checkStatus] reads the stored Device ID and calls the endpoint —
 * nothing here caches, schedules, or reacts to the result (no
 * `StateFlow<AuthorizationState>`, no periodic sync per SRS §9.10's
 * 15-minute cadence, no offline-grace-window logic per SRS §9.6). Those
 * belong to whichever later phase turns this raw result into the actual
 * device-lock/unlock behavior the rest of the app reacts to.
 *
 * `sessionToken` is always `null` in this phase's [checkStatus] call —
 * there is no `/redeem`-issued session token anywhere in this codebase
 * yet (SRS §8.3), so [DeviceStatusApi.checkStatus] is called exactly the
 * way a still-`PENDING`, never-redeemed device actually would call it.
 * See [DeviceStatusApi]'s own doc for what result that's expected to
 * produce (a genuine `401 UNAUTHENTICATED`, not a bug).
 */
interface DeviceStatusRepository {
    /** `null` if this installation has never registered (no Device ID
     * stored yet — [DeviceRegistrationRepository.ensureDeviceRegistered]
     * hasn't succeeded), otherwise the raw API result of a fresh status
     * check against the currently-stored Device ID. */
    suspend fun checkStatus(): DeviceStatusApiResult<StatusResponseDto>?
}

@Singleton
internal class DefaultDeviceStatusRepository @Inject constructor(
    private val api: DeviceStatusApi,
    private val identityStore: DeviceIdentityStore
) : DeviceStatusRepository {

    override suspend fun checkStatus(): DeviceStatusApiResult<StatusResponseDto>? {
        val deviceId = identityStore.getDeviceId() ?: return null
        return api.checkStatus(deviceId = deviceId, sessionToken = null)
    }
}
