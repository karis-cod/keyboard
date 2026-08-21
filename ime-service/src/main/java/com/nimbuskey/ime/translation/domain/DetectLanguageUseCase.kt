package com.nimbuskey.ime.translation.domain

import com.nimbuskey.ime.translation.core.LanguageDetectionResult
import com.nimbuskey.ime.translation.core.LanguageDetector
import javax.inject.Inject

/**
 * Application-layer entry point into language detection (PRD §6.2.4 Auto
 * Language Detection, P1). Called today by
 * [com.nimbuskey.ime.translation.TranslationPanelViewModel] (Phase 4.3.2),
 * mirroring the "keep business logic inside a single class other layers
 * call into" shape [TranslationUseCase] already establishes one layer
 * above [TranslationCoordinator][com.nimbuskey.ime.translation.core.TranslationCoordinator].
 *
 * Phase 4.3.1 (Language Detection – Assessment & Foundation): previously
 * this class hardcoded its own "always return null" placeholder logic
 * directly, with no injected dependency at all. That was inconsistent
 * with every other use-case-shaped class in this codebase
 * ([TranslationUseCase] delegates to [com.nimbuskey.ime.translation.domain.TranslationRepository],
 * which delegates to [com.nimbuskey.ime.translation.core.TranslationEngine])
 * and meant a future real detector could not be wired in without editing
 * this class's body. It now delegates to an injected [LanguageDetector]
 * instead — currently always resolving to
 * [com.nimbuskey.ime.translation.core.UnavailableLanguageDetector] via
 * [com.nimbuskey.ime.translation.core.di.LanguageDetectionModule] — so a
 * later phase can introduce a real detector purely as a DI-graph change,
 * exactly as [TranslationEngine]'s own doc describes for translation
 * engines.
 *
 * A thin, stateless pass-through by design (AI Development Guide: "avoid
 * unnecessary abstractions... not speculatively elsewhere") — reusing
 * [LanguageDetectionResult] directly rather than introducing a parallel
 * domain-layer result type, unlike [TranslationUseCase.execute]'s
 * [TranslationState] translation of [com.nimbuskey.ime.translation.core.TranslationResult].
 * That extra domain-layer type exists for translation because
 * [DefaultTranslationRepository] owns genuine session/history bookkeeping
 * a translation result flows through; language detection has no
 * equivalent session or history concept in the PRD, so adding a second,
 * parallel result type here would only create a mapping step with
 * nothing behind it to justify it.
 *
 * No `@Singleton`: holds no state of its own, matching
 * [TranslationUseCase]'s own reasoning for the same annotation choice.
 */
class DetectLanguageUseCase @Inject constructor(
    private val languageDetector: LanguageDetector
) {

    /**
     * Attempts to detect the language of [text]. See
     * [LanguageDetectionResult]'s own doc for the closed set of outcomes
     * a caller must handle.
     *
     * Phase 4.3.2 update: [com.nimbuskey.ime.translation.TranslationPanelViewModel]
     * now calls this on every translation request (see that class's
     * `requestDetection`), guarded there against a thrown exception and
     * kept on its own [kotlinx.coroutines.Job] independent of translation.
     * The result is currently informational only — nothing acts on
     * [LanguageDetectionResult.Detected] to change the selected language
     * pair. Actually implementing "automatic language switching" (PRD
     * §6.2.4) remains a deliberate, explicit non-goal of the phases
     * completed so far and is left to a later phase, if requested.
     */
    suspend operator fun invoke(text: String): LanguageDetectionResult =
        languageDetector.detect(text)
}
