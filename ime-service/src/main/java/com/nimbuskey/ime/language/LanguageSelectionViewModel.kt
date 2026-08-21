package com.nimbuskey.ime.language

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel-equivalent for Language Selection (PRD §6.1.2, §3.17; SRS
 * §14.1 "Language Setup / Selection" — Android app + IME quick-switch).
 *
 * Mirrors [com.nimbuskey.ime.keyboard.KeyboardViewModel] and
 * `com.nimbuskey.ime.translation.TranslationPanelViewModel`'s shape: a
 * single instance created once by whichever call-site owns it (the future
 * companion-app Language Setup screen and/or the keyboard's future
 * quick-switch control), with its [CoroutineScope] explicitly cancelled via
 * [onCleared] rather than relying on `androidx.lifecycle.ViewModel`'s
 * lifecycle-owner-driven cleanup — consistent with the rest of this module
 * (AI Development Guide: "Avoid unnecessary abstractions").
 *
 * Because [LanguageRepository] is a Hilt [javax.inject.Singleton] shared
 * across `:app` and `:ime-service` (the same pattern as
 * [com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository]), any
 * number of [LanguageSelectionViewModel] instances — one per screen/surface
 * — stay in sync automatically, since they all collect the same underlying
 * [LanguageRepository.languagePair] flow.
 *
 * Phase 2B-1 scope: state-management foundation only. No screen is wired
 * up against this instance yet.
 */
class LanguageSelectionViewModel(
    private val repository: LanguageRepository
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(
        LanguageSelectionUiState(
            availableLanguages = repository.availableLanguages,
            languagePair = repository.languagePair.value
        )
    )
    val uiState: StateFlow<LanguageSelectionUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            repository.languagePair.collect { pair ->
                _uiState.update { it.copy(languagePair = pair) }
            }
        }
    }

    /** Single entry point for every Language Selection intent, mirroring
     * [com.nimbuskey.ime.keyboard.KeyboardViewModel.onAction]. */
    fun onAction(action: LanguageSelectionAction) {
        when (action) {
            is LanguageSelectionAction.SelectSourceLanguage ->
                repository.selectSourceLanguage(action.language)
            is LanguageSelectionAction.SelectTargetLanguage ->
                repository.selectTargetLanguage(action.language)
            LanguageSelectionAction.SwapLanguages ->
                repository.swapLanguages()
        }
    }

    /** Cancels [scope]. Must be called by whichever owner constructs this
     * instance when that owner is torn down, mirroring
     * `KeyboardViewModel.onCleared()`'s contract. */
    fun onCleared() {
        scope.cancel()
    }
}
