package com.nimbuskey.ime.translation.online

/**
 * Closed outcome of a [TranslateApi] call. Mirrors
 * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackApiResult]'s
 * "success/failure sealed interface, no nullable-field guessing" shape at
 * this network-adapter layer, plus a dedicated [Failure.kind] so
 * [HttpOnlineTranslationProvider] can distinguish "no connectivity/
 * timeout" (worth an immediate offline fallback) from "the server
 * rejected the request" (retry-once-then-fail territory, SRS §6.11)
 * without string-matching [Failure.code].
 */
sealed interface TranslateApiResult {
    data class Success(val value: TranslateResponseDto) : TranslateApiResult

    /** @param kind coarse classification driving
     *   [HttpOnlineTranslationProvider]'s retry/fallback behavior.
     * @param code the backend's [TranslateErrorBodyDto.code] when the
     *   server responded with a parseable error envelope, or a local
     *   classification (`"NETWORK_ERROR"`, `"TIMEOUT"`,
     *   `"MALFORMED_RESPONSE"`) otherwise — never surfaced directly to a
     *   UI (SRS §17.3); [HttpOnlineTranslationProvider] maps this onto
     *   [com.nimbuskey.ime.translation.core.TranslationError]. */
    data class Failure(
        val kind: Kind,
        val code: String,
        val message: String
    ) : TranslateApiResult {
        enum class Kind {
            /** A network-level failure (connect refused, DNS, reset) —
             * worth retrying once (SRS §6.11) and, if it repeats, worth
             * falling back to another pathway rather than treating it as
             * a definitive server rejection. */
            NETWORK,

            /** The request exceeded its client-side hard timeout budget
             * (SRS §6.12) before a response arrived. */
            TIMEOUT,

            /** The server responded with a non-2xx status and a
             * (possibly parseable) error envelope — a definitive answer,
             * not worth retrying with the same request. */
            SERVER,

            /** A 2xx response body could not be parsed as
             * [TranslateResponseDto]. */
            MALFORMED_RESPONSE
        }
    }
}
