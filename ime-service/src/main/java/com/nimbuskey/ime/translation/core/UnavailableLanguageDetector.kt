package com.nimbuskey.ime.translation.core

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 4.3.1's only registered [LanguageDetector], mirroring exactly the
 * role [UnavailableTranslationEngine] played for [TranslationEngine] in
 * Phase 2C-2A: this phase builds the language-detection *architecture*
 * only — no on-device heuristic, ONNX-based classifier, or third-party
 * detection API is wired in yet, and this class must not pretend
 * otherwise. It always resolves to
 * [LanguageDetectionResult.Unavailable], so any future caller's handling
 * of that outcome is fully exercisable and testable before a real
 * detector exists, without ever fabricating a detected language.
 *
 * This is a deliberate, fully-implemented stand-in — not a `TODO` — and
 * is expected to be replaced (via
 * [com.nimbuskey.ime.translation.core.di.LanguageDetectionModule]) once a
 * real detector is introduced in a later roadmap phase; no other class
 * depends on it being the *only* [LanguageDetector], only on *some*
 * [LanguageDetector] being bound.
 */
@Singleton
class UnavailableLanguageDetector @Inject constructor() : LanguageDetector {

    override val detectorId: String = "unavailable"

    override suspend fun detect(text: String): LanguageDetectionResult {
        return LanguageDetectionResult.Unavailable(
            reason = "No language detector is installed yet (Phase 4.3.1: architecture only)."
        )
    }
}
