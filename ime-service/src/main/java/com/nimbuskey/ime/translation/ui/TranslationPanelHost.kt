package com.nimbuskey.ime.translation.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferences
import com.nimbuskey.ime.translation.TranslationPanelAction
import com.nimbuskey.ime.translation.TranslationPanelEvent
import com.nimbuskey.ime.translation.TranslationPanelUiState
import com.nimbuskey.ime.translation.TranslationPanelViewModel

private const val EXPAND_COLLAPSE_DURATION_MS = 200
private const val UNDO_ROW_ANIMATION_MS = 150

/**
 * Root Compose surface for the Translation Panel. Redesigned for Phase 3B.
 *
 * Phase 4.6.1 (Translation UX & Keyboard Integration): also collects
 * [TranslationPanelViewModel.events] for haptic confirmation on
 * insert/undo, and renders the brief post-insertion "Inserted • Undo" row
 * driven by [TranslationPanelUiState.lastInsertion] — the Design System's
 * "no full-screen interruptions or modal dialogs" rules out a Toast/Snackbar
 * for this, so the confirmation lives inline in the panel itself, the same
 * way translation errors already do (Phase 3F).
 */
@Composable
fun TranslationPanelHost(
    uiState: TranslationPanelUiState,
    viewModel: TranslationPanelViewModel,
    modifier: Modifier = Modifier,
    keyboardPreferences: KeyboardPreferences = KeyboardPreferences()
) {
    // Reuses the exact haptic-feedback call/preference-gating pattern
    // KeyboardKeyButton already uses for every physical key press, so
    // insert/undo confirmation feels consistent with the rest of the
    // keyboard rather than introducing a second feedback convention.
    val view = LocalView.current
    val contentVisibleState = remember {
        MutableTransitionState(uiState.isContentVisible)
    }.apply { targetState = uiState.isContentVisible }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (keyboardPreferences.hapticFeedbackEnabled) {
                when (event) {
                    TranslationPanelEvent.TranslationInserted,
                    TranslationPanelEvent.TranslationUndone ->
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    else -> {}
                }
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0xFF1B1C1E),
        shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Instructional header (always visible in Phase 3B per benchmark)
            Text(
                text = "Tap translation to type it - Web",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 6.dp)
            )

            // The main content area (cards) can be collapsed if required,
            // but for Step 1 restoration we ensure it's visible.
            AnimatedVisibility(
                visibleState = contentVisibleState,
                enter = fadeIn(tween(EXPAND_COLLAPSE_DURATION_MS)) +
                    expandVertically(tween(EXPAND_COLLAPSE_DURATION_MS)),
                exit = fadeOut(tween(EXPAND_COLLAPSE_DURATION_MS)) +
                    shrinkVertically(tween(EXPAND_COLLAPSE_DURATION_MS))
            ) {
                TranslationPanelContentArea(
                    uiState = uiState,
                    viewModel = viewModel,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Post-insertion confirmation + Undo (Phase 4.6.1). Only
            // rendered while uiState.lastInsertion is non-null — the
            // ViewModel (not this composable) owns when that expires
            // (undo window elapsed, host field changed, panel closed),
            // so this row simply reflects state rather than running its
            // own timer.
            AnimatedVisibility(
                visible = uiState.lastInsertion != null,
                enter = fadeIn(tween(UNDO_ROW_ANIMATION_MS)) +
                    expandVertically(tween(UNDO_ROW_ANIMATION_MS)),
                exit = fadeOut(tween(UNDO_ROW_ANIMATION_MS)) +
                    shrinkVertically(tween(UNDO_ROW_ANIMATION_MS))
            ) {
                InsertionConfirmationRow(
                    onUndoClick = { viewModel.onAction(TranslationPanelAction.UndoLastInsertion) }
                )
            }
        }
    }
}

@Composable
private fun InsertionConfirmationRow(
    onUndoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = Color(0xFF6FCF97),
            modifier = Modifier.padding(end = 2.dp)
        )
        Text(
            text = "Translation inserted",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onUndoClick
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Undo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(2.dp)
            )
            Text(
                text = "Undo",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
