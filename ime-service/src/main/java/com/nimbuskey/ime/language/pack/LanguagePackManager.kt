package com.nimbuskey.ime.language.pack

import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nimbuskey.ime.language.pack.data.LanguagePackDao
import com.nimbuskey.ime.language.pack.data.LanguagePackEntity
import com.nimbuskey.ime.language.pack.data.LanguagePackEntityMapper
import com.nimbuskey.ime.language.pack.data.LanguagePackStateKind
import com.nimbuskey.ime.language.pack.data.remote.LanguagePackApi
import com.nimbuskey.ime.language.pack.data.remote.LanguagePackApiResult
import com.nimbuskey.ime.language.pack.data.remote.LanguagePackDto
import com.nimbuskey.ime.language.pack.storage.LanguagePackStorage
import com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Owns every language pack lifecycle operation — catalogue sync, download,
 * pause, resume, delete — so no caller (Settings/Language Downloads UI,
 * [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine])
 * duplicates download orchestration or WorkManager plumbing itself (PRD
 * §5.1 "Language Pack Manager", SRS §5.6, mirroring
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator]'s "single
 * entry point" shape one layer over for the same reason).
 *
 * [packs] is a direct projection of the Room-backed
 * [LanguagePackDao.observeAll] query — this class holds no separate
 * in-memory copy of pack state that could drift from what
 * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]
 * writes (SRS §1.3 "layered isolation over shared mutable state"): the
 * worker and this manager both mutate the same Room rows, and every
 * consumer observes the same single source of truth.
 */
@Singleton
class LanguagePackManager @Inject constructor(
    private val languagePackApi: LanguagePackApi,
    private val dao: LanguagePackDao,
    private val storage: LanguagePackStorage,
    private val workManager: WorkManager,
    private val evictionListeners: Set<@JvmSuppressWildcards LanguagePackEvictionListener>
) {

    /** Every known pack, reactively, most-recent-download-state included
     * (PRD §18.7 "Lists available language packs... download progress"). */
    val packs: Flow<List<LanguagePack>> =
        dao.observeAll().map { entities -> entities.map(LanguagePackEntityMapper::toDomain) }

    /**
     * Synchronous (suspend) snapshot of every known pack. Used for 
     * initialization where a Flow's first emission would be too late.
     */
    suspend fun getPacks(): List<LanguagePack> =
        dao.getAll().map(LanguagePackEntityMapper::toDomain)

    /**
     * Fetches the current `LAUNCH_READY` catalogue from the
     * `language-packs` Edge Function (SRS §12.4) and merges it into the
     * local registry: a pack the client has never seen is inserted as
     * [LanguagePackDownloadState.NotDownloaded]; a pack the client already
     * knows about has its server-authoritative metadata (size, checksum,
     * version) refreshed *without* disturbing its current download state
     * — a sync must never silently reset an in-progress or completed
     * download (SRS §7.4 "updates never auto-delete the currently-working
     * pack until the new one is fully verified").
     *
     * Returns `true` on success, `false` on a network/server failure (the
     * caller — the Settings screen — is expected to keep showing the
     * last-known local catalogue rather than clearing it on a failed
     * sync, matching PRD §10.7's "non-disruptive" error philosophy).
     */
    suspend fun refreshCatalogue(): Boolean {
        return when (val result = languagePackApi.listPacks()) {
            is LanguagePackApiResult.Success -> {
                result.value.forEach { dto -> mergeCatalogueEntry(dto) }
                true
            }

            is LanguagePackApiResult.Failure -> false
        }
    }

    private suspend fun mergeCatalogueEntry(dto: LanguagePackDto) {
        val existing = dao.getById(dto.id)
        val merged = if (existing == null) {
            LanguagePackEntity(
                id = dto.id,
                sourceLanguageCode = dto.sourceLang,
                targetLanguageCode = dto.targetLang,
                packVersion = dto.packVersion,
                sizeBytes = dto.sizeBytes,
                checksumSha256 = dto.checksum,
                downloadStateKind = LanguagePackStateKind.NOT_DOWNLOADED,
                bytesDownloaded = 0L,
                errorCode = null,
                errorMessage = null,
                localModelPath = null,
                localTokenizerPath = null,
                downloadedAtEpochMs = null,
                updatedAtEpochMs = System.currentTimeMillis(),
                tokenizerType = dto.tokenizerType,
                isMultipart = dto.isMultipart
            )
        } else {
            existing.copy(
                sourceLanguageCode = dto.sourceLang,
                targetLanguageCode = dto.targetLang,
                packVersion = dto.packVersion,
                sizeBytes = dto.sizeBytes,
                checksumSha256 = dto.checksum,
                tokenizerType = dto.tokenizerType,
                isMultipart = dto.isMultipart,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
        dao.upsert(merged)
    }

    /**
     * Starts (or restarts, if previously failed) a download for [packId]
     * (PRD §18.7 "download"). Enqueues unique work keyed by [packId], so a
     * duplicate tap while a download is already running is a no-op rather
     * than starting a second competing transfer (SRS §7.3's resumability
     * assumes exactly one writer per pack's temp file at a time).
     *
     * Performs a fast, client-side storage pre-check before even
     * enqueuing work (SRS §7.8) so the UI can show "Not enough storage"
     * immediately rather than only after WorkManager schedules and the
     * worker itself rejects it.
     */
    suspend fun download(packId: String): LanguagePackError? {
        val entity = dao.getById(packId) ?: return LanguagePackError.PACK_NOT_FOUND

        val requiredBytes = entity.sizeBytes + STORAGE_SAFETY_MARGIN_BYTES
        if (storage.availableStorageBytes() < requiredBytes) {
            return LanguagePackError.STORAGE_LOW
        }

        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.QUEUED,
                errorCode = null,
                errorMessage = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        enqueueDownloadWork(packId)
        return null
    }

    /** Resumes a [LanguagePackDownloadState.Paused] or
     * [LanguagePackDownloadState.Failed] pack — mechanically identical to
     * [download] (the worker itself resumes from the existing temp file's
     * length via an HTTP Range request, SRS §7.3), kept as a separate
     * public method so call sites read as expressing distinct user intent
     * (PRD §18.7 "resume"). */
    suspend fun resume(packId: String): LanguagePackError? = download(packId)

    /**
     * Pauses an in-progress download (PRD §18.7 "pause"). Cancels the
     * running [LanguagePackDownloadWorker] and records the current
     * on-disk byte offset as [LanguagePackDownloadState.Paused] — the
     * partial file itself is left untouched on disk so [resume] can
     * continue from it.
     */
    suspend fun pause(packId: String) {
        val entity = dao.getById(packId) ?: return
        workManager.cancelUniqueWork(workName(packId))

        val pairKey = "${entity.sourceLanguageCode}-${entity.targetLanguageCode}"
        val bytesOnDisk = storage.tempDownloadedBytes(pairKey)

        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.PAUSED,
                bytesDownloaded = bytesOnDisk,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    /**
     * Deletes a pack's on-device files and resets it to
     * [LanguagePackDownloadState.NotDownloaded] (PRD §18.7 "delete";
     * SRS §7.8 "deletion removes both the on-disk artifact and any loaded
     * in-memory session for that pair"). The in-memory-session half of
     * that contract is delegated to [evictionListeners] — see
     * [LanguagePackEvictionListener]'s doc for why this manager doesn't
     * depend on the ONNX session cache concretely.
     * Cancels any in-flight download for [packId] first.
     */
    suspend fun delete(packId: String) {
        val entity = dao.getById(packId) ?: return
        workManager.cancelUniqueWork(workName(packId))

        val pairKey = "${entity.sourceLanguageCode}-${entity.targetLanguageCode}"
        storage.deletePack(pairKey)
        evictionListeners.forEach { it.onPackDeleted(pairKey) }

        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.NOT_DOWNLOADED,
                bytesDownloaded = 0L,
                errorCode = null,
                errorMessage = null,
                localModelPath = null,
                localTokenizerPath = null,
                downloadedAtEpochMs = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    /** Looks up the currently-usable pack for [sourceLanguageCode] ->
     * [targetLanguageCode], if any (used by
     * [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine.supportsLanguagePair]).
     * Returns `null` if no pack for that pair is
     * [LanguagePack.isUsable]. */
    suspend fun findUsablePack(sourceLanguageCode: String, targetLanguageCode: String): LanguagePack? {
        val entity = dao.getByPair(sourceLanguageCode, targetLanguageCode) ?: return null
        val domain = LanguagePackEntityMapper.toDomain(entity)
        return domain.takeIf { it.isUsable }
    }

    /**
     * Marks the currently-[LanguagePackDownloadState.Downloaded] pack for
     * [sourceLanguageCode] -> [targetLanguageCode] as
     * [LanguagePackDownloadState.Invalid] (Phase 4.7.2; PRD §10.7
     * "Offline model corrupted"; SRS §7.7 "If the active pair's on-device
     * model fails to load... the client marks the pack INVALID locally").
     *
     * Called by
     * [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine]
     * when a pack this manager itself reported as usable ([findUsablePack])
     * nonetheless fails to actually load its ONNX session/tokenizer from
     * disk — the on-disk artifacts have diverged from Room's record of
     * them being valid (e.g. partial app-data clearing, external file
     * deletion, or genuine corruption). Marking [LanguagePackDownloadState.Invalid]
     * here — rather than leaving the pack silently reporting
     * [LanguagePack.isUsable] `true` while every translation attempt for
     * it keeps failing — is what makes
     * [com.nimbuskey.ime.translation.offline.DefaultLanguageRegistry]
     * stop treating this pair as offline-supported starting with the
     * *next* request, so
     * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
     * skips straight to the online pathway instead of repeating the same
     * failed offline attempt/timeout every time (SRS §6.6 Fallback
     * Logic) — and surfaces the already-implemented "needs to be
     * re-downloaded" recovery action in the Language Downloads screen
     * ([com.nimbuskey.ime.language.pack.ui.LanguagePackListScreen]).
     *
     * A no-op if no pack is known for this pair, or if it is not
     * currently [LanguagePackDownloadState.Downloaded] — e.g. a race with
     * the user already deleting or re-downloading it, whose own state
     * transition should win rather than being clobbered by this one.
     */
    suspend fun markInvalid(sourceLanguageCode: String, targetLanguageCode: String) {
        val entity = dao.getByPair(sourceLanguageCode, targetLanguageCode) ?: return
        if (entity.downloadStateKind != LanguagePackStateKind.DOWNLOADED) return

        dao.upsert(
            entity.copy(
                downloadStateKind = LanguagePackStateKind.INVALID,
                bytesDownloaded = 0L,
                errorCode = null,
                errorMessage = null,
                localModelPath = null,
                localTokenizerPath = null,
                downloadedAtEpochMs = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun enqueueDownloadWork(packId: String) {
        val request = OneTimeWorkRequestBuilder<LanguagePackDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    // TODO(Phase 3C/Settings): honor a user "Wi-Fi only for
                    // downloads" preference (SRS §7.3 "optionally
                    // NetworkType.UNMETERED") once that Settings toggle
                    // exists — no such preference is modeled yet.
                    .build()
            )
            .setInputData(
                Data.Builder()
                    .putString(LanguagePackDownloadWorker.KEY_PACK_ID, packId)
                    .build()
            )
            .build()

        workManager.enqueueUniqueWork(workName(packId), ExistingWorkPolicy.REPLACE, request)
    }

    private fun workName(packId: String) = "language_pack_download_$packId"

    private companion object {
        // Mirrors LanguagePackDownloadWorker's own margin (SRS §7.8) —
        // duplicated deliberately rather than shared via a constant across
        // packages, since this is a fast pre-check and the worker's own
        // check remains the authoritative one performed immediately before
        // bytes are written.
        const val STORAGE_SAFETY_MARGIN_BYTES = 100L * 1024 * 1024
    }
}
