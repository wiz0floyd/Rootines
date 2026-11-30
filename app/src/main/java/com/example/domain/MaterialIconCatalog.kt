package com.example.domain

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bathtub
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Blender
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Cabin
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleanHands
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Crib
import androidx.compose.material.icons.rounded.CrueltyFree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Dry
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EggAlt
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.EmojiNature
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalDining
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalPizza
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Microwave
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.OutdoorGrill
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.RamenDining
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Sanitizer
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stroller
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.VideogameAsset
import androidx.compose.material.icons.rounded.Wash
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material.icons.rounded.Yard
import androidx.compose.ui.graphics.vector.ImageVector

enum class IconCategory(val label: String) {
    HYGIENE("Hygiene & Bath"),
    SLEEP("Sleep & Cozy"),
    MEALS("Food & Drinks"),
    BAKING_CRAFTS("Baking & Crafts"),
    READY("Ready & Chores"),
    BOOKS_PLAY("Books & Play"),
    LOVE_OUTINGS("Outings & Fun")
}

/**
 * Lazily instantiates each Material extended [ImageVector] on first access so accessing
 * a few routine icons on app startup never blocks the main thread building all 101 vectors.
 */
class MaterialIconItem(
    val key: String,
    val label: String,
    val category: IconCategory,
    private val iconProvider: () -> ImageVector
) {
    val icon: ImageVector by lazy(LazyThreadSafetyMode.PUBLICATION) { iconProvider() }
}

object MaterialIconCatalog {
    val items: List<MaterialIconItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(
            // Hygiene & Bath (12)
            MaterialIconItem("potty", "Potty", IconCategory.HYGIENE) { Icons.Rounded.Wc },
            MaterialIconItem("brush_teeth", "Brush Teeth", IconCategory.HYGIENE) { Icons.Rounded.CleanHands },
            MaterialIconItem("bath", "Bath", IconCategory.HYGIENE) { Icons.Rounded.Bathtub },
            MaterialIconItem("shower", "Shower", IconCategory.HYGIENE) { Icons.Rounded.Shower },
            MaterialIconItem("hairdryer", "Hairdryer", IconCategory.HYGIENE) { Icons.Rounded.Air },
            MaterialIconItem("wash_hands", "Wash Hands", IconCategory.HYGIENE) { Icons.Rounded.Wash },
            MaterialIconItem("soap", "Soap", IconCategory.HYGIENE) { Icons.Rounded.Sanitizer },
            MaterialIconItem("towel", "Dry Off", IconCategory.HYGIENE) { Icons.Rounded.Dry },
            MaterialIconItem("water", "Water", IconCategory.HYGIENE) { Icons.Rounded.WaterDrop },
            MaterialIconItem("medicine", "Medicine", IconCategory.HYGIENE) { Icons.Rounded.Medication },
            MaterialIconItem("doctor", "Checkup", IconCategory.HYGIENE) { Icons.Rounded.MedicalServices },
            MaterialIconItem("swim", "Swim", IconCategory.HYGIENE) { Icons.Rounded.Pool },

            // Sleep & Cozy (11)
            MaterialIconItem("sleep", "Sleep", IconCategory.SLEEP) { Icons.Rounded.Bedtime },
            MaterialIconItem("make_bed", "Make Bed", IconCategory.SLEEP) { Icons.Rounded.Bed },
            MaterialIconItem("crib", "Nap / Crib", IconCategory.SLEEP) { Icons.Rounded.Crib },
            MaterialIconItem("lullaby", "Lullaby", IconCategory.SLEEP) { Icons.Rounded.MusicNote },
            MaterialIconItem("moon", "Goodnight", IconCategory.SLEEP) { Icons.Rounded.NightsStay },
            MaterialIconItem("quiet", "Calm Time", IconCategory.SLEEP) { Icons.Rounded.SelfImprovement },
            MaterialIconItem("sparkle", "Dream", IconCategory.SLEEP) { Icons.Rounded.AutoAwesome },
            MaterialIconItem("star", "Star", IconCategory.SLEEP) { Icons.Rounded.Star },
            MaterialIconItem("cuddle_bunny", "Stuffie", IconCategory.SLEEP) { Icons.Rounded.CrueltyFree },
            MaterialIconItem("nightlight", "Nightlight", IconCategory.SLEEP) { Icons.Rounded.Lightbulb },
            MaterialIconItem("cloud", "Cozy Cloud", IconCategory.SLEEP) { Icons.Rounded.Cloud },

            // Food & Drinks (13)
            MaterialIconItem("breakfast", "Breakfast", IconCategory.MEALS) { Icons.Rounded.Restaurant },
            MaterialIconItem("meal", "Mealtime", IconCategory.MEALS) { Icons.Rounded.LocalDining },
            MaterialIconItem("snack", "Snack", IconCategory.MEALS) { Icons.Rounded.BakeryDining },
            MaterialIconItem("lunch", "Lunch", IconCategory.MEALS) { Icons.Rounded.LunchDining },
            MaterialIconItem("warm_milk", "Milk / Cup", IconCategory.MEALS) { Icons.Rounded.LocalCafe },
            MaterialIconItem("water_cup", "Drink Water", IconCategory.MEALS) { Icons.Rounded.LocalDrink },
            MaterialIconItem("treat", "Ice Cream", IconCategory.MEALS) { Icons.Rounded.Icecream },
            MaterialIconItem("cake", "Cake", IconCategory.MEALS) { Icons.Rounded.Cake },
            MaterialIconItem("pizza", "Pizza", IconCategory.MEALS) { Icons.Rounded.LocalPizza },
            MaterialIconItem("noodles", "Noodles", IconCategory.MEALS) { Icons.Rounded.RamenDining },
            MaterialIconItem("eggs", "Eggs", IconCategory.MEALS) { Icons.Rounded.EggAlt },
            MaterialIconItem("smoothie", "Smoothie", IconCategory.MEALS) { Icons.Rounded.Nightlife },
            MaterialIconItem("picnic_grill", "Cookout", IconCategory.MEALS) { Icons.Rounded.OutdoorGrill },

            // Baking & Crafts (12)
            MaterialIconItem("cookie", "Cookies", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Cookie },
            MaterialIconItem("mixing_bowl", "Mix Dough", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Blender },
            MaterialIconItem("oven", "Bake", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Microwave },
            MaterialIconItem("kitchen", "Kitchen", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Kitchen },
            MaterialIconItem("timer_bake", "Timer", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Timer },
            MaterialIconItem("cool_down", "Cool Down", IconCategory.BAKING_CRAFTS) { Icons.Rounded.AcUnit },
            MaterialIconItem("hourglass", "Wait Time", IconCategory.BAKING_CRAFTS) { Icons.Rounded.HourglassBottom },
            MaterialIconItem("scissors", "Cut Paper", IconCategory.BAKING_CRAFTS) { Icons.Rounded.ContentCut },
            MaterialIconItem("paint_brush", "Paint", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Brush },
            MaterialIconItem("craft_magic", "Craft Magic", IconCategory.BAKING_CRAFTS) { Icons.Rounded.AutoFixHigh },
            MaterialIconItem("science", "Experiment", IconCategory.BAKING_CRAFTS) { Icons.Rounded.Science },
            MaterialIconItem("camera", "Take Photo", IconCategory.BAKING_CRAFTS) { Icons.Rounded.CameraAlt },

            // Ready & Chores (14)
            MaterialIconItem("get_dressed", "Get Dressed", IconCategory.READY) { Icons.Rounded.Checkroom },
            MaterialIconItem("pyjamas", "Pyjamas", IconCategory.READY) { Icons.Rounded.ChildCare },
            MaterialIconItem("shoes", "Put on Shoes", IconCategory.READY) { Icons.Rounded.DirectionsWalk },
            MaterialIconItem("backpack", "Backpack", IconCategory.READY) { Icons.Rounded.Backpack },
            MaterialIconItem("school", "Preschool", IconCategory.READY) { Icons.Rounded.School },
            MaterialIconItem("tidy_up", "Tidy Up", IconCategory.READY) { Icons.Rounded.CleaningServices },
            MaterialIconItem("laundry", "Laundry", IconCategory.READY) { Icons.Rounded.LocalLaundryService },
            MaterialIconItem("trash", "Throw Away", IconCategory.READY) { Icons.Rounded.DeleteOutline },
            MaterialIconItem("sun", "Morning Sun", IconCategory.READY) { Icons.Rounded.WbSunny },
            MaterialIconItem("alarm", "Wake Up", IconCategory.READY) { Icons.Rounded.Alarm },
            MaterialIconItem("umbrella", "Rain Gear", IconCategory.READY) { Icons.Rounded.Umbrella },
            MaterialIconItem("shopping", "Errands", IconCategory.READY) { Icons.Rounded.ShoppingBag },
            MaterialIconItem("home", "At Home", IconCategory.READY) { Icons.Rounded.Home },
            MaterialIconItem("garden", "Water Plants", IconCategory.READY) { Icons.Rounded.Yard },

            // Books & Play (17)
            MaterialIconItem("book", "Book", IconCategory.BOOKS_PLAY) { Icons.Rounded.MenuBook },
            MaterialIconItem("story", "Storytime", IconCategory.BOOKS_PLAY) { Icons.Rounded.AutoStories },
            MaterialIconItem("toys", "Toys", IconCategory.BOOKS_PLAY) { Icons.Rounded.Toys },
            MaterialIconItem("robot", "Playtime", IconCategory.BOOKS_PLAY) { Icons.Rounded.SmartToy },
            MaterialIconItem("puzzle", "Puzzle", IconCategory.BOOKS_PLAY) { Icons.Rounded.Extension },
            MaterialIconItem("art", "Art / Draw", IconCategory.BOOKS_PLAY) { Icons.Rounded.ColorLens },
            MaterialIconItem("write", "Homework", IconCategory.BOOKS_PLAY) { Icons.Rounded.EditNote },
            MaterialIconItem("piano", "Music", IconCategory.BOOKS_PLAY) { Icons.Rounded.Piano },
            MaterialIconItem("headphones", "Audiobook", IconCategory.BOOKS_PLAY) { Icons.Rounded.Headphones },
            MaterialIconItem("soccer", "Soccer", IconCategory.BOOKS_PLAY) { Icons.Rounded.SportsSoccer },
            MaterialIconItem("basketball", "Ball Play", IconCategory.BOOKS_PLAY) { Icons.Rounded.SportsBasketball },
            MaterialIconItem("bike", "Bike Ride", IconCategory.BOOKS_PLAY) { Icons.Rounded.DirectionsBike },
            MaterialIconItem("screen", "Show Time", IconCategory.BOOKS_PLAY) { Icons.Rounded.Tv },
            MaterialIconItem("game", "Game Time", IconCategory.BOOKS_PLAY) { Icons.Rounded.VideogameAsset },
            MaterialIconItem("rocket", "Blast Off", IconCategory.BOOKS_PLAY) { Icons.Rounded.RocketLaunch },
            MaterialIconItem("trophy", "Big Win", IconCategory.BOOKS_PLAY) { Icons.Rounded.EmojiEvents },
            MaterialIconItem("gift", "Surprise", IconCategory.BOOKS_PLAY) { Icons.Rounded.CardGiftcard },

            // Love & Outings (22)
            MaterialIconItem("besitos", "Besitos", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Favorite },
            MaterialIconItem("family", "Family Hug", IconCategory.LOVE_OUTINGS) { Icons.Rounded.FamilyRestroom },
            MaterialIconItem("wave", "Say Goodbye", IconCategory.LOVE_OUTINGS) { Icons.Rounded.WavingHand },
            MaterialIconItem("smile", "Happy Face", IconCategory.LOVE_OUTINGS) { Icons.Rounded.SentimentVerySatisfied },
            MaterialIconItem("kid_face", "Little Helper", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Face },
            MaterialIconItem("pet", "Feed Pet", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Pets },
            MaterialIconItem("park", "Park", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Park },
            MaterialIconItem("forest", "Nature Walk", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Forest },
            MaterialIconItem("grass", "Backyard", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Grass },
            MaterialIconItem("flower", "Flowers", IconCategory.LOVE_OUTINGS) { Icons.Rounded.LocalFlorist },
            MaterialIconItem("bug", "Critters", IconCategory.LOVE_OUTINGS) { Icons.Rounded.EmojiNature },
            MaterialIconItem("spa", "Gentle Stretch", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Spa },
            MaterialIconItem("beach", "Beach Day", IconCategory.LOVE_OUTINGS) { Icons.Rounded.BeachAccess },
            MaterialIconItem("hike", "Adventure", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Hiking },
            MaterialIconItem("cabin", "Camp / Cabin", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Cabin },
            MaterialIconItem("party", "Celebrate", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Celebration },
            MaterialIconItem("car", "Car Ride", IconCategory.LOVE_OUTINGS) { Icons.Rounded.DirectionsCar },
            MaterialIconItem("bus", "School Bus", IconCategory.LOVE_OUTINGS) { Icons.Rounded.DirectionsBus },
            MaterialIconItem("train", "Train Ride", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Train },
            MaterialIconItem("boat", "Boat Ride", IconCategory.LOVE_OUTINGS) { Icons.Rounded.DirectionsBoat },
            MaterialIconItem("plane", "Trip", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Flight },
            MaterialIconItem("stroller", "Stroller Walk", IconCategory.LOVE_OUTINGS) { Icons.Rounded.Stroller }
        )
    }

    private val byKey: Map<String, MaterialIconItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        items.associateBy { it.key }
    }

    fun iconFor(key: String): ImageVector = byKey[key]?.icon ?: Icons.Rounded.Star

    fun labelFor(key: String): String = byKey[key]?.label ?: "Step"
}
