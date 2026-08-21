package com.nimbuskey.ime.translation.online

import com.nimbuskey.ime.translation.online.di.TranslationHttpClient
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Thin, testable wrapper over the `translate` Supabase Edge Function's
 * `POST /v1/translate` endpoint (SRS §12.3) — the online-translation
 * counterpart to [com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi].
 *
 * Two deliberate differences from that class, both because this call
 * sits on the interactive translation-latency path (SRS §6.12) rather
 * than a bulk-transfer path:
 *  - Uses [TranslationHttpClient] (short, translation-sized timeouts) —
 *    never the [LanguagePackModule][com.nimbuskey.ime.language.pack.di.LanguagePackModule]-provided
 *    client, whose own doc explicitly calls out that its generous
 *    bulk-download timeouts are "unlike SRS §6.12's online translation
 *    timeouts, which intentionally stay far tighter."
 *  - Issues the call via [OkHttpClient.newCall] + [Call.enqueue] wrapped
 *    in [suspendCancellableCoroutine], with [okhttp3.Call.cancel] wired
 *    into [kotlinx.coroutines.CancellableContinuation.invokeOnCancellation],
 *    rather than a blocking `execute()` — this call must actually stop
 *    the in-flight HTTP request when the coroutine driving it is
 *    cancelled (Implementation Goals: "Cancellation support"; SRS §6.3
 *    "single-flight per field session: if a new request is triggered
 *    before the prior one resolves, the prior request is cancelled").
 *
 * Never lets a raw [Exception] escape to [HttpOnlineTranslationProvider]
 * — every outcome resolves to a [TranslateApiResult] (SRS §17.3).
 */
@Singleton
class TranslateApi @Inject constructor(
    @TranslationHttpClient private val okHttpClient: OkHttpClient,
    private val credentialStore: OnlineTranslationCredentialStore
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** `POST /v1/translate` (SRS §12.3). Returns a [TranslateApiResult]
     * rather than throwing; propagates [kotlinx.coroutines.CancellationException]
     * so a cancelled caller is not handed a spurious failure result. */
    suspend fun translate(
        sourceText: String,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        sessionContextId: String?
    ): TranslateApiResult {
        val config = credentialStore.config.value
        val requestBody = json.encodeToString(
            TranslateRequestDto.serializer(),
            TranslateRequestDto(
                sourceText = sourceText,
                sourceLang = sourceLanguageCode,
                targetLang = targetLanguageCode,
                sessionContextId = sessionContextId
            )
        )

        val requestBuilder = Request.Builder()
            .url(config.baseUrl.trimEnd('/') + "/translate")
            .post(requestBody.toRequestBody(jsonMediaType))

        // Phase 5 (Licensing) will attach a device-scoped Supabase
        // Authentication bearer token here instead — matching
        // LanguagePackApi's own "TODO(Phase 5 — Licensing)" note. Until
        // then, an explicitly-configured commercial/self-hosted API key
        // (Phase 4.5 secure configuration point) is attached when present;
        // the default Nimbus backend config carries none, since that
        // Edge Function does not require a client-supplied key yet.
        config.apiKey?.let { key ->
            requestBuilder.addHeader(config.apiKeyHeaderName, config.apiKeyPrefix + key)
        }

        val call = okHttpClient.newCall(requestBuilder.build())

        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }

            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isCancelled) return
                    val result = if (call.isCanceled()) {
                        // Timeout/cancellation surfaces as an IOException
                        // from OkHttp too; the caller's own withTimeout
                        // wrapper is what actually distinguishes "timed
                        // out" from "coroutine cancelled" — here we only
                        // need a safe default, since a genuinely
                        // cancelled continuation never observes this.
                        TranslateApiResult.Failure(
                            kind = TranslateApiResult.Failure.Kind.TIMEOUT,
                            code = "TIMEOUT",
                            message = "Request cancelled or timed out."
                        )
                    } else {
                        TranslateApiResult.Failure(
                            kind = TranslateApiResult.Failure.Kind.NETWORK,
                            code = "NETWORK_ERROR",
                            message = e.message ?: "Network error calling ${call.request().url}."
                        )
                    }
                    continuation.resume(result)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isCancelled) {
                        response.close()
                        return
                    }
                    continuation.resume(parseResponse(response))
                }
            })
        }
    }

    private fun parseResponse(response: Response): TranslateApiResult = response.use {
        val bodyString = response.body?.string().orEmpty()

        if (!response.isSuccessful) {
            return TranslateApiResult.Failure(
                kind = TranslateApiResult.Failure.Kind.SERVER,
                code = parseErrorCode(bodyString) ?: "SERVER_ERROR",
                message = parseErrorMessage(bodyString)
                    ?: "Translate request failed with HTTP ${response.code}."
            )
        }

        return runCatching {
            json.decodeFromString(TranslateResponseDto.serializer(), bodyString)
        }.fold(
            onSuccess = { dto -> TranslateApiResult.Success(dto) },
            onFailure = { error ->
                TranslateApiResult.Failure(
                    kind = TranslateApiResult.Failure.Kind.MALFORMED_RESPONSE,
                    code = "MALFORMED_RESPONSE",
                    message = error.message ?: "Could not parse translate response."
                )
            }
        )
    }

    private fun parseErrorCode(body: String): String? =
        runCatching { json.decodeFromString(TranslateErrorEnvelopeDto.serializer(), body).error.code }
            .getOrNull()

    private fun parseErrorMessage(body: String): String? =
        runCatching { json.decodeFromString(TranslateErrorEnvelopeDto.serializer(), body).error.message }
            .getOrNull()
}
