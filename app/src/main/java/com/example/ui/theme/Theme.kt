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
    val isChristmas: Boolean = false,
    val paperBackground: Color,
    val paperWarm: Color,
    val pencilGrain: Color,
    val vineGreen: Color,
    val starGold: Color,
    val starStroke: Color,
    val barkBrown: Color,
    val trimmedStroke: Color,
    val hollyRed: Color = XmasHollyLight,
    val snowColor: Color = Color(0xFFFFFFFF),
    val holidayLights: List<Color> = listOf(
        Color(0xFFE03E3E),
        Color(0xFFF4BE37),
        Color(0xFF45B869),
        Color(0xFF5AB8EE)
    )
)

val LocalSketchbookColors = staticCompositionLocalOf {
    SketchbookExtraColors(
        isDark = false,
        isChristmas = false,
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

internal val LightColorScheme = lightColorScheme(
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

internal val DarkColorScheme = darkColorScheme(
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

internal val ChristmasLightColorScheme = lightColorScheme(
    primary = XmasPineLight,
    onPrimary = Color(0xFFFFFDF9),
    primaryContainer = XmasPineContainerLight,
    onPrimaryContainer = Color(0xFF0E3B23),
    secondary = XmasHollyLight,
    onSecondary = Color(0xFFFFFDF9),
    secondaryContainer = XmasHollyContainerLight,
    onSecondaryContainer = Color(0xFF5C1515),
    tertiary = XmasGoldLight,
    onTertiary = Color(0xFF2E2004),
    tertiaryContainer = XmasGoldContainerLight,
    onTertiaryContainer = Color(0xFF473204),
    background = XmasPaperLight,
    onBackground = GraphiteInkLight,
    surface = XmasCardLight,
    onSurface = GraphiteInkLight,
    surfaceVariant = XmasPaperWarmLight,
    onSurfaceVariant = GraphiteMutedLight,
    outline = XmasOutlineLight,
    outlineVariant = Color(0xFFE3D8C5),
    error = Color(0xFFC63A3A),
    onError = Color(0xFFFFFDF9),
    errorContainer = Color(0xFFFDE2E2),
    onErrorContainer = Color(0xFF5C1515)
)

internal val ChristmasDarkColorScheme = darkColorScheme(
    primary = XmasPineDark,
    onPrimary = Color(0xFF0A2917),
    primaryContainer = XmasPineContainerDark,
    onPrimaryContainer = Color(0xFFC6F5D7),
    secondary = XmasHollyDark,
    onSecondary = Color(0xFF3D0E10),
    secondaryContainer = XmasHollyContainerDark,
    onSecondaryContainer = Color(0xFFFFD8D8),
    tertiary = XmasGoldDark,
    onTertiary = Color(0xFF2B2004),
    tertiaryContainer = XmasGoldContainerDark,
    onTertiaryContainer = Color(0xFFFFECC0),
    background = XmasPaperDark,
    onBackground = XmasChalkDark,
    surface = XmasCardDark,
    onSurface = XmasChalkDark,
    surfaceVariant = XmasPaperWarmDark,
    onSurfaceVariant = XmasChalkMutedDark,
    outline = XmasOutlineDark,
    outlineVariant = Color(0xFF2B3F38),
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
    christmasTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        christmasTheme && darkTheme -> ChristmasDarkColorScheme
        christmasTheme -> ChristmasLightColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val extras = when {
        christmasTheme && darkTheme -> SketchbookExtraColors(
            isDark = true,
            isChristmas = true,
            paperBackground = XmasPaperDark,
            paperWarm = XmasPaperWarmDark,
            pencilGrain = Color(0x18F8F5EC),
            vineGreen = XmasPineDark,
            starGold = XmasGoldDark,
            starStroke = Color(0xFFD99E1F),
            barkBrown = Color(0xFFD39D73),
            trimmedStroke = Color(0xFF6B8078),
            hollyRed = XmasHollyDark,
            snowColor = Color(0xFFEDF7F5),
            holidayLights = listOf(
                Color(0xFFFF6B6B),
                Color(0xFFFFD863),
                Color(0xFF6CE09A),
                Color(0xFF7AD3FF)
            )
        )
        christmasTheme -> SketchbookExtraColors(
            isDark = false,
            isChristmas = true,
            paperBackground = XmasPaperLight,
            paperWarm = XmasPaperWarmLight,
            pencilGrain = Color(0x142A543E),
            vineGreen = XmasPineLight,
            starGold = Color(0xFFF5C131),
            starStroke = Color(0xFFB87F10),
            barkBrown = Color(0xFF7D5337),
            trimmedStroke = Color(0xFFA6A096),
            hollyRed = XmasHollyLight,
            snowColor = Color(0xFFFFFFFF),
            holidayLights = listOf(
                Color(0xFFD93838),
                Color(0xFFECA81A),
                Color(0xFF2B8C52),
                Color(0xFF3E9AD4)
            )
        )
        darkTheme -> SketchbookExtraColors(
            isDark = true,
            isChristmas = false,
            paperBackground = SketchPaperDark,
            paperWarm = SketchPaperWarmDark,
            pencilGrain = Color(0x18F7F2E7),
            vineGreen = MoonlitLeafDark,
            starGold = StarlightGoldDark,
            starStroke = Color(0xFFD69A1C),
            barkBrown = CozyBarkDark,
            trimmedStroke = Color(0xFF6B708C)
        )
        else -> SketchbookExtraColors(
            isDark = false,
            isChristmas = false,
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
