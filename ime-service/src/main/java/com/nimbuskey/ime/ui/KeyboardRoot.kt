package com.nimbuskey.ime.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.KeyboardMode
import com.nimbuskey.ime.keyboard.KeyboardPanel
import com.nimbuskey.ime.keyboard.KeyboardUiState
import com.nimbuskey.ime.keyboard.layout.KeyboardKeySpec
import com.nimbuskey.ime.keyboard.layout.NumberLayout
import com.nimbuskey.ime.keyboard.layout.QwertyLayout
import com.nimbuskey.ime.keyboard.layout.SymbolLayout

private const val MODE_FADE_DURATION_MS = 160

@Composable
fun KeyboardRoot(
    uiState: KeyboardUiState,
    onAction: (KeyboardAction) -> Unit,
    onClearInternalFocus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth(),
        color = Color(0xFF1B1C1E),
        shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp)
    ) {
        Column {
            KeyboardToolbar(
                isExpanded = uiState.isToolbarExpanded,
                suggestions = uiState.suggestions,
                onAction = onAction
            )

            AnimatedContent(
                targetState = uiState.activePanel,
                transitionSpec = {
                    (fadeIn(tween(150)) togetherWith fadeOut(tween(150)))
                        .using(SizeTransform(sizeAnimationSpec = { _, _ -> snap() }))
                },
                label = "keyboardPanelTransition"
            ) { activePanel ->
                when (activePanel) {
                    KeyboardPanel.MAIN -> MainKeyboardLayout(uiState, onAction)
                    KeyboardPanel.EMOJI -> EmojiPanel(
                        onEmojiClick = { onAction(KeyboardAction.CommitText(it)) },
                        onBackspace = { onAction(KeyboardAction.Backspace) },
                        onBackToKeyboard = { onAction(KeyboardAction.ToggleEmojiPanel) }
                    )
                    KeyboardPanel.CLIPBOARD -> ClipboardPanel(
                        history = uiState.clipboardHistory,
                        onAction = onAction
                    )
                    KeyboardPanel.EDITING -> EditingPanel(
                        onAction = onAction
                    )
                }
            }
        }
    }
}

@Composable
private fun MainKeyboardLayout(
    uiState: KeyboardUiState,
    onAction: (KeyboardAction) -> Unit
) {
    key(uiState.mode) {
        val fade = remember { Animatable(0f) }
        LaunchedEffect(uiState.mode) {
            fade.animateTo(targetValue = 1f, animationSpec = tween(MODE_FADE_DURATION_MS))
        }

        val showNumberRow = uiState.preferences.numberRowEnabled && uiState.mode == KeyboardMode.ALPHABET
        val numberRow = if (showNumberRow) listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map {
            KeyboardKeySpec(it, KeyboardAction.Character(it[0]))
        } else null

        val rows: List<List<KeyboardKeySpec>> = when (uiState.mode) {
            KeyboardMode.ALPHABET -> QwertyLayout.rows
            KeyboardMode.NUMBERS -> NumberLayout.rows
            KeyboardMode.SYMBOLS -> SymbolLayout.rows
        }
        val staggerMiddleRow = uiState.mode == KeyboardMode.ALPHABET

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = fade.value }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (numberRow != null) {
                KeyboardRow(
                    row = numberRow,
                    applyMiddleInset = false,
                    shiftState = uiState.shiftState,
                    preferences = uiState.preferences,
                    imeOptions = uiState.imeOptions,
                    onAction = onAction
                )
            }
            
            rows.forEachIndexed { index, row ->
                KeyboardRow(
                    row = row,
                    applyMiddleInset = staggerMiddleRow && index == 1,
                    shiftState = uiState.shiftState,
                    preferences = uiState.preferences,
                    imeOptions = uiState.imeOptions,
                    onAction = onAction
                )
            }
        }
    }
}

@Composable
private fun KeyboardToolbar(
    isExpanded: Boolean,
    suggestions: List<String>,
    onAction: (KeyboardAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarIconButton(
            icon = if (isExpanded) Icons.Default.ChevronLeft else Icons.Default.ChevronRight,
            contentDescription = "Toggle tools",
            onClick = { onAction(KeyboardAction.ToggleToolbar) }
        )

        AnimatedContent(
            targetState = isExpanded,
            transitionSpec = {
                fadeIn() togetherWith fadeOut()
            },
            label = "toolbarContentTransition",
            modifier = Modifier.weight(1f)
        ) { expanded ->
            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ToolbarIconButton(
                        icon = Icons.Default.ContentPaste,
                        contentDescription = "Clipboard",
                        onClick = { onAction(KeyboardAction.OpenClipboard) }
                    )
                    ToolbarIconButton(
                        icon = Icons.Default.Translate,
                        contentDescription = "Translator",
                        onClick = {
                            // We can use this to toggle a translation-related view if needed
                            // But for now it's just in the toolbar as requested.
                        }
                    )
                    ToolbarIconButton(
                        icon = Icons.Default.TextFormat,
                        contentDescription = "Text Editing",
                        onClick = { onAction(KeyboardAction.ToggleEditingPanel) }
                    )
                    ToolbarIconButton(
                        icon = Icons.Default.Mood,
                        contentDescription = "Emoji",
                        onClick = { onAction(KeyboardAction.ToggleEmojiPanel) }
                    )
                    ToolbarIconButton(
                        icon = Icons.Default.Palette,
                        contentDescription = "Theme",
                        onClick = {}
                    )
                    ToolbarIconButton(
                        icon = Icons.Default.Settings,
                        contentDescription = "Settings",
                        onClick = {
                            onAction(KeyboardAction.OpenSettings)
                            launchNimbusKeySettings(context)
                        }
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    suggestions.forEachIndexed { index, suggestion ->
                        SuggestionChip(
                            text = suggestion,
                            onClick = { onAction(KeyboardAction.InsertSuggestion(suggestion)) },
                            modifier = Modifier.weight(1f)
                        )
                        if (index < suggestions.size - 1) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(24.dp)
                                    .background(Color.White.copy(alpha = 0.1f))
                            )
                        }
                    }
                }
            }
        }

        if (isExpanded) {
            ToolbarIconButton(
                icon = Icons.Default.Mic,
                contentDescription = "Voice",
                onClick = {}
            )
        }
    }
}

@Composable
private fun SuggestionChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        color = Color.Transparent
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = 20.dp),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = Color.White.copy(alpha = 0.7f)
        )
    }
}

private fun launchNimbusKeySettings(context: android.content.Context) {
    val launchIntent = context.packageManager
        .getLaunchIntentForPackage(context.packageName)
        ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    if (launchIntent != null) {
        try {
            context.startActivity(launchIntent)
        } catch (_: ActivityNotFoundException) {
            // No-op
        }
    }
}
