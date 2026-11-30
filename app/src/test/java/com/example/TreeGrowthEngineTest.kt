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
}
