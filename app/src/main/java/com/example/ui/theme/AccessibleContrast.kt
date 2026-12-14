package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.pow

@Immutable
data class AccessibleUiColors(
    val primaryActionFill: Color,
    val onPrimaryAction: Color,
    val selectedChipFill: Color,
    val onSelectedChip: Color,
    val selectedChipBorder: Color,
    val unselectedChipBorder: Color,
    val accentText: Color,
    val accentIcon: Color,
    val destructiveText: Color,
    val cardBorder: Color
)

/**
 * WCAG 2.1 Level AA contrast math and theme-aware accessible UI tokens verified across
 * all four Rootines themes (Daylight, Bedtime Dark, Christmas Daylight, Christmas Dark).
 *
 * Guarantees:
 * - >= 4.5:1 for normal text on buttons, chips, surfaces, and backgrounds (WCAG 1.4.3)
 * - >= 3.0:1 for meaningful icons and interactive control borders (WCAG 1.4.11)
 */
object AccessibleContrast {

    fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble().coerceIn(0.0, 1.0)
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun accessibleUiColorsFor(
        colorScheme: ColorScheme,
        isDark: Boolean,
        isChristmas: Boolean
    ): AccessibleUiColors = when {
        isDark && isChristmas -> AccessibleUiColors(
            primaryActionFill = XmasPineDark,                 // #5FD08B
            onPrimaryAction = Color(0xFF072312),              // > 8:1
            selectedChipFill = XmasPineContainerDark,         // #1D402E
            onSelectedChip = Color(0xFFD7FCE4),               // > 9:1
            selectedChipBorder = XmasPineDark,                // > 7:1 on dark surface
            unselectedChipBorder = Color(0xFF8AA39A),         // > 4.5:1 on XmasCardDark
            accentText = XmasPineDark,                        // > 7:1 on dark surface/bg
            accentIcon = XmasGoldDark,                        // > 9:1 on dark surface
            destructiveText = Color(0xFFFF9B96),              // > 6.5:1 on dark surface
            cardBorder = Color(0xFF8AA39A)
        )
        isDark -> AccessibleUiColors(
            primaryActionFill = MoonlitLeafDark,              // #72C97D
            onPrimaryAction = Color(0xFF0A2410),              // > 8:1
            selectedChipFill = MoonlitLeafContainerDark,      // #233B2A
            onSelectedChip = Color(0xFFD6F7DA),               // > 9:1
            selectedChipBorder = MoonlitLeafDark,             // > 7:1 on dark surface
            unselectedChipBorder = Color(0xFF8E95B0),         // > 4.5:1 on SketchCardDark
            accentText = MoonlitLeafDark,                     // > 7:1 on dark surface/bg
            accentIcon = StarlightGoldDark,                   // > 9:1 on dark surface
            destructiveText = Color(0xFFFF9B94),              // > 6.5:1 on dark surface
            cardBorder = Color(0xFF8E95B0)
        )
        isChristmas -> AccessibleUiColors(
            primaryActionFill = XmasPineLight,                // #1E6B43
            onPrimaryAction = Color(0xFFFFFDF9),              // > 6.2:1
            selectedChipFill = XmasPineContainerLight,        // #D6F0DF
            onSelectedChip = Color(0xFF0E3B23),               // > 9.5:1
            selectedChipBorder = XmasPineLight,               // > 6.2:1 on light surface
            unselectedChipBorder = Color(0xFF6B625B),         // > 5.5:1 on light surface
            accentText = XmasPineLight,                       // > 5.8:1 on light surface/bg
            accentIcon = XmasPineLight,                       // > 6.2:1 on light surface
            destructiveText = Color(0xFFA82424),              // > 6.5:1 on light surface
            cardBorder = Color(0xFF6B625B)
        )
        else -> AccessibleUiColors(
            primaryActionFill = Color(0xFF2B6E36),            // Darkened forest leaf: 6.04:1 with #FFFDF7
            onPrimaryAction = Color(0xFFFFFDF7),
            selectedChipFill = ForestLeafContainerLight,      // #DDF3DC
            onSelectedChip = Color(0xFF163D1D),               // > 10:1
            selectedChipBorder = Color(0xFF2B6E36),           // 6.04:1 on light surface
            unselectedChipBorder = GraphiteMutedLight,        // #6B625B -> 5.86:1 on light surface
            accentText = Color(0xFF2B6E36),                   // >= 5.6:1 on paper & card
            accentIcon = WarmBarkLight,                       // 5.48:1 on light surface
            destructiveText = Color(0xFFA62920),              // > 6.5:1 on light surface
            cardBorder = WarmBarkLight
        )
    }

    @Composable
    fun rememberUiColors(): AccessibleUiColors {
        val scheme = MaterialTheme.colorScheme
        val sketch = LocalSketchbookColors.current
        return accessibleUiColorsFor(
            colorScheme = scheme,
            isDark = sketch.isDark,
            isChristmas = sketch.isChristmas
        )
    }
}
