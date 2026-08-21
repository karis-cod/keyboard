package com.nimbuskey.ime.ui

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.inputmethod.EditorInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.nimbuskey.ime.keyboard.CursorDirection
import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.ShiftState
import com.nimbuskey.ime.keyboard.layout.KeyboardKeySpec
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferences
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val PRESS_SCALE = 0.94f
private const val PRESS_ANIM_MS = 60
private const val BACKSPACE_INITIAL_DELAY_MS = 400L
private const val BACKSPACE_REPEAT_INTERVAL_MS = 50L
private val KEY_HEIGHT = 54.dp
private val KEY_PREVIEW_WIDTH = 48.dp
private val KEY_PREVIEW_HEIGHT = 60.dp
private val KEY_PREVIEW_VERTICAL_GAP = 12.dp
private val KEY_PREVIEW_FONT_SIZE = 28.sp

private val POPUP_ITEM_SIZE = 44.dp
private val POPUP_ITEM_SPACING = 8.dp
private val POPUP_ROW_PADDING = 8.dp
private const val POPUP_ENTRANCE_ANIM_MS = 120
private const val POPUP_ENTRANCE_INITIAL_SCALE = 0.85f

private val ColorKeyboardKey = Color(0xFF424345)
private val ColorKeyboardSpecialKey = Color(0xFF2D2E30)
private val ColorKeyboardEnterKey = Color(0xFF4CAF50)
private val ColorKeyboardPressed = Color(0xFF5A5B5D)

private val KEY_VARIATIONS = mapOf(
    "a" to listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā"),
    "e" to listOf("è", "é", "ê", "ë", "ē", "ė", "ę"),
    "i" to listOf("ì", "í", "î", "ï", "ī", "į"),
    "o" to listOf("ò", "ó", "ô", "ö", "ø", "œ", "õ", "ō"),
    "u" to listOf("ù", "ú", "û", "ü", "ū"),
    "y" to listOf("ÿ", "ý"),
    "c" to listOf("ç", "ć", "č"),
    "d" to listOf("ď", "đ"),
    "g" to listOf("ğ", "ĝ"),
    "h" to listOf("ĥ"),
    "j" to listOf("ĵ"),
    "k" to listOf("ķ"),
    "l" to listOf("ł", "ľ"),
    "n" to listOf("ñ", "ń", "ň"),
    "r" to listOf("ř"),
    "s" to listOf("ß", "ś", "š"),
    "t" to listOf("ť", "þ"),
    "w" to listOf("ŵ"),
    "z" to listOf("ž", "ź", "ż"),
    "$" to listOf("€", "£", "¥", "₽", "¢", "¤"),
    "?" to listOf("¿"),
    "!" to listOf("¡"),
    "." to listOf("…"),
    "," to listOf(";", ":"),
    ":" to listOf(";"),
    ";" to ":",
    "'" to listOf("‘", "’", "`"),
    "\"" to listOf("„", "“", "”"),
    "(" to listOf("[", "{", "<"),
    ")" to listOf("]", "}", ">"),
    "-" to listOf("–", "—", "•"),
    "&" to listOf("§", "¶"),
    "*" to listOf("★", "†"),
    "+" to listOf("±"),
    "=" to listOf("≈", "≠"),
    "<" to listOf("«", "≤"),
    ">" to listOf("»", "≥"),
    "%" to listOf("‰"),
    "0" to listOf("º"),
    "1" to listOf("¹"),
    "2" to listOf("²"),
    "3" to listOf("³"),
    "4" to listOf("⁴"),
    "5" to listOf("⁵"),
    "6" to listOf("⁶"),
    "7" to listOf("⁷"),
    "8" to listOf("⁸"),
    "9" to listOf("⁹")
)

@Composable
private fun KeyPreviewBubble(text: String, verticalGapPx: Int) {
    Popup(popupPositionProvider = KeyPreviewPositionProvider(verticalGapPx)) {
        Surface(
            modifier = Modifier
                .width(KEY_PREVIEW_WIDTH)
                .height(KEY_PREVIEW_HEIGHT),
            shape = RoundedCornerShape(6.dp),
            color = ColorKeyboardKey,
            tonalElevation = 8.dp,
            shadowElevation = 8.dp
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = KEY_PREVIEW_FONT_SIZE,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private class KeyPreviewPositionProvider(
    private val verticalGapPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val y = anchorBounds.top - popupContentSize.height - verticalGapPx
        return IntOffset(x, y)
    }
}

private fun Density.nearestVariationIndex(
    pointerXPx: Float,
    anchorWidthPx: Float,
    optionCount: Int
): Int {
    if (optionCount <= 1) return 0
    val itemPx = POPUP_ITEM_SIZE.toPx()
    val spacingPx = POPUP_ITEM_SPACING.toPx()
    val paddingPx = POPUP_ROW_PADDING.toPx()
    val pitchPx = itemPx + spacingPx
    val popupWidthPx = 2 * paddingPx + optionCount * itemPx + (optionCount - 1) * spacingPx
    val firstItemCenterFromAnchorCenterPx = -(popupWidthPx / 2f) + paddingPx + itemPx / 2f
    val pointerFromAnchorCenterPx = pointerXPx - anchorWidthPx / 2f
    val rawIndex =
        ((pointerFromAnchorCenterPx - firstItemCenterFromAnchorCenterPx) / pitchPx).roundToInt()
    return rawIndex.coerceIn(0, optionCount - 1)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KeyboardKeyButton(
    spec: KeyboardKeySpec,
    shiftState: ShiftState,
    preferences: KeyboardPreferences,
    imeOptions: Int,
    onAction: (KeyboardAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var showLongPressPopup by remember { mutableStateOf(false) }
    var selectedVariationIndex by remember { mutableIntStateOf(0) }

    val view = LocalView.current
    val context = LocalContext.current

    val performAction: (KeyboardAction) -> Unit = { action ->
        if (preferences.hapticFeedbackEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (preferences.soundFeedbackEnabled) {
            context.getSystemService(AudioManager::class.java)
                ?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
        }
        onAction(action)
    }

    val isEnterKey = spec.action == KeyboardAction.Enter
    val isShiftKey = spec.action == KeyboardAction.ToggleShift
    val isBackspaceKey = spec.action == KeyboardAction.Backspace
    val isSpaceKey = spec.action == KeyboardAction.Space
    
    val isShiftActive = isShiftKey && shiftState != ShiftState.LOWERCASE
    val isCapsLockActive = isShiftKey && shiftState == ShiftState.CAPS_LOCK

    val containerColor = when {
        isEnterKey -> ColorKeyboardEnterKey
        isCapsLockActive -> MaterialTheme.colorScheme.primary
        isShiftActive -> MaterialTheme.colorScheme.primaryContainer
        isPressed -> ColorKeyboardPressed
        spec.isSpecialKey -> ColorKeyboardSpecialKey
        else -> ColorKeyboardKey
    }

    val contentColor = when {
        isEnterKey -> Color.White
        isCapsLockActive -> MaterialTheme.colorScheme.onPrimary
        isShiftActive -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> Color.White
    }

    val displayLabel = if (!spec.isSpecialKey) {
        when (shiftState) {
            ShiftState.LOWERCASE -> spec.label.lowercase()
            ShiftState.UPPERCASE, ShiftState.CAPS_LOCK -> spec.label.uppercase()
        }
    } else {
        spec.label
    }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) PRESS_SCALE else 1f,
        animationSpec = tween(durationMillis = PRESS_ANIM_MS),
        label = "keyPressScale"
    )

    if (spec.isRepeatable) {
        LaunchedEffect(isPressed) {
            if (isPressed) {
                performAction(spec.action)
                delay(BACKSPACE_INITIAL_DELAY_MS)
                while (isPressed) {
                    performAction(spec.action)
                    delay(BACKSPACE_REPEAT_INTERVAL_MS)
                }
            }
        }
    }

    val popupOptions: List<String>? = when {
        spec.secondaryLabel != null && spec.secondaryLabel.all { it.isDigit() } ->
            listOf(spec.secondaryLabel)
        else -> {
            val v = KEY_VARIATIONS[spec.label.lowercase()]
            when (v) {
                is List<*> -> @Suppress("UNCHECKED_CAST") (v as List<String>)
                is String -> listOf(v)
                else -> null
            }
        }
    }

    val isDigitShortcutPopup = spec.secondaryLabel?.all { it.isDigit() } == true

    val viewConfiguration = LocalViewConfiguration.current

    val gestureModifier = when {
        isSpaceKey -> {
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val press = PressInteraction.Press(down.position)
                    interactionSource.tryEmit(press)
                    
                    var lastX = down.position.x
                    val swipeThreshold = 20.dp.toPx()

                    try {
                        val releasedBeforeLongPress = withTimeoutOrNull(
                            viewConfiguration.longPressTimeoutMillis
                        ) {
                            waitForUpOrCancellation()
                        }

                        if (releasedBeforeLongPress != null) {
                            performAction(KeyboardAction.Space)
                        } else {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                
                                val currentX = change.position.x
                                val diffX = currentX - lastX
                                
                                if (abs(diffX) > swipeThreshold) {
                                    val direction = if (diffX > 0) CursorDirection.RIGHT else CursorDirection.LEFT
                                    performAction(KeyboardAction.MoveCursor(direction))
                                    lastX = currentX
                                }
                                change.consume()
                            }
                        }
                    } finally {
                        interactionSource.tryEmit(PressInteraction.Release(press))
                    }
                }
            }
        }
        isBackspaceKey -> {
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val press = PressInteraction.Press(down.position)
                    interactionSource.tryEmit(press)
                    
                    val swipeThreshold = 50.dp.toPx()
                    var wasSwiped = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                if (!wasSwiped) {
                                    // Normal tap handled by isRepeatable LaunchedEffect
                                }
                                break
                            }
                            
                            val diffX = change.position.x - down.position.x
                            if (diffX < -swipeThreshold) {
                                // Left swipe detected
                                wasSwiped = true
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                performAction(KeyboardAction.DeleteWord)
                                break
                            }
                        }
                    } finally {
                        interactionSource.tryEmit(PressInteraction.Release(press))
                    }
                }
            }
        }
        spec.isRepeatable ->
            Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {}
            )
        popupOptions != null ->
            Modifier.pointerInput(spec.label, popupOptions) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val press = PressInteraction.Press(down.position)
                    interactionSource.tryEmit(press)

                    try {
                        val releasedBeforeLongPress = withTimeoutOrNull(
                            viewConfiguration.longPressTimeoutMillis
                        ) {
                            waitForUpOrCancellation()
                        }

                        if (releasedBeforeLongPress != null) {
                            performAction(spec.action)
                            return@awaitEachGesture
                        }

                        val anchorWidthPx = size.width.toFloat()
                        selectedVariationIndex = nearestVariationIndex(
                            pointerXPx = down.position.x,
                            anchorWidthPx = anchorWidthPx,
                            optionCount = popupOptions.size
                        )
                        showLongPressPopup = true

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
                            change.consume()
                            selectedVariationIndex = nearestVariationIndex(
                                pointerXPx = change.position.x,
                                anchorWidthPx = anchorWidthPx,
                                optionCount = popupOptions.size
                            )
                        }

                        performAction(KeyboardAction.Character(popupOptions[selectedVariationIndex][0]))
                    } finally {
                        interactionSource.tryEmit(PressInteraction.Release(press))
                        showLongPressPopup = false
                    }
                }
            }
        else ->
            Modifier.combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onLongClick = {
                    if (spec.longPressAction != null) {
                        performAction(spec.longPressAction)
                    }
                },
                onClick = { performAction(spec.action) }
            )
    }

    val density = LocalDensity.current
    val previewVerticalGapPx = with(density) { KEY_PREVIEW_VERTICAL_GAP.roundToPx() }
    val showKeyPreview = preferences.keyPreviewPopupEnabled && isPressed && !spec.isSpecialKey && !showLongPressPopup

    Box(modifier = modifier.height(KEY_HEIGHT)) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .then(gestureModifier),
            shape = RoundedCornerShape(5.dp),
            color = containerColor,
            tonalElevation = if (isPressed) 0.dp else 2.dp,
            shadowElevation = if (isPressed) 0.dp else 1.dp
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (spec.secondaryLabel != null && !isSpaceKey) {
                    Text(
                        text = spec.secondaryLabel,
                        color = Color.White.copy(alpha = 0.4f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 5.dp, top = 2.dp)
                    )
                }

                when {
                    isShiftKey -> {
                        Icon(
                            imageVector = if (isCapsLockActive) Icons.Default.KeyboardCapslock else Icons.Default.KeyboardArrowUp,
                            contentDescription = "Shift",
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    isBackspaceKey -> {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Backspace",
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    isEnterKey -> {
                        val enterIcon = when (imeOptions and EditorInfo.IME_MASK_ACTION) {
                            EditorInfo.IME_ACTION_GO -> Icons.AutoMirrored.Filled.KeyboardReturn
                            EditorInfo.IME_ACTION_SEARCH -> Icons.Default.Search
                            EditorInfo.IME_ACTION_SEND -> Icons.AutoMirrored.Filled.Send
                            EditorInfo.IME_ACTION_DONE -> Icons.Default.Done
                            else -> Icons.AutoMirrored.Filled.KeyboardReturn
                        }
                        Icon(
                            imageVector = enterIcon,
                            contentDescription = "Enter",
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    else -> {
                        Text(
                            text = displayLabel,
                            color = contentColor,
                            fontSize = if (displayLabel.length > 2) 13.sp else 23.sp,
                            fontWeight = FontWeight.Normal,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        if (showKeyPreview) {
            KeyPreviewBubble(text = displayLabel, verticalGapPx = previewVerticalGapPx)
        }

        if (showLongPressPopup && popupOptions != null) {
            if (isDigitShortcutPopup) {
                KeyPreviewBubble(text = popupOptions[0], verticalGapPx = previewVerticalGapPx)
            } else {
                LongPressPopup(
                    variations = popupOptions,
                    selectedIndex = selectedVariationIndex,
                    onDismiss = { showLongPressPopup = false }
                )
            }
        }
    }
}

@Composable
private fun LongPressPopup(
    variations: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit
) {
    val scale = remember { Animatable(POPUP_ENTRANCE_INITIAL_SCALE) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, tween(POPUP_ENTRANCE_ANIM_MS)) }
        launch { alpha.animateTo(1f, tween(POPUP_ENTRANCE_ANIM_MS)) }
    }
    Popup(
        onDismissRequest = onDismiss,
        popupPositionProvider = KeyPreviewPositionProvider(12)
    ) {
        Surface(
            modifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            },
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFF2D2E30),
            tonalElevation = 8.dp,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(POPUP_ROW_PADDING),
                horizontalArrangement = Arrangement.spacedBy(POPUP_ITEM_SPACING)
            ) {
                variations.forEachIndexed { index, variation ->
                    Box(
                        modifier = Modifier
                            .size(POPUP_ITEM_SIZE)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (index == selectedIndex) ColorKeyboardPressed else ColorKeyboardKey
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = variation,
                            color = Color.White,
                            fontSize = 20.sp
                        )
                    }
                }
            }
        }
    }
}
