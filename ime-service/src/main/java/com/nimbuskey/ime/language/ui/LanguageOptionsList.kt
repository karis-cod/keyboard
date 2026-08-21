package com.nimbuskey.ime.language.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nimbuskey.ime.language.Language

private const val SELECTED_GLYPH = "\u2713" // ✓

/**
 * Scrollable list of every [Language] in
 * [com.nimbuskey.ime.language.LanguageSelectionUiState.availableLanguages],
 * with [selectedLanguage] highlighted (PRD §6.1.2 "Users can select from
 * the full supported language list").
 *
 * Tapping any row — including the one matching the *other* slot's current
 * language — simply dispatches [onLanguageSelected]; same-language
 * conflicts are already resolved by
 * [com.nimbuskey.ime.language.LanguageRepository.selectSourceLanguage] and
 * [com.nimbuskey.ime.language.LanguageRepository.selectTargetLanguage]
 * (swap-instead-of-duplicate), so this list does not need to special-case
 * or disable any row itself.
 */
@Composable
internal fun LanguageOptionsList(
    languages: List<Language>,
    selectedLanguage: Language,
    onLanguageSelected: (Language) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(languages, key = { it.code }) { language ->
            LanguageOptionRow(
                language = language,
                isSelected = language == selectedLanguage,
                onClick = { onLanguageSelected(language) }
            )
        }
    }
}

/**
 * Single selectable language row. Rounded 12dp corners keep it visually
 * distinct from, but consistent with, the 16dp cards and 20dp chips used
 * elsewhere on this screen — all within the Design System's 16–20dp
 * range.
 */
@Composable
private fun LanguageOptionRow(
    language: Language,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = language.nativeName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (language.nativeName != language.englishName) {
                    Text(
                        text = language.englishName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isSelected) {
                Text(
                    text = SELECTED_GLYPH,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
