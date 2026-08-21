package com.nimbuskey.licensing.device

/**
 * Closed outcome of a [DeviceRegistrationApi] call. Mirrors
 * `LanguagePackApiResult`'s "success/failure sealed interface, no
 * nullable-field guessing" shape at this same network-adapter layer
 * (`ime-service`'s `LanguagePackApi`), kept as a local equivalent here
 * rather than a shared dependency, since `licensing-client` has no other
 * reason to depend on `:ime-service` (SRS §3.2 module boundaries).
 */
sealed interface DeviceRegistrationApiResult<out T> {
    data class Success<T>(val value: T) : DeviceRegistrationApiResult<T>

    /** [code] is the backend's `ErrorBodyDto.code` when the server
     * responded with a parseable error envelope, or a local
     * classification (`"NETWORK_ERROR"`, `"MALFORMED_RESPONSE"`)
     * otherwise. Never surfaced directly to UI — there is no UI in this
     * phase — but kept structured for whichever caller logs or handles it
     * (SRS §17.3 "no raw exception... rendered"). */
    data class Failure(
        val code: String,
        val message: String,
        val httpCode: Int? = null
    ) : DeviceRegistrationApiResult<Nothing>
}
