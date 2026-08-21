package com.nimbuskey.ime.language.pack

/**
 * The closed, immutable on-device lifecycle of a single [LanguagePack]
 * (PRD §3.17 "Language pack management... download, pause, resume,
 * delete", §18.7 Language Downloads / Offline Models; SRS §7.3 Language
 * Pack Download, §7.8 Storage Management).
 *
 * A sealed interface rather than a `downloadedBytes: Long?` +
 * `isPaused: Boolean` + `error: LanguagePackError?` bundle of nullable/
 * boolean fields on [LanguagePack] directly: this makes an impossible
 * combination (e.g. "paused" while also carrying a terminal error, or
 * "downloaded" with no local path) unrepresentable, mirroring
 * [com.nimbuskey.ime.translation.core.TranslationResult]'s own documented
 * rationale for the same shape one layer over.
 */
sealed interface LanguagePackDownloadState {

    /** Never downloaded, or previously deleted by the user (PRD §5.6
     * "the product does not auto-delete a downloaded pair without
     * explicit user action" — this is that pack's rest state). */
    data object NotDownloaded : LanguagePackDownloadState

    /** [LanguagePackManager.download] has been called and a
     * [androidx.work.WorkRequest] has been enqueued, but
     * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]
     * has not yet reported its first progress update — distinguishes "the
     * user just tapped Download" from [Downloading] with `0` bytes so far,
     * which could otherwise look identical to a stalled transfer. */
    data object Queued : LanguagePackDownloadState

    /** A download is actively in progress. [bytesDownloaded] /
     * [totalBytes] drive the progress indicator (PRD §3.19 "Model download
     * indicator... with progress"). */
    data class Downloading(val bytesDownloaded: Long, val totalBytes: Long) : LanguagePackDownloadState {
        val progressFraction: Float
            get() = if (totalBytes <= 0L) 0f else (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    }

    /** The user paused an in-progress download (PRD §18.7 "pause"). Resuming
     * continues from [bytesDownloaded] via HTTP range requests (SRS §7.3). */
    data class Paused(val bytesDownloaded: Long, val totalBytes: Long) : LanguagePackDownloadState {
        val progressFraction: Float
            get() = if (totalBytes <= 0L) 0f else (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    }

    /** All bytes are on disk; SHA-256 verification against
     * [LanguagePack.checksumSha256] is running before the pack is marked
     * usable (SRS §7.3 "checksum-verified... before being marked usable"). */
    data object Verifying : LanguagePackDownloadState

    /** Verified and ready for [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine]
     * to load (SRS §7.7's "usable" pack). */
    data object Downloaded : LanguagePackDownloadState

    /** The download or verification failed. Non-terminal from the user's
     * perspective — [LanguagePackManager.download] can be called again
     * (PRD §10.7 "Download didn't finish - tap to resume"). */
    data class Failed(val error: LanguagePackError, val message: String) : LanguagePackDownloadState

    /** A previously-[Downloaded] pack's on-disk artifacts are no longer
     * usable (PRD §10.7 "Offline model corrupted" / SRS §7.7 "the client
     * marks the pack INVALID locally"). Requires a fresh [Downloaded]
     * cycle, not a resume, since the existing bytes are not trusted. */
    data object Invalid : LanguagePackDownloadState
}
