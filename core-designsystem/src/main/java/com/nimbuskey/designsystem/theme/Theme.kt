package com.nimbuskey.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = NimbusPrimaryLight,
    onPrimary = NimbusOnPrimaryLight,
    background = NimbusBackgroundLight,
    onBackground = NimbusOnBackgroundLight
)

private val DarkColors = darkColorScheme(
    primary = NimbusPrimaryDark,
    onPrimary = NimbusOnPrimaryDark,
    background = NimbusBackgroundDark,
    onBackground = NimbusOnBackgroundDark
)

/**
 * Root theme composable for NimbusKey.
 *
 * Implements full light/dark theme parity (PRD §3.19 Dark mode / Light mode)
 * with Material 3 dynamic color support on Android 12+ and a static seeded
 * fallback on Android 10–11 (PRD §3.1a supported OS floor).
 *
 * @param dynamicColor Whether to prefer the system's dynamic (wallpaper-based)
 * color scheme where available. Exposed as a parameter (rather than hardcoded)
 * so a future Settings toggle (PRD §6.2.5 Keyboard Themes, P1) can control it
 * without a `NimbusKeyTheme` signature change.
 */
@Composable
fun NimbusKeyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = NimbusTypography,
        content = content
    )
}
