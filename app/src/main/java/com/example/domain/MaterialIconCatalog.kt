package com.example.domain

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bathtub
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleanHands
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.CrueltyFree
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Dry
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.EmojiNature
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalDining
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Sanitizer
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.Wash
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.ui.graphics.vector.ImageVector

enum class IconCategory(val label: String) {
    HYGIENE("Hygiene & Bath"),
    SLEEP("Sleep & Cozy"),
    MEALS("Food & Drinks"),
    READY("Getting Ready"),
    BOOKS_PLAY("Books & Play"),
    LOVE_OUTINGS("Love & Outings")
}

data class MaterialIconItem(
    val key: String,
    val label: String,
    val category: IconCategory,
    val icon: ImageVector
)

object MaterialIconCatalog {
    val items: List<MaterialIconItem> = listOf(
        // Hygiene & Bath
        MaterialIconItem("potty", "Potty", IconCategory.HYGIENE, Icons.Rounded.Wc),
        MaterialIconItem("brush_teeth", "Brush Teeth", IconCategory.HYGIENE, Icons.Rounded.CleanHands),
        MaterialIconItem("bath", "Bath", IconCategory.HYGIENE, Icons.Rounded.Bathtub),
        MaterialIconItem("shower", "Shower", IconCategory.HYGIENE, Icons.Rounded.Shower),
        MaterialIconItem("hairdryer", "Hairdryer", IconCategory.HYGIENE, Icons.Rounded.Air),
        MaterialIconItem("wash_hands", "Wash Hands", IconCategory.HYGIENE, Icons.Rounded.Wash),
        MaterialIconItem("soap", "Soap", IconCategory.HYGIENE, Icons.Rounded.Sanitizer),
        MaterialIconItem("towel", "Dry Off", IconCategory.HYGIENE, Icons.Rounded.Dry),
        MaterialIconItem("water", "Water", IconCategory.HYGIENE, Icons.Rounded.WaterDrop),

        // Sleep & Cozy
        MaterialIconItem("sleep", "Sleep", IconCategory.SLEEP, Icons.Rounded.Bedtime),
        MaterialIconItem("make_bed", "Make Bed", IconCategory.SLEEP, Icons.Rounded.Bed),
        MaterialIconItem("lullaby", "Lullaby", IconCategory.SLEEP, Icons.Rounded.MusicNote),
        MaterialIconItem("moon", "Goodnight", IconCategory.SLEEP, Icons.Rounded.NightsStay),
        MaterialIconItem("quiet", "Calm Time", IconCategory.SLEEP, Icons.Rounded.SelfImprovement),
        MaterialIconItem("sparkle", "Dream", IconCategory.SLEEP, Icons.Rounded.AutoAwesome),
        MaterialIconItem("star", "Star", IconCategory.SLEEP, Icons.Rounded.Star),
        MaterialIconItem("cuddle_bunny", "Stuffie", IconCategory.SLEEP, Icons.Rounded.CrueltyFree),

        // Food & Drinks
        MaterialIconItem("breakfast", "Breakfast", IconCategory.MEALS, Icons.Rounded.Restaurant),
        MaterialIconItem("meal", "Mealtime", IconCategory.MEALS, Icons.Rounded.LocalDining),
        MaterialIconItem("snack", "Snack", IconCategory.MEALS, Icons.Rounded.BakeryDining),
        MaterialIconItem("lunch", "Lunch", IconCategory.MEALS, Icons.Rounded.LunchDining),
        MaterialIconItem("warm_milk", "Milk / Cup", IconCategory.MEALS, Icons.Rounded.LocalCafe),
        MaterialIconItem("treat", "Treat", IconCategory.MEALS, Icons.Rounded.Icecream),
        MaterialIconItem("cake", "Special Treat", IconCategory.MEALS, Icons.Rounded.Cake),

        // Getting Ready
        MaterialIconItem("get_dressed", "Get Dressed", IconCategory.READY, Icons.Rounded.Checkroom),
        MaterialIconItem("pyjamas", "Pyjamas", IconCategory.READY, Icons.Rounded.Spa),
        MaterialIconItem("backpack", "Backpack", IconCategory.READY, Icons.Rounded.Backpack),
        MaterialIconItem("hair_brush", "Comb Hair", IconCategory.READY, Icons.Rounded.Face),
        MaterialIconItem("tidy_up", "Tidy Up", IconCategory.READY, Icons.Rounded.CleaningServices),
        MaterialIconItem("sunshine", "Wake Up", IconCategory.READY, Icons.Rounded.WbSunny),
        MaterialIconItem("jacket", "Coat", IconCategory.READY, Icons.Rounded.AcUnit),
        MaterialIconItem("preschool", "Preschool", IconCategory.READY, Icons.Rounded.School),

        // Books & Play
        MaterialIconItem("book", "Story Book", IconCategory.BOOKS_PLAY, Icons.Rounded.AutoStories),
        MaterialIconItem("read", "Reading", IconCategory.BOOKS_PLAY, Icons.Rounded.MenuBook),
        MaterialIconItem("toys", "Toys", IconCategory.BOOKS_PLAY, Icons.Rounded.Toys),
        MaterialIconItem("puzzle", "Puzzle", IconCategory.BOOKS_PLAY, Icons.Rounded.Extension),
        MaterialIconItem("draw", "Drawing", IconCategory.BOOKS_PLAY, Icons.Rounded.Brush),
        MaterialIconItem("paint", "Art Time", IconCategory.BOOKS_PLAY, Icons.Rounded.ColorLens),
        MaterialIconItem("ball", "Play Ball", IconCategory.BOOKS_PLAY, Icons.Rounded.SportsSoccer),
        MaterialIconItem("trophy", "Reward", IconCategory.BOOKS_PLAY, Icons.Rounded.EmojiEvents),

        // Love & Outings
        MaterialIconItem("besitos", "Besitos", IconCategory.LOVE_OUTINGS, Icons.Rounded.Favorite),
        MaterialIconItem("car", "Get in Car", IconCategory.LOVE_OUTINGS, Icons.Rounded.DirectionsCar),
        MaterialIconItem("bus", "School Bus", IconCategory.LOVE_OUTINGS, Icons.Rounded.DirectionsBus),
        MaterialIconItem("walk", "Walk", IconCategory.LOVE_OUTINGS, Icons.Rounded.DirectionsWalk),
        MaterialIconItem("bike", "Bike Ride", IconCategory.LOVE_OUTINGS, Icons.Rounded.DirectionsBike),
        MaterialIconItem("park", "Park", IconCategory.LOVE_OUTINGS, Icons.Rounded.Park),
        MaterialIconItem("tree", "Nature", IconCategory.LOVE_OUTINGS, Icons.Rounded.Forest),
        MaterialIconItem("flower", "Garden", IconCategory.LOVE_OUTINGS, Icons.Rounded.LocalFlorist),
        MaterialIconItem("butterfly", "Outside", IconCategory.LOVE_OUTINGS, Icons.Rounded.EmojiNature),
        MaterialIconItem("pet", "Feed Pet", IconCategory.LOVE_OUTINGS, Icons.Rounded.Pets),
        MaterialIconItem("happy", "Happy Face", IconCategory.LOVE_OUTINGS, Icons.Rounded.SentimentVerySatisfied),
        MaterialIconItem("toddler", "Little One", IconCategory.LOVE_OUTINGS, Icons.Rounded.ChildCare)
    )

    private val byKey: Map<String, MaterialIconItem> = items.associateBy { it.key }

    fun iconFor(key: String): ImageVector = byKey[key]?.icon ?: Icons.Rounded.Star

    fun labelFor(key: String): String = byKey[key]?.label ?: "Star"
}
