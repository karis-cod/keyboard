package com.nimbuskey.licensing.device

import com.nimbuskey.licensing.BuildConfig
import com.nimbuskey.licensing.device.di.LicensingHttpClient
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Thin, testable wrapper over the `licensing` Edge Function's
 * `GET /devices/{deviceId}/status` endpoint (SRS §12.2, §9.6, §9.10).
 * Same "return a result, never let a raw exception escape" discipline as
 * [DeviceRegistrationApi]. Reuses the same
 * [LicensingHttpClient]-qualified [OkHttpClient] [DeviceRegistrationApi]
 * uses — not a second provider — since both are calls to the same
 * `licensing` Edge Function with the same timeout characteristics; adding
 * another unqualified/differently-qualified provider here is exactly what
 * caused this session's `Dagger/DuplicateBindings` error.
 *
 * `sessionToken` is nullable and, when `null`, simply omits the
 * `Authorization` header. `status.ts` requires a device-scoped bearer
 * token issued by `/redeem` (SRS §8.3) — which nothing in this codebase
 * issues yet, since no `/redeem` call has ever been made (a device that
 * has only completed registration is still `PENDING`, no Approval Code
 * redeemed). Calling this before redemption is therefore *expected* to
 * return a genuine `401 UNAUTHENTICATED` from the server — not a crash,
 * not a 404 — and that response is itself the correct, verifiable proof
 * this endpoint is wired correctly, the same "real HTTP evidence over
 * assumption" standard used to confirm the `/register` 404 fix earlier
 * this session.
 */
@Singleton
internal class DeviceStatusApi @Inject constructor(
    @LicensingHttpClient private val okHttpClient: OkHttpClient
) {

    private val json = Json { ignoreUnknownKeys = true }

    /** `GET /licensing/devices/{deviceId}/status` (SRS §12.2). */
    suspend fun checkStatus(
        deviceId: String,
        sessionToken: String?
    ): DeviceStatusApiResult<StatusResponseDto> = withContext(Dispatchers.IO) {
        val url = BuildConfig.SUPABASE_FUNCTIONS_BASE_URL.trimEnd('/') +
            "/licensing/devices/$deviceId/status"

        try {
            val requestBuilder = Request.Builder()
                .url(url)
                .get()
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)

            if (sessionToken != null) {
                requestBuilder.addHeader("Authorization", "Bearer $sessionToken")
            }

            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()

                // Same temporary raw-response diagnostic as
                // DeviceRegistrationApi, for the same reason: shows
                // exactly what the server returned, before any DTO
                // parsing, rather than trusting an assumption about it.
                // Remove once this endpoint's wiring is confirmed stable.
                android.util.Log.d(
                    "DeviceStatusApi",
                    "RAW response: url=$url httpCode=${response.code} body=$bodyString"
                )

                if (!response.isSuccessful) {
                    val errorCode = parseErrorCode(bodyString) ?: "SERVER_ERROR"
                    val errorMessage = parseErrorMessage(bodyString)
                        ?: "Request to $url failed with HTTP ${response.code}."

                    return@withContext DeviceStatusApiResult.Failure(
                        code = errorCode,
                        message = errorMessage,
                        httpCode = response.code
                    )
                }

                DeviceStatusApiResult.Success(
                    json.decodeFromString(StatusResponseDto.serializer(), bodyString)
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (io: IOException) {
            DeviceStatusApiResult.Failure(
                code = "NETWORK_ERROR",
                message = io.message ?: "Network error calling $url."
            )
        } catch (unexpected: Exception) {
            DeviceStatusApiResult.Failure(
                code = "MALFORMED_RESPONSE",
                message = unexpected.message ?: "Could not parse response from $url."
            )
        }
    }

    // Reuses DeviceRegistrationApiModels.kt's ErrorEnvelopeDto/ErrorBodyDto
    // (same file's uniform error envelope, SRS §12.1) rather than
    // redeclaring an identical pair here — both types are already
    // `internal`, so they're visible within this module/package as-is.
    private fun parseErrorCode(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.code }.getOrNull()

    private fun parseErrorMessage(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.message }.getOrNull()
}
