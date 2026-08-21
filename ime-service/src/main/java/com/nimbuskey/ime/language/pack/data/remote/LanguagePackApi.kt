package com.nimbuskey.ime.language.pack.data.remote

import android.util.Log
import com.nimbuskey.ime.BuildConfig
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
 * Thin, testable wrapper over the `language-packs` Edge Function's two
 * endpoints (SRS §12.4). Deliberately returns [LanguagePackApiResult]
 * rather than throwing, and never lets a raw [Exception] escape to
 * [com.nimbuskey.ime.language.pack.LanguagePackManager] — the same
 * "no raw exception... rendered" discipline
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator] already
 * applies one layer over in the translation pipeline (SRS §17.3).
 *
 * TODO(Phase 5 — Licensing): once device-scoped Supabase Authentication
 * tokens exist, attach `Authorization: Bearer <token>` to every request
 * here (SRS §12.4 Auth requirement) — see the Edge Function's own TODO
 * for the server side of this change. No request signature in this class
 * needs to change; only [buildRequest] gains a header.
 */
@Singleton
class LanguagePackApi @Inject constructor(
    private val okHttpClient: OkHttpClient
) {

    private val baseUrl: String = BuildConfig.SUPABASE_FUNCTIONS_BASE_URL.trimEnd('/') + "/language-packs"

    private val json = Json { ignoreUnknownKeys = true }

    /** `GET /language-packs` (SRS §12.4). */
    suspend fun listPacks(): LanguagePackApiResult<List<LanguagePackDto>> =
        execute(baseUrl) { body ->
            json.decodeFromString(LanguagePackListResponseDto.serializer(), body).packs
        }

    /** `GET /language-packs/{id}/download` (SRS §12.4). [packId] is the
     * server-issued [LanguagePackDto.id]. Only valid when
     * [LanguagePackDto.isMultipart] is `false` — see [listFiles] for the
     * multipart equivalent (Phase D). */
    suspend fun getDownloadUrl(packId: String): LanguagePackApiResult<LanguagePackDownloadResponseDto> =
        execute("$baseUrl/$packId/download") { body ->
            json.decodeFromString(LanguagePackDownloadResponseDto.serializer(), body)
        }

    /** `GET /language-packs/{id}/files` (Phase D). Lists every downloadable
     * part for a multipart pack ([LanguagePackDto.isMultipart] `true`) —
     * one or more `MODEL` parts (in reassembly order) plus one or more
     * `TOKENIZER` parts. */
    suspend fun listFiles(packId: String): LanguagePackApiResult<List<LanguagePackFileDto>> =
        execute("$baseUrl/$packId/files") { body ->
            json.decodeFromString(LanguagePackFilesResponseDto.serializer(), body).files
        }

    /** `GET /language-packs/{id}/files/{role}/{partIndex}/download`
     * (Phase D). Mirrors [getDownloadUrl] but for a single part of a
     * multipart pack, identified by [role] (`"MODEL"`/`"TOKENIZER"`) and
     * [partIndex] (0-based). A fresh signed URL is requested per part per
     * worker run, matching [getDownloadUrl]'s own "signed URLs expire,
     * fetch fresh" rationale. */
    suspend fun getFileDownloadUrl(
        packId: String,
        role: String,
        partIndex: Int
    ): LanguagePackApiResult<LanguagePackDownloadResponseDto> =
        execute("$baseUrl/$packId/files/$role/$partIndex/download") { body ->
            json.decodeFromString(LanguagePackDownloadResponseDto.serializer(), body)
        }

    private suspend fun <T> execute(
        url: String,
        decode: (String) -> T
    ): LanguagePackApiResult<T> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .get()
                // Phase 4.8.6 fix: use the real Anon Key from BuildConfig
                // (supplied via gradle.properties) for production auth.
                .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY) 
                .addHeader("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    val errorCode = parseErrorCode(bodyString) ?: "SERVER_ERROR"
                    val errorMessage = parseErrorMessage(bodyString)
                        ?: "Request to $url failed with HTTP ${response.code}."
                    
                    Log.w("LanguagePackApi", "Request failed: URL=$url, Code=$errorCode, HTTP=${response.code}, Message=$errorMessage")

                    return@withContext LanguagePackApiResult.Failure(
                        code = errorCode,
                        message = errorMessage,
                        httpCode = response.code
                    )
                }

                LanguagePackApiResult.Success(decode(bodyString))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (io: IOException) {
            LanguagePackApiResult.Failure(
                code = "NETWORK_ERROR",
                message = io.message ?: "Network error calling $url."
            )
        } catch (unexpected: Exception) {
            LanguagePackApiResult.Failure(
                code = "MALFORMED_RESPONSE",
                message = unexpected.message ?: "Could not parse response from $url."
            )
        }
    }

    private fun parseErrorCode(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.code }.getOrNull()

    private fun parseErrorMessage(body: String): String? =
        runCatching { json.decodeFromString(ErrorEnvelopeDto.serializer(), body).error.message }.getOrNull()
}
