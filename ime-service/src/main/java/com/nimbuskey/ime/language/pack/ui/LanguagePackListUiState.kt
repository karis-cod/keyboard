package com.nimbuskey.ime.language.pack.ui

import com.nimbuskey.ime.language.pack.LanguagePack

/**
 * UI state for the Language Downloads / Offline Models screen (PRD §18.7
 * "Lists available language packs with size, download/pause/resume/delete
 * controls, download progress, and current storage usage; surfaces
 * low-storage warnings inline").
 *
 * @property packs Every known [LanguagePack], most recent catalogue sync
 * plus live download state.
 * @property isRefreshing Whether [LanguagePackListViewModel] is currently
 * awaiting [com.nimbuskey.ime.language.pack.LanguagePackManager.refreshCatalogue].
 * @property catalogueSyncFailed Set when the most recent catalogue sync
 * failed (PRD §10.7-style non-disruptive inline state) — the screen keeps
 * showing [packs] from local storage rather than clearing them.
 */
data class LanguagePackListUiState(
    val packs: List<LanguagePack> = emptyList(),
    val isRefreshing: Boolean = false,
    val catalogueSyncFailed: Boolean = false
)
