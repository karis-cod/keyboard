package com.nimbuskey.ime.language.pack.data

import com.nimbuskey.ime.language.pack.LanguagePack
import com.nimbuskey.ime.language.pack.LanguagePackDownloadState
import com.nimbuskey.ime.language.pack.LanguagePackError

/**
 * Converts between [LanguagePackEntity] (Room's flattened row shape) and
 * the domain-facing [LanguagePack] / [LanguagePackDownloadState] sealed
 * hierarchy (see [LanguagePackEntity]'s own doc for why this split
 * exists).
 */
internal object LanguagePackEntityMapper {

    fun toDomain(entity: LanguagePackEntity): LanguagePack = LanguagePack(
        id = entity.id,
        sourceLanguageCode = entity.sourceLanguageCode,
        targetLanguageCode = entity.targetLanguageCode,
        packVersion = entity.packVersion,
        sizeBytes = entity.sizeBytes,
        checksumSha256 = entity.checksumSha256,
        downloadState = toDownloadState(entity),
        localModelPath = entity.localModelPath,
        localTokenizerPath = entity.localTokenizerPath,
        isMultipart = entity.isMultipart
    )

    private fun toDownloadState(entity: LanguagePackEntity): LanguagePackDownloadState =
        when (entity.downloadStateKind) {
            LanguagePackStateKind.NOT_DOWNLOADED -> LanguagePackDownloadState.NotDownloaded
            LanguagePackStateKind.QUEUED -> LanguagePackDownloadState.Queued
            LanguagePackStateKind.DOWNLOADING -> LanguagePackDownloadState.Downloading(
                bytesDownloaded = entity.bytesDownloaded,
                totalBytes = entity.sizeBytes
            )

            LanguagePackStateKind.PAUSED -> LanguagePackDownloadState.Paused(
                bytesDownloaded = entity.bytesDownloaded,
                totalBytes = entity.sizeBytes
            )

            LanguagePackStateKind.VERIFYING -> LanguagePackDownloadState.Verifying
            LanguagePackStateKind.DOWNLOADED -> LanguagePackDownloadState.Downloaded
            LanguagePackStateKind.FAILED -> LanguagePackDownloadState.Failed(
                error = entity.errorCode?.let(::runCatchingEnumValueOf)
                    ?: LanguagePackError.IO_ERROR,
                message = entity.errorMessage ?: "Unknown error."
            )

            LanguagePackStateKind.INVALID -> LanguagePackDownloadState.Invalid
            // A row written by a future app version with a state kind this
            // build doesn't recognize degrades to NotDownloaded rather than
            // crashing (SRS §12.7 forward-compatibility spirit, applied to
            // local storage).
            else -> LanguagePackDownloadState.NotDownloaded
        }

    private fun runCatchingEnumValueOf(name: String): LanguagePackError? =
        runCatching { LanguagePackError.valueOf(name) }.getOrNull()

    /**
     * Builds the entity row for [pack], preserving [existing]'s
     * [LanguagePackEntity.localModelPath]/[LanguagePackEntity.localTokenizerPath]/
     * [LanguagePackEntity.downloadedAtEpochMs] when the new [pack.downloadState]
     * doesn't itself carry replacement values for them (those three fields
     * are set explicitly by
     * [com.nimbuskey.ime.language.pack.LanguagePackManager] on a successful
     * verify, not derived from [LanguagePackDownloadState] alone).
     */
    fun toEntity(
        pack: LanguagePack,
        existing: LanguagePackEntity?,
        clock: () -> Long,
        localModelPath: String? = existing?.localModelPath,
        localTokenizerPath: String? = existing?.localTokenizerPath
    ): LanguagePackEntity {
        val (kind, bytesDownloaded, errorCode, errorMessage) = when (val state = pack.downloadState) {
            LanguagePackDownloadState.NotDownloaded ->
                StateColumns(LanguagePackStateKind.NOT_DOWNLOADED, 0L, null, null)

            LanguagePackDownloadState.Queued ->
                StateColumns(LanguagePackStateKind.QUEUED, 0L, null, null)

            is LanguagePackDownloadState.Downloading ->
                StateColumns(LanguagePackStateKind.DOWNLOADING, state.bytesDownloaded, null, null)

            is LanguagePackDownloadState.Paused ->
                StateColumns(LanguagePackStateKind.PAUSED, state.bytesDownloaded, null, null)

            LanguagePackDownloadState.Verifying ->
                StateColumns(LanguagePackStateKind.VERIFYING, pack.sizeBytes, null, null)

            LanguagePackDownloadState.Downloaded ->
                StateColumns(LanguagePackStateKind.DOWNLOADED, pack.sizeBytes, null, null)

            is LanguagePackDownloadState.Failed ->
                StateColumns(LanguagePackStateKind.FAILED, existing?.bytesDownloaded ?: 0L, state.error.name, state.message)

            LanguagePackDownloadState.Invalid ->
                StateColumns(LanguagePackStateKind.INVALID, 0L, null, null)
        }

        val isNowDownloaded = pack.downloadState is LanguagePackDownloadState.Downloaded
        return LanguagePackEntity(
            id = pack.id,
            sourceLanguageCode = pack.sourceLanguageCode,
            targetLanguageCode = pack.targetLanguageCode,
            packVersion = pack.packVersion,
            sizeBytes = pack.sizeBytes,
            checksumSha256 = pack.checksumSha256,
            downloadStateKind = kind,
            bytesDownloaded = bytesDownloaded,
            errorCode = errorCode,
            errorMessage = errorMessage,
            localModelPath = if (isNowDownloaded) localModelPath else null,
            localTokenizerPath = if (isNowDownloaded) localTokenizerPath else null,
            downloadedAtEpochMs = if (isNowDownloaded) (existing?.downloadedAtEpochMs ?: clock()) else null,
            updatedAtEpochMs = clock(),
            isMultipart = pack.isMultipart
        )
    }

    private data class StateColumns(
        val kind: String,
        val bytesDownloaded: Long,
        val errorCode: String?,
        val errorMessage: String?
    )
}
