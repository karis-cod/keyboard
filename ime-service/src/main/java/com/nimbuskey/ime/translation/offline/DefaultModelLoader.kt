package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.language.SupportedLanguages
import com.nimbuskey.ime.language.pack.LanguagePack
import com.nimbuskey.ime.language.pack.LanguagePackDownloadState
import com.nimbuskey.ime.language.pack.LanguagePackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges with [LanguagePackManager] to discover real translation models
 * (Phase 3D scaffolding, completed Phase 4.7.1: Offline Translation —
 * Infrastructure & Language Pack Management).
 *
 * [loadModel] already queried [LanguagePackManager] correctly as of
 * Phase 3D and is unchanged. [getAllModels]/[getModelInfo]/model
 * discovery, however, previously built their results from
 * [LanguageRegistry]'s (then-static) supported-pairs list with a
 * hardcoded `150_000_000L` size and an availability check that only ever
 * distinguished "in the static list" from "not" — never reflecting a
 * pack's real [LanguagePack.downloadState] (queued/downloading/paused/
 * failed all collapsed to the same "not available" result, and a
 * genuinely-downloading pack could never report [ModelAvailability.DOWNLOADING]).
 * This class now derives its own snapshot directly from
 * [LanguagePackManager.packs] — independent of [LanguageRegistry] (which,
 * since Phase 4.7.1, only reflects *usable* packs, filtering out exactly
 * the queued/downloading/paused/failed states this discovery surface
 * needs to represent) — carrying each pack's real size, real
 * [LanguagePack.packVersion], and a real [ModelAvailability] derived from
 * its actual [LanguagePackDownloadState].
 */
@Singleton
class DefaultModelLoader @Inject constructor(
    private val languagePackManager: LanguagePackManager
) : ModelLoader {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Every known pack regardless of state — deliberately *not* filtered
     * to usable-only (unlike [DefaultLanguageRegistry.usablePacks]), since
     * discovery/progress reporting needs to represent every state a pack
     * can be in, not just "ready to translate with." */
    private val allPacks = MutableStateFlow<List<LanguagePack>>(emptyList())

    init {
        scope.launch {
            languagePackManager.packs.collect { packs -> allPacks.value = packs }
        }
    }

    override fun getAllModels(): List<TranslationModelInfo> =
        allPacks.value.map { pack ->
            TranslationModelInfo(
                modelId = pack.id,
                pair = LanguagePair(
                    SupportedLanguage(pack.sourceLanguageCode, displayName(pack.sourceLanguageCode)),
                    SupportedLanguage(pack.targetLanguageCode, displayName(pack.targetLanguageCode))
                ),
                sizeBytes = pack.sizeBytes,
                availability = pack.downloadState.toModelAvailability(),
                packVersion = pack.packVersion
            )
        }

    override fun getModelInfo(sourceCode: String, targetCode: String): TranslationModelInfo? =
        getAllModels().find {
            it.pair.source.code.equals(sourceCode, ignoreCase = true) &&
                it.pair.target.code.equals(targetCode, ignoreCase = true)
        }

    override suspend fun loadModel(sourceCode: String, targetCode: String): Boolean {
        // Verify model exists and is usable via LanguagePackManager
        val pack = languagePackManager.findUsablePack(sourceCode, targetCode) ?: return false

        // Ensure local model path is actually populated
        if (pack.localModelPath == null) return false

        delay(100L)
        return true
    }

    private fun displayName(code: String): String =
        SupportedLanguages.findByCode(code)?.englishName ?: code

    private fun LanguagePackDownloadState.toModelAvailability(): ModelAvailability = when (this) {
        is LanguagePackDownloadState.Downloaded -> ModelAvailability.AVAILABLE
        is LanguagePackDownloadState.Queued,
        is LanguagePackDownloadState.Downloading,
        is LanguagePackDownloadState.Paused,
        is LanguagePackDownloadState.Verifying -> ModelAvailability.DOWNLOADING
        is LanguagePackDownloadState.NotDownloaded,
        is LanguagePackDownloadState.Failed,
        is LanguagePackDownloadState.Invalid -> ModelAvailability.NOT_AVAILABLE
    }
}
