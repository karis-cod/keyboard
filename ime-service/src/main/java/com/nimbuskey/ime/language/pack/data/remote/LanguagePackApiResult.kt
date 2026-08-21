package com.nimbuskey.ime.language.pack.data.remote

/**
 * Closed outcome of a [LanguagePackApi] call. Mirrors
 * [com.nimbuskey.ime.translation.core.TranslationResult]'s "success/
 * failure sealed interface, no nullable-field guessing" shape at the
 * network-adapter layer.
 */
sealed interface LanguagePackApiResult<out T> {
    data class Success<T>(val value: T) : LanguagePackApiResult<T>

    /** [code] is the backend's [ErrorEnvelopeBodyDto.code] when the
     * server responded with a parseable error envelope, or a local
     * classification (`"NETWORK_ERROR"`, `"MALFORMED_RESPONSE"`)
     * otherwise — [LanguagePackManager] maps this onto
     * [com.nimbuskey.ime.language.pack.LanguagePackError], never
     * surfacing [code] or [message] directly to UI (SRS §17.3). 
     * 
     * [httpCode] carries the HTTP status code (e.g. 401, 503) when 
     * available, used by [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker] 
     * to distinguish between permanent and transient failures. */
    data class Failure(
        val code: String,
        val message: String,
        val httpCode: Int? = null
    ) : LanguagePackApiResult<Nothing>
}
