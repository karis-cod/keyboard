package com.nimbuskey.ime.language.pack

/**
 * A single downloadable/downloaded language pair pack (PRD §3.17 "each
 * supported language pair is distributed as an independently downloadable,
 * versioned language pack"; SRS §11.8 server registry + §7.2 on-device
 * manifest, unified here into one client-side view).
 *
 * Deliberately a *different* type from
 * [com.nimbuskey.ime.language.LanguagePair]: that type is a UI-facing
 * source/target selection built from the static
 * [com.nimbuskey.ime.language.SupportedLanguages] catalogue; this type is
 * "is there an on-device offline model for this pair, and what state is it
 * in" — a [LanguagePack] does not need to exist for every
 * [com.nimbuskey.ime.language.LanguagePair] a user could select (online
 * translation, a later phase, would still work for a pair with no pack),
 * and a [LanguagePack] carries download/version/checksum concerns
 * [com.nimbuskey.ime.language.LanguagePair] has no reason to know about.
 *
 * @property id The server-issued [language_packs.id] UUID (SRS §11.8),
 * used as this pack's stable identity for download/pause/resume/delete
 * calls — never re-derived from [sourceLanguageCode]/[targetLanguageCode]
 * client-side, since a pair can have more than one historical
 * [packVersion] row server-side even though only the current one is ever
 * surfaced to a client (SRS §11.8 `UNIQUE (source_lang, target_lang,
 * pack_version)`).
 * @property sourceLanguageCode / @property targetLanguageCode Match
 * [com.nimbuskey.ime.language.Language.code] for the pair this pack
 * translates (e.g. "en" -> "nl").
 * @property packVersion Semantic-versioned per SRS §7.4, used to detect
 * when a newer pack is available for an already-downloaded pair.
 * @property sizeBytes Published download size (PRD §5.6 "each
 * downloadable language pair has a published on-device size"), used for
 * both the Settings UI's size display and [LanguagePackManager]'s storage
 * safety-margin check (SRS §7.8).
 * @property checksumSha256 Expected SHA-256 of the downloaded model
 * artifact, verified by
 * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]
 * before [downloadState] is allowed to become
 * [LanguagePackDownloadState.Downloaded] (SRS §7.3).
 * @property downloadState This pack's current on-device lifecycle state
 * (see [LanguagePackDownloadState]'s own doc).
 * @property isMultipart Phase D. `true` if this pack has no single
 * downloadable object and must be fetched as multiple checksum-verified
 * parts (see
 * [com.nimbuskey.ime.language.pack.data.remote.LanguagePackDto.isMultipart]
 * for the full rationale — Supabase Free Storage's 50MB per-object cap).
 * [checksumSha256] keeps the same meaning either way: the checksum of the
 * final, reassembled `model.onnx`.
 */
data class LanguagePack(
    val id: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String,
    val packVersion: String,
    val sizeBytes: Long,
    val checksumSha256: String,
    val downloadState: LanguagePackDownloadState,
    val localModelPath: String? = null,
    val localTokenizerPath: String? = null,
    val isMultipart: Boolean = false
) {
    /** A stable "source-target" key for looking up the pack backing a
     * given [com.nimbuskey.ime.language.LanguagePair], matching the
     * on-disk directory naming convention in
     * [com.nimbuskey.ime.language.pack.storage.LanguagePackStorage]. */
    val pairKey: String
        get() = "$sourceLanguageCode-$targetLanguageCode"

    /** True once this pack has been downloaded and checksum-verified —
     * the only state in which
     * [com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationEngine]
     * may load it (SRS §7.7). */
    val isUsable: Boolean
        get() = downloadState is LanguagePackDownloadState.Downloaded
}
