package com.nimbuskey.ime.translation.offline

/**
 * Handles the "loading" state and metadata retrieval for offline models (Phase 3B).
 */
interface ModelLoader {
    /** Returns information about all known offline models. */
    fun getAllModels(): List<TranslationModelInfo>

    /** Returns info for a specific language pair, or null if unsupported. */
    fun getModelInfo(sourceCode: String, targetCode: String): TranslationModelInfo?

    /**
     * Simulates loading a model for a specific pair.
     * returns true if "loaded", false otherwise.
     */
    suspend fun loadModel(sourceCode: String, targetCode: String): Boolean
}
