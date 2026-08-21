package com.nimbuskey.licensing.device

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Permanent, encrypted on-device storage for the server-issued Device ID
 * (SRS §9.2: "The client persists the returned Device ID in
 * EncryptedSharedPreferences; if local storage is cleared... the device
 * must re-register and receive a *new* Device ID"). AES-256-GCM via
 * [MasterKey] — the same primitive class and `androidx.security.crypto`
 * dependency `ime-service`'s
 * `EncryptedOnlineTranslationCredentialStore` already uses for secret
 * storage (SRS §13.1).
 *
 * There is deliberately no `clear()`/update path here beyond [setDeviceId]
 * — per SRS §9.2, a device that loses its stored ID re-registers and gets
 * a brand-new one; it never "recovers" or overwrites an existing one from
 * this phase's code.
 */
interface DeviceIdentityStore {
    /** The persisted Device ID, or `null` if this installation has never
     * successfully registered. */
    fun getDeviceId(): String?

    /** Persists [deviceId] permanently. Called exactly once, immediately
     * after a successful `POST /devices/register` response. */
    fun setDeviceId(deviceId: String)
}

@Singleton
class EncryptedDeviceIdentityStore @Inject constructor(
    @ApplicationContext private val context: Context
) : DeviceIdentityStore {

    private val sharedPreferences: SharedPreferences by lazy { buildEncryptedPreferences() }

    override fun getDeviceId(): String? =
        runCatching { sharedPreferences.getString(KEY_DEVICE_ID, null) }.getOrNull()

    override fun setDeviceId(deviceId: String) {
        sharedPreferences.edit().putString(KEY_DEVICE_ID, deviceId).apply()
    }

    /**
     * Mirrors `EncryptedOnlineTranslationCredentialStore.buildEncryptedPreferences`'s
     * fallback: if the OS keystore/[EncryptedSharedPreferences] itself
     * fails to initialize (corrupted keystore entry, keystore
     * unavailable), degrade to an ordinary, unencrypted-but-still-private
     * preferences file rather than crashing the app on first launch —
     * this only means the next launch will register again (falling into
     * the same skip-if-already-registered check), never a crash loop.
     */
    private fun buildEncryptedPreferences(): SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
    }

    private companion object {
        const val PREFS_FILE_NAME = "nimbuskey_device_identity_secure_prefs"
        const val KEY_DEVICE_ID = "device_id"
    }
}
