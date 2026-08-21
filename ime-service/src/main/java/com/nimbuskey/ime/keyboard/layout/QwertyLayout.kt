package com.nimbuskey.ime.keyboard.layout

import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.KeyboardMode

/**
 * Static definition of the Alphabet (QWERTY) layer (Phase 1A/1B).
 */
object QwertyLayout {
    private val TOP_ROW_LABELS = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val TOP_ROW_NUMBERS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    val rows: List<List<KeyboardKeySpec>> = listOf(
        // Row 1
        TOP_ROW_LABELS.mapIndexed { index, label ->
            KeyboardKeySpec(
                label = label,
                action = KeyboardAction.Character(label[0]),
                secondaryLabel = TOP_ROW_NUMBERS[index]
            )
        },
        // Row 2
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map {
            KeyboardKeySpec(it, KeyboardAction.Character(it[0]))
        },
        // Row 3
        listOf(
            listOf(KeyboardKeySpec("↑", KeyboardAction.ToggleShift, isSpecialKey = true, longPressAction = KeyboardAction.ActivateCapsLock, weight = 1.5f)),
            listOf("z", "x", "c", "v", "b", "n", "m").map { KeyboardKeySpec(it, KeyboardAction.Character(it[0])) },
            listOf(KeyboardKeySpec("⌫", KeyboardAction.Backspace, isSpecialKey = true, isRepeatable = true, weight = 1.5f))
        ).flatten(),
        // Row 4
        listOf(
            KeyboardKeySpec("?123", KeyboardAction.SwitchMode(KeyboardMode.NUMBERS), isSpecialKey = true, weight = 1.5f),
            KeyboardKeySpec(",", KeyboardAction.Character(','), weight = 1f),
            KeyboardKeySpec("☺", KeyboardAction.ToggleEmojiPanel, isSpecialKey = true, weight = 1.2f),
            KeyboardKeySpec("English (United States)", KeyboardAction.Space, weight = 4.5f),
            KeyboardKeySpec(".", KeyboardAction.Character('.'), weight = 1f),
            KeyboardKeySpec("↵", KeyboardAction.Enter, isSpecialKey = true, weight = 1.5f)
        )
    )
}
