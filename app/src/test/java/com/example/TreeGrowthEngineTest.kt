package com.example

import com.example.data.DefaultRoutines
import com.example.data.RoutineSegment
import com.example.data.SketchPoint
import com.example.data.SketchStrokeCodec
import com.example.data.SketchStrokeWidth
import com.example.data.CustomSketchStroke
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeGrowthEngineTest {

    @Test
    fun bedtimeCountedBooksRoundsDownAndRecoversWhenAhead() {
        val bedtime = DefaultRoutines.bedtimeRoutine("user_1")
        val fixedTotal = bedtime.segments.filter { !it.flexible }.sumOf { it.effectivePlannedSeconds }

        // 18 minutes (1080s) available for Books -> floor(1080 / 300) = 3 books (900s), shrunk not trimmed
        val plan3Books = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 180,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = fixedTotal + 1080
        )
        assertEquals(3, plan3Books.effectiveItemCounts["b_books"])
        assertEquals(900, plan3Books.effectiveDurations["b_books"])
        assertTrue(plan3Books.shrunkSegmentIds.contains("b_books"))
        assertTrue(plan3Books.trimmedSegmentIds.isEmpty())

        // 12 minutes (720s) available for Books -> floor(720 / 300) = 2 books (600s)
        val plan2Books = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 180,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = fixedTotal + 720
        )
        assertEquals(2, plan2Books.effectiveItemCounts["b_books"])
        assertEquals(600, plan2Books.effectiveDurations["b_books"])
        assertTrue(plan2Books.trimmedSegmentIds.isEmpty())

        // Finishing Potty early saves 180s -> 900s available for Books -> restores back to 3 books!
        val planRecovered = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 0,
            completedIds = setOf("b_potty"),
            secondsUntilTargetDeadline = fixedTotal + 720
        )
        assertEquals(3, planRecovered.effectiveItemCounts["b_books"])
        assertEquals(900, planRecovered.effectiveDurations["b_books"])

        // Under 5 minutes (299s) available for Books -> 0 books -> trimmed completely
        val plan0Books = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 180,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = fixedTotal + 299
        )
        assertEquals(0, plan0Books.effectiveItemCounts["b_books"])
        assertEquals(0, plan0Books.effectiveDurations["b_books"])
        assertEquals(setOf("b_books"), plan0Books.trimmedSegmentIds)
        assertFalse(plan0Books.shrunkSegmentIds.contains("b_books"))
    }

    @Test
    fun continuousFlexShrinksEvenlyBeforeDropping() {
        val segments = listOf(
            RoutineSegment(segmentId = "s_fixed", title = "Brush", durationSeconds = 120, flexible = false),
            RoutineSegment(segmentId = "s_flex1", title = "Lego", durationSeconds = 300, flexible = true),
            RoutineSegment(segmentId = "s_flex2", title = "Blocks", durationSeconds = 300, flexible = true)
        )

        // 240s flex budget -> both shrink evenly to 120s instead of dropping Blocks!
        val planShrunk = TreeGrowthEngine.computeFlexSchedule(
            segments = segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 120,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = 120 + 240
        )
        assertTrue(planShrunk.trimmedSegmentIds.isEmpty())
        assertEquals(setOf("s_flex1", "s_flex2"), planShrunk.shrunkSegmentIds)
        assertEquals(120, planShrunk.effectiveDurations["s_flex1"])
        assertEquals(120, planShrunk.effectiveDurations["s_flex2"])

        // 100s flex budget -> 2 minimums (60+60=120) exceed 100s -> drop last flex (Blocks), keep Lego at 100s!
        val planDropOne = TreeGrowthEngine.computeFlexSchedule(
            segments = segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 120,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = 120 + 100
        )
        assertEquals(setOf("s_flex2"), planDropOne.trimmedSegmentIds)
        assertEquals(setOf("s_flex1"), planDropOne.shrunkSegmentIds)
        assertEquals(100, planDropOne.effectiveDurations["s_flex1"])
        assertEquals(0, planDropOne.effectiveDurations["s_flex2"])

        // 45s flex budget -> below 60s minimum floor -> drop both
        val planDropBoth = TreeGrowthEngine.computeFlexSchedule(
            segments = segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 120,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = 120 + 45
        )
        assertEquals(setOf("s_flex1", "s_flex2"), planDropBoth.trimmedSegmentIds)
        assertTrue(planDropBoth.shrunkSegmentIds.isEmpty())
    }

    @Test
    fun sketchStrokeCodecRoundTripsCleanly() {
        val original = listOf(
            CustomSketchStroke(
                colorKey = "coral",
                widthCode = SketchStrokeWidth.MEDIUM.code,
                points = listOf(SketchPoint(0.1f, 0.2f), SketchPoint(0.55f, 0.85f))
            ),
            CustomSketchStroke(
                colorKey = "mint",
                widthCode = SketchStrokeWidth.CHUNKY.code,
                points = listOf(SketchPoint(0.9f, 0.1f))
            )
        )
        val encoded = SketchStrokeCodec.encode(original)
        val decoded = SketchStrokeCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("coral", decoded[0].colorKey)
        assertEquals(SketchStrokeWidth.MEDIUM.code, decoded[0].widthCode)
        assertEquals(2, decoded[0].points.size)
        assertEquals("mint", decoded[1].colorKey)
        assertEquals(SketchStrokeWidth.CHUNKY.code, decoded[1].widthCode)
    }

    @Test
    fun treeStagesAdvanceWithOnTimeCompletions() {
        assertEquals(TreeStage.TINY_SEED, TreeGrowthEngine.evaluate(0, 0).stage)
        assertEquals(TreeStage.LITTLE_SPROUT, TreeGrowthEngine.evaluate(1, 2).stage)
        assertEquals(TreeStage.HAPPY_SAPLING, TreeGrowthEngine.evaluate(3, 3).stage)
        assertEquals(TreeStage.LEAFY_TREE, TreeGrowthEngine.evaluate(6, 7).stage)
        assertEquals(TreeStage.BLOOMING_ORCHARD, TreeGrowthEngine.evaluate(11, 12).stage)
        assertEquals(TreeStage.STARLIGHT_TREE, TreeGrowthEngine.evaluate(20, 22).stage)
        assertTrue(TreeGrowthEngine.evaluate(20, 22).progressToNextStage == 1f)
    }

    @Test
    fun overtimeFormattingAndOverallOnTimeEvaluationWorkCorrectly() {
        assertEquals("+00:00", TreeGrowthEngine.formatOvertimeMinutesSeconds(0))
        assertEquals("+00:45", TreeGrowthEngine.formatOvertimeMinutesSeconds(45))
        assertEquals("+02:05", TreeGrowthEngine.formatOvertimeMinutesSeconds(125))
        assertEquals("+00:00", TreeGrowthEngine.formatOvertimeMinutesSeconds(-10))

        // Target clock active: finishing within 59s grace window is on time, even if a step ran overtime
        val targetDeadline = 1_700_000_000_000L
        assertTrue(
            TreeGrowthEngine.isOverallRoutineOnTime(
                effectiveTargetEpochMillis = targetDeadline,
                completionEpochMillis = targetDeadline + 30_000L,
                activeElapsedMillis = 900_000L,
                plannedRoutineMillis = 600_000L
            )
        )
        assertFalse(
            TreeGrowthEngine.isOverallRoutineOnTime(
                effectiveTargetEpochMillis = targetDeadline,
                completionEpochMillis = targetDeadline + 75_000L,
                activeElapsedMillis = 500_000L,
                plannedRoutineMillis = 600_000L
            )
        )

        // No target clock: catching up on later steps keeps overall active elapsed <= planned -> on time!
        assertTrue(
            TreeGrowthEngine.isOverallRoutineOnTime(
                effectiveTargetEpochMillis = null,
                completionEpochMillis = targetDeadline,
                activeElapsedMillis = 590_000L,
                plannedRoutineMillis = 600_000L
            )
        )
        assertFalse(
            TreeGrowthEngine.isOverallRoutineOnTime(
                effectiveTargetEpochMillis = null,
                completionEpochMillis = targetDeadline,
                activeElapsedMillis = 640_000L,
                plannedRoutineMillis = 600_000L
            )
        )
    }

    @Test
    fun overtimeOnCurrentStepShrinksUpcomingFlexibleBooksInRealTime() {
        val bedtime = DefaultRoutines.bedtimeRoutine("user_1")
        val remainingFixedAfterPotty = bedtime.segments
            .drop(1)
            .filter { !it.flexible }
            .sumOf { it.effectivePlannedSeconds }

        // While Potty lingers in overtime (remainingCurrentSegmentSeconds == 0), deadline keeps shrinking:
        // With 16m (960s) left for Books -> floor(960 / 300) = 3 books
        val planEarlyOvertime = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 0,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = remainingFixedAfterPotty + 960
        )
        assertEquals(3, planEarlyOvertime.effectiveItemCounts["b_books"])

        // 2 more minutes of overtime later (840s left for Books) -> floor(840 / 300) = 2 books
        val planLongerOvertime = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 0,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = remainingFixedAfterPotty + 840
        )
        assertEquals(2, planLongerOvertime.effectiveItemCounts["b_books"])
    }

    @Test
    fun outOfOrderCompletionAccountsForEarlierDeferredStepAndReturnsToEarliestUnfinished() {
        val bedtime = DefaultRoutines.bedtimeRoutine("user_1")
        // Indices in bedtime:
        // 0: b_potty (180), 1: b_brush_teeth (180), 2: b_bath (720),
        // 3: b_hairdryer (240), 4: b_pyjamas (240), 5: b_books (4x300=1200, flex),
        // 6: b_lullaby (180), 7: b_besitos (120), 8: b_sleep (120)
        val completedBeforeSwitch = setOf("b_potty", "b_brush_teeth", "b_bath")

        // User was on Hairdryer (index 3), paused it with 120s left, and switched to Pyjamas (index 4, 240s left).
        // Remaining fixed time needed = Pyjamas (240) + Hairdryer saved (120) + Lullaby (180) + Besitos (120) + Sleep (120) = 780s
        // If deadline is 780s + 600s = 1380s away -> exactly 600s for Books -> 2 books!
        // (If Hairdryer at index 3 had been ignored, Books would have falsely received 720s -> 2 books, or at 780+900=1680 -> 3 vs 4!)
        val planWhileDoingPyjamasEarly = TreeGrowthEngine.computeFlexSchedule(
            segments = bedtime.segments,
            currentIndex = 4, // Pyjamas
            remainingCurrentSegmentSeconds = 240,
            completedIds = completedBeforeSwitch,
            secondsUntilTargetDeadline = 780 + 900, // 900s left for Books after counting Hairdryer's 120s!
            savedRemainingSecondsById = mapOf("b_hairdryer" to 120)
        )
        assertEquals(3, planWhileDoingPyjamasEarly.effectiveItemCounts["b_books"])
        assertEquals(900, planWhileDoingPyjamasEarly.effectiveDurations["b_books"])

        // Finishing Pyjamas (index 4) out of order -> earliest unfinished step should be Hairdryer (index 3)!
        val afterPyjamasCompleted = completedBeforeSwitch + "b_pyjamas"
        val nextIndex = TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = bedtime.segments,
            completedIds = afterPyjamasCompleted,
            trimmedIds = emptySet()
        )
        assertEquals(3, nextIndex)
        assertEquals("b_hairdryer", bedtime.segments[nextIndex!!].segmentId)

        // After Hairdryer (index 3) is also finished -> earliest unfinished step skips Pyjamas (already done!) and goes to Books (index 5)!
        val afterHairdryerCompleted = afterPyjamasCompleted + "b_hairdryer"
        val afterBothIndex = TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = bedtime.segments,
            completedIds = afterHairdryerCompleted,
            trimmedIds = emptySet()
        )
        assertEquals(5, afterBothIndex)
        assertEquals("b_books", bedtime.segments[afterBothIndex!!].segmentId)
    }
}
