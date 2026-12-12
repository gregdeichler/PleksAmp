package com.amptv.plex.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AmpColors {
    val Obsidian = Color(0xFF0A0B0E)
    val Surface = Color(0xFF141720)
    val SurfaceElevated = Color(0xFF1E2230)
    val Amber = Color(0xFFE5A00D)
    val AmberSoft = Color(0xFFFFC44D)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFFA0A8B8)
    val TextMuted = Color(0xFF6B7385)
    val FocusBorder = Color(0xFFF5F7FA)
    val Divider = Color(0x22FFFFFF)
}

private val AmpDarkColorScheme = darkColorScheme(
    primary = AmpColors.Amber,
    onPrimary = Color(0xFF121008),
    secondary = AmpColors.AmberSoft,
    background = AmpColors.Obsidian,
    onBackground = AmpColors.TextPrimary,
    surface = AmpColors.Surface,
    onSurface = AmpColors.TextPrimary,
    surfaceVariant = AmpColors.SurfaceElevated,
    onSurfaceVariant = AmpColors.TextSecondary,
)

private val AmpTvTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 25.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    headlineSmall = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
    ),
)

@Composable
fun AmpTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmpDarkColorScheme,
        typography = AmpTvTypography,
        content = content,
    )
}
