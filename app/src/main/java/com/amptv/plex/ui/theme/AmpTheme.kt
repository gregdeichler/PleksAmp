package com.amptv.plex.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AmpColors {
    val Obsidian = Color(0xFF06070A)
    val Surface = Color(0xFF11141C)
    val SurfaceElevated = Color(0xFF1A1F2B)
    val SurfaceGlass = Color(0xCC131722)
    val Amber = Color(0xFFF2AD24)
    val AmberSoft = Color(0xFFFFD166)
    val TextPrimary = Color(0xFFF6F8FC)
    val TextSecondary = Color(0xFFA7B0C2)
    val TextMuted = Color(0xFF6F788C)
    val FocusBorder = Color(0xFFFFD166)
    val Divider = Color(0x28FFFFFF)
    val DividerSubtle = Color(0x16FFFFFF)
    val ErrorSoft = Color(0xFFFF7A7A)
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
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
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
        letterSpacing = 0.7.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.7.sp,
    ),
)

private object NoFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): Modifier.Node = object : Modifier.Node() {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

@Composable
fun AmpTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmpDarkColorScheme,
        typography = AmpTvTypography,
    ) {
        CompositionLocalProvider(
            LocalIndication provides NoFocusIndication,
            content = content,
        )
    }
}
