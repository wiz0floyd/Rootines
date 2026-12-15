package com.example

import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.ChristmasDarkColorScheme
import com.example.ui.theme.ChristmasLightColorScheme
import com.example.ui.theme.DarkColorScheme
import com.example.ui.theme.LightColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated WCAG 2.1 Level AA contrast ratio verification across all 4 Rootines themes
 * (AC-A11Y1: >= 4.5:1 normal text, >= 3.0:1 large text / icons / interactive UI borders).
 */
class WcagContrastAuditTest {

    private val themes = listOf(
        Triple("Daylight", LightColorScheme, false to false),
        Triple("Bedtime Dark", DarkColorScheme, true to false),
        Triple("Christmas Daylight", ChristmasLightColorScheme, false to true),
        Triple("Christmas Dark", ChristmasDarkColorScheme, true to true)
    )

    @Test
    fun acA11y1_allAccessibleUiTokensMeetWcag21AaAcrossAllFourThemes() {
        for ((themeName, scheme, flags) in themes) {
            val (isDark, isChristmas) = flags
            val tokens = AccessibleContrast.accessibleUiColorsFor(
                colorScheme = scheme,
                isDark = isDark,
                isChristmas = isChristmas
            )

            // Normal text on primary action button >= 4.5:1
            val primaryBtnRatio = AccessibleContrast.contrastRatio(tokens.onPrimaryAction, tokens.primaryActionFill)
            assertTrue(
                "$themeName primaryActionFill contrast ($primaryBtnRatio) must be >= 4.5:1",
                primaryBtnRatio >= 4.5
            )

            // Normal text on selected chip >= 4.5:1
            val selectedChipRatio = AccessibleContrast.contrastRatio(tokens.onSelectedChip, tokens.selectedChipFill)
            assertTrue(
                "$themeName selectedChip contrast ($selectedChipRatio) must be >= 4.5:1",
                selectedChipRatio >= 4.5
            )

            // Selected chip border against surface >= 3.0:1
            val selectedBorderRatio = AccessibleContrast.contrastRatio(tokens.selectedChipBorder, scheme.surface)
            assertTrue(
                "$themeName selectedChipBorder on surface ($selectedBorderRatio) must be >= 3.0:1",
                selectedBorderRatio >= 3.0
            )

            // Unselected interactive chip/control border against surface >= 3.0:1 (WCAG 1.4.11)
            val unselectedBorderRatio = AccessibleContrast.contrastRatio(tokens.unselectedChipBorder, scheme.surface)
            assertTrue(
                "$themeName unselectedChipBorder on surface ($unselectedBorderRatio) must be >= 3.0:1",
                unselectedBorderRatio >= 3.0
            )

            // Secondary button / card border against surface & background >= 3.0:1 (WCAG 1.4.11)
            val cardBorderOnSurface = AccessibleContrast.contrastRatio(tokens.cardBorder, scheme.surface)
            val cardBorderOnBg = AccessibleContrast.contrastRatio(tokens.cardBorder, scheme.background)
            assertTrue(
                "$themeName cardBorder on surface ($cardBorderOnSurface) must be >= 3.0:1",
                cardBorderOnSurface >= 3.0
            )
            assertTrue(
                "$themeName cardBorder on background ($cardBorderOnBg) must be >= 3.0:1",
                cardBorderOnBg >= 3.0
            )

            // Accent text on surface & background >= 4.5:1
            val accentTextOnSurface = AccessibleContrast.contrastRatio(tokens.accentText, scheme.surface)
            val accentTextOnBg = AccessibleContrast.contrastRatio(tokens.accentText, scheme.background)
            assertTrue(
                "$themeName accentText on surface ($accentTextOnSurface) must be >= 4.5:1",
                accentTextOnSurface >= 4.5
            )
            assertTrue(
                "$themeName accentText on background ($accentTextOnBg) must be >= 4.5:1",
                accentTextOnBg >= 4.5
            )

            // Meaningful accent icon on surface >= 3.0:1
            val accentIconRatio = AccessibleContrast.contrastRatio(tokens.accentIcon, scheme.surface)
            assertTrue(
                "$themeName accentIcon on surface ($accentIconRatio) must be >= 3.0:1",
                accentIconRatio >= 3.0
            )

            // Destructive text on surface >= 4.5:1
            val destructiveRatio = AccessibleContrast.contrastRatio(tokens.destructiveText, scheme.surface)
            assertTrue(
                "$themeName destructiveText on surface ($destructiveRatio) must be >= 4.5:1",
                destructiveRatio >= 4.5
            )

            // Surface body & muted text >= 4.5:1
            val onSurfaceRatio = AccessibleContrast.contrastRatio(scheme.onSurface, scheme.surface)
            val onSurfaceVarRatio = AccessibleContrast.contrastRatio(scheme.onSurfaceVariant, scheme.surface)
            assertTrue("$themeName onSurface ($onSurfaceRatio) >= 4.5:1", onSurfaceRatio >= 4.5)
            assertTrue("$themeName onSurfaceVariant ($onSurfaceVarRatio) >= 4.5:1", onSurfaceVarRatio >= 4.5)
        }
    }
}
