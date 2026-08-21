package com.nimbuskey.ime.language.pack

/**
 * Stable, closed set of reasons a language pack download or verification
 * can fail, as reported by [LanguagePackManager] and
 * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker] (PRD
 * §10.7 Error Handling Matrix rows: "Language pack download failed",
 * "Offline model corrupted", "Low storage"; SRS §17.2 `PACK_DOWNLOAD_FAILED`,
 * `PACK_CORRUPTED`, `STORAGE_LOW`).
 *
 * Deliberately a *separate* enum from
 * [com.nimbuskey.ime.translation.core.TranslationError] rather than a
 * shared one — that type answers "why didn't a translation *request*
 * succeed"; this one answers "why isn't a language pack *available* to
 * translate with," a distinct concern owned by a different layer (AI
 * Development Guide: "Clearly separated responsibilities").
 */
enum class LanguagePackError {

    /** The device has no usable connectivity, or the request to the
     * `language-packs` Edge Function / Storage host failed at the
     * transport level (PRD §10.7 "Download didn't finish"). */
    NETWORK_ERROR,

    /** The backend returned a non-success HTTP status for a listing or
     * signed-download-URL request (SRS §12.6 error envelope). */
    SERVER_ERROR,

    /** A completed download's SHA-256 does not match
     * [LanguagePack.checksumSha256] (SRS §7.3 "checksum-verified against
     * `manifest.json` before being marked usable"). */
    CHECKSUM_MISMATCH,

    /** Available device storage was insufficient to start or continue a
     * download (PRD §10.7 "Not enough storage to download this language
     * pack", SRS §7.8 "pack size + 100MB buffer"). */
    STORAGE_LOW,

    /** A previously-downloaded pack's on-disk artifacts failed to load
     * (missing file, unreadable manifest) — distinct from a checksum
     * failure caught *during* download (PRD §10.7 "Offline model
     * corrupted"). */
    PACK_CORRUPTED,

    /** No [LanguagePack] with the requested id/pair is known to
     * [LanguagePackManager] (e.g. stale UI state referencing a pack the
     * catalogue refresh removed). */
    PACK_NOT_FOUND,

    /** A local file-system operation (write, rename, delete) failed for a
     * reason other than low storage (permission, unexpected I/O error). */
    IO_ERROR
}
