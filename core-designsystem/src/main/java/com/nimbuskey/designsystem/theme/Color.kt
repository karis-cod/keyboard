package com.nimbuskey.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * Baseline color seed for NimbusKey's Material 3 theme.
 *
 * NOTE: This is a PLACEHOLDER palette, not an approved brand palette.
 * No UI/UX Design System document was available at the time this module
 * was created (Phase 0). These tokens exist only so `NimbusKeyTheme`
 * compiles and Phase 0's placeholder screen renders. They MUST be
 * reconciled against the real Design System document before any
 * Phase 2 (UX) work ships — see SRS §14.8, PRD §3.19 Dark mode/Light mode.
 */

// Seed color used for Material 3 dynamic color scheme generation.
val NimbusSeed = Color(0xFF3E63DD)

val NimbusPrimaryLight = Color(0xFF3E63DD)
val NimbusOnPrimaryLight = Color(0xFFFFFFFF)
val NimbusBackgroundLight = Color(0xFFFFFFFF)
val NimbusOnBackgroundLight = Color(0xFF1A1C1E)

val NimbusPrimaryDark = Color(0xFFAEC2FF)
val NimbusOnPrimaryDark = Color(0xFF00287A)
val NimbusBackgroundDark = Color(0xFF1A1C1E)
val NimbusOnBackgroundDark = Color(0xFFE3E2E6)
