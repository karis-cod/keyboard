package com.nimbuskey.ime.keyboard.layout

import com.nimbuskey.ime.keyboard.KeyboardAction

/**
 * Static metadata for a single key on any keyboard layer (Phase 1A/1B).
 *
 * Visual language (labels, icons) and the [KeyboardAction] to dispatch on
 * tap are fixed here. [label] is always the base form (lowercase for
 * letters); casing/Shift-state is applied by the rendering layer at
 * composition time.
 */
data class KeyboardKeySpec(
    val label: String,
    val action: KeyboardAction,
    val secondaryLabel: String? = null,
    val isSpecialKey: Boolean = false,
    val isRepeatable: Boolean = false,
    val longPressAction: KeyboardAction? = null,
    val weight: Float = 1f
)
