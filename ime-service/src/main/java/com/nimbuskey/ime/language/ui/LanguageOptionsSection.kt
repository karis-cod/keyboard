package com.nimbuskey.ime.language.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nimbuskey.ime.R
import com.nimbuskey.ime.language.LanguageSelectionAction
import com.nimbuskey.ime.language.LanguageSelectionUiState

/**
 * Which side of the active [com.nimbuskey.ime.language.LanguagePair] the
 * language list below is currently editing. This is purely local UI state
 * — [LanguageSelectionUiState] itself has no notion of an "active slot,"
 * only the resulting [LanguageSelectionAction] dispatched on a language tap
 * matters to the ViewModel/repository — so it stays private to this file
 * rather than becoming part of the shared state model (AI Development
 * Guide: "Avoid unnecessary abstractions").
 */
private enum class LanguageSlot { SOURCE, TARGET }

/**
 * Owns the source/target tab selection and renders the matching
 * [LanguageOptionsList] beneath it — the tab row and list are always shown
 * together, so they're grouped into a single section rather than being
 * wired up separately at the [LanguageSelectionScreen] call site.
 */
@Composable
internal fun LanguageOptionsSection(
    uiState: LanguageSelectionUiState,
    onAction: (LanguageSelectionAction) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSlot by remember { mutableStateOf(LanguageSlot.SOURCE) }

    Column(modifier = modifier.fillMaxWidth()) {
        LanguageSlotTabRow(
            selectedSlot = selectedSlot,
            onSlotSelected = { selectedSlot = it }
        )

        val selectedLanguage = when (selectedSlot) {
            LanguageSlot.SOURCE -> uiState.languagePair.source
            LanguageSlot.TARGET -> uiState.languagePair.target
        }

        LanguageOptionsList(
            languages = uiState.availableLanguages,
            selectedLanguage = selectedLanguage,
            onLanguageSelected = { language ->
                val action = when (selectedSlot) {
                    LanguageSlot.SOURCE -> LanguageSelectionAction.SelectSourceLanguage(language)
                    LanguageSlot.TARGET -> LanguageSelectionAction.SelectTargetLanguage(language)
                }
                onAction(action)
            },
            modifier = Modifier.weight(1f)
        )
    }
}

/** Two-tab switch between editing the source and target language lists. */
@Composable
private fun LanguageSlotTabRow(
    selectedSlot: LanguageSlot,
    onSlotSelected: (LanguageSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedIndex = when (selectedSlot) {
        LanguageSlot.SOURCE -> 0
        LanguageSlot.TARGET -> 1
    }

    TabRow(
        selectedTabIndex = selectedIndex,
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        Tab(
            selected = selectedSlot == LanguageSlot.SOURCE,
            onClick = { onSlotSelected(LanguageSlot.SOURCE) },
            text = { Text(stringResource(R.string.language_selection_tab_source)) }
        )
        Tab(
            selected = selectedSlot == LanguageSlot.TARGET,
            onClick = { onSlotSelected(LanguageSlot.TARGET) },
            text = { Text(stringResource(R.string.language_selection_tab_target)) }
        )
    }
}
