package com.nimbuskey.ime.language.pack.work

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import com.nimbuskey.ime.language.pack.LanguagePackError
import com.nimbuskey.ime.language.pack.data.LanguagePackDao
import com.nimbuskey.ime.language.pack.data.LanguagePackEntity
import com.nimbuskey.ime.language.pack.data.LanguagePackStateKind
import com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi
import com.nimbuskey.ime.language.pack.data.remote.LanguagePackApiResult
import com.nimbuskey.ime.language.pack.storage.LanguagePackManifest
import com.nimbuskey.ime.language.pack.storage.LanguagePackStorage
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads, resumes, and installs a single language pack (SRS §7.3
 * Language Pack Download). One [LanguagePackDownloadWorker] run == one
 * attempt for one pack id, identified by [KEY_PACK_ID] in [getInputData];
 * [com.nimbuskey.ime.language.pack.LanguagePackManager] enqueues this as
 * unique work keyed by pack id (see that class for the pause/resume/
 * cancel contract this worker assumes).
 */
@HiltWorker
class LanguagePackDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val languagePackApi: LanguagePackApi,
    private val storage: LanguagePackStorage,
    private val dao: LanguagePackDao,
    private val okHttpClient: OkHttpClient
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val packId = inputData.getString(KEY_PACK_ID)
            ?: return Result.failure(failureData(LanguagePackError.PACK_NOT_FOUND, "Missing packId input."))

        val entity = dao.getById(packId)
            ?: return Result.failure(failureData(LanguagePackError.PACK_NOT_FOUND, "Unknown pack id: $packId"))

        val pairKey = "${entity.sourceLanguageCode}-${entity.targetLanguageCode}"

        if (storage.availableStorageBytes() < entity.sizeBytes + STORAGE_SAFETY_MARGIN_BYTES) {
            markFailed(entity, LanguagePackError.STORAGE_LOW, "Not enough storage to download this language pack.")
            return Result.failure(failureData(LanguagePackError.STORAGE_LOW, "Insufficient storage."))
        }

        if (entity.isMultipart) {
            return downloadAndInstallMultipart(packId = packId, pairKey = pairKey, entity = entity)
        }

        return try {
            val downloadUrl = when (val result = languagePackApi.getDownloadUrl(packId)) {
                is LanguagePackApiResult.Success -> result.value.downloadUrl
                is LanguagePackApiResult.Failure -> {
                    return resolveResult(
                        stage = "Metadata Lookup",
                        entity = entity,
                        apiFailure = result,
                        url = "GET /download"
                    )
                }
            }

            try {
                downloadToTempFile(pairKey = pairKey, url = downloadUrl, entity = entity)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return resolveResult(
                    stage = "Download",
                    entity = entity,
                    exception = e,
                    url = downloadUrl
                )
            }

            val tempFile = storage.tempDownloadFile(pairKey)
            markVerifying(entity)

            val actualChecksum = storage.sha256Of(tempFile)
            if (!actualChecksum.equals(entity.checksumSha256, ignoreCase = true)) {
                tempFile.delete()
                return resolveResult(
                    stage = "Checksum",
                    entity = entity,
                    apiFailure = LanguagePackApiResult.Failure(
                        code = "CHECKSUM_MISMATCH",
                        message = "Expected ${entity.checksumSha256}, got $actualChecksum"
                    )
                )
            }

            try {
                storage.installBundle(
                    pairKey = pairKey,
                    bundleFile = tempFile,
                    manifest = LanguagePackManifest(
                        packVersion = entity.packVersion,
                        sourceLang = entity.sourceLanguageCode,
                        targetLang = entity.targetLanguageCode,
                        modelChecksum = entity.checksumSha256,
                        minAppVersion = MIN_APP_VERSION_PLACEHOLDER,
                        tokenizerType = entity.tokenizerType
                    )
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return resolveResult(
                    stage = "Install",
                    entity = entity,
                    exception = e
                )
            }

            markDownloaded(entity, pairKey)
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Exception) {
            return resolveResult(
                stage = "Unexpected",
                entity = entity,
                exception = unexpected
            )
        }
    }

    private suspend fun downloadToTempFile(pairKey: String, url: String, entity: LanguagePackEntity) {
        val tempFile = storage.tempDownloadFile(pairKey)
        val startOffset = if (tempFile.exists()) tempFile.length() else 0L

        val request = Request.Builder()
            .url(url)
            .apply { if (startOffset > 0) addHeader("Range", "bytes=$startOffset-") }
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Download request failed with HTTP ${response.code}.")
            }

            val body = response.body ?: throw IllegalStateException("Empty download response body.")
            val resumed = response.code == 206
            val writeOffset = if (resumed) startOffset else 0L
            if (!resumed && tempFile.exists()) tempFile.delete()

            RandomAccessFile(tempFile, "rw").use { output ->
                output.seek(writeOffset)
                body.byteStream().use { input ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    var totalWritten = writeOffset
                    var lastProgressUpdateMs = System.currentTimeMillis()
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        totalWritten += read

                        val now = System.currentTimeMillis()
                        if (now - lastProgressUpdateMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                            lastProgressUpdateMs = now
                            updateProgress(entity, totalWritten)
                        }
                    }
                    updateProgress(entity, totalWritten)
                }
            }
        }
    }

    private suspend fun downloadAndInstallMultipart(
        packId: String,
        pairKey: String,
        entity: LanguagePackEntity
    ): Result {
        return try {
            val files = when (val result = languagePackApi.listFiles(packId)) {
                is LanguagePackApiResult.Success -> result.value
                is LanguagePackApiResult.Failure -> {
                    return resolveResult(
                        stage = "Multipart Metadata Lookup",
                        entity = entity,
                        apiFailure = result,
                        url = "GET /files"
                    )
                }
            }

            val modelParts = files.filter { it.role == "MODEL" }.sortedBy { it.partIndex }
            val tokenizerParts = files.filter { it.role == "TOKENIZER" }.sortedBy { it.partIndex }

            if (modelParts.isEmpty() || tokenizerParts.isEmpty()) {
                return resolveResult(
                    stage = "Multipart Content Check",
                    entity = entity,
                    apiFailure = LanguagePackApiResult.Failure(
                        code = "EMPTY_CATALOGUE",
                        message = "Multipart pack has no downloadable parts."
                    )
                )
            }

            val orderedParts = modelParts + tokenizerParts
            val totalPartsBytes = orderedParts.sumOf { it.sizeBytes }
            var completedBytes = 0L

            for (part in orderedParts) {
                val downloadUrl = when (
                    val result = languagePackApi.getFileDownloadUrl(packId, part.role, part.partIndex)
                ) {
                    is LanguagePackApiResult.Success -> result.value.downloadUrl
                    is LanguagePackApiResult.Failure -> {
                        return resolveResult(
                            stage = "Part Download URL Lookup",
                            entity = entity,
                            apiFailure = result,
                            url = "GET /files/${part.role}/${part.partIndex}/download"
                        )
                    }
                }

                val tempFile = storage.tempPartFile(pairKey, part.role, part.partIndex)
                val bytesCompletedBeforeThisPart = completedBytes

                try {
                    downloadPartToTempFile(
                        tempFile = tempFile,
                        url = downloadUrl,
                        entity = entity,
                        totalBytes = totalPartsBytes,
                        bytesCompletedBeforeThisPart = bytesCompletedBeforeThisPart,
                        expectedPartBytes = part.sizeBytes
                    )
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return resolveResult(
                        stage = "Part Download",
                        entity = entity,
                        exception = e,
                        url = downloadUrl
                    )
                }

                val actualChecksum = storage.sha256Of(tempFile)
                if (!actualChecksum.equals(part.checksumSha256, ignoreCase = true)) {
                    tempFile.delete()
                    return resolveResult(
                        stage = "Part Checksum",
                        entity = entity,
                        apiFailure = LanguagePackApiResult.Failure(
                            code = "CHECKSUM_MISMATCH",
                            message = "Part ${part.role}#${part.partIndex} failed verification."
                        )
                    )
                }

                completedBytes += part.sizeBytes
            }

            markVerifying(entity)

            try {
                storage.installMultipart(
                    pairKey = pairKey,
                    orderedModelParts = modelParts.map { storage.tempPartFile(pairKey, it.role, it.partIndex) },
                    orderedTokenizerParts = tokenizerParts.map { storage.tempPartFile(pairKey, it.role, it.partIndex) },
                    manifest = LanguagePackManifest(
                        packVersion = entity.packVersion,
                        sourceLang = entity.sourceLanguageCode,
                        targetLang = entity.targetLanguageCode,
                        modelChecksum = entity.checksumSha256,
                        minAppVersion = MIN_APP_VERSION_PLACEHOLDER,
                        tokenizerType = entity.tokenizerType
                    )
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return resolveResult(
                    stage = "Multipart Install",
                    entity = entity,
                    exception = e
                )
            }

            val reassembledChecksum = storage.sha256Of(storage.modelFile(pairKey))
            if (!reassembledChecksum.equals(entity.checksumSha256, ignoreCase = true)) {
                storage.deletePack(pairKey)
                return resolveResult(
                    stage = "Whole-File Checksum",
                    entity = entity,
                    apiFailure = LanguagePackApiResult.Failure(
                        code = "CHECKSUM_MISMATCH",
                        message = "Reassembled model failed whole-file verification."
                    )
                )
            }

            markDownloaded(entity, pairKey)
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Exception) {
            return resolveResult(
                stage = "Multipart Unexpected",
                entity = entity,
                exception = unexpected
            )
        }
    }

    private suspend fun downloadPartToTempFile(
        tempFile: java.io.File,
        url: String,
        entity: LanguagePackEntity,
        totalBytes: Long,
        bytesCompletedBeforeThisPart: Long,
        expectedPartBytes: Long,
        alreadyRetriedStalePartial: Boolean = false
    ) {
        // Bug fix (HTTP 416 "Range Not Satisfiable" hard-failing the whole
        // download): a leftover partial part file — most commonly left
        // behind when the OS kills the app mid-download (aggressive OEM
        // background-app management, e.g. TECNO/HiOS) — is not guaranteed
        // to still be a valid prefix of the *current* server file. If it's
        // already >= the server-reported part size, resuming from its
        // length asks the server for bytes past the end of the file, which
        // is correctly rejected with 416. Previously that exception simply
        // failed the download outright, and — because the stale file was
        // never removed — every subsequent re-download attempt hit the
        // exact same 416 again. Discarding a partial that's already at (or
        // past) the expected size before even making the request fixes the
        // common case without a network round-trip.
        if (tempFile.exists() && expectedPartBytes > 0 && tempFile.length() >= expectedPartBytes) {
            Log.w("LanguagePackWorker", "Discarding stale partial (${tempFile.length()}B >= expected ${expectedPartBytes}B) for ${tempFile.name}")
            tempFile.delete()
        }

        val startOffset = if (tempFile.exists()) tempFile.length() else 0L

        val request = Request.Builder()
            .url(url)
            .apply { if (startOffset > 0) addHeader("Range", "bytes=$startOffset-") }
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // Defense in depth: even with the size check above, a 416
                // can still occur (e.g. stale/incorrect catalogue metadata
                // for expectedPartBytes). Recover once by discarding
                // whatever's on disk for this part and restarting it from
                // scratch, rather than failing the whole multipart
                // download over a single stale leftover file.
                if (response.code == 416 && !alreadyRetriedStalePartial) {
                    Log.w("LanguagePackWorker", "Got 416 for ${tempFile.name} despite pre-check; discarding and retrying from offset 0")
                    tempFile.delete()
                    return downloadPartToTempFile(
                        tempFile = tempFile,
                        url = url,
                        entity = entity,
                        totalBytes = totalBytes,
                        bytesCompletedBeforeThisPart = bytesCompletedBeforeThisPart,
                        expectedPartBytes = expectedPartBytes,
                        alreadyRetriedStalePartial = true
                    )
                }
                throw IllegalStateException("Part download request failed with HTTP ${response.code}.")
            }

            val body = response.body ?: throw IllegalStateException("Empty part download response body.")
            val resumed = response.code == 206
            val writeOffset = if (resumed) startOffset else 0L
            if (!resumed && tempFile.exists()) tempFile.delete()

            RandomAccessFile(tempFile, "rw").use { output ->
                output.seek(writeOffset)
                body.byteStream().use { input ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    var totalWrittenInPart = writeOffset
                    var lastProgressUpdateMs = System.currentTimeMillis()
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        totalWrittenInPart += read

                        val now = System.currentTimeMillis()
                        if (now - lastProgressUpdateMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                            lastProgressUpdateMs = now
                            updateMultipartProgress(entity, bytesCompletedBeforeThisPart + totalWrittenInPart, totalBytes)
                        }
                    }
                    updateMultipartProgress(entity, bytesCompletedBeforeThisPart + totalWrittenInPart, totalBytes)
                }
            }
        }
    }

    private suspend fun resolveResult(
        stage: String,
        entity: LanguagePackEntity,
        apiFailure: LanguagePackApiResult.Failure? = null,
        exception: Throwable? = null,
        url: String? = null
    ): Result {
        val httpCode = apiFailure?.httpCode
        val errorCode = apiFailure?.code ?: (exception?.let { "EXCEPTION" } ?: "UNKNOWN")
        val message = apiFailure?.message ?: (exception?.message ?: "No message")
        val exceptionType = exception?.let { it::class.java.simpleName } ?: "None"
        val stackTrace = exception?.stackTraceToString() ?: "None"

        Log.e("LanguagePackWorker", """
            Download Failure [Stage: $stage]:
            - Pack: ${entity.sourceLanguageCode}->${entity.targetLanguageCode}
            - URL: $url
            - HTTP Code: $httpCode
            - Error Code: $errorCode
            - Message: $message
            - Exception Type: $exceptionType
            - Stack Trace: $stackTrace
        """.trimIndent())

        // Rule: Retry ONLY for timeout, connection lost, temporary network failure.
        val isTransient = when {
            exception is SocketTimeoutException -> true
            exception is ConnectException -> true
            exception is UnknownHostException -> true
            exception is IOException && exception !is java.io.FileNotFoundException -> true 
            apiFailure?.code == "NETWORK_ERROR" -> true
            else -> false
        }

        return if (isTransient) {
            Result.retry()
        } else {
            val error = when {
                httpCode == 404 -> LanguagePackError.PACK_NOT_FOUND
                httpCode == 401 || httpCode == 403 -> LanguagePackError.SERVER_ERROR
                errorCode == "CHECKSUM_MISMATCH" -> LanguagePackError.CHECKSUM_MISMATCH
                exception is IOException -> LanguagePackError.IO_ERROR
                else -> LanguagePackError.NETWORK_ERROR
            }
            markFailed(entity, error, message)
            Result.failure(failureData(error, message))
        }
    }

    private suspend fun updateMultipartProgress(entity: LanguagePackEntity, bytesDownloaded: Long, totalPartsBytes: Long) {
        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.DOWNLOADING,
                bytesDownloaded = bytesDownloaded,
                sizeBytes = if (totalPartsBytes > 0) totalPartsBytes else entity.sizeBytes,
                errorCode = null,
                errorMessage = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun updateProgress(entity: LanguagePackEntity, bytesDownloaded: Long) {
        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.DOWNLOADING,
                bytesDownloaded = bytesDownloaded,
                errorCode = null,
                errorMessage = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun markVerifying(entity: LanguagePackEntity) {
        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.VERIFYING,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun markDownloaded(entity: LanguagePackEntity, pairKey: String) {
        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.DOWNLOADED,
                bytesDownloaded = entity.sizeBytes,
                errorCode = null,
                errorMessage = null,
                localModelPath = storage.modelFile(pairKey).absolutePath,
                localTokenizerPath = storage.tokenizerFile(pairKey).absolutePath,
                downloadedAtEpochMs = System.currentTimeMillis(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun markFailed(entity: LanguagePackEntity, error: LanguagePackError, message: String) {
        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.FAILED,
                errorCode = error.name,
                errorMessage = message,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun failureData(error: LanguagePackError, message: String) =
        Data.Builder()
            .putString(KEY_ERROR_CODE, error.name)
            .putString(KEY_ERROR_MESSAGE, message)
            .build()

    companion object {
        const val KEY_PACK_ID = "pack_id"
        const val KEY_ERROR_CODE = "error_code"
        const val KEY_ERROR_MESSAGE = "error_message"

        private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_UPDATE_INTERVAL_MS = 300L

        private const val STORAGE_SAFETY_MARGIN_BYTES = 100L * 1024 * 1024

        private const val MIN_APP_VERSION_PLACEHOLDER = "0.0.1-phase3b"
    }
}
