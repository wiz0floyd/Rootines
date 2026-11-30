package com.example

import com.example.data.DefaultRoutines
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeGrowthEngineTest {

    @Test
    fun bedtimeAutoTrimsBooksFromLastToFirstWhenRunningLate() {
        val bedtime = DefaultRoutines.bedtimeRoutine("user_1")
        val total = bedtime.totalDurationSeconds
        val deadline500Late = total - 500
        // Each book is 240s, so being 500s late trims Book 4 (240s) + Book 3 (240s) + Book 2 (240s) = 720s saved.
        val trimmed500Late = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 180,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = deadline500Late
        )
        assertEquals(setOf("b_book_4", "b_book_3", "b_book_2"), trimmed500Late)
        assertFalse(trimmed500Late.contains("b_book_1"))

        // If toddler finishes Potty early (0s left instead of 180s -> only 320s late),
        // Book 2 is automatically restored and only Book 4 & Book 3 remain trimmed!
        val trimmedAfterFastPotty = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = bedtime.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 0,
            completedIds = setOf("b_potty"),
            secondsUntilTargetDeadline = deadline500Late
        )
        assertEquals(setOf("b_book_4", "b_book_3"), trimmedAfterFastPotty)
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
