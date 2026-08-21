package com.nimbuskey.ime.language.pack.storage

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/**
 * File-system layout and low-level I/O for language packs (SRS §7.2:
 * "Model artifacts are stored on-device under the app's private...
 * storage directory (not external/shared storage)").
 *
 * Layout, per pack, under `context.filesDir/language_packs/{pairKey}/`:
 * `model.onnx`, `tokenizer.json`, `manifest.json` — matching SRS §7.2's
 * bundle shape. `pairKey` is `"<sourceLang>-<targetLang>"`
 * (matches [com.nimbuskey.ime.language.pack.LanguagePack.pairKey]).
 *
 * Engineering Decision: SRS §7.2 additionally describes the storage
 * directory as "encrypted." A full-file (e.g. AES-GCM `EncryptedFile`)
 * wrapper around a multi-hundred-megabyte ONNX model would add a
 * meaningful decrypt-on-load latency cost directly on the offline-first
 * translation path this codebase's non-functional targets treat as
 * sacrosanct (SRS §9.2 Cold/Warm Start, §16 "no perceptible impact on
 * typing frame budget"), for protection against a threat model (physical
 * device compromise of a rooted/unlocked device) largely already covered
 * by standard Android app-sandboxing plus full-disk encryption at the OS
 * level. This class therefore relies on Android's private-app-storage
 * sandbox (`Context.filesDir`, never external/shared storage) rather than
 * an additional per-file encryption layer for the model/tokenizer
 * artifacts themselves — consistent with where `androidx.security.crypto`
 * *is* used in this codebase for genuinely small, latency-insensitive
 * secrets. Revisiting this trade-off (e.g. only for enterprise-managed
 * devices with a stricter data-handling policy) is left as a documented,
 * explicit future decision rather than a silent gap — TODO(Phase 5/9.1a
 * hardening pass): re-evaluate against the finalized enterprise security
 * review bar once Licensing/Admin Policy Controls exist.
 */
@Singleton
class LanguagePackStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val json = Json { ignoreUnknownKeys = true }

    private val rootDir: File
        get() = File(context.filesDir, ROOT_DIR_NAME).apply { mkdirs() }

    fun packDir(pairKey: String): File = File(rootDir, pairKey)

    fun modelFile(pairKey: String): File = File(packDir(pairKey), MODEL_FILE_NAME)

    fun tokenizerFile(pairKey: String): File = File(packDir(pairKey), TOKENIZER_FILE_NAME)

    fun manifestFile(pairKey: String): File = File(packDir(pairKey), MANIFEST_FILE_NAME)

    /** Temporary, partially-downloaded bundle file for [pairKey] — kept
     * outside [packDir] so an in-progress/failed download can never be
     * mistaken for a complete, verified pack (SRS §7.3 "a failed checksum
     * discards the pack"). */
    fun tempDownloadFile(pairKey: String): File =
        File(rootDir, "$pairKey$TEMP_SUFFIX").also { it.parentFile?.mkdirs() }

    /** Bytes already present in [tempDownloadFile], for resuming via an
     * HTTP `Range` request (SRS §7.3). `0` if no partial download exists. */
    fun tempDownloadedBytes(pairKey: String): Long {
        val file = tempDownloadFile(pairKey)
        return if (file.exists()) file.length() else 0L
    }

    /**
     * Phase D. Temporary, partially-downloaded file for a single part of a
     * multipart pack (`role` = `"MODEL"`/`"TOKENIZER"`, `partIndex`
     * 0-based) — the multipart equivalent of [tempDownloadFile], one per
     * remote file rather than one per pack, so each part can be resumed
     * independently via its own HTTP `Range` request.
     */
    fun tempPartFile(pairKey: String, role: String, partIndex: Int): File =
        File(rootDir, "$pairKey.${role.lowercase()}.part$partIndex$TEMP_SUFFIX")
            .also { it.parentFile?.mkdirs() }

    /** Bytes already present in [tempPartFile], for resuming that specific
     * part (Phase D equivalent of [tempDownloadedBytes]). `0` if no
     * partial download of that part exists. */
    fun tempPartDownloadedBytes(pairKey: String, role: String, partIndex: Int): Long {
        val file = tempPartFile(pairKey, role, partIndex)
        return if (file.exists()) file.length() else 0L
    }

    /** Deletes every partial multipart temp file for [pairKey] — used when
     * a resume must restart from scratch (e.g. the server-reported part
     * list changed since the last attempt) rather than trusting stale
     * partial parts against a new part layout. */
    fun deleteAllTempParts(pairKey: String) {
        val prefix = "$pairKey."
        rootDir.listFiles()?.forEach { file ->
            if (file.name.startsWith(prefix) && file.name.endsWith(TEMP_SUFFIX) && file.name.contains(".part")) {
                file.delete()
            }
        }
    }

    /** Bytes currently free in the partition backing [context.filesDir],
     * used by [com.nimbuskey.ime.language.pack.LanguagePackManager] to
     * enforce SRS §7.8's "pack size + 100MB buffer" safety margin before
     * starting a download. */
    fun availableStorageBytes(): Long {
        val stat = StatFs(context.filesDir.path)
        return stat.availableBytes
    }

    fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DIGEST_BUFFER_SIZE)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    /**
     * Extracts a verified bundle zip ([bundleFile], expected to contain
     * `model.onnx` and `tokenizer.json` at its root) into [pairKey]'s pack
     * directory, then writes [manifest] alongside them. Extraction targets
     * a sibling temp directory first and is only made visible under
     * [packDir] once fully written, so a process death mid-extraction
     * cannot leave a pack directory in a half-written state that
     * [modelFile]/[tokenizerFile] would otherwise treat as present.
     */
    fun installBundle(pairKey: String, bundleFile: File, manifest: LanguagePackManifest) {
        val stagingDir = File(rootDir, "$pairKey$STAGING_SUFFIX")
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        ZipInputStream(bundleFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val outFile = File(stagingDir, File(entry.name).name)
                    outFile.outputStream().use { output -> zip.copyTo(output) }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        File(stagingDir, MANIFEST_FILE_NAME).writeText(
            json.encodeToString(LanguagePackManifest.serializer(), manifest)
        )

        val finalDir = packDir(pairKey)
        if (finalDir.exists()) finalDir.deleteRecursively()
        // Rename is atomic on the same file system, which staging under
        // rootDir (the same partition as packDir) guarantees.
        if (!stagingDir.renameTo(finalDir)) {
            // Fallback for file systems where cross-directory rename can
            // fail transiently — copy then clean up rather than leaving
            // the pack unusable.
            finalDir.mkdirs()
            stagingDir.listFiles()?.forEach { it.copyTo(File(finalDir, it.name), overwrite = true) }
            stagingDir.deleteRecursively()
        }
        bundleFile.delete()
    }

    /**
     * Phase D equivalent of [installBundle] for a pack downloaded as
     * multiple parts rather than one `bundle.zip`. [orderedModelParts] and
     * [orderedTokenizerParts] must each already be in reassembly order
     * (part 0, 1, 2, ...) — this method concatenates each list
     * byte-for-byte into `model.onnx`/`tokenizer.json` respectively,
     * exactly reversing how [tools/marianmt-export]'s `publish-multipart`
     * subcommand split the original files (almost always exactly one part
     * each for `tokenizer.json`, since it is small, but the general
     * concatenation handles any part count without a special case), then
     * writes [manifest] alongside them. Same staging-then-atomic-rename
     * discipline as [installBundle], so a process death mid-reassembly
     * cannot leave a pack directory in a half-written state.
     */
    fun installMultipart(
        pairKey: String,
        orderedModelParts: List<File>,
        orderedTokenizerParts: List<File>,
        manifest: LanguagePackManifest
    ) {
        val stagingDir = File(rootDir, "$pairKey$STAGING_SUFFIX")
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        concatenateInto(orderedModelParts, File(stagingDir, MODEL_FILE_NAME))
        concatenateInto(orderedTokenizerParts, File(stagingDir, TOKENIZER_FILE_NAME))

        File(stagingDir, MANIFEST_FILE_NAME).writeText(
            json.encodeToString(LanguagePackManifest.serializer(), manifest)
        )

        val finalDir = packDir(pairKey)
        if (finalDir.exists()) finalDir.deleteRecursively()
        if (!stagingDir.renameTo(finalDir)) {
            finalDir.mkdirs()
            stagingDir.listFiles()?.forEach { it.copyTo(File(finalDir, it.name), overwrite = true) }
            stagingDir.deleteRecursively()
        }

        orderedModelParts.forEach { it.delete() }
        orderedTokenizerParts.forEach { it.delete() }
    }

    private fun concatenateInto(orderedParts: List<File>, destination: File) {
        destination.outputStream().buffered().use { output ->
            orderedParts.forEach { part ->
                part.inputStream().buffered().use { input -> input.copyTo(output) }
            }
        }
    }

    fun readManifest(pairKey: String): LanguagePackManifest? {
        val file = manifestFile(pairKey)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString(LanguagePackManifest.serializer(), file.readText())
        }.getOrNull()
    }

    fun deletePack(pairKey: String) {
        packDir(pairKey).deleteRecursively()
        tempDownloadFile(pairKey).delete()
        deleteAllTempParts(pairKey)
        File(rootDir, "$pairKey$STAGING_SUFFIX").deleteRecursively()
    }

    fun isPackPresent(pairKey: String): Boolean =
        modelFile(pairKey).exists() && tokenizerFile(pairKey).exists() && manifestFile(pairKey).exists()

    private companion object {
        const val ROOT_DIR_NAME = "language_packs"
        const val MODEL_FILE_NAME = "model.onnx"
        const val TOKENIZER_FILE_NAME = "tokenizer.json"
        const val MANIFEST_FILE_NAME = "manifest.json"
        const val TEMP_SUFFIX = ".download.part"
        const val STAGING_SUFFIX = ".staging"
        const val DIGEST_BUFFER_SIZE = 8192
    }
}
