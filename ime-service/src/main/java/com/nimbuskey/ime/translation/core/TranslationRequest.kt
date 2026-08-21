package com.nimbuskey.ime.translation.core

/**
 * A single, immutable request to translate [sourceText] from
 * [sourceLanguageCode] to [targetLanguageCode] (SRS §6.3 `TranslateRequest`,
 * PRD §3.18).
 *
 * Phase 2C-2A foundation scope: this is the provider-agnostic request
 * shape shared by [TranslationCoordinator] and every [TranslationEngine]
 * implementation. It deliberately carries plain [String] language codes
 * rather than [com.nimbuskey.ime.language.Language] — the translation
 * architecture must stay decoupled from the UI-facing language catalogue
 * (AI Development Guide: "Clearly separated responsibilities"), so a
 * caller (e.g. the future Translation Suggestion Engine, SRS §6) is
 * responsible for resolving a [com.nimbuskey.ime.language.LanguagePair]
 * down to codes before constructing a request.
 *
 * No validation logic lives on this class by design — per this phase's
 * instructions, "all business logic" (including request validation)
 * belongs in [TranslationCoordinator], not in the model itself.
 */
data class TranslationRequest(
    val sourceText: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String
)
