package com.nimbuskey.ime.translation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.translation.TranslationPanelAction

/**
 * Redesigned toolbar for Phase 3B UI benchmark.
 */
@Composable
internal fun TranslationPanelActionToolbar(
    onAction: (TranslationPanelAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left: Expand icon
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.size(24.dp)
        )

        // Middle: Suggestions (Placeholder to match screenshot)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SuggestionText("vandals")
            SuggestionDivider()
            SuggestionText("vandal")
        }

        // Right: Translate icon
        Icon(
            imageVector = Icons.Filled.Translate,
            contentDescription = "Translate",
            tint = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SuggestionText(text: String) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 12.dp)
    )
}

@Composable
private fun SuggestionDivider() {
    Spacer(
        modifier = Modifier
            .width(1.dp)
            .height(16.dp)
            .padding(vertical = 2.dp)
            .padding(horizontal = 1.dp)
            .padding(bottom = 0.dp) // Just a vertical line
    )
    // Using Text as divider for simplicity to match screenshot look
    Text("|", color = Color.White.copy(alpha = 0.3f), fontSize = 14.sp)
}
