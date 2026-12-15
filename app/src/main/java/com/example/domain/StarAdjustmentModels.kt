package com.example.domain

import kotlin.random.Random

/**
 * Friendly preset reasons for manual parent star adjustments and flexible completion awards.
 */
enum class StarAdjustmentReason(val key: String, val label: String) {
    OUTSIDE_FACTOR("outside_factor", "Late start / outside factor"),
    BONUS_EFFORT("bonus_effort", "Bonus effort"),
    CORRECTION("correction", "Fix mistake"),
    TREE_RESET("tree_reset", "Fresh tree start"),
    CUSTOM("custom", "Parent adjustment");

    companion object {
        val QUICK_PICK_OPTIONS: List<StarAdjustmentReason> = listOf(
            OUTSIDE_FACTOR,
            BONUS_EFFORT,
            CORRECTION
        )

        fun fromKey(key: String?): StarAdjustmentReason =
            entries.firstOrNull { it.key == key } ?: CUSTOM
    }
}

data class StarAdjustmentEntry(
    val timestampEpochMillis: Long,
    val deltaStars: Int,
    val resultingStars: Int,
    val reasonKey: String,
    val actorName: String
) {
    val reason: StarAdjustmentReason
        get() = StarAdjustmentReason.fromKey(reasonKey)
}

/**
 * Compact pipe-delimited codec for ChildProfile.starAdjustmentHistory so history entries stay
 * tiny, deterministic, and Firestore-friendly (plain List<String>, max 10 items, zero nested maps).
 *
 * Format: timestampEpochMillis|deltaStars|resultingStars|reasonKey|actorName
 */
object StarAdjustmentCodec {
    const val MAX_HISTORY_ENTRIES = 10
    const val MAX_ENTRY_LENGTH = 140
    private const val MAX_ACTOR_LENGTH = 30

    fun encode(entry: StarAdjustmentEntry): String {
        val safeTs = entry.timestampEpochMillis.coerceAtLeast(0L)
        val safeDelta = entry.deltaStars.coerceIn(-100_000, 100_000)
        val safeResult = entry.resultingStars.coerceIn(0, 100_000)
        val safeReason = StarAdjustmentReason.fromKey(entry.reasonKey).key
        val safeActor = sanitizeActorName(entry.actorName)
        return "$safeTs|$safeDelta|$safeResult|$safeReason|$safeActor".take(MAX_ENTRY_LENGTH)
    }

    fun decode(raw: String): StarAdjustmentEntry? {
        val parts = raw.split('|')
        if (parts.size < 5) return null
        val ts = parts[0].toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val delta = parts[1].toIntOrNull()?.coerceIn(-100_000, 100_000) ?: return null
        val resulting = parts[2].toIntOrNull()?.coerceIn(0, 100_000) ?: return null
        val reasonKey = StarAdjustmentReason.fromKey(parts[3]).key
        val actor = sanitizeActorName(parts.drop(4).joinToString(" "))
        return StarAdjustmentEntry(
            timestampEpochMillis = ts,
            deltaStars = delta,
            resultingStars = resulting,
            reasonKey = reasonKey,
            actorName = actor
        )
    }

    fun prepend(existing: List<String>, entry: StarAdjustmentEntry): List<String> {
        val encoded = encode(entry)
        return (listOf(encoded) + existing.filter { it.isNotBlank() && it != encoded })
            .take(MAX_HISTORY_ENTRIES)
    }

    fun mergeHistories(local: List<String>, cloud: List<String>): List<String> {
        val all = (local + cloud)
            .mapNotNull { raw -> decode(raw)?.let { raw.take(MAX_ENTRY_LENGTH) to it.timestampEpochMillis } }
            .distinctBy { it.first }
            .sortedByDescending { it.second }
            .take(MAX_HISTORY_ENTRIES)
        return all.map { it.first }
    }

    fun sanitizeHistoryList(raw: List<String>): List<String> = raw
        .mapNotNull { entry -> decode(entry)?.let { encode(it) } }
        .distinct()
        .take(MAX_HISTORY_ENTRIES)

    private fun sanitizeActorName(raw: String): String = raw
        .replace('|', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(MAX_ACTOR_LENGTH)
        .ifBlank { "Parent" }
}

data class AdjustedStarCounts(
    val onTimeCompletions: Int,
    val totalCompletions: Int
)

/**
 * Pure star-count math preserving 0 <= onTimeCompletions <= totalCompletions <= 100000:
 * - Excusing a late finish (+1 when onTime < total) raises onTime without inflating total runs.
 * - Granting a bonus star when onTime == total raises both to preserve total >= onTime.
 * - Removing a star lowers onTime (clamped at 0) while keeping total intact.
 * - Explicit tree reset clears both onTime and total to 0.
 */
object StarAdjustmentMath {
    const val MAX_STARS = 100_000

    fun computeNextCounts(
        currentOnTime: Int,
        currentTotal: Int,
        targetOnTime: Int,
        resetTotal: Boolean = false
    ): AdjustedStarCounts {
        if (resetTotal) {
            return AdjustedStarCounts(onTimeCompletions = 0, totalCompletions = 0)
        }
        val safeCurrentOn = currentOnTime.coerceIn(0, MAX_STARS)
        val safeCurrentTot = currentTotal.coerceIn(safeCurrentOn, MAX_STARS)
        val safeTargetOn = targetOnTime.coerceIn(0, MAX_STARS)
        val safeTargetTot = maxOf(safeCurrentTot, safeTargetOn).coerceIn(safeTargetOn, MAX_STARS)
        return AdjustedStarCounts(
            onTimeCompletions = safeTargetOn,
            totalCompletions = safeTargetTot
        )
    }
}

/**
 * WCAG 2.1 AA friendly arithmetic Parent Gate challenge (1-tap choices, TalkBack & motor accessible,
 * simple for adults while keeping toddlers from editing star counts).
 */
data class ParentGateChallenge(
    val questionText: String,
    val correctAnswer: Int,
    val options: List<Int>
) {
    fun isCorrect(selected: Int): Boolean = selected == correctAnswer

    companion object {
        fun generate(random: Random = Random.Default): ParentGateChallenge {
            val a = random.nextInt(6, 10) // 6..9
            val b = random.nextInt(5, 10) // 5..9
            val answer = a + b
            val distractors = linkedSetOf<Int>()
            val candidateOffsets = listOf(-3, -2, -1, 1, 2, 3, 4).shuffled(random)
            for (offset in candidateOffsets) {
                val cand = answer + offset
                if (cand > 0 && cand != answer) {
                    distractors.add(cand)
                }
                if (distractors.size == 3) break
            }
            val options = (distractors + answer).shuffled(random)
            return ParentGateChallenge(
                questionText = "What is $a + $b?",
                correctAnswer = answer,
                options = options
            )
        }
    }
}
