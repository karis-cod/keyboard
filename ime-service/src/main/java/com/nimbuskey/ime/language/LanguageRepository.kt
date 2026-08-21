package com.nimbuskey.ime.language

import com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Service/data layer for Language Selection (PRD §6.1.2, §3.17; SRS §5.6
 * `LanguagePairChip` sub-component, §14.1 "Language Setup / Selection" —
 * Android app + IME quick-switch).
 *
 * A single shared source of truth — the same "one Hilt [Singleton] read
 * from both `:app` and `:ime-service`" pattern already used by
 * [KeyboardPreferencesRepository] — so the companion-app Language Setup
 * screen ([com.nimbuskey.ime.language.ui.LanguageSelectionScreen]) and the
 * keyboard's Translation Panel
 * ([com.nimbuskey.ime.translation.TranslationPanelViewModel]) always agree
 * on the active [LanguagePair] (Phase 2C-1 integration requirement).
 *
 * Phase 2C-1: [languagePair] is now restored from, and persisted to,
 * [KeyboardPreferencesRepository] — "the existing preferences repository"
 * — instead of always starting from the PRD §3.17 default pair on every
 * process start. [availableLanguages] remains the Phase 2B-1 in-memory
 * static catalogue (SRS §11.8's server-backed registry is a later
 * addition); persistence only concerns the current *selection* out of
 * that catalogue.
 */
@Singleton
class LanguageRepository @Inject constructor(
    private val keyboardPreferencesRepository: KeyboardPreferencesRepository
) {

    /** Static catalogue of languages selectable as a source or target.
     * Foundation-phase sample data (SRS §11.8's server-backed registry is
     * a later addition); every entry is assumed usable as either role. */
    val availableLanguages: List<Language> = SupportedLanguages.ALL

    // Restored synchronously at construction time (SharedPreferences reads
    // are already synchronous/in-memory-cached by the platform, matching
    // KeyboardPreferencesRepository's own readFromDisk() pattern), so this
    // Hilt Singleton's very first observed value is already the
    // last-persisted pair — this is what satisfies "restore the language
    // pair when the keyboard starts": NimbusKeyImeService.onCreate()
    // reads this repository strictly after Hilt has constructed it.
    private val _languagePair = MutableStateFlow(restoreLanguagePair())

    /** Currently selected source/target languages (PRD §3.19 Language
     * indicators, e.g. "EN -> NL"). */
    val languagePair: StateFlow<LanguagePair> = _languagePair.asStateFlow()

    /**
     * Sets the source language. If [language] matches the current target,
     * the pair is swapped instead of producing a degenerate same-language
     * selection (mirrors the one-tap swap affordance in PRD §3.19 rather
     * than allowing an invalid pair).
     */
    fun selectSourceLanguage(language: Language) {
        applyAndPersist { current ->
            when (language) {
                current.target -> current.swapped()
                current.source -> current
                else -> current.copy(source = language)
            }
        }
    }

    /** Sets the target language, with the same same-language guard as
     * [selectSourceLanguage]. */
    fun selectTargetLanguage(language: Language) {
        applyAndPersist { current ->
            when (language) {
                current.source -> current.swapped()
                current.target -> current
                else -> current.copy(target = language)
            }
        }
    }

    /** One-tap reverse of source/target (PRD §3.19 Language swap button). */
    fun swapLanguages() {
        applyAndPersist { it.swapped() }
    }

    /**
     * Computes the next [LanguagePair] from [transform], publishes it to
     * every collector of [languagePair] (Translation Panel, Language
     * Selection screen), and persists it via
     * [KeyboardPreferencesRepository.setLanguagePair] — every mutation
     * goes through this single path so the in-memory state and the
     * on-disk state can never drift apart.
     */
    private fun applyAndPersist(transform: (LanguagePair) -> LanguagePair) {
        val next = transform(_languagePair.value)
        _languagePair.value = next
        keyboardPreferencesRepository.setLanguagePair(
            sourceLanguageCode = next.source.code,
            targetLanguageCode = next.target.code
        )
    }

    /**
     * Resolves the persisted [com.nimbuskey.ime.keyboard.settings.LanguagePairPreference]
     * back into a full [LanguagePair] via [SupportedLanguages.findByCode],
     * falling back to [SupportedLanguages.DEFAULT_SOURCE]/[SupportedLanguages.DEFAULT_TARGET]
     * for a missing/unrecognized code or a degenerate persisted
     * same-language pair (e.g. corrupted or manually-edited storage).
     */
    private fun restoreLanguagePair(): LanguagePair {
        val persisted = keyboardPreferencesRepository.languagePairPreference.value
        val source = SupportedLanguages.findByCode(persisted.sourceLanguageCode)
            ?: SupportedLanguages.DEFAULT_SOURCE
        val target = SupportedLanguages.findByCode(persisted.targetLanguageCode)
            ?: SupportedLanguages.DEFAULT_TARGET

        return if (source == target) {
            LanguagePair(source = SupportedLanguages.DEFAULT_SOURCE, target = SupportedLanguages.DEFAULT_TARGET)
        } else {
            LanguagePair(source = source, target = target)
        }
    }
}
