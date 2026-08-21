package com.nimbuskey.ime.language.pack.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * On-disk (Room/SQLite) representation of a [com.nimbuskey.ime.language.pack.LanguagePack]
 * (SRS §11.8 server registry, mirrored client-side; §7.2 on-device
 * manifest metadata).
 *
 * [downloadStateKind] + the nullable fields below it are the flattened
 * form of [com.nimbuskey.ime.language.pack.LanguagePackDownloadState]'s
 * sealed variants — Room persists rows, not sealed classes, so
 * [com.nimbuskey.ime.language.pack.data.LanguagePackEntityMapper] is
 * responsible for the two-way conversion, keeping this class itself a
 * plain data holder with no domain-layer knowledge (AI Development Guide:
 * "Clearly separated responsibilities" — infrastructure adapters vs.
 * business logic).
 *
 * @property tokenizerType Phase C addition, mirrors
 * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackDto.tokenizerType]
 * as synced by
 * [com.nimbuskey.ime.language.pack.LanguagePackManager.mergeCatalogueEntry],
 * and is what
 * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]
 * writes into the installed pack's `manifest.json`
 * ([com.nimbuskey.ime.language.pack.storage.LanguagePackManifest.tokenizerType]).
 * This is a new, additive column — [LanguagePackDatabase]'s version was
 * bumped and the database rebuilt destructively for it (see that class's
 * own doc for why that's the correct call at this project's current
 * stage, not a migration).
 */
@Entity(tableName = "language_packs")
data class LanguagePackEntity(
    @PrimaryKey val id: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String,
    val packVersion: String,
    val sizeBytes: Long,
    val checksumSha256: String,
    val downloadStateKind: String,
    val bytesDownloaded: Long,
    val errorCode: String?,
    val errorMessage: String?,
    val localModelPath: String?,
    val localTokenizerPath: String?,
    val downloadedAtEpochMs: Long?,
    val updatedAtEpochMs: Long,
    val tokenizerType: String = "wordpiece",
    /** Phase D addition, mirrors
     * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackDto.isMultipart].
     * Another new, additive column — [LanguagePackDatabase]'s version was
     * bumped again and rebuilt destructively, same precedent as
     * [tokenizerType]'s own doc. */
    val isMultipart: Boolean = false
)

/** Discriminant values for [LanguagePackEntity.downloadStateKind],
 * mirroring [com.nimbuskey.ime.language.pack.LanguagePackDownloadState]'s
 * variant names exactly so the mapper's `when` is exhaustive and
 * self-documenting. */
internal object LanguagePackStateKind {
    const val NOT_DOWNLOADED = "NOT_DOWNLOADED"
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val VERIFYING = "VERIFYING"
    const val DOWNLOADED = "DOWNLOADED"
    const val FAILED = "FAILED"
    const val INVALID = "INVALID"
}
