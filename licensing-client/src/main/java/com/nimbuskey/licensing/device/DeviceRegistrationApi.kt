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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Thin, testable wrapper over the `licensing` Edge Function's
 * `POST /devices/register` endpoint (SRS §12.2, §9.4 step 1). Follows the
 * same "return a result, never let a raw exception escape" discipline as
 * `ime-service`'s `LanguagePackApi` (SRS §17.3).
 *
 * `organizationId` is sent on every call because the deployed Edge
 * Function requires it (flagged deviation from SRS §12.2's literal
 * request shape — see `supabase/functions/licensing/register.ts`'s own
 * header comment). It is read from [BuildConfig.ORGANIZATION_ID], which
 * is set from `NIMBUSKEY_ORGANIZATION_ID` in `gradle.properties`, exactly
 * like [BuildConfig.SUPABASE_FUNCTIONS_BASE_URL] and
 * [BuildConfig.SUPABASE_ANON_KEY] already are — confirmed against the
 * live `organizations`/`admin_users` tables before being set to a real
 * value, not guessed.
 */
@Singleton
internal class DeviceRegistrationApi @Inject constructor(
    @LicensingHttpClient private val okHttpClient: OkHttpClient
) {

    private val baseUrl: String =
        BuildConfig.SUPABASE_FUNCTIONS_BASE_URL.trimEnd('/') + "/licensing/devices/register"

    private val json = Json { ignoreUnknownKeys = true }

    /** `POST /licensing/devices/register` (SRS §12.2). */
    suspend fun register(
        deviceModel: String?,
        osVersion: String?,
        appVersion: String?
    ): DeviceRegistrationApiResult<RegisterResponseDto> = withContext(Dispatchers.IO) {
        try {
            val requestDto = RegisterRequestDto(
                deviceModel = deviceModel,
                osVersion = osVersion,
                appVersion = appVersion,
                organizationId = BuildConfig.ORGANIZATION_ID
            )
            val requestBody = json.encodeToString(RegisterRequestDto.serializer(), requestDto)
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(baseUrl)
                .post(requestBody)
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                .addHeader("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()

                // TEMPORARY diagnostic (remove once the 404 is confirmed
                // resolved): logs the raw HTTP status and body verbatim,
                // before any DTO parsing, so we can see whether a failure
                // response is this function's own JSON error envelope
                // (app-level) or something else entirely (platform-level
                // — e.g. Supabase's function-not-found response).
                android.util.Log.d(
                    "DeviceRegistrationApi",
                    "RAW response: url=$baseUrl httpCode=${response.code} body=$bodyString"
                )

                if (!response.isSuccessful) {
                    val errorCode = parseErrorCode(bodyString) ?: "SERVER_ERROR"
                    val errorMessage = parseErrorMessage(bodyString)
                        ?: "Request to $baseUrl failed with HTTP ${response.code}."

                    return@withContext DeviceRegistrationApiResult.Failure(
                        code = errorCode,
                        message = errorMessage,
                        httpCode = response.code
                    )
                }

                DeviceRegistrationApiResult.Success(
                    json.decodeFromString(RegisterResponseDto.serializer(), bodyString)
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (io: IOException) {
            DeviceRegistrationApiResult.Failure(
                code = "NETWORK_ERROR",
                message = io.message ?: "Network error calling $baseUrl."
            )
        } catch (unexpected: Exception) {
            DeviceRegistrationApiResult.Failure(
                code = "MALFORMED_RESPONSE",
                message = unexpected.message ?: "Could not parse response from $baseUrl."
            )
        }
    }

    private fun parseErrorCode(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.code }.getOrNull()

    private fun parseErrorMessage(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.message }.getOrNull()
}
