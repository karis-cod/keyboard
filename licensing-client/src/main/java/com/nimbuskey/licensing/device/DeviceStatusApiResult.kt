package com.nimbuskey.licensing.device

/**
 * Closed outcome of a [DeviceStatusApi] call. Same success/failure shape
 * as [DeviceRegistrationApiResult], kept as its own sealed interface
 * rather than a shared generic — matching that file's own precedent of a
 * small, local, per-endpoint result type over a shared abstraction (AI
 * Development Guide: "avoid unnecessary abstractions").
 *
 * Public, not `internal`, unlike [DeviceRegistrationApiResult]: this type
 * is the return type of [DeviceStatusRepository.checkStatus], a public,
 * cross-module contract `:app` calls via Hilt injection, so it has to be
 * visible from `:app`. [DeviceRegistrationApiResult] never needed this —
 * [DeviceRegistrationRepository.ensureDeviceRegistered] returns `Unit`.
 */
sealed interface DeviceStatusApiResult<out T> {
    data class Success<T>(val value: T) : DeviceStatusApiResult<T>

    /** [code] is the backend's `ErrorBodyDto.code` when the server
     * responded with a parseable error envelope — for example
     * `UNAUTHENTICATED` is the *expected* result before any `/redeem`
     * call exists in this codebase (SRS §9.6; see [DeviceStatusApi]'s own
     * doc) — or a local classification (`"NETWORK_ERROR"`,
     * `"MALFORMED_RESPONSE"`) otherwise. */
    data class Failure(
        val code: String,
        val message: String,
        val httpCode: Int? = null
    ) : DeviceStatusApiResult<Nothing>
}
