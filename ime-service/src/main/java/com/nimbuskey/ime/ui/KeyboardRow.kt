package com.nimbuskey.ime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.ShiftState
import com.nimbuskey.ime.keyboard.layout.KeyboardKeySpec
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferences

/**
 * A single row of keys (Phase 1A/1B).
 *
 * Distributed via `Modifier.weight` based on each key's [KeyboardKeySpec.weight].
 * Alphabet row 2 receives an optional inset to create the classic QWERTY
 * staggered look.
 */
@Composable
internal fun KeyboardRow(
    row: List<KeyboardKeySpec>,
    applyMiddleInset: Boolean,
    shiftState: ShiftState,
    preferences: KeyboardPreferences,
    imeOptions: Int,
    onAction: (KeyboardAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (applyMiddleInset) 18.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        row.forEach { spec ->
            KeyboardKeyButton(
                spec = spec,
                shiftState = shiftState,
                preferences = preferences,
                imeOptions = imeOptions,
                onAction = onAction,
                modifier = Modifier.weight(spec.weight)
            )
        }
    }
}
