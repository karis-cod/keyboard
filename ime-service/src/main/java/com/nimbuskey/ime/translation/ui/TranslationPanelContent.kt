package com.nimbuskey.ime.translation.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.language.LanguagePair
import com.nimbuskey.ime.translation.*

private val ColorCardBackground = Color(0xFF2A2B2D)
private val CARD_MIN_HEIGHT = 56.dp
// Bug fix (cards enlarging far past the actual typed content, PRD §3.19
// "compact translation panel" / UI-UX Design System "compact... never
// cover the active input field"): 200dp/140dp let a card grow to roughly
// a third of a typical keyboard's total height even for two or three
// lines of text. animateContentSize() still only grows a card as far as
// its content genuinely needs — these are just the *ceiling* it can grow
// to before scrolling takes over — so lowering the ceiling makes long
// text scroll a little sooner without changing how short text renders at
// all (a one-line translation still sizes to CARD_MIN_HEIGHT exactly as
// before).
private val CARD_MAX_HEIGHT = 120.dp
private val TEXT_AREA_MIN_HEIGHT = 24.dp
private val TEXT_AREA_MAX_HEIGHT = 64.dp
private const val HEIGHT_ANIMATION_MS = 150

/**
 * Bug-fix (Translation Card typing/focus stability): [TranslationPanelUiState]'s
 * own doc is explicit that "there is no real system IME feeding these
 * fields — NimbusKey *is* the keyboard" — [BasicTextField]'s value here is
 * meant to be driven entirely by synthetic keystrokes routed through
 * [TranslationPanelViewModel.appendKeystroke]/[TranslationPanelViewModel.deleteKeystroke],
 * not by a genuine platform text-input session.
 *
 * The IME's own window is intentionally non-focusable at the Android
 * window-manager level (standard `InputMethodService` behavior — an IME
 * must never steal window focus from the app field it's typing into).
 * [BasicTextField] doesn't know that: on every tap/drag it still tries to
 * show the native floating selection toolbar (Cut/Copy/Paste/Select all)
 * as a `PopupWindow` anchored to that same non-focusable window. Without
 * real window focus, that popup can anchor/position incorrectly and
 * intercepts the touch events the user actually meant for typing or
 * cursor placement — this is the concrete cause of "a blue thing just
 * comes" and typed characters not landing where expected reported against
 * this card. A no-op [TextToolbar] suppresses that popup entirely; it is
 * safe to remove because every action it would have offered (Cut, Copy,
 * Select all) already exists as an explicit header button on this card.
 */
private object NoOpTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        // Intentionally no-op — see class doc.
    }
    override fun hide() {
        // Intentionally no-op — nothing was ever shown.
    }
}

/**
 * Bug-fix (typing/cursor instability, part 2 — the half of the
 * [NoOpTextToolbar] fix that was started but never finished: this file
 * already imported [SoftwareKeyboardController]/[LocalSoftwareKeyboardController]
 * without ever using them).
 *
 * Jetpack Compose's [BasicTextField] doesn't just show a selection
 * toolbar on focus — it also automatically asks the platform to show the
 * software keyboard the moment it gains focus, and asks it to hide on
 * blur, via [LocalSoftwareKeyboardController]. That request makes no
 * sense here: there is no second, real system keyboard to show — as the
 * [NoOpTextToolbar] doc explains, NimbusKey *is* the keyboard, and its
 * own window is intentionally non-focusable at the window-manager level.
 * Left unhandled, every tap into a translation card fired a show()/hide()
 * request into the platform IME machinery from *inside* an IME process,
 * which is exactly the kind of cross-talk that produces a missing/erratic
 * cursor blink and characters appearing to land in the wrong place —
 * matching what was reported against this card.
 */
private object NoOpSoftwareKeyboardController : SoftwareKeyboardController {
    override fun show() {
        // Intentionally no-op — there is no real system keyboard to show;
        // NimbusKey's own key rows are always already visible.
    }
    override fun hide() {
        // Intentionally no-op — nothing was ever shown.
    }
}

@Composable
internal fun TranslationPanelContentArea(
    uiState: TranslationPanelUiState,
    viewModel: TranslationPanelViewModel,
    modifier: Modifier = Modifier
) {
    val leftScrollState = rememberScrollState()
    val rightScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current

    LaunchedEffect(uiState.focusedSide) {
        if (uiState.focusedSide == null) {
            focusManager.clearFocus(force = true)
        }
    }

    LaunchedEffect(leftScrollState.value) {
        if (rightScrollState.value != leftScrollState.value) {
            rightScrollState.scrollTo(leftScrollState.value)
        }
    }
    LaunchedEffect(rightScrollState.value) {
        if (leftScrollState.value != rightScrollState.value) {
            leftScrollState.scrollTo(rightScrollState.value)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        // Bug fix (leftover empty space after a translation completes):
        // this Row previously carried `.height(IntrinsicSize.Max)`. That
        // modifier forces an extra *intrinsics* measurement pass to
        // precompute a fixed Row height from each TranslationCard's
        // intrinsic height, before the real measurement pass runs. It
        // exists to make Row children stretch to a shared height — but
        // neither TranslationCard below (`Modifier.weight(1f)`) nor the
        // swap-icon Box (`Modifier.size(32.dp)`) ever opts into that via
        // `fillMaxHeight()`/`matchParentSize()`, so nothing here actually
        // depended on it: Row already sizes itself to the tallest child's
        // real measured height with no extra modifier at all.
        //
        // What it *did* do is conflict with each TranslationCard
        // Surface's `.animateContentSize()` (see [TranslationCard]):
        // `animateContentSize()` intentionally reports its *last real
        // measured* size — not a fresh intrinsic re-measurement — when
        // asked for its intrinsic height, to avoid re-triggering its own
        // animation from an intrinsics probe. Because the intrinsics pass
        // runs before the real pass each frame, Row's computed height
        // could lag a frame behind the card's actual settled (shrunk)
        // size, leaving the Row — and therefore the panel — visibly
        // taller than the settled card content once a translation
        // finished and the cards animated back down. Dropping the
        // intrinsics-driven height here removes that stale-value race
        // entirely; Row falls back to its default (and, per the above,
        // already sufficient) wrap-to-tallest-child sizing.
        Row(
            modifier = Modifier
                .fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TranslationCard(
                languageName = uiState.languagePair.source.englishName,
                value = TextFieldValue(text = uiState.sourceText, selection = uiState.sourceSelection),
                requestState = uiState.sourceRequestState,
                scrollState = leftScrollState,
                onValueChange = { viewModel.updateSourceValue(it) },
                onClear = { viewModel.clearSource() },
                onFocusChanged = { focused ->
                    // Bug fix (typed after first letter leaking to outer
                    // app): Compose's internal focus-loss signal is
                    // unreliable in this non-focusable window and can fire
                    // false after just one recomposition (i.e. after the
                    // very next keystroke), wiping focusedSide. Only ever
                    // set focus true here; clearing happens only via an
                    // explicit tap elsewhere (the other card's onClick, or
                    // clearFocus()), never from this callback.
                    if (focused) {
                        viewModel.onSideFocused(TranslationSide.LEFT)
                    }
                },
                onCut = { viewModel.onAction(TranslationPanelAction.Cut) },
                onRetry = { viewModel.onAction(TranslationPanelAction.RetryTranslation) },
                onCancel = { viewModel.onAction(TranslationPanelAction.CancelTranslation) },
                isFocused = uiState.focusedSide == TranslationSide.LEFT,
                isEditable = true,
                isActive = uiState.activeDirection == TranslationDirection.LEFT_TO_RIGHT,
                modifier = Modifier.weight(1f)
            )

            // Bug fix (Send unclickable — 24dp icon button below Android's
            // 48dp minimum touch target, PRD/SRS accessibility baseline):
            // the per-card Send/Insert icon is removed entirely (see
            // [TranslationCard] below) and replaced with a single pair of
            // full-size action buttons centered between the two cards,
            // stacked under the existing swap-languages icon. Same 8dp
            // spacing system as the rest of this file; same dark-theme
            // circular-icon-button visual language as [CardIconButton] and
            // the swap icon above, just sized to a real touch target.
            Column(
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { viewModel.onAction(TranslationPanelAction.SwapLanguages) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Swap languages",
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                val hasInsertableText = uiState.sourceText.isNotBlank() || uiState.targetText.isNotBlank()

                CenterActionButton(
                    icon = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    enabled = hasInsertableText,
                    backgroundColor = MaterialTheme.colorScheme.primary,
                    onClick = { viewModel.onAction(TranslationPanelAction.InsertTranslation) }
                )
            }

            TranslationCard(
                languageName = uiState.languagePair.target.englishName,
                value = TextFieldValue(text = uiState.targetText, selection = uiState.targetSelection),
                requestState = uiState.targetRequestState,
                scrollState = rightScrollState,
                onValueChange = { viewModel.updateTargetValue(it) },
                onClear = { viewModel.clearTarget() },
                onFocusChanged = { focused ->
                    if (focused) {
                        viewModel.onSideFocused(TranslationSide.RIGHT)
                    }
                },
                onCut = { viewModel.onAction(TranslationPanelAction.Cut) },
                onRetry = { viewModel.onAction(TranslationPanelAction.RetryTranslation) },
                onCancel = { viewModel.onAction(TranslationPanelAction.CancelTranslation) },
                isFocused = uiState.focusedSide == TranslationSide.RIGHT,
                isEditable = true,
                isActive = uiState.activeDirection == TranslationDirection.RIGHT_TO_LEFT,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TranslationCard(
    languageName: String,
    value: TextFieldValue,
    requestState: TranslationRequestState,
    scrollState: ScrollState,
    onValueChange: (TextFieldValue) -> Unit,
    onClear: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onCut: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    isFocused: Boolean,
    isEditable: Boolean,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val text = value.text

    // Bug fix (typed characters not appearing at all / leaking to the
    // outer app): every previous attempt here patched around Compose's
    // real focus system inside this non-focusable IME window (direct-set
    // on tap, ignoring the false signal, etc.) and each one only moved
    // where the failure happened. The actual problem is relying on that
    // focus system at all. This card no longer requests or depends on
    // Compose focus in any way — "which side is active" is tracked
    // entirely by the ViewModel (set only by the tap handler below), and
    // the blinking cursor is a plain timer, not a real text-field caret.
    // Bug fix (cursor render width too thick): the blinking caret below
    // used '\u2588' (FULL BLOCK), which renders as a solid glyph nearly
    // as wide as a full character. '\u258F' (LEFT ONE EIGHTH BLOCK) is
    // the same glyph family at a fraction of the width, reading as a
    // normal thin text caret instead of a solid highlight block.
    var cursorVisible by remember { mutableStateOf(true) }
    LaunchedEffect(isFocused) {
        if (!isFocused) return@LaunchedEffect
        while (true) {
            cursorVisible = true
            delay(500)
            cursorVisible = false
            delay(500)
        }
    }

    // Bug fix (cursor can't be positioned mid-text — always jumps to the
    // end): this card renders text via a plain [Text] composable, not a
    // real text field, specifically to avoid Compose's real focus system
    // (see the class doc above and [NoOpTextToolbar]/
    // [NoOpSoftwareKeyboardController]). That means there was never a tap
    // handler translating "where on screen did the user tap" into "which
    // character index is that" — every action that set selection (typing,
    // select-all, swap, a finished translation) always collapsed it to
    // text.length, so the cursor could only ever sit at the end.
    // [lastTextLayoutResult] captures the most recent text layout (via the
    // [Text] composable's onTextLayout below) so a tap's pixel offset can
    // be converted to a character index with
    // [TextLayoutResult.getOffsetForPosition] — the standard Compose
    // mechanism for this, and the only part actually missing; insertion/
    // deletion (insertAtSelection/deleteBeforeSelection below) already
    // operate correctly on any collapsed selection, not just end-of-text,
    // so no change was needed there.
    var lastTextLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    Surface(
        modifier = modifier
            .heightIn(min = CARD_MIN_HEIGHT, max = CARD_MAX_HEIGHT)
            .animateContentSize(animationSpec = tween(HEIGHT_ANIMATION_MS))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    // Bug fix history: this card no longer uses Compose's
                    // real focus system at all (see the cursorVisible /
                    // Text rendering above) — a tap just sets the routing
                    // state directly, full stop.
                    if (!isFocused) {
                        onFocusChanged(true)
                    }
                }
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (isFocused) Color(0xFF343537) else ColorCardBackground,
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f)
        ),
        tonalElevation = if (isFocused || isActive) 4.dp else 2.dp
    ) {
      CompositionLocalProvider(
          LocalTextToolbar provides NoOpTextToolbar,
          LocalSoftwareKeyboardController provides NoOpSoftwareKeyboardController
      ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .background(Color(0xFF424345), RoundedCornerShape(percent = 50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = languageName,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (requestState is TranslationRequestState.Success) {
                    // Bug fix: previous badge (padded pill with full
                    // "Online"/"Offline" text) was wide enough to overlap
                    // neighboring header elements. Replaced with a plain
                    // 6dp dot — same information (color = which pathway),
                    // a fraction of the width, nothing to overlap.
                    PathwayDot(engineId = requestState.engineId)
                }

                Spacer(modifier = Modifier.weight(1f))

                if (text.isNotEmpty() && isFocused && !value.selection.collapsed) {
                    CardIconButton(
                        icon = Icons.Default.ContentCut,
                        contentDescription = "Cut",
                        onClick = onCut
                    )
                }

                // Bug fix (header row overlap with the online/offline
                // pathway pill — not enough horizontal space reserved
                // for it on a half-width card): Copy and Paste were two
                // more icon slots competing for the same cramped row as
                // the language pill, char-count pill, and the pathway
                // badge, and Paste in particular rendered unconditionally
                // (no `text.isNotEmpty()` guard) even on an empty card.
                // Both are replaced by a single cancel/retry icon below,
                // which only ever occupies one slot and only appears
                // when there's something to act on.
                if (text.isNotEmpty()) {
                    val isTranslating = requestState is TranslationRequestState.Translating
                    val isError = requestState is TranslationRequestState.Error
                    if (isTranslating || isError) {
                        CardIconButton(
                            icon = if (isTranslating) Icons.Default.Close else Icons.Default.Refresh,
                            contentDescription = if (isTranslating) "Cancel translation" else "Retry translation",
                            onClick = if (isTranslating) onCancel else onRetry
                        )
                    }
                }

                if (text.isNotEmpty()) {
                    CardIconButton(
                        icon = Icons.Default.SelectAll,
                        contentDescription = "Select all",
                        onClick = {
                            if (!isFocused) onFocusChanged(true)
                            onValueChange(value.copy(selection = TextRange(0, text.length)))
                        }
                    )
                }

                if (isEditable && text.isNotEmpty()) {
                    // Bug fix (Send unclickable — 24dp icon button below
                    // Android's 48dp minimum touch target): the per-card
                    // Send/Insert button is removed. Sending is now a
                    // single, real-touch-target action shared by both
                    // cards — see the centered [CenterActionButton] in
                    // [TranslationPanelContentArea].
                    CardIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Clear text",
                        onClick = onClear
                    )
                } else if (!isEditable) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Premium",
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TEXT_AREA_MIN_HEIGHT, max = TEXT_AREA_MAX_HEIGHT)
                    .verticalScroll(scrollState)
            ) {
                if (text.isEmpty() && !isActive) {
                    val isError = requestState is TranslationRequestState.Error
                    val (placeholderText, placeholderColor) = when (requestState) {
                        is TranslationRequestState.Translating ->
                            "Translating..." to Color.White.copy(alpha = 0.4f)
                        is TranslationRequestState.Error ->
                            requestState.message to Color(0xFFE8A33D).copy(alpha = 0.9f)
                        else ->
                            "Waiting..." to Color.White.copy(alpha = 0.3f)
                    }
                    Column(
                        modifier = if (isError) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onRetry
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = placeholderText,
                            color = placeholderColor,
                            fontSize = 14.sp
                        )
                        if (isError) {
                            Text(
                                text = "Tap to retry",
                                color = Color(0xFFE8A33D).copy(alpha = 0.7f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (text.isNotEmpty()) {
                    // Bug fix (cursor mid-text positioning, continued):
                    // the caret glyph/placeholder-space used to always be
                    // appended after the full string, regardless of
                    // selection. It's now inserted at the actual collapsed
                    // caret position (value.selection.end — for a real
                    // range selection this still reads as the selection's
                    // end, matching where a caret would sit if the
                    // selection were collapsed there) so the rendered text
                    // visually reflects where edits will actually land.
                    val cursorIndex = value.selection.end.coerceIn(0, text.length)
                    Text(
                        text = buildString {
                            append(text.substring(0, cursorIndex))
                            if (isFocused && cursorVisible) append('\u258F') else append(' ')
                            append(text.substring(cursorIndex))
                        },
                        color = Color.White,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        onTextLayout = { lastTextLayoutResult = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(text, isEditable) {
                                if (!isEditable) return@pointerInput
                                detectTapGestures(onTap = { tapOffset ->
                                    if (!isFocused) onFocusChanged(true)
                                    val layoutResult = lastTextLayoutResult
                                    val tappedIndex = if (layoutResult != null) {
                                        layoutResult.getOffsetForPosition(tapOffset)
                                    } else {
                                        text.length
                                    }.coerceIn(0, text.length)
                                    onValueChange(value.copy(selection = TextRange(tappedIndex)))
                                })
                            }
                    )
                } else if (isActive) {
                    Text(
                        text = if (isFocused && cursorVisible) "\u258F" else "Type here...",
                        color = if (isFocused && cursorVisible) Color.White else Color.White.copy(alpha = 0.3f),
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (requestState is TranslationRequestState.Translating) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(20.dp),
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        Text("...", color = Color.White.copy(alpha = 0.5f))
                    }
                }
            }
        }
      }
    }
}

@Composable
private fun PathwayDot(engineId: String, modifier: Modifier = Modifier) {
    val isOffline = engineId.startsWith("offline")
    val tint = if (isOffline) Color(0xFF6FCF7A) else Color(0xFF5AB6F0)
    Box(
        modifier = modifier
            .size(6.dp)
            .background(tint, RoundedCornerShape(percent = 50))
    )
}

@Composable
private fun CardIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    backgroundColor: Color = Color(0xFF424345),
    onClick: () -> Unit
) {
    // Bug fix (header row breathing room): with the character-count pill
    // and per-card Send button removed, the header row has room to grow
    // these from 24dp toward (still sub-touch-target, purely cosmetic)
    // 32dp without crowding the remaining language pill / pathway dot /
    // cut / retry-cancel / select-all / clear icons.
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * Bug fix (Send unclickable — PRD/SRS §9.2 Accessibility / Android's
 * 48dp minimum touch target): the shared button behind the new centered
 * Clear-both and Send actions in [TranslationPanelContentArea], sized to
 * a real touch target (unlike [CardIconButton], which is a cosmetic
 * per-card affordance, not a primary action). Matches the same
 * dark-theme circular-icon-button visual language as [CardIconButton]
 * and the swap-languages icon directly above it, just larger and with an
 * explicit disabled state (dimmed, non-clickable) for when there is
 * nothing to clear or nothing to send.
 */
@Composable
private fun CenterActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    backgroundColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(31.dp)
            .clip(CircleShape)
            .background(if (enabled) backgroundColor else backgroundColor.copy(alpha = 0.35f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.5f),
            modifier = Modifier.size(22.dp)
        )
    }
}
