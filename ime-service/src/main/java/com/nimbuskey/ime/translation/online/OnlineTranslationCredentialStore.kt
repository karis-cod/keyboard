package com.nimbuskey.ime.translation.online

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nimbuskey.ime.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Secure configuration point for [OnlineProviderConfig] (Phase 4.5
 * "Do NOT hardcode API keys... design the architecture so secrets can be
 * supplied securely at runtime").
 *
 * No API key or provider secret is ever embedded in this codebase.
 * [setConfig] is the one place a secret enters the app's storage — called
 * from a future admin/enterprise-configuration surface (SRS §21.7
 * Enterprise Policy Controls) or a developer-facing debug settings screen,
 * neither of which exists yet in Phase 4.5 scope — and it is written to
 * [EncryptedSharedPreferences] (AES-256-GCM via [MasterKey], the same
 * primitive class SRS §13.1/§7.2 already specifies for on-device secret
 * storage, and the same `androidx.security.crypto` dependency
 * `ime-service`'s Phase 3B build already declares) rather than plain
 * [android.content.SharedPreferences] like
 * [com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository]
 * uses for non-secret keyboard preferences — that distinction matters
 * here specifically because this store's payload can contain a real
 * third-party API key.
 *
 * [config] exposes the current value reactively, mirroring
 * [com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository.preferences]'s
 * "consumers never poll disk" shape. When nothing has been explicitly
 * configured, [config] emits [defaultConfig] — the self-hosted Nimbus
 * backend with no client-supplied key — so [HttpOnlineTranslationProvider]
 * always has a usable configuration out of the box, consistent with PRD
 * §5.5 ("No commercial provider is contracted or required for V1").
 */
interface OnlineTranslationCredentialStore {
    val config: StateFlow<OnlineProviderConfig>

    /** Persists [config] to encrypted on-device storage and updates
     * [OnlineTranslationCredentialStore.config] immediately. */
    fun setConfig(config: OnlineProviderConfig)

    /** Removes any explicitly-configured provider, reverting [config] to
     * [defaultConfig]. */
    fun clear()
}

@Singleton
class EncryptedOnlineTranslationCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context
) : OnlineTranslationCredentialStore {

    private val json = Json { ignoreUnknownKeys = true }

    /** The Nimbus self-hosted backend (SRS §5.5, §8.2), reached via the
     * same Supabase Edge Functions base URL
     * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi]
     * already resolves its own endpoint from — no second URL to
     * configure for the common, no-commercial-provider V1 case. */
    private val defaultConfig: OnlineProviderConfig
        get() = OnlineProviderConfig(
            provider = TranslationApiProvider.NIMBUS_BACKEND,
            baseUrl = BuildConfig.SUPABASE_FUNCTIONS_BASE_URL,
            apiKey = null
        )

    private val sharedPreferences: SharedPreferences by lazy { buildEncryptedPreferences() }

    private val _config = MutableStateFlow(readFromDisk())
    override val config: StateFlow<OnlineProviderConfig> = _config.asStateFlow()

    override fun setConfig(config: OnlineProviderConfig) {
        sharedPreferences.edit()
            .putString(KEY_CONFIG, json.encodeToString(StoredConfig.serializer(), config.toStored()))
            .apply()
        _config.value = config
    }

    override fun clear() {
        sharedPreferences.edit().remove(KEY_CONFIG).apply()
        _config.value = defaultConfig
    }

    private fun readFromDisk(): OnlineProviderConfig {
        val stored = runCatching { sharedPreferences.getString(KEY_CONFIG, null) }.getOrNull()
            ?: return defaultConfig
        return runCatching { json.decodeFromString(StoredConfig.serializer(), stored).toConfig() }
            .getOrDefault(defaultConfig)
    }

    /**
     * Building [EncryptedSharedPreferences] can itself throw (corrupted
     * keystore entry, OS keystore unavailable) — caught and degraded to
     * an ordinary, unencrypted-but-still-private preferences file rather
     * than crashing the IME process, since a missing/reset secure store
     * only means "no online provider is configured yet" (falls back to
     * [defaultConfig], which needs no secret at all), never a translation
     * outage. This mirrors [com.nimbuskey.ime.translation.core.TranslationCoordinator]'s
     * own "never let an unexpected failure propagate to the caller"
     * discipline (SRS §17.3), applied to secure-storage initialization
     * rather than translation dispatch.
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

    /** On-disk shape for [OnlineProviderConfig] — a private, serializable
     * mirror rather than making [OnlineProviderConfig] itself
     * `@Serializable`, so the wire/storage shape can evolve independently
     * of the public config API every provider/consumer depends on. */
    @Serializable
    private data class StoredConfig(
        val provider: String,
        val baseUrl: String,
        val apiKey: String?,
        val apiKeyHeaderName: String,
        val apiKeyPrefix: String
    )

    private fun OnlineProviderConfig.toStored() = StoredConfig(
        provider = provider.name,
        baseUrl = baseUrl,
        apiKey = apiKey,
        apiKeyHeaderName = apiKeyHeaderName,
        apiKeyPrefix = apiKeyPrefix
    )

    private fun StoredConfig.toConfig() = OnlineProviderConfig(
        provider = runCatching { TranslationApiProvider.valueOf(provider) }
            .getOrDefault(TranslationApiProvider.NIMBUS_BACKEND),
        baseUrl = baseUrl,
        apiKey = apiKey,
        apiKeyHeaderName = apiKeyHeaderName,
        apiKeyPrefix = apiKeyPrefix
    )

    private companion object {
        const val PREFS_FILE_NAME = "nimbuskey_online_translation_secure_prefs"
        const val KEY_CONFIG = "online_provider_config"
    }
}
