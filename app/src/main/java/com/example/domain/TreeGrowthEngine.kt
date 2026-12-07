package com.example.domain

import androidx.annotation.DrawableRes
import com.example.R
import com.example.data.RoutineSegment
import kotlin.math.min

enum class TreeStage(
    val title: String,
    val subtitle: String,
    val minOnTimeCompletions: Int,
    val nextMilestone: Int?,
    @DrawableRes val illustrationRes: Int,
    @DrawableRes val christmasIllustrationRes: Int
) {
    TINY_SEED(
        title = "Tiny Sprout",
        subtitle = "Finish your first routine on time to grow!",
        minOnTimeCompletions = 0,
        nextMilestone = 1,
        illustrationRes = R.drawable.img_tree_sprout_1795998646369,
        christmasIllustrationRes = R.drawable.img_xmas_tree_sprout_1796220470107
    ),
    LITTLE_SPROUT(
        title = "Little Sprout",
        subtitle = "Your roots are taking hold!",
        minOnTimeCompletions = 1,
        nextMilestone = 3,
        illustrationRes = R.drawable.img_tree_sprout_1795998646369,
        christmasIllustrationRes = R.drawable.img_xmas_tree_sprout_1796220470107
    ),
    HAPPY_SAPLING(
        title = "Happy Sapling",
        subtitle = "Fresh green branches are reaching up!",
        minOnTimeCompletions = 3,
        nextMilestone = 6,
        illustrationRes = R.drawable.img_tree_sapling_1795998645996,
        christmasIllustrationRes = R.drawable.img_xmas_tree_sapling_1796220471330
    ),
    LEAFY_TREE(
        title = "Leafy Tree",
        subtitle = "So many blossoms and sunny leaves!",
        minOnTimeCompletions = 6,
        nextMilestone = 11,
        illustrationRes = R.drawable.img_tree_sapling_1795998645996,
        christmasIllustrationRes = R.drawable.img_xmas_tree_sapling_1796220471330
    ),
    BLOOMING_ORCHARD(
        title = "Blooming Tree",
        subtitle = "Golden stars are twinkling in your canopy!",
        minOnTimeCompletions = 11,
        nextMilestone = 20,
        illustrationRes = R.drawable.img_tree_blooming_1795998647476,
        christmasIllustrationRes = R.drawable.img_xmas_tree_blooming_1796220470936
    ),
    STARLIGHT_TREE(
        title = "Mighty Starlight Tree",
        subtitle = "A storybook tree full of on-time magic!",
        minOnTimeCompletions = 20,
        nextMilestone = null,
        illustrationRes = R.drawable.img_tree_blooming_1795998647476,
        christmasIllustrationRes = R.drawable.img_xmas_tree_blooming_1796220470936
    );

    @DrawableRes
    fun illustrationFor(isChristmas: Boolean): Int =
        if (isChristmas) christmasIllustrationRes else illustrationRes
}

data class TreeGrowthState(
    val totalOnTimeCompletions: Int,
    val totalCompletions: Int,
    val stage: TreeStage,
    val progressToNextStage: Float,
    val remainingToNextStage: Int
)

/**
 * Dynamic flexible schedule plan computed against a target finish deadline.
 *
 * - [effectiveDurations] maps upcoming flexible segment IDs to their adjusted duration in seconds.
 * - [effectiveItemCounts] maps upcoming counted flexible segment IDs (e.g., Books 4 x 5 min)
 *   to their adjusted whole-item count (rounded down).
 * - [shrunkSegmentIds] contains upcoming flexible segments still active (> 0) but shortened below
 *   their full planned duration/count.
 * - [trimmedSegmentIds] contains upcoming flexible segments dropped completely (0 items or below
 *   minimum floor) only after shrinking cannot fit the deadline.
 */
data class FlexSchedulePlan(
    val effectiveDurations: Map<String, Int> = emptyMap(),
    val effectiveItemCounts: Map<String, Int> = emptyMap(),
    val shrunkSegmentIds: Set<String> = emptySet(),
    val trimmedSegmentIds: Set<String> = emptySet()
)

object TreeGrowthEngine {

    const val MIN_CONTINUOUS_FLEX_SECONDS = 60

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
     * Dynamically schedules upcoming flexible segments against a target finish deadline:
     *
     * 1. **Shrink before deleting**:
     *    - **Counted flexible segments** (e.g. Books: 4 x 5 min = 20 min) step down in whole items
     *      using floor(availableTime / unitSeconds), rounded down, keeping at least 1 whole item
     *      whenever possible before dropping to 0.
     *    - **Continuous flexible segments** (e.g. Play Time: 10 min) shrink evenly down to a
     *      60-second (1-minute) minimum floor before being dropped.
     * 2. **Drop only when minimums exceed available time**: Drops from the last flexible segment
     *    backward until the remaining flexible segments fit within the available flex budget,
     *    then redistributes any remaining flex budget fairly across surviving flexible steps.
     * 3. **Auto-recovery**: Finishing an earlier step early increases available budget, immediately
     *    restoring trimmed steps and growing shrunk durations/item counts back toward full!
     */
    fun computeFlexSchedule(
        segments: List<RoutineSegment>,
        currentIndex: Int,
        remainingCurrentSegmentSeconds: Int,
        completedIds: Set<String>,
        secondsUntilTargetDeadline: Int?,
        savedRemainingSecondsById: Map<String, Int> = emptyMap(),
        skippedIds: Set<String> = emptySet()
    ): FlexSchedulePlan {
        if (segments.isEmpty()) return FlexSchedulePlan()

        val upcomingFlex = segments.indices
            .filter { idx ->
                idx != currentIndex &&
                    segments[idx].segmentId !in completedIds &&
                    segments[idx].segmentId !in skippedIds &&
                    segments[idx].flexible
            }
            .map { segments[it] }

        if (upcomingFlex.isEmpty()) return FlexSchedulePlan()

        // No deadline active -> every unfinished flex segment keeps its saved or full duration & item count
        if (secondsUntilTargetDeadline == null) {
            return FlexSchedulePlan(
                effectiveDurations = upcomingFlex.associate { seg ->
                    seg.segmentId to (savedRemainingSecondsById[seg.segmentId] ?: seg.effectivePlannedSeconds)
                },
                effectiveItemCounts = upcomingFlex.filter { it.isCountedFlex }
                    .associate { it.segmentId to it.flexUnitCount }
            )
        }

        val requiredRemaining = remainingCurrentSegmentSeconds.coerceAtLeast(0) +
            segments.indices
                .filter { idx ->
                    idx != currentIndex &&
                        segments[idx].segmentId !in completedIds &&
                        segments[idx].segmentId !in skippedIds &&
                        !segments[idx].flexible
                }
                .sumOf { idx ->
                    val seg = segments[idx]
                    savedRemainingSecondsById[seg.segmentId]?.coerceAtLeast(0) ?: seg.effectivePlannedSeconds
                }

        val availableFlexBudget = (secondsUntilTargetDeadline - requiredRemaining).coerceAtLeast(0)
        val totalPlannedFlex = upcomingFlex.sumOf { seg ->
            savedRemainingSecondsById[seg.segmentId]?.coerceAtLeast(0) ?: seg.effectivePlannedSeconds
        }

        if (availableFlexBudget >= totalPlannedFlex) {
            return FlexSchedulePlan(
                effectiveDurations = upcomingFlex.associate { seg ->
                    seg.segmentId to (savedRemainingSecondsById[seg.segmentId] ?: seg.effectivePlannedSeconds)
                },
                effectiveItemCounts = upcomingFlex.filter { it.isCountedFlex }
                    .associate { it.segmentId to it.flexUnitCount }
            )
        }

        // Drop from the last flexible segment backward only when minimums cannot all fit
        val activeFlex = upcomingFlex.toMutableList()
        val trimmedIds = mutableSetOf<String>()
        var allocation: Map<String, Pair<Int, Int>>? = null // id -> (effectiveSeconds, effectiveItemCount)

        while (activeFlex.isNotEmpty()) {
            val attempt = tryAllocateFlexBudget(activeFlex, availableFlexBudget, savedRemainingSecondsById)
            if (attempt != null) {
                allocation = attempt
                break
            }
            val dropped = activeFlex.removeAt(activeFlex.lastIndex)
            trimmedIds.add(dropped.segmentId)
        }

        val effectiveDurations = mutableMapOf<String, Int>()
        val effectiveCounts = mutableMapOf<String, Int>()
        val shrunkIds = mutableSetOf<String>()

        for (seg in upcomingFlex) {
            if (seg.segmentId in trimmedIds) {
                effectiveDurations[seg.segmentId] = 0
                if (seg.isCountedFlex) {
                    effectiveCounts[seg.segmentId] = 0
                }
            } else {
                val pair = allocation?.get(seg.segmentId)
                val baselineSec = savedRemainingSecondsById[seg.segmentId]
                    ?.coerceIn(0, seg.effectivePlannedSeconds)
                    ?: seg.effectivePlannedSeconds
                val effSec = pair?.first ?: baselineSec
                val effCount = pair?.second ?: seg.flexUnitCount
                effectiveDurations[seg.segmentId] = effSec
                if (seg.isCountedFlex) {
                    effectiveCounts[seg.segmentId] = effCount
                    val baselineCount = if (savedRemainingSecondsById.containsKey(seg.segmentId)) {
                        (baselineSec / seg.flexUnitSeconds.coerceAtLeast(1)).coerceIn(0, seg.flexUnitCount)
                    } else {
                        seg.flexUnitCount
                    }
                    if (effCount < baselineCount || effSec < baselineSec) {
                        shrunkIds.add(seg.segmentId)
                    }
                } else if (effSec < baselineSec) {
                    shrunkIds.add(seg.segmentId)
                }
            }
        }

        return FlexSchedulePlan(
            effectiveDurations = effectiveDurations,
            effectiveItemCounts = effectiveCounts,
            shrunkSegmentIds = shrunkIds,
            trimmedSegmentIds = trimmedIds
        )
    }

    private fun tryAllocateFlexBudget(
        activeFlex: List<RoutineSegment>,
        budgetSeconds: Int,
        savedRemainingSecondsById: Map<String, Int> = emptyMap()
    ): Map<String, Pair<Int, Int>>? {
        if (activeFlex.isEmpty()) return emptyMap()

        // Cap each segment at its saved remaining seconds (if partially completed) so paused steps
        // never re-expand past their remaining time or steal budget from other flexible steps.
        val caps = activeFlex.associate { seg ->
            val saved = savedRemainingSecondsById[seg.segmentId]
            val capSec = if (saved != null) {
                saved.coerceIn(0, seg.effectivePlannedSeconds)
            } else {
                seg.effectivePlannedSeconds
            }
            seg.segmentId to capSec
        }

        val maxCounts = activeFlex.associate { seg ->
            val capSec = caps.getValue(seg.segmentId)
            val maxCnt = if (!seg.isCountedFlex) {
                1
            } else if (savedRemainingSecondsById.containsKey(seg.segmentId)) {
                (capSec / seg.flexUnitSeconds.coerceAtLeast(1)).coerceIn(0, seg.flexUnitCount)
            } else {
                seg.flexUnitCount
            }
            seg.segmentId to maxCnt
        }

        // Minimum alive duration for each flex step:
        // - Saved step with 0s remaining: 0s
        // - Counted flex: 1 full item (or capped remaining seconds if partially completed below 1 unit)
        // - Continuous flex: 60s (or cap if shorter than 60s)
        val minimums = activeFlex.associate { seg ->
            val capSec = caps.getValue(seg.segmentId)
            val minSec = when {
                capSec == 0 -> 0
                seg.isCountedFlex && maxCounts.getValue(seg.segmentId) >= 1 ->
                    min(capSec, seg.flexUnitSeconds)
                else -> min(capSec, MIN_CONTINUOUS_FLEX_SECONDS)
            }
            seg.segmentId to minSec
        }

        val totalMin = minimums.values.sum()
        if (totalMin > budgetSeconds) return null

        // Single counted flex segment fast path (only when not partially saved below a whole unit)
        if (activeFlex.size == 1 && activeFlex[0].isCountedFlex && !savedRemainingSecondsById.containsKey(activeFlex[0].segmentId)) {
            val seg = activeFlex[0]
            val count = (budgetSeconds / seg.flexUnitSeconds).coerceIn(1, seg.flexUnitCount)
            return mapOf(seg.segmentId to (count * seg.flexUnitSeconds to count))
        }

        // Single continuous or partially-saved flex segment fast path
        if (activeFlex.size == 1) {
            val seg = activeFlex[0]
            val capSec = caps.getValue(seg.segmentId)
            val eff = budgetSeconds.coerceIn(minimums.getValue(seg.segmentId), capSec)
            val cnt = if (seg.isCountedFlex) {
                if (eff == 0) 0 else ((eff + seg.flexUnitSeconds - 1) / seg.flexUnitSeconds.coerceAtLeast(1))
                    .coerceIn(1, seg.flexUnitCount)
            } else {
                1
            }
            return mapOf(seg.segmentId to (eff to cnt))
        }

        // Start every active step at its minimum alive duration
        val allocatedSec = minimums.toMutableMap()
        val allocatedCount = activeFlex.associate { seg ->
            val minSec = minimums.getValue(seg.segmentId)
            val initCnt = when {
                !seg.isCountedFlex -> 1
                minSec == 0 -> 0
                else -> 1
            }
            seg.segmentId to initCnt
        }.toMutableMap()

        var surplus = budgetSeconds - totalMin
        val totalHeadroom = activeFlex.sumOf { seg ->
            (caps.getValue(seg.segmentId) - minimums.getValue(seg.segmentId)).coerceAtLeast(0)
        }

        if (surplus > 0 && totalHeadroom > 0) {
            // Pass 1: Allocate proportional share of surplus; counted flex rounds DOWN to whole units
            val plannedRatio = (surplus.toDouble() / totalHeadroom.toDouble()).coerceIn(0.0, 1.0)
            for (seg in activeFlex) {
                val capSec = caps.getValue(seg.segmentId)
                val base = allocatedSec.getValue(seg.segmentId)
                val headroom = (capSec - base).coerceAtLeast(0)
                if (headroom == 0) continue
                val share = (headroom * plannedRatio).toInt().coerceAtMost(surplus)
                if (seg.isCountedFlex && !savedRemainingSecondsById.containsKey(seg.segmentId)) {
                    val maxCnt = maxCounts.getValue(seg.segmentId)
                    val extraItems = (share / seg.flexUnitSeconds)
                        .coerceIn(0, (maxCnt - allocatedCount.getValue(seg.segmentId)).coerceAtLeast(0))
                    if (extraItems > 0) {
                        val used = extraItems * seg.flexUnitSeconds
                        allocatedCount[seg.segmentId] = allocatedCount.getValue(seg.segmentId) + extraItems
                        allocatedSec[seg.segmentId] = allocatedSec.getValue(seg.segmentId) + used
                        surplus -= used
                    }
                } else {
                    allocatedSec[seg.segmentId] = base + share
                    surplus -= share
                }
            }

            // Pass 2: Redistribute any leftover seconds (e.g., from floor-rounded counted flex)
            // First award any extra whole items to counted flex steps in order if budget allows
            var addedItem = true
            while (surplus > 0 && addedItem) {
                addedItem = false
                for (seg in activeFlex) {
                    if (!seg.isCountedFlex || savedRemainingSecondsById.containsKey(seg.segmentId)) continue
                    val currentCount = allocatedCount.getValue(seg.segmentId)
                    val maxCnt = maxCounts.getValue(seg.segmentId)
                    if (currentCount < maxCnt && surplus >= seg.flexUnitSeconds) {
                        allocatedCount[seg.segmentId] = currentCount + 1
                        allocatedSec[seg.segmentId] = allocatedSec.getValue(seg.segmentId) + seg.flexUnitSeconds
                        surplus -= seg.flexUnitSeconds
                        addedItem = true
                    }
                }
            }

            // Then give any remaining seconds evenly to continuous (or saved partial) flex steps with headroom
            val continuousWithRoom = activeFlex.filter {
                (!it.isCountedFlex || savedRemainingSecondsById.containsKey(it.segmentId)) &&
                    allocatedSec.getValue(it.segmentId) < caps.getValue(it.segmentId)
            }
            if (surplus > 0 && continuousWithRoom.isNotEmpty()) {
                var remainingPool = surplus
                val open = continuousWithRoom.toMutableList()
                while (remainingPool > 0 && open.isNotEmpty()) {
                    val shareEach = (remainingPool / open.size).coerceAtLeast(1)
                    val iter = open.iterator()
                    var distributedAny = false
                    while (iter.hasNext() && remainingPool > 0) {
                        val seg = iter.next()
                        val capSec = caps.getValue(seg.segmentId)
                        val room = capSec - allocatedSec.getValue(seg.segmentId)
                        if (room <= 0) {
                            iter.remove()
                            continue
                        }
                        val grant = min(min(shareEach, room), remainingPool)
                        allocatedSec[seg.segmentId] = allocatedSec.getValue(seg.segmentId) + grant
                        remainingPool -= grant
                        distributedAny = true
                        if (allocatedSec.getValue(seg.segmentId) >= capSec) {
                            iter.remove()
                        }
                    }
                    if (!distributedAny) break
                }
            }
        }

        return activeFlex.associate { seg ->
            val sec = allocatedSec.getValue(seg.segmentId)
            val cnt = if (seg.isCountedFlex && savedRemainingSecondsById.containsKey(seg.segmentId)) {
                if (sec == 0) 0 else ((sec + seg.flexUnitSeconds - 1) / seg.flexUnitSeconds.coerceAtLeast(1))
                    .coerceIn(1, seg.flexUnitCount)
            } else {
                allocatedCount.getValue(seg.segmentId)
            }
            seg.segmentId to (sec to cnt)
        }
    }

    /**
     * Finds the earliest unfinished, non-trimmed segment index in the routine so completing
     * an out-of-order step returns directly to any earlier deferred task.
     */
    fun findEarliestUnfinishedIndex(
        segments: List<RoutineSegment>,
        completedIds: Set<String>,
        trimmedIds: Set<String>,
        skippedIds: Set<String> = emptySet()
    ): Int? = segments.indices.firstOrNull { idx ->
        val id = segments[idx].segmentId
        id !in completedIds && id !in trimmedIds && id !in skippedIds
    }

    /**
     * Convenience helper returning IDs of completely trimmed flexible segments.
     */
    fun computeTrimmedSegmentIds(
        segments: List<RoutineSegment>,
        currentIndex: Int,
        remainingCurrentSegmentSeconds: Int,
        completedIds: Set<String>,
        secondsUntilTargetDeadline: Int?,
        savedRemainingSecondsById: Map<String, Int> = emptyMap(),
        skippedIds: Set<String> = emptySet()
    ): Set<String> = computeFlexSchedule(
        segments = segments,
        currentIndex = currentIndex,
        remainingCurrentSegmentSeconds = remainingCurrentSegmentSeconds,
        completedIds = completedIds,
        secondsUntilTargetDeadline = secondsUntilTargetDeadline,
        savedRemainingSecondsById = savedRemainingSecondsById,
        skippedIds = skippedIds
    ).trimmedSegmentIds

    fun formatDurationMinutesSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "%02d:%02d".format(mins, secs)
    }

    fun formatOvertimeMinutesSeconds(overtimeSeconds: Int): String {
        val safe = overtimeSeconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return "+%02d:%02d".format(mins, secs)
    }

    /**
     * Evaluates whether the overall routine finished on schedule:
     * - When a target finish clock deadline is active, checks completion against that clock
     *   (with a 59-second grace window so finishing within the target minute counts as on time).
     * - When no target clock deadline is active, checks total active running time (excluding pauses)
     *   against the routine's planned total duration so catching up on later steps still earns the star.
     */
    fun isOverallRoutineOnTime(
        effectiveTargetEpochMillis: Long?,
        completionEpochMillis: Long,
        activeElapsedMillis: Long,
        plannedRoutineMillis: Long
    ): Boolean {
        return if (effectiveTargetEpochMillis != null) {
            completionEpochMillis <= effectiveTargetEpochMillis + 59_000L
        } else {
            activeElapsedMillis <= plannedRoutineMillis.coerceAtLeast(0L) + 1_000L
        }
    }

    fun formatDurationHuman(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        if (safe == 0) return "0m"
        if (safe < 60) return "${safe}s"
        val mins = safe / 60
        val remSecs = safe % 60
        return when {
            mins < 60 && remSecs == 0 -> "$mins min"
            mins < 60 -> "${mins}m ${remSecs}s"
            else -> {
                val h = mins / 60
                val m = mins % 60
                if (m == 0) "${h}h" else "${h}h ${m}m"
            }
        }
    }

    /**
     * Resolves a target wall-clock time (hour:minute) into an epoch timestamp, rolling forward
     * by one day if the target appears more than 6 hours in the past (e.g. 11:30 PM -> 12:15 AM).
     */
    fun computeTargetEpochMillis(
        targetHour: Int,
        targetMinute: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(java.util.Calendar.HOUR_OF_DAY, targetHour.coerceIn(0, 23))
            set(java.util.Calendar.MINUTE, targetMinute.coerceIn(0, 59))
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis < nowMillis - 6L * 3_600_000L) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
