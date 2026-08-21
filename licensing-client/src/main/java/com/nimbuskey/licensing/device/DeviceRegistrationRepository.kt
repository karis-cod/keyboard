package com.nimbuskey.licensing.device

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point for SRS §9.4 step 1 ("App first launch →
 * `POST /v1/devices/register`... server returns `deviceId`, state
 * `PENDING`") and §9.2's "if local storage is cleared... the device must
 * re-register and receive a *new* Device ID — it does not attempt to
 * recover a prior one".
 *
 * [ensureDeviceRegistered] is idempotent per installation: if a Device ID
 * is already stored, it returns immediately without a network call — the
 * "don't re-register on every launch" requirement. This class has no UI
 * dependency and does no status checking; it is exactly the registration
 * step, nothing from §9.6 (license validation) or later.
 */
interface DeviceRegistrationRepository {
    /**
     * Registers this installation with the `licensing` Edge Function if,
     * and only if, no Device ID is already stored. Safe to call on every
     * app launch — a no-op (single [DeviceIdentityStore.getDeviceId]
     * read, no network call) after the first successful registration.
     */
    suspend fun ensureDeviceRegistered()
}

@Singleton
internal class DefaultDeviceRegistrationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: DeviceRegistrationApi,
    private val identityStore: DeviceIdentityStore
) : DeviceRegistrationRepository {

    override suspend fun ensureDeviceRegistered() {
        if (identityStore.getDeviceId() != null) {
            Log.d(TAG, "Device already registered; skipping.")
            return
        }

        when (val result = api.register(
            deviceModel = deviceModel(),
            osVersion = osVersion(),
            appVersion = appVersion()
        )) {
            is DeviceRegistrationApiResult.Success -> {
                identityStore.setDeviceId(result.value.deviceId)
                Log.i(
                    TAG,
                    "Device registered: deviceId=${result.value.deviceId}, state=${result.value.state}"
                )
            }

            is DeviceRegistrationApiResult.Failure -> {
                // Deliberately not retried/queued in this phase (no UI,
                // no status checking per this phase's scope) — a failed
                // call here simply means identityStore stays empty, so
                // the next app launch will try again via the same
                // ensureDeviceRegistered() check above.
                Log.w(
                    TAG,
                    "Device registration failed: code=${result.code}, " +
                        "httpCode=${result.httpCode}, message=${result.message}"
                )
            }
        }
    }

    private fun deviceModel(): String = "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun osVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    private fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "unknown"

    private companion object {
        const val TAG = "DeviceRegistration"
    }
}
