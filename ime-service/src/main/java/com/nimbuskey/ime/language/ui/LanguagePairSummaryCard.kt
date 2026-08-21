package com.nimbuskey.ime.language.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.language.Language
import com.nimbuskey.ime.language.LanguagePair

private const val SWAP_GLYPH = "\u21C4" // ⇄

/**
 * SRS §5.6 `LanguagePairChip` sub-component with its swap `IconButton`,
 * rendered as source chip → swap control → target chip (PRD §3.19
 * Language indicators, "Clear source → target language labels", and
 * Language swap button, "One-tap control to reverse source/target
 * languages for the current session").
 *
 * Reuses the same card styling already established by
 * [com.nimbuskey.app.settings.SettingsScreen]'s cards (16dp rounded
 * corners, `surfaceContainer`), keeping this screen visually consistent
 * with the rest of the companion app rather than introducing a new card
 * treatment.
 */
@Composable
internal fun LanguagePairSummaryCard(
    languagePair: LanguagePair,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LanguageChip(language = languagePair.source, modifier = Modifier.weight(1f))

            SwapButton(onClick = onSwap)

            LanguageChip(language = languagePair.target, modifier = Modifier.weight(1f))
        }
    }
}

/** Compact source/target language display, e.g. code "EN" + "English". */
@Composable
private fun LanguageChip(language: Language, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = language.code.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = language.englishName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** One-tap swap control (PRD §3.19 Language swap button). */
@Composable
private fun SwapButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .size(40.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = SWAP_GLYPH,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
