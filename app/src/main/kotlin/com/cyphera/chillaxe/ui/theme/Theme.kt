package com.cyphera.chillaxe.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Chillaxe's palette. There is no accent colour: emphasis comes from weight and size.
 * The muted red is only for destructive and Exit text. It is nudged from #B4544C
 * per theme so it meets WCAG AA (4.5:1) on both backgrounds.
 */
@Immutable
data class ChillaxeColors(
    val background: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val destructive: Color,
)

val DarkColors = ChillaxeColors(
    background = Color(0xFF000000),
    text = Color(0xFFEDEDED),
    secondary = Color(0xFF8A8A8A),
    divider = Color(0xFF1C1C1C),
    destructive = Color(0xFFC25D55),
)

val LightColors = ChillaxeColors(
    background = Color(0xFFF4F2EC),
    text = Color(0xFF1A1A1A),
    secondary = Color(0xFF6B6B6B),
    divider = Color(0xFFE2DED5),
    destructive = Color(0xFFA84E46),
)

/** 8dp grid. */
object Space {
    val s1 = 8.dp
    val s2 = 16.dp
    val s3 = 24.dp
    val s4 = 32.dp
    val s6 = 48.dp
    val s8 = 64.dp
    val side = 24.dp
    val touch = 48.dp
}

@Immutable
data class ChillaxeType(
    val clock: TextStyle,
    val title: TextStyle,
    val item: TextStyle,
    val body: TextStyle,
    val secondary: TextStyle,
)

private val Sans = FontFamily.SansSerif

val Type = ChillaxeType(
    clock = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Light, fontSize = 64.sp, lineHeight = 72.sp),
    title = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Light, fontSize = 28.sp, lineHeight = 36.sp),
    item = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 28.sp),
    body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    secondary = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
)

val LocalColors = staticCompositionLocalOf { LightColors }

object Chillaxe {
    val colors: ChillaxeColors @Composable get() = LocalColors.current
    val type: ChillaxeType get() = Type
}

/** Every Material slot is mapped to the palette, so no default Material colour can leak through. */
private fun ChillaxeColors.toScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = text, onPrimary = background, primaryContainer = divider, onPrimaryContainer = text,
        inversePrimary = secondary,
        secondary = secondary, onSecondary = background, secondaryContainer = divider, onSecondaryContainer = text,
        tertiary = secondary, onTertiary = background, tertiaryContainer = divider, onTertiaryContainer = text,
        background = background, onBackground = text,
        surface = background, onSurface = text, surfaceVariant = divider, onSurfaceVariant = secondary,
        surfaceTint = Color.Transparent, inverseSurface = text, inverseOnSurface = background,
        error = destructive, onError = background, errorContainer = background, onErrorContainer = destructive,
        outline = secondary, outlineVariant = divider, scrim = Color.Black,
        surfaceBright = background, surfaceDim = background,
        surfaceContainer = background, surfaceContainerHigh = background, surfaceContainerHighest = background,
        surfaceContainerLow = background, surfaceContainerLowest = background,
    )
}

@Composable
fun ChillaxeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) DarkColors else LightColors
    val typography = Typography(
        bodyLarge = Type.body, bodyMedium = Type.body, bodySmall = Type.secondary,
        labelLarge = Type.body, labelMedium = Type.secondary, labelSmall = Type.secondary,
        titleLarge = Type.title, titleMedium = Type.item, titleSmall = Type.body,
        headlineLarge = Type.title, headlineMedium = Type.title, headlineSmall = Type.title,
        displayLarge = Type.clock, displayMedium = Type.clock, displaySmall = Type.title,
    )
    CompositionLocalProvider(LocalColors provides colors) {
        MaterialTheme(colorScheme = colors.toScheme(dark), typography = typography, content = content)
    }
}
