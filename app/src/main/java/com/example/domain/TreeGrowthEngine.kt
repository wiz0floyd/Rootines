package com.example.domain

import androidx.annotation.DrawableRes
import com.example.R
import com.example.data.RoutineSegment

enum class TreeStage(
    val title: String,
    val subtitle: String,
    val minOnTimeCompletions: Int,
    val nextMilestone: Int?,
    @DrawableRes val illustrationRes: Int
) {
    TINY_SEED(
        title = "Tiny Sprout",
        subtitle = "Finish your first routine on time to grow!",
        minOnTimeCompletions = 0,
        nextMilestone = 1,
        illustrationRes = R.drawable.img_tree_sprout_1795998646369
    ),
    LITTLE_SPROUT(
        title = "Little Sprout",
        subtitle = "Your roots are taking hold!",
        minOnTimeCompletions = 1,
        nextMilestone = 3,
        illustrationRes = R.drawable.img_tree_sprout_1795998646369
    ),
    HAPPY_SAPLING(
        title = "Happy Sapling",
        subtitle = "Fresh green branches are reaching up!",
        minOnTimeCompletions = 3,
        nextMilestone = 6,
        illustrationRes = R.drawable.img_tree_sapling_1795998645996
    ),
    LEAFY_TREE(
        title = "Leafy Tree",
        subtitle = "So many blossoms and sunny leaves!",
        minOnTimeCompletions = 6,
        nextMilestone = 11,
        illustrationRes = R.drawable.img_tree_sapling_1795998645996
    ),
    BLOOMING_ORCHARD(
        title = "Blooming Tree",
        subtitle = "Golden stars are twinkling in your canopy!",
        minOnTimeCompletions = 11,
        nextMilestone = 20,
        illustrationRes = R.drawable.img_tree_blooming_1795998647476
    ),
    STARLIGHT_TREE(
        title = "Mighty Starlight Tree",
        subtitle = "A storybook tree full of on-time magic!",
        minOnTimeCompletions = 20,
        nextMilestone = null,
        illustrationRes = R.drawable.img_tree_blooming_1795998647476
    )
}

data class TreeGrowthState(
    val totalOnTimeCompletions: Int,
    val totalCompletions: Int,
    val stage: TreeStage,
    val progressToNextStage: Float,
    val remainingToNextStage: Int
)

object TreeGrowthEngine {

    fun evaluate(totalOnTimeCompletions: Int, totalCompletions: Int): TreeGrowthState {
        val safeOnTime = totalOnTimeCompletions.coerceAtLeast(0)
        val stage = TreeStage.entries.lastOrNull { safeOnTime >= it.minOnTimeCompletions }
            ?: TreeStage.TINY_SEED

        val next = stage.nextMilestone
        val progress = if (next == null) {
            1f
        } else {
            val span = (next - stage.minOnTimeCompletions).coerceAtLeast(1)
            ((safeOnTime - stage.minOnTimeCompletions).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        }
        val remaining = if (next == null) 0 else (next - safeOnTime).coerceAtLeast(0)

        return TreeGrowthState(
            totalOnTimeCompletions = safeOnTime,
            totalCompletions = totalCompletions.coerceAtLeast(safeOnTime),
            stage = stage,
            progressToNextStage = progress,
            remainingToNextStage = remaining
        )
    }

    /**
     * Dynamically determines which upcoming flexible segments (e.g. Books 1–4) must be trimmed
     * when running late against a target finish deadline.
     *
     * Trims from the LAST flexible segment backward (Book 4 -> Book 3 -> Book 2 -> Book 1)
     * until remaining required + remaining active flexible segments fit within the remaining
     * wall-clock seconds before the target deadline.
     *
     * Because this is recalculated dynamically, finishing an earlier step faster reclaims time
     * and automatically restores previously trimmed flexible steps!
     */
    fun computeTrimmedSegmentIds(
        segments: List<RoutineSegment>,
        currentIndex: Int,
        remainingCurrentSegmentSeconds: Int,
        completedIds: Set<String>,
        secondsUntilTargetDeadline: Int?
    ): Set<String> {
        if (secondsUntilTargetDeadline == null || segments.isEmpty()) return emptySet()

        val upcomingIndices = segments.indices.filter { idx ->
            idx > currentIndex && segments[idx].segmentId !in completedIds
        }
        if (upcomingIndices.isEmpty()) return emptySet()

        val requiredRemaining = remainingCurrentSegmentSeconds.coerceAtLeast(0) +
            upcomingIndices
                .filter { !segments[it].flexible }
                .sumOf { segments[it].durationSeconds }

        val flexibleUpcomingIndices = upcomingIndices.filter { segments[it].flexible }
        if (flexibleUpcomingIndices.isEmpty()) return emptySet()

        var totalNeeded = requiredRemaining + flexibleUpcomingIndices.sumOf { segments[it].durationSeconds }
        val trimmed = mutableSetOf<String>()

        // Trim from last flexible segment backward (e.g., Book 4 trims first, then Book 3...)
        for (idx in flexibleUpcomingIndices.reversed()) {
            if (totalNeeded <= secondsUntilTargetDeadline) break
            val seg = segments[idx]
            trimmed.add(seg.segmentId)
            totalNeeded -= seg.durationSeconds
        }
        return trimmed
    }

    fun formatDurationMinutesSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%02d:%02d".format(mins, secs)
    }

    fun formatDurationHuman(totalSeconds: Int): String {
        val mins = (totalSeconds.coerceAtLeast(0) + 30) / 60
        return if (mins < 60) {
            "${mins.coerceAtLeast(1)} min"
        } else {
            val h = mins / 60
            val m = mins % 60
            if (m == 0) "${h}h" else "${h}h ${m}m"
        }
    }
}
