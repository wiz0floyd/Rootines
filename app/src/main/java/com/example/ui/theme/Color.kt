package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Daylight Sketchbook Paper & Natural Ink Palette
val SketchPaperLight = Color(0xFFFBF6E9)
val SketchCardLight = Color(0xFFFFFDF7)
val SketchPaperWarm = Color(0xFFF5ECD7)
val GraphiteInkLight = Color(0xFF2D2926)
val GraphiteMutedLight = Color(0xFF6B625B)
val ForestLeafLight = Color(0xFF438E4E)
val ForestLeafContainerLight = Color(0xFFDDF3DC)
val WarmBarkLight = Color(0xFF8B5E3C)
val WarmBarkContainerLight = Color(0xFFF3E2D0)
val DandelionGoldLight = Color(0xFFE5A91A)
val DandelionContainerLight = Color(0xFFFFF1C7)
val PencilOutlineLight = Color(0xFFD6C7AF)

// Bedtime Dark Sketchbook Palette
val SketchPaperDark = Color(0xFF191B26)
val SketchCardDark = Color(0xFF232636)
val SketchPaperWarmDark = Color(0xFF2C3044)
val ChalkInkDark = Color(0xFFF7F2E7)
val ChalkMutedDark = Color(0xFFB7B0A4)
val MoonlitLeafDark = Color(0xFF72C97D)
val MoonlitLeafContainerDark = Color(0xFF233B2A)
val CozyBarkDark = Color(0xFFD69F72)
val CozyBarkContainerDark = Color(0xFF3E2E22)
val StarlightGoldDark = Color(0xFFF6CB58)
val StarlightContainerDark = Color(0xFF3E351B)
val PencilOutlineDark = Color(0xFF474C66)

// Christmas Daylight Sketchbook Palette (Snow Parchment, Evergreen Pine, Holly Red, Gold)
val XmasPaperLight = Color(0xFFF9F7F1)
val XmasCardLight = Color(0xFFFFFDF9)
val XmasPaperWarmLight = Color(0xFFF2ECE0)
val XmasPineLight = Color(0xFF1E6B43)
val XmasPineContainerLight = Color(0xFFD6F0DF)
val XmasHollyLight = Color(0xFFC63A3A)
val XmasHollyContainerLight = Color(0xFFFDE2E2)
val XmasGoldLight = Color(0xFFE0A11B)
val XmasGoldContainerLight = Color(0xFFFFF0C4)
val XmasOutlineLight = Color(0xFFC8BCA8)

// Christmas Bedtime Dark Sketchbook Palette (Winter Midnight Spruce, Glowing Pine, Berry, Candle Gold)
val XmasPaperDark = Color(0xFF111C19)
val XmasCardDark = Color(0xFF1A2A25)
val XmasPaperWarmDark = Color(0xFF223630)
val XmasChalkDark = Color(0xFFF8F5EC)
val XmasChalkMutedDark = Color(0xFFB5C4BC)
val XmasPineDark = Color(0xFF5FD08B)
val XmasPineContainerDark = Color(0xFF1D402E)
val XmasHollyDark = Color(0xFFF06E6E)
val XmasHollyContainerDark = Color(0xFF4A2225)
val XmasGoldDark = Color(0xFFF7CF5B)
val XmasGoldContainerDark = Color(0xFF433617)
val XmasOutlineDark = Color(0xFF3B524A)

// Colored-Pencil Box Segment Swatches
data class PencilSwatch(
    val key: String,
    val label: String,
    val fill: Color,
    val stroke: Color,
    val tintLight: Color,
    val tintDark: Color,
    val onFill: Color
)

object PencilBox {
    val Coral = PencilSwatch(
        key = "coral",
        label = "Strawberry",
        fill = Color(0xFFE86A5D),
        stroke = Color(0xFFB84237),
        tintLight = Color(0xFFFDE8E5),
        tintDark = Color(0xFF3B2427),
        onFill = Color(0xFFFFFDF7)
    )
    val Tangerine = PencilSwatch(
        key = "tangerine",
        label = "Apricot",
        fill = Color(0xFFF2994A),
        stroke = Color(0xFFC26B1F),
        tintLight = Color(0xFFFFF0E0),
        tintDark = Color(0xFF3D2D1E),
        onFill = Color(0xFF2D2118)
    )
    val Gold = PencilSwatch(
        key = "gold",
        label = "Dandelion",
        fill = Color(0xFFF2C94C),
        stroke = Color(0xFFC2951B),
        tintLight = Color(0xFFFFF7D9),
        tintDark = Color(0xFF3A341C),
        onFill = Color(0xFF2E2510)
    )
    val Mint = PencilSwatch(
        key = "mint",
        label = "Meadow",
        fill = Color(0xFF57B86B),
        stroke = Color(0xFF318443),
        tintLight = Color(0xFFE3F7E7),
        tintDark = Color(0xFF1F3628),
        onFill = Color(0xFFFFFDF7)
    )
    val Sky = PencilSwatch(
        key = "sky",
        label = "Sky Blue",
        fill = Color(0xFF4EA8DE),
        stroke = Color(0xFF2878A8),
        tintLight = Color(0xFFE2F3FC),
        tintDark = Color(0xFF1E3240),
        onFill = Color(0xFFFFFDF7)
    )
    val Periwinkle = PencilSwatch(
        key = "periwinkle",
        label = "Periwinkle",
        fill = Color(0xFF6C7CE7),
        stroke = Color(0xFF4251B8),
        tintLight = Color(0xFFE9ECFC),
        tintDark = Color(0xFF252942),
        onFill = Color(0xFFFFFDF7)
    )
    val Berry = PencilSwatch(
        key = "berry",
        label = "Wildberry",
        fill = Color(0xFFE874A4),
        stroke = Color(0xFFB54575),
        tintLight = Color(0xFFFCE8F1),
        tintDark = Color(0xFF3B2331),
        onFill = Color(0xFFFFFDF7)
    )
    val Lavender = PencilSwatch(
        key = "lavender",
        label = "Soft Lilac",
        fill = Color(0xFFA682E8),
        stroke = Color(0xFF7450B8),
        tintLight = Color(0xFFF2EBFC),
        tintDark = Color(0xFF2E2642),
        onFill = Color(0xFFFFFDF7)
    )

    val all: List<PencilSwatch> = listOf(
        Coral, Tangerine, Gold, Mint, Sky, Periwinkle, Berry, Lavender
    )

    fun fromKey(key: String): PencilSwatch = all.firstOrNull { it.key == key } ?: Mint
}

data class RoutineThemePalette(
    val key: String,
    val label: String,
    val accent: Color,
    val stroke: Color,
    val surfaceLight: Color,
    val surfaceDark: Color,
    val defaultSegmentColorKey: String
)

object RoutinePalettes {
    val Sunrise = RoutineThemePalette(
        key = "sunrise",
        label = "Sunrise Peach",
        accent = Color(0xFFEC844B),
        stroke = Color(0xFFBF5A28),
        surfaceLight = Color(0xFFFFF2E6),
        surfaceDark = Color(0xFF332622),
        defaultSegmentColorKey = PencilBox.Tangerine.key
    )
    val Twilight = RoutineThemePalette(
        key = "twilight",
        label = "Starry Twilight",
        accent = Color(0xFF727AE2),
        stroke = Color(0xFF4B53B5),
        surfaceLight = Color(0xFFECEEFF),
        surfaceDark = Color(0xFF252842),
        defaultSegmentColorKey = PencilBox.Periwinkle.key
    )
    val Meadow = RoutineThemePalette(
        key = "meadow",
        label = "Meadow Leaf",
        accent = Color(0xFF52B066),
        stroke = Color(0xFF2E7E41),
        surfaceLight = Color(0xFFE6F6E9),
        surfaceDark = Color(0xFF1F3326),
        defaultSegmentColorKey = PencilBox.Mint.key
    )
    val Ocean = RoutineThemePalette(
        key = "ocean",
        label = "Ocean Breeze",
        accent = Color(0xFF48A6D9),
        stroke = Color(0xFF2474A1),
        surfaceLight = Color(0xFFE4F4FC),
        surfaceDark = Color(0xFF1E303D),
        defaultSegmentColorKey = PencilBox.Sky.key
    )
    val Berry = RoutineThemePalette(
        key = "berry",
        label = "Berry Jam",
        accent = Color(0xFFE26F9E),
        stroke = Color(0xFFB04271),
        surfaceLight = Color(0xFFFCEAF2),
        surfaceDark = Color(0xFF382330),
        defaultSegmentColorKey = PencilBox.Berry.key
    )
    val Sunshine = RoutineThemePalette(
        key = "sunshine",
        label = "Dandelion Sun",
        accent = Color(0xFFE8B42D),
        stroke = Color(0xFFB88712),
        surfaceLight = Color(0xFFFFF7DE),
        surfaceDark = Color(0xFF38321C),
        defaultSegmentColorKey = PencilBox.Gold.key
    )

    val all: List<RoutineThemePalette> = listOf(
        Sunrise, Twilight, Meadow, Ocean, Berry, Sunshine
    )

    fun fromKey(key: String): RoutineThemePalette = all.firstOrNull { it.key == key } ?: Meadow

    fun defaultSegmentColorKeyFor(themeKey: String): String =
        fromKey(themeKey).defaultSegmentColorKey
}
