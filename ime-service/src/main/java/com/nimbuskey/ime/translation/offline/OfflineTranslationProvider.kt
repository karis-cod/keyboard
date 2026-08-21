package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.translation.core.TranslationEngine

/**
 * High-level contract for the offline translation service (Phase 3B).
 *
 * Extends [TranslationEngine] to allow clean integration with [com.nimbuskey.ime.translation.core.TranslationCoordinator].
 */
interface OfflineTranslationProvider : TranslationEngine {
    /** The language registry associated with this provider. */
    val registry: LanguageRegistry

    /** The model loader associated with this provider. */
    val loader: ModelLoader
}
