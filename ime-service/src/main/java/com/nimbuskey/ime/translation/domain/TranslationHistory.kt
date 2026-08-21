package com.nimbuskey.ime.translation.domain

/**
 * A single completed translation, recorded by [DefaultTranslationRepository]
 * whenever a [TranslationSession]'s request resolves to
 * [TranslationState.Completed] (PRD §6.2.1 Translation History — P1
 * feature; this model is the domain-layer foundation for it, built ahead
 * of the P1 UI per the roadmap's "build the architecture first"
 * guidance).
 *
 * Phase 3A scope: held only in [DefaultTranslationRepository]'s in-memory
 * [TranslationRepository.history] `StateFlow`, capped to a bounded number
 * of most-recent entries. No on-disk persistence (Room) is introduced in
 * this phase — PRD §6.2.1 ("history persists across sessions, subject to
 * user privacy settings") and SRS §6.7 (in-session-only cache, "explicitly
 * not persisted to disk in V1") both describe *future* persistence
 * decisions, not a Phase 3A requirement.
 *
 * @property id A repository-generated, opaque, unique identifier for this
 * history entry.
 * @property sessionId The [TranslationSession.id] this entry was recorded
 * against, so a future History UI (PRD §6.2.1) could group entries by
 * session if useful.
 * @property sourceText The original text that was translated.
 * @property translatedText The engine's output, mirroring
 * [TranslationState.Completed.translatedText].
 * @property sourceLanguageCode The source language code in effect when
 * this translation completed.
 * @property targetLanguageCode The target language code in effect when
 * this translation completed.
 * @property engineId Which [com.nimbuskey.ime.translation.core.TranslationEngine]
 * produced this result, mirroring [TranslationState.Completed.engineId].
 * @property translatedAt Wall-clock time (`System.currentTimeMillis()`)
 * this entry was recorded.
 */
data class TranslationHistory(
    val id: String,
    val sessionId: String,
    val sourceText: String,
    val translatedText: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String,
    val engineId: String,
    val translatedAt: Long
)
