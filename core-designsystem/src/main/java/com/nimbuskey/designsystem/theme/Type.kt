package com.nimbuskey.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Baseline typography scale.
 *
 * All sizes use `sp` (not `dp`), per SRS §14.7 Accessibility: "text scales
 * with system font-scale settings (`sp` units throughout, no hardcoded `dp`
 * text sizing)." Placeholder values pending the real Design System doc.
 */
val NimbusTypography = Typography(
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)
