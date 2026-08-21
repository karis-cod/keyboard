package com.nimbuskey.ime.language.pack.ui

import com.nimbuskey.ime.language.pack.LanguagePackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel-equivalent for the Language Downloads / Offline Models screen
 * (PRD §18.7; SRS §14.1). Mirrors
 * [com.nimbuskey.ime.language.LanguageSelectionViewModel]'s shape exactly:
 * manually constructed by whichever call site owns it, [CoroutineScope]
 * cancelled explicitly via [onCleared] rather than
 * `androidx.lifecycle.ViewModel`.
 *
 * Triggers an initial [LanguagePackManager.refreshCatalogue] on
 * construction so the screen shows the current server catalogue on first
 * open, in addition to whatever was already persisted locally from a
 * previous session (which [LanguagePackManager.packs] already reflects
 * immediately, before the network round-trip completes).
 */
class LanguagePackListViewModel(
    private val languagePackManager: LanguagePackManager
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(LanguagePackListUiState())
    val uiState: StateFlow<LanguagePackListUiState> = _uiState.asStateFlow()

    init {
        languagePackManager.packs
            .onEach { packs -> _uiState.update { it.copy(packs = packs) } }
            .launchIn(scope)

        refreshCatalogue()
    }

    fun onAction(action: LanguagePackListAction) {
        when (action) {
            LanguagePackListAction.RefreshCatalogue -> refreshCatalogue()
            is LanguagePackListAction.Download -> scope.launch { languagePackManager.download(action.packId) }
            is LanguagePackListAction.Pause -> scope.launch { languagePackManager.pause(action.packId) }
            is LanguagePackListAction.Resume -> scope.launch { languagePackManager.resume(action.packId) }
            is LanguagePackListAction.Delete -> scope.launch { languagePackManager.delete(action.packId) }
        }
    }

    private fun refreshCatalogue() {
        scope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val succeeded = languagePackManager.refreshCatalogue()
            _uiState.update { it.copy(isRefreshing = false, catalogueSyncFailed = !succeeded) }
        }
    }

    /** Cancels [scope]. Must be called by whichever owner constructs this
     * instance when that owner is torn down (mirrors
     * [com.nimbuskey.ime.language.LanguageSelectionViewModel.onCleared]). */
    fun onCleared() {
        scope.cancel()
    }
}
