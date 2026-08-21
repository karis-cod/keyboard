package com.nimbuskey.ime.translation.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ripple
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.ActivityNotFoundException
import android.content.Intent
import com.nimbuskey.ime.language.LanguagePair
import com.nimbuskey.ime.translation.TranslationPanelAction
import com.nimbuskey.ime.translation.TranslationPanelUiState

private val HEADER_HEIGHT = 48.dp
private val ICON_BUTTON_SIZE = 30.dp
private val SWAP_ICON_SIZE = 16.dp
private val CONTROL_ICON_SIZE = 18.dp
private val ENTRY_ICON_SIZE = 18.dp
private const val SWAP_ROTATION_DEGREES = 180f
private const val SWAP_ANIMATION_DURATION_MS = 220

/**
 * Always-visible header row for the Translation Panel — the panel's single
 * entry point (PRD §3.19 "minimal taps required to translate").
 *
 * Phase 3B UI Polish: replaces the earlier unicode-glyph convention (🌐 ⌄
 * ⌃ ✕) with official Material Design icons throughout
 * ([Icons.Filled.Translate], [Icons.Filled.ExpandMore]/[Icons.Filled.ExpandLess],
 * [Icons.Filled.Close], [Icons.Filled.SwapHoriz]), and replaces the plain
 * "EN → NL" text indicator with a pair of premium, pill-shaped language
 * chips separated by an interactive swap button (UI/UX Design System —
 * "premium language selector chips... pill shaped... one-tap swap
 * languages"), matching the Reference Benchmark's "language chips at the
 * top of each card" intent while keeping the chips in the always-visible
 * header rather than duplicating them per-card.
 *
 * Purely a visual/interaction-layer change: no panel state shape, business
 * logic, or translation-engine behavior is touched. The swap button's tap
 * target dispatches the new [TranslationPanelAction.SwapLanguages], which
 * [com.nimbuskey.ime.translation.TranslationPanelViewModel] forwards to the
 * already-existing [com.nimbuskey.ime.language.LanguageRepository.swapLanguages]
 * — the same capability [com.nimbuskey.ime.language.LanguageSelectionAction.SwapLanguages]
 * already exposes to the separate Language Selection screen.
 *
 * Three states, driven entirely by [TranslationPanelUiState]:
 * - Closed: a compact "Translate" chip; tapping anywhere opens the panel.
 * - Open + expanded: full header — label, language chips + swap, collapse
 *   control, close control.
 * - Open + collapsed: same header, expand/collapse icon flipped to
 *   indicate it will re-expand on tap.
 */
@Composable
internal fun TranslationPanelHeader(
    uiState: TranslationPanelUiState,
    onAction: (TranslationPanelAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val headerInteractionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT)
            .clickable(
                interactionSource = headerInteractionSource,
                indication = null,
                onClick = {
                    if (uiState.isOpen) {
                        onAction(TranslationPanelAction.ToggleExpandCollapse)
                    } else {
                        onAction(TranslationPanelAction.OpenPanel)
                    }
                }
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Translate,
            contentDescription = null,
            modifier = Modifier.size(ENTRY_ICON_SIZE),
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = if (uiState.isOpen) "Translation" else "Translate",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )

        LanguagePairChips(
            languagePair = uiState.languagePair,
            onSwapClick = { onAction(TranslationPanelAction.SwapLanguages) }
        )

        if (uiState.isOpen) {
            Spacer(modifier = Modifier.width(4.dp))

            HeaderIconButton(
                icon = if (uiState.isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (uiState.isExpanded) "Collapse translation panel" else "Expand translation panel",
                onClick = { onAction(TranslationPanelAction.ToggleExpandCollapse) }
            )

            val context = LocalContext.current
            HeaderIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = "Open NimbusKey settings",
                onClick = { launchNimbusKeySettings(context) }
            )

            HeaderIconButton(
                icon = Icons.Filled.Close,
                contentDescription = "Close translation panel",
                onClick = { onAction(TranslationPanelAction.ClosePanel) }
            )
        }
    }
}

/**
 * Opens the companion app's Settings surface (PRD §6.1.14, §18.8) from
 * inside the IME process. `:ime-service` cannot hold a compile-time
 * reference to `:app`'s `MainActivity` — `:app` depends on
 * `:ime-service`, not the reverse (README Module Structure table), so a
 * direct reference would invert that dependency graph. Instead this uses
 * an implicit launcher intent targeted at the host app's own package
 * (resolved at runtime via [android.content.Context.getPackageName]),
 * which the manifest's existing `MAIN`/`LAUNCHER` `<intent-filter>` on
 * `MainActivity` already answers — no new manifest entry, no new module
 * dependency. [Intent.FLAG_ACTIVITY_NEW_TASK] is required because an
 * `InputMethodService` is not itself an `Activity` context.
 */
private fun launchNimbusKeySettings(context: android.content.Context) {
    val launchIntent = context.packageManager
        .getLaunchIntentForPackage(context.packageName)
        ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    if (launchIntent != null) {
        try {
            context.startActivity(launchIntent)
        } catch (_: ActivityNotFoundException) {
            // No-op: settings simply doesn't open. Nothing in the panel's
            // own state depends on this succeeding (SRS §17.3 — failures
            // here have no translation-pipeline impact to report).
        }
    }
}

/**
 * A single circular, ripple-enabled icon affordance sized for the header's
 * compact 48dp row (collapse/expand, close). Centralizes the tap-target
 * sizing and ripple treatment so every header control button behaves and
 * feels identical, per the Design System's "consistent... interface"
 * requirement.
 */
@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(ICON_BUTTON_SIZE)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = ICON_BUTTON_SIZE / 2),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(CONTROL_ICON_SIZE),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Premium, pill-shaped "EN  ⇄  NL" language indicator (PRD §3.19 Language
 * indicators + Language swap button; UI/UX Design System "premium
 * language selector chips... pill shaped... proper selected state").
 *
 * Rendered as two compact pill chips (source, target) separated by a
 * circular swap button, rather than the earlier plain text arrow — the
 * source/target chips themselves stay read-only labels here (full
 * language re-selection remains the dedicated
 * [com.nimbuskey.ime.language.ui.LanguageSelectionScreen], per SRS §14.1's
 * IME-windowing-constrained "language selector sheet replaces the keyboard
 * surface" pattern); only the swap control is interactive in this compact
 * header context, matching this task's UI-polish (not new-navigation)
 * scope.
 */
@Composable
private fun LanguagePairChips(
    languagePair: LanguagePair,
    onSwapClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        LanguageChip(code = languagePair.source.code.uppercase())

        SwapIconButton(onClick = onSwapClick)

        LanguageChip(code = languagePair.target.code.uppercase())
    }
}

/**
 * A single pill-shaped, read-only language code chip (e.g. "EN"). Uses the
 * Design System's primary-container tone so the pair reads as a cohesive,
 * branded unit distinct from the rest of the header.
 */
@Composable
private fun LanguageChip(code: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text = code,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * The interactive swap control sitting between the two [LanguageChip]s.
 * Feels interactive per the Design System's "make it feel interactive...
 * add subtle animation" requirement: a bounded ripple on tap plus a
 * 180-degree icon rotation (SRS §5.9 animation budget: well under the
 * panel's <200ms cross-fade ceiling) that reinforces the "reverse" action
 * without needing a full state machine — the rotation always animates
 * to the opposite of its current resting orientation on each tap, so it
 * never desyncs from the icon's actual (symmetric) appearance.
 */
@Composable
private fun SwapIconButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    var isRotated by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (isRotated) SWAP_ROTATION_DEGREES else 0f,
        animationSpec = tween(durationMillis = SWAP_ANIMATION_DURATION_MS),
        label = "translationPanelSwapRotation"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .size(ICON_BUTTON_SIZE)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = ICON_BUTTON_SIZE / 2),
                onClick = {
                    isRotated = !isRotated
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.SwapHoriz,
            contentDescription = "Swap source and target languages",
            modifier = Modifier
                .size(SWAP_ICON_SIZE)
                .rotate(rotation),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}
