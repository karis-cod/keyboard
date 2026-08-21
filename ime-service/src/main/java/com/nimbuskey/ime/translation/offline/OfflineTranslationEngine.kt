package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult

/**
 * Low-level interface for a concrete offline translation engine (e.g. ONNX, TFLite).
 * 
 * Handles the actual inference logic for a specific language pair.
 * Managed by [OfflineTranslationEngineFactory].
 */
interface OfflineTranslationEngine {
    /** Unique identifier for this engine implementation. */
    val engineId: String

    /**
     * Executes translation for the given [request].
     * 
     * Implementations must handle tokenization, tensor allocation, and 
     * greedy/beam decoding internally.
     */
    suspend fun translate(request: TranslationRequest): TranslationResult

    /**
     * Releases heavyweight native resources (e.g. ONNX sessions, environments).
     * Called by the factory when the engine is no longer needed.
     */
    fun close()
}
