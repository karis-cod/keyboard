package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.language.pack.LanguagePackManager
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Factory for creating and managing the lifecycle of [OfflineTranslationEngine] instances.
 */
@Singleton
class OfflineTranslationEngineFactory @Inject constructor(
    private val onnxEngineProvider: Provider<OnnxOfflineTranslationEngine>,
    private val languagePackManager: LanguagePackManager
) {
    /**
     * Currently cached engine instance. 
     * For Phase 3D, we keep it simple and cache at most one active engine.
     */
    private var cachedEngine: OfflineTranslationEngine? = null
    private var cachedPairKey: String? = null

    /**
     * Returns an engine capable of handling the source -> target pair.
     * 
     * @return [OfflineTranslationEngine] or null if no model is available.
     */
    suspend fun getEngine(sourceCode: String, targetCode: String): OfflineTranslationEngine? {
        val pairKey = "$sourceCode-$targetCode"
        
        if (cachedPairKey == pairKey && cachedEngine != null) {
            return cachedEngine
        }

        // Cleanup previous engine
        cachedEngine?.close()
        cachedEngine = null
        cachedPairKey = null

        // Verify model exists via LanguagePackManager (Discovery)
        val pack = languagePackManager.findUsablePack(sourceCode, targetCode) ?: return null

        // In Phase 3D, we always use the ONNX engine implementation.
        val engine = onnxEngineProvider.get()
        
        cachedEngine = engine
        cachedPairKey = pairKey
        
        return engine
    }

    /**
     * Clears all cached engines and releases resources.
     */
    fun clearCache() {
        cachedEngine?.close()
        cachedEngine = null
        cachedPairKey = null
    }
}
