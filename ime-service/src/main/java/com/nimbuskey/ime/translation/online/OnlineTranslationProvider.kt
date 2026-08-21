package com.nimbuskey.ime.translation.online

import com.nimbuskey.ime.translation.core.TranslationEngine
import com.nimbuskey.ime.translation.core.TranslationPathway

/**
 * High-level contract for the online (network-backed) translation service
 * (Phase 4.5, SRS §8). Mirrors
 * [com.nimbuskey.ime.translation.offline.OfflineTranslationProvider]'s
 * role for the offline pathway: a thin marker interface over
 * [TranslationEngine] so [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
 * and [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]
 * treat "an online engine" as a distinct, recognizable concept in the DI
 * graph, without either of them needing to know which concrete backend
 * (self-hosted Nimbus service, or — later — a commercial adapter, SRS
 * §8.9) is behind it.
 *
 * [pathway] is fixed to [TranslationPathway.ONLINE] here (rather than
 * left to each implementation to remember to override) so no future
 * implementation of this interface can accidentally participate in
 * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s
 * offline-first ordering as if it were an offline engine.
 */
interface OnlineTranslationProvider : TranslationEngine {
    override val pathway: TranslationPathway
        get() = TranslationPathway.ONLINE
}
