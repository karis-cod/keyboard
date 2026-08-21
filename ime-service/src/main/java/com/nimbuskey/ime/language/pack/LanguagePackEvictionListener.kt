package com.nimbuskey.ime.language.pack

/**
 * Notified by [LanguagePackManager.delete] after a pack's on-disk files
 * are removed, so any in-memory state derived from those files (an
 * ONNX Runtime session, per SRS §7.8 "deletion removes both the on-disk
 * artifact and any loaded in-memory session for that pair") is cleaned up
 * too.
 *
 * Deliberately an interface owned by the `language.pack` package rather
 * than [LanguagePackManager] depending on
 * `com.nimbuskey.ime.translation.offline.OnnxSessionCache` concretely:
 * `translation.offline` already depends on `language.pack` (for
 * [com.nimbuskey.ime.language.pack.storage.LanguagePackStorage] and
 * [LanguagePack] itself), so the reverse concrete dependency would create
 * a package cycle. [OnnxSessionCache] implements this interface and is
 * multibound into the `Set<LanguagePackEvictionListener>` Hilt injects
 * here, keeping the dependency arrow pointing one direction only.
 */
fun interface LanguagePackEvictionListener {
    suspend fun onPackDeleted(pairKey: String)
}
