package com.nimbuskey.ime.keyboard.layout

import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.KeyboardMode

/**
 * Static definition of the Symbols layer (Phase 1B).
 */
object SymbolLayout {
    val rows: List<List<KeyboardKeySpec>> = listOf(
        // Row 1
        listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=").map {
            KeyboardKeySpec(it, KeyboardAction.Character(it[0]))
        },
        // Row 2
        listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "·").map {
            KeyboardKeySpec(it, KeyboardAction.Character(it[0]))
        },
        // Row 3
        listOf(
            listOf(KeyboardKeySpec("123", KeyboardAction.SwitchMode(KeyboardMode.NUMBERS), isSpecialKey = true, weight = 1.5f)),
            listOf(".", ",", "?", "!", "'").map { KeyboardKeySpec(it, KeyboardAction.Character(it[0])) },
            listOf(KeyboardKeySpec("⌫", KeyboardAction.Backspace, isSpecialKey = true, isRepeatable = true, weight = 1.5f))
        ).flatten(),
        // Row 4
        listOf(
            KeyboardKeySpec("ABC", KeyboardAction.SwitchMode(KeyboardMode.ALPHABET), isSpecialKey = true, weight = 1.5f),
            KeyboardKeySpec(",", KeyboardAction.Character(','), weight = 1f),
            KeyboardKeySpec(" ", KeyboardAction.Space, weight = 4.5f),
            KeyboardKeySpec(".", KeyboardAction.Character('.'), weight = 1f),
            KeyboardKeySpec("↵", KeyboardAction.Enter, isSpecialKey = true, weight = 1.5f)
        )
    )
}
