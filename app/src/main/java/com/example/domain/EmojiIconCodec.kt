package com.example.domain

import com.example.ui.theme.GraphiteInkLight
import com.example.ui.theme.PencilBox

data class ParsedEmojiIcon(
    val emoji: String,
    val fontColorKey: String? // null = original full-color emoji font; "card" = active card tint; else PencilBox / "ink"
)

data class EmojiStarterOption(
    val emoji: String,
    val label: String
)

/**
 * Encodes and decodes arbitrary Unicode emojis (with optional font-color tinting) inside
 * [com.example.data.RoutineSegment.iconKey] while keeping every key <= 40 characters
 * to stay fully compatible with Cloud Firestore schema rules.
 *
 * Key formats:
 * - Native full-color emoji font: "emoji_<grapheme>"
 * - Font-colored emoji / symbol:  "emojic_<colorKey>:<grapheme>"
 *   where <colorKey> is "card", "ink", or a [PencilBox] swatch key.
 */
object EmojiIconCodec {
    const val PREFIX_NATIVE = "emoji_"
    const val PREFIX_COLORED = "emojic_"
    const val COLOR_KEY_ORIGINAL = "original"
    const val COLOR_KEY_CARD = "card"
    const val COLOR_KEY_INK = "ink"
    const val MAX_ICON_KEY_LENGTH = 40

    private val ALLOWED_COLOR_KEYS = setOf(
        COLOR_KEY_CARD,
        COLOR_KEY_INK,
        "coral",
        "tangerine",
        "gold",
        "mint",
        "sky",
        "periwinkle",
        "berry",
        "lavender"
    )

    val starterEmojis: List<EmojiStarterOption> = listOf(
        EmojiStarterOption("🦕", "Dino"),
        EmojiStarterOption("🦖", "T-Rex"),
        EmojiStarterOption("🦄", "Unicorn"),
        EmojiStarterOption("🐶", "Puppy"),
        EmojiStarterOption("🐱", "Kitty"),
        EmojiStarterOption("🐻", "Bear"),
        EmojiStarterOption("🦋", "Butterfly"),
        EmojiStarterOption("🐸", "Frog"),
        EmojiStarterOption("🚀", "Rocket"),
        EmojiStarterOption("🚂", "Train"),
        EmojiStarterOption("🚗", "Car"),
        EmojiStarterOption("🚲", "Bike"),
        EmojiStarterOption("🛁", "Bath"),
        EmojiStarterOption("🪥", "Brush Teeth"),
        EmojiStarterOption("🚽", "Potty"),
        EmojiStarterOption("🧼", "Wash Hands"),
        EmojiStarterOption("👕", "Clothes"),
        EmojiStarterOption("👟", "Shoes"),
        EmojiStarterOption("🎒", "Backpack"),
        EmojiStarterOption("🛏️", "Bed"),
        EmojiStarterOption("📚", "Books"),
        EmojiStarterOption("🌙", "Moon"),
        EmojiStarterOption("⭐", "Star"),
        EmojiStarterOption("🌈", "Rainbow"),
        EmojiStarterOption("☀️", "Sun"),
        EmojiStarterOption("🎵", "Music"),
        EmojiStarterOption("🎨", "Art"),
        EmojiStarterOption("🧩", "Puzzle"),
        EmojiStarterOption("⚽", "Soccer"),
        EmojiStarterOption("🍪", "Cookie"),
        EmojiStarterOption("🥞", "Breakfast"),
        EmojiStarterOption("🍎", "Apple"),
        EmojiStarterOption("🥛", "Milk"),
        EmojiStarterOption("❤️", "Love"),
        EmojiStarterOption("✨", "Sparkle"),
        EmojiStarterOption("🎉", "Party"),
        EmojiStarterOption("★", "Star Symbol"),
        EmojiStarterOption("♥", "Heart Symbol"),
        EmojiStarterOption("♪", "Music Note"),
        EmojiStarterOption("✿", "Flower Symbol")
    )

    fun isEmojiIconKey(iconKey: String): Boolean =
        iconKey.startsWith(PREFIX_NATIVE) || iconKey.startsWith(PREFIX_COLORED)

    fun parse(iconKey: String): ParsedEmojiIcon? {
        return when {
            iconKey.startsWith(PREFIX_COLORED) -> {
                val payload = iconKey.removePrefix(PREFIX_COLORED)
                val sepIdx = payload.indexOf(':')
                if (sepIdx <= 0 || sepIdx >= payload.lastIndex) return null
                val colorKey = payload.substring(0, sepIdx)
                val glyph = payload.substring(sepIdx + 1)
                if (glyph.isBlank()) return null
                val safeColor = if (colorKey in ALLOWED_COLOR_KEYS) colorKey else COLOR_KEY_CARD
                ParsedEmojiIcon(emoji = glyph, fontColorKey = safeColor)
            }
            iconKey.startsWith(PREFIX_NATIVE) -> {
                val glyph = iconKey.removePrefix(PREFIX_NATIVE)
                if (glyph.isBlank()) return null
                ParsedEmojiIcon(emoji = glyph, fontColorKey = null)
            }
            else -> null
        }
    }

    fun encode(rawEmojiInput: String, fontColorKey: String? = null): String? {
        val grapheme = extractFirstGrapheme(rawEmojiInput)
        if (grapheme.isBlank()) return null

        val normalizedColor = fontColorKey?.takeIf {
            it.isNotBlank() && it != COLOR_KEY_ORIGINAL && it in ALLOWED_COLOR_KEYS
        }
        val candidate = if (normalizedColor != null) {
            "$PREFIX_COLORED$normalizedColor:$grapheme"
        } else {
            "$PREFIX_NATIVE$grapheme"
        }
        return if (candidate.length <= MAX_ICON_KEY_LENGTH) {
            candidate
        } else {
            // Fall back to native prefix or first single codepoint if an extraordinarily long ZWJ sequence exceeds 40 chars
            val fallbackNative = "$PREFIX_NATIVE$grapheme"
            if (fallbackNative.length <= MAX_ICON_KEY_LENGTH) {
                fallbackNative
            } else {
                val firstCp = grapheme.codePointAt(0)
                val single = String(Character.toChars(firstCp))
                if (normalizedColor != null) {
                    "$PREFIX_COLORED$normalizedColor:$single"
                } else {
                    "$PREFIX_NATIVE$single"
                }
            }
        }
    }

    fun labelFor(iconKey: String): String {
        val parsed = parse(iconKey) ?: return "Step"
        return starterEmojis.firstOrNull { it.emoji == parsed.emoji }?.label ?: parsed.emoji
    }

    fun resolveColor(fontColorKey: String?, cardTint: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color? {
        return when (fontColorKey) {
            null, "", COLOR_KEY_ORIGINAL -> null
            COLOR_KEY_CARD -> cardTint
            COLOR_KEY_INK -> GraphiteInkLight
            else -> PencilBox.fromKey(fontColorKey).stroke
        }
    }

    /**
     * Extracts the first full Unicode grapheme cluster (preserving surrogate pairs,
     * skin-tone modifiers, flags, variation selectors, and ZWJ sequences).
     */
    fun extractFirstGrapheme(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        // Prefer ICU BreakIterator on Android API 24+ for full Unicode grapheme cluster support
        val icuCluster = runCatching {
            val iterator = android.icu.text.BreakIterator.getCharacterInstance()
            iterator.setText(trimmed)
            val start = iterator.first()
            val end = iterator.next()
            if (start >= 0 && end > start) trimmed.substring(start, end) else ""
        }.getOrNull()

        if (!icuCluster.isNullOrBlank()) {
            return icuCluster
        }

        // Pure JVM fallback (surrogate pairs + variation selectors + ZWJ sequences)
        val len = trimmed.length
        var idx = Character.charCount(trimmed.codePointAt(0))
        while (idx < len) {
            val cp = trimmed.codePointAt(idx)
            val isJoiner = cp == 0x200D
            val isVariationSelector = cp in 0xFE00..0xFE0F || cp == 0x20E3
            val isSkinTone = cp in 0x1F3FB..0x1F3FF
            val isRegional = cp in 0x1F1E6..0x1F1FF && idx == 2 &&
                trimmed.codePointAt(0) in 0x1F1E6..0x1F1FF
            if (isVariationSelector || isSkinTone || isRegional) {
                idx += Character.charCount(cp)
            } else if (isJoiner) {
                idx += Character.charCount(cp)
                if (idx < len) {
                    idx += Character.charCount(trimmed.codePointAt(idx))
                }
            } else {
                break
            }
        }
        return trimmed.substring(0, idx)
    }
}
