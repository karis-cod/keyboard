package com.nimbuskey.ime.language.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.R
import com.nimbuskey.ime.language.LanguageSelectionAction
import com.nimbuskey.ime.language.LanguageSelectionUiState

private const val BACK_GLYPH = "\u2190" // ←

/**
 * Companion-app "Language Setup / Selection" screen (PRD §6.1.2, §3.17;
 * SRS §14.1 "Language Setup / Selection" — Android app entry point).
 *
 * Phase 2B-2 scope: pure UI, wired directly to the existing
 * [com.nimbuskey.ime.language.LanguageSelectionViewModel] foundation from
 * Phase 2B-1 — no new state, persistence, or business logic is introduced
 * here. Displays the current [LanguageSelectionUiState.languagePair] with a
 * one-tap swap control ([LanguagePairSummaryCard]), and lets the user pick
 * a new source or target language from
 * [LanguageSelectionUiState.availableLanguages] ([LanguageOptionsSection]).
 *
 * Stateless by design, mirroring
 * [com.nimbuskey.ime.translation.ui.TranslationPanelHost]'s
 * `(uiState, onAction)` shape: the caller owns and constructs the
 * `LanguageSelectionViewModel` and passes its `uiState` and `onAction`
 * reference straight through, so this screen has no knowledge of where the
 * ViewModel instance comes from (companion app today; a future IME
 * quick-switch surface could reuse the same composables later without
 * modification).
 */
@Composable
fun LanguageSelectionScreen(
    uiState: LanguageSelectionUiState,
    onAction: (LanguageSelectionAction) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        LanguageSelectionHeader(onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LanguagePairSummaryCard(
                languagePair = uiState.languagePair,
                onSwap = { onAction(LanguageSelectionAction.SwapLanguages) }
            )

            LanguageOptionsSection(
                uiState = uiState,
                onAction = onAction,
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 12.dp)
            )
        }
    }
}

/**
 * Simple back-navigation header. Follows the same unicode-glyph convention
 * already used for the Translation Panel's header controls
 * ([com.nimbuskey.ime.translation.ui.TranslationPanelHeader]'s chevron/close
 * glyphs) rather than pulling in an icon-font dependency this module does
 * not otherwise have.
 */
@Composable
private fun LanguageSelectionHeader(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val backInteractionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = BACK_GLYPH,
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clickable(
                    interactionSource = backInteractionSource,
                    indication = null,
                    onClick = onBack
                )
                .padding(8.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.language_selection_title),
            style = MaterialTheme.typography.titleMedium
        )
    }
}
