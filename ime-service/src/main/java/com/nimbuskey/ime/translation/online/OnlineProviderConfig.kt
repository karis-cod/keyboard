package com.nimbuskey.ime.translation.online

/**
 * Runtime-supplied configuration for a single [OnlineTranslationProvider]
 * backend (Phase 4.5 "Secure configuration points... secrets supplied
 * securely at runtime").
 *
 * Deliberately holds no default/hardcoded [apiKey] — an instance with
 * `apiKey = null` is exactly how [HttpOnlineTranslationProvider] talks to
 * the Nimbus backend today (that Edge Function does not require a client
 * API key yet; SRS §12.4's `LanguagePackApi` has the equivalent
 * device-token TODO for Phase 5 licensing, and [TranslateApi] carries the
 * matching one). Any real secret an operator supplies lives only in
 * [OnlineTranslationCredentialStore]'s encrypted storage, never in code.
 *
 * @param provider which backend this configuration targets (§[TranslationApiProvider]).
 * @param baseUrl the backend's base URL. For [TranslationApiProvider.NIMBUS_BACKEND]
 *   this defaults to `BuildConfig.SUPABASE_FUNCTIONS_BASE_URL` (see
 *   [OnlineTranslationCredentialStore.defaultConfig]) — the same
 *   build-config field [com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi]
 *   already uses (SRS §20.1 environments), so no second URL needs
 *   separate configuration for the common case.
 * @param apiKey the secret to attach to outgoing requests, or `null` if
 *   the backend does not require one from the client (the Nimbus backend
 *   case above). Never logged, never given a default value in source.
 * @param apiKeyHeaderName which HTTP header [apiKey] is sent as (e.g.
 *   `"Authorization"` for a bearer-style backend, or a provider-specific
 *   header name such as DeepL's `DeepL-Auth-Key`). Ignored when [apiKey]
 *   is `null`.
 * @param apiKeyPrefix an optional prefix prepended to [apiKey] in the
 *   header value (e.g. `"Bearer "`). Ignored when [apiKey] is `null`.
 */
data class OnlineProviderConfig(
    val provider: TranslationApiProvider,
    val baseUrl: String,
    val apiKey: String? = null,
    val apiKeyHeaderName: String = "Authorization",
    val apiKeyPrefix: String = "Bearer "
)
