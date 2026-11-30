package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class SketchbookExtraColors(
    val isDark: Boolean,
    val paperBackground: Color,
    val paperWarm: Color,
    val pencilGrain: Color,
    val vineGreen: Color,
    val starGold: Color,
    val starStroke: Color,
    val barkBrown: Color,
    val trimmedStroke: Color
)

val LocalSketchbookColors = staticCompositionLocalOf {
    SketchbookExtraColors(
        isDark = false,
        paperBackground = SketchPaperLight,
        paperWarm = SketchPaperWarm,
        pencilGrain = Color(0x168B5E3C),
        vineGreen = ForestLeafLight,
        starGold = Color(0xFFF6C436),
        starStroke = Color(0xFFC28714),
        barkBrown = WarmBarkLight,
        trimmedStroke = Color(0xFFB5A898)
    )
}

private val LightColorScheme = lightColorScheme(
    primary = ForestLeafLight,
    onPrimary = Color(0xFFFFFDF7),
    primaryContainer = ForestLeafContainerLight,
    onPrimaryContainer = Color(0xFF163D1D),
    secondary = WarmBarkLight,
    onSecondary = Color(0xFFFFFDF7),
    secondaryContainer = WarmBarkContainerLight,
    onSecondaryContainer = Color(0xFF3D2412),
    tertiary = DandelionGoldLight,
    onTertiary = Color(0xFF2B2006),
    tertiaryContainer = DandelionContainerLight,
    onTertiaryContainer = Color(0xFF423003),
    background = SketchPaperLight,
    onBackground = GraphiteInkLight,
    surface = SketchCardLight,
    onSurface = GraphiteInkLight,
    surfaceVariant = SketchPaperWarm,
    onSurfaceVariant = GraphiteMutedLight,
    outline = PencilOutlineLight,
    outlineVariant = Color(0xFFE6DAC6),
    error = Color(0xFFD14B3F),
    onError = Color(0xFFFFFDF7),
    errorContainer = Color(0xFFFDE4E1),
    onErrorContainer = Color(0xFF5A1610)
)

private val DarkColorScheme = darkColorScheme(
    primary = MoonlitLeafDark,
    onPrimary = Color(0xFF0E2914),
    primaryContainer = MoonlitLeafContainerDark,
    onPrimaryContainer = Color(0xFFC5F2CA),
    secondary = CozyBarkDark,
    onSecondary = Color(0xFF2B190B),
    secondaryContainer = CozyBarkContainerDark,
    onSecondaryContainer = Color(0xFFF7DEC8),
    tertiary = StarlightGoldDark,
    onTertiary = Color(0xFF2A2005),
    tertiaryContainer = StarlightContainerDark,
    onTertiaryContainer = Color(0xFFFFEBB0),
    background = SketchPaperDark,
    onBackground = ChalkInkDark,
    surface = SketchCardDark,
    onSurface = ChalkInkDark,
    surfaceVariant = SketchPaperWarmDark,
    onSurfaceVariant = ChalkMutedDark,
    outline = PencilOutlineDark,
    outlineVariant = Color(0xFF35394F),
    error = Color(0xFFFF867A),
    onError = Color(0xFF450E0A),
    errorContainer = Color(0xFF56211E),
    onErrorContainer = Color(0xFFFFDAD5)
)

private val RootinesShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun RootinesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extras = if (darkTheme) {
        SketchbookExtraColors(
            isDark = true,
            paperBackground = SketchPaperDark,
            paperWarm = SketchPaperWarmDark,
            pencilGrain = Color(0x18F7F2E7),
            vineGreen = MoonlitLeafDark,
            starGold = StarlightGoldDark,
            starStroke = Color(0xFFD69A1C),
            barkBrown = CozyBarkDark,
            trimmedStroke = Color(0xFF6B708C)
        )
    } else {
        SketchbookExtraColors(
            isDark = false,
            paperBackground = SketchPaperLight,
            paperWarm = SketchPaperWarm,
            pencilGrain = Color(0x168B5E3C),
            vineGreen = ForestLeafLight,
            starGold = Color(0xFFF6C436),
            starStroke = Color(0xFFC28714),
            barkBrown = WarmBarkLight,
            trimmedStroke = Color(0xFFB5A898)
        )
    }

    CompositionLocalProvider(LocalSketchbookColors provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RootinesTypography,
            shapes = RootinesShapes,
            content = content
        )
    }
}
