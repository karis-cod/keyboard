package com.nimbuskey.ime.translation.online

import android.util.Log
import com.nimbuskey.ime.translation.core.TranslationError
import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult
import com.nimbuskey.ime.translation.core.network.ConnectivityObserver
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Real implementation of [OnlineTranslationProvider] (Phase 4.5, SRS §8),
 * speaking the self-hosted Nimbus backend's `translate` Edge Function
 * contract via [TranslateApi]. This is the single [TranslationEngine][com.nimbuskey.ime.translation.core.TranslationEngine]
 * multibound for the online pathway (SRS §8.9's "one adapter per
 * backend"); a future commercial-provider adapter would be a sibling
 * class implementing this same interface, not a change here.
 *
 * Ordered per this phase's Implementation Goals list:
 *  1. **Connection state handling** — [connectivityObserver] is checked
 *     first; an offline device fails fast with [TranslationError.NETWORK_UNAVAILABLE]
 *     without ever constructing a network call, so
 *     [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s
 *     fallback to an offline engine (if one supports the pair) is not
 *     stuck waiting out a connect-timeout first (SRS §6.4).
 *  2. **Rate limiting preparation** — [rateLimiter] is checked next, for
 *     the same "fail before attempting a network call" reason.
 *  3. **Timeout handling** — the whole attempt (including OkHttp's own
 *     connect/read timeouts on [TranslationHttpClient][com.nimbuskey.ime.translation.online.di.TranslationHttpClient])
 *     is additionally bounded by [withTimeoutOrNull] at
 *     [HARD_TIMEOUT_MS], matching SRS §6.12's online-first-suggestion
 *     hard timeout.
 *  4. **Retry strategy** — exactly one immediate retry on a
 *     [TranslateApiResult.Failure.Kind.NETWORK] or
 *     [TranslateApiResult.Failure.Kind.TIMEOUT] failure, never on
 *     [TranslateApiResult.Failure.Kind.SERVER] (a definitive rejection —
 *     retrying the identical request would not change the outcome) —
 *     SRS §6.11 "retry once, immediately, on a transient network error...
 *     no exponential backoff on the interactive translation path."
 *  5. **Cancellation support** — this function is a plain suspend
 *     function with no `withContext` hop of its own; cancellation
 *     propagates straight through [withTimeoutOrNull] into [TranslateApi.translate],
 *     which cancels the underlying OkHttp [okhttp3.Call] (see that
 *     class's doc).
 *  6. **Failure recovery / graceful fallback** — every failure path here
 *     resolves to a [TranslationResult.Failure], never a thrown
 *     exception, so [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
 *     can always try the next candidate engine (SRS §17.3, §6.6).
 *  7. **Logging / error reporting** — failures are logged at a coarse
 *     level (pathway + error kind, never [TranslationRequest.sourceText]
 *     or the translated result — SRS §18.2 "no log category... ever
 *     contains typed or translated text content").
 */
@Singleton
class HttpOnlineTranslationProvider @Inject constructor(
    private val translateApi: TranslateApi,
    private val connectivityObserver: ConnectivityObserver,
    private val rateLimiter: TranslationRateLimiter
) : OnlineTranslationProvider {

    override val engineId: String = "online-http"

    /**
     * The online pathway is not constrained by which language packs
     * happen to be downloaded on-device — it is the "broader-coverage"
     * pathway PRD §5.5/§3.6 describes ("support for the full breadth of
     * supported language pairs, including those not available in compact
     * offline model form"). [com.nimbuskey.ime.translation.core.TranslationCoordinator]
     * already rejects identical source/target pairs before any engine is
     * consulted, so this only needs to guard against blank codes here.
     */
    override fun supportsLanguagePair(sourceLanguageCode: String, targetLanguageCode: String): Boolean =
        sourceLanguageCode.isNotBlank() && targetLanguageCode.isNotBlank()

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        if (!connectivityObserver.isOnline.value) {
            return failure(
                request,
                TranslationError.NETWORK_UNAVAILABLE,
                "No internet connection is currently available."
            )
        }

        if (!rateLimiter.tryAcquire()) {
            return failure(
                request,
                TranslationError.RATE_LIMITED,
                "Online translation is temporarily throttled; please try again shortly."
            )
        }

        return try {
            val outcome = withTimeoutOrNull(HARD_TIMEOUT_MS) { attemptWithRetry(request) }
                ?: return failure(
                    request,
                    TranslationError.REQUEST_TIMEOUT,
                    "Online translation timed out after ${HARD_TIMEOUT_MS}ms."
                )
            outcome
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Exception) {
            Log.w(TAG, "Unexpected failure dispatching online translation (${unexpected::class.simpleName}).")
            failure(request, TranslationError.ENGINE_FAILURE, unexpected.message ?: "Unexpected online translation error.")
        }
    }

    /** Issues [request] against [translateApi], retrying at most once on
     * a transient (network/timeout) failure — SRS §6.11. Runs entirely
     * inside the [HARD_TIMEOUT_MS] budget applied by the caller, so a
     * retry cannot itself blow past the overall hard timeout.
     *
     * [dispatch]'s [DispatchOutcome] return (rather than a bare
     * [TranslationResult]) is a deliberate, local-only value — this
     * class is a [Singleton] whose [translate] can be invoked
     * concurrently by more than one coroutine (e.g. two field sessions
     * translating at once), so *why* an attempt failed must travel back
     * through a normal return value, never through shared mutable
     * instance state a concurrent call could stomp on mid-suspension. */
    private suspend fun attemptWithRetry(request: TranslationRequest): TranslationResult {
        val first = dispatch(request)
        if (first.result is TranslationResult.Success) return first.result

        val shouldRetry = first.failureKind == TranslateApiResult.Failure.Kind.NETWORK ||
            first.failureKind == TranslateApiResult.Failure.Kind.TIMEOUT

        if (!shouldRetry) return first.result

        Log.d(TAG, "Retrying online translation once after a transient failure (${first.failureKind}).")
        return dispatch(request).result
    }

    private data class DispatchOutcome(
        val result: TranslationResult,
        val failureKind: TranslateApiResult.Failure.Kind?
    )

    private suspend fun dispatch(request: TranslationRequest): DispatchOutcome {
        return when (
            val apiResult = translateApi.translate(
                sourceText = request.sourceText,
                sourceLanguageCode = request.sourceLanguageCode,
                targetLanguageCode = request.targetLanguageCode,
                sessionContextId = null
            )
        ) {
            is TranslateApiResult.Success -> DispatchOutcome(
                result = TranslationResult.Success(
                    request = request,
                    translatedText = apiResult.value.translatedText,
                    engineId = engineId
                ),
                failureKind = null
            )

            is TranslateApiResult.Failure -> {
                Log.w(TAG, "Online translation attempt failed: ${apiResult.kind} (${apiResult.code}).")
                val error = when (apiResult.kind) {
                    TranslateApiResult.Failure.Kind.TIMEOUT -> TranslationError.REQUEST_TIMEOUT
                    TranslateApiResult.Failure.Kind.NETWORK -> TranslationError.NETWORK_UNAVAILABLE
                    TranslateApiResult.Failure.Kind.SERVER,
                    TranslateApiResult.Failure.Kind.MALFORMED_RESPONSE -> TranslationError.ENGINE_FAILURE
                }
                DispatchOutcome(
                    result = failure(request, error, apiResult.message),
                    failureKind = apiResult.kind
                )
            }
        }
    }

    private fun failure(
        request: TranslationRequest,
        error: TranslationError,
        message: String
    ) = TranslationResult.Failure(request = request, error = error, message = message)

    private companion object {
        const val TAG = "NimbusKey"

        /** SRS §6.12 specifies 1200ms assuming a real self-hosted
         * MarianMT/CTranslate2 backend (SRS §4.2) is deployed. That
         * backend is not deployed yet (see translator.ts's
         * MarianMTProvider stub) — the only live path today is the
         * MyMemoryProvider stopgap, which adds a cold Supabase Edge
         * Function invocation plus a real external HTTP round-trip on
         * top of translation itself. 1200ms (with one retry, i.e.
         * ~600ms/attempt) is not achievable for that chain and was
         * causing every online request to fail closed. Widened to a
         * budget the current stopgap chain can actually complete
         * within; revert to 1200ms once a real low-latency MarianMT
         * backend replaces MyMemoryProvider.
         */
        const val HARD_TIMEOUT_MS = 10000L
    }
}
