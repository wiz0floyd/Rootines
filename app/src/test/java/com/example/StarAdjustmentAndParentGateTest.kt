package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChildProfile
import com.example.data.DefaultRoutines
import com.example.data.LocalRoutineRepository
import com.example.data.ParentSettingsStore
import com.example.domain.ParentGateChallenge
import com.example.domain.StarAdjustmentCodec
import com.example.domain.StarAdjustmentEntry
import com.example.domain.StarAdjustmentMath
import com.example.domain.StarAdjustmentReason
import com.example.domain.TreeGrowthEngine
import com.example.timer.ActiveTimerController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/**
 * Red-First TDD suite for Parents Corner domain logic, Parent Gate, ParentSettingsStore,
 * LocalRoutineRepository.adjustChildStars, and real-time flexible star completion awards
 * (AC-PC2, AC-PC3, AC-PC4, AC-PC5).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StarAdjustmentAndParentGateTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "rootines_local_data.json").delete()
        ParentSettingsStore.resetForTest(context)
    }

    @Test
    fun acPc3_starMathExcusesLateRunWithoutInflatingTotalCompletions() {
        // Child had 5 on-time finishes out of 6 total runs (1 late morning)
        val excused = StarAdjustmentMath.computeNextCounts(
            currentOnTime = 5,
            currentTotal = 6,
            targetOnTime = 6,
            resetTotal = false
        )
        assertEquals(6, excused.onTimeCompletions)
        assertEquals(6, excused.totalCompletions)

        // Adding another star at parity raises total to preserve total >= onTime
        val bonus = StarAdjustmentMath.computeNextCounts(
            currentOnTime = 6,
            currentTotal = 6,
            targetOnTime = 7,
            resetTotal = false
        )
        assertEquals(7, bonus.onTimeCompletions)
        assertEquals(7, bonus.totalCompletions)

        // Subtracting a star keeps total intact and clamps at 0
        val reduced = StarAdjustmentMath.computeNextCounts(
            currentOnTime = 6,
            currentTotal = 6,
            targetOnTime = 5,
            resetTotal = false
        )
        assertEquals(5, reduced.onTimeCompletions)
        assertEquals(6, reduced.totalCompletions)

        val clampedZero = StarAdjustmentMath.computeNextCounts(
            currentOnTime = 0,
            currentTotal = 3,
            targetOnTime = -2,
            resetTotal = false
        )
        assertEquals(0, clampedZero.onTimeCompletions)
        assertEquals(3, clampedZero.totalCompletions)

        // Tree reset clears both on-time and total completions cleanly
        val reset = StarAdjustmentMath.computeNextCounts(
            currentOnTime = 12,
            currentTotal = 15,
            targetOnTime = 0,
            resetTotal = true
        )
        assertEquals(0, reset.onTimeCompletions)
        assertEquals(0, reset.totalCompletions)
    }

    @Test
    fun acPc4_starAdjustmentCodecSanitizesRoundTripsAndCapsAtTenEntries() {
        val rawEntry = StarAdjustmentEntry(
            timestampEpochMillis = 1_700_000_123_000L,
            deltaStars = 1,
            resultingStars = 6,
            reasonKey = StarAdjustmentReason.OUTSIDE_FACTOR.key,
            actorName = "Adam | Dad"
        )
        val encoded = StarAdjustmentCodec.encode(rawEntry)
        assertTrue(encoded.length <= StarAdjustmentCodec.MAX_ENTRY_LENGTH)
        val decoded = StarAdjustmentCodec.decode(encoded)
        assertEquals(1_700_000_123_000L, decoded?.timestampEpochMillis)
        assertEquals(1, decoded?.deltaStars)
        assertEquals(6, decoded?.resultingStars)
        assertEquals(StarAdjustmentReason.OUTSIDE_FACTOR.key, decoded?.reasonKey)
        assertEquals("Adam Dad", decoded?.actorName)

        // Prepend caps history at 10 newest entries
        var history = emptyList<String>()
        for (i in 1..14) {
            history = StarAdjustmentCodec.prepend(
                existing = history,
                entry = StarAdjustmentEntry(
                    timestampEpochMillis = i * 1000L,
                    deltaStars = 1,
                    resultingStars = i,
                    reasonKey = StarAdjustmentReason.BONUS_EFFORT.key,
                    actorName = "Sara"
                )
            )
        }
        assertEquals(10, history.size)
        assertEquals(14, StarAdjustmentCodec.decode(history.first())?.resultingStars)
        assertEquals(5, StarAdjustmentCodec.decode(history.last())?.resultingStars)
    }

    @Test
    fun acPc2_parentGateChallengeAlwaysProducesFourDistinctChoicesWithUniqueCorrectAnswer() {
        val rng = Random(42)
        repeat(50) {
            val challenge = ParentGateChallenge.generate(rng)
            assertEquals(4, challenge.options.size)
            assertEquals(4, challenge.options.distinct().size)
            assertTrue(challenge.correctAnswer in challenge.options)
            assertTrue(challenge.questionText.startsWith("What is "))
            assertTrue(challenge.isCorrect(challenge.correctAnswer))
            val wrong = challenge.options.first { it != challenge.correctAnswer }
            assertFalse(challenge.isCorrect(wrong))
        }
    }

    @Test
    fun acPc2_parentSettingsStoreDefaultsTrueAndPersistsAcrossReload() {
        assertTrue(ParentSettingsStore.current(context).requireParentGate)

        ParentSettingsStore.setRequireParentGate(context, false)
        assertFalse(ParentSettingsStore.current(context).requireParentGate)

        // Simulate fresh process read from SharedPreferences
        ParentSettingsStore.reloadFromDiskForTest(context)
        assertFalse(ParentSettingsStore.current(context).requireParentGate)

        ParentSettingsStore.setRequireParentGate(context, true)
        ParentSettingsStore.reloadFromDiskForTest(context)
        assertTrue(ParentSettingsStore.current(context).requireParentGate)
    }

    @Test
    fun acPc3_acPc4_localRepositoryAdjustChildStarsPersistsIncrementDecrementResetAndHistory() = runBlocking {
        val repo = LocalRoutineRepository(context)
        repo.ensureHouseholdReady(LocalRoutineRepository.LOCAL_USER_ID)
        val initialChild = repo.observeChildren(LocalRoutineRepository.LOCAL_USER_ID).first().single()
        assertEquals(0, initialChild.onTimeCompletions)
        assertEquals(0L, initialChild.progressRevision)

        // Grant +1 star
        val afterAdd = repo.adjustChildStars(
            userId = LocalRoutineRepository.LOCAL_USER_ID,
            childId = initialChild.id,
            newOnTimeCompletions = 1,
            newTotalCompletions = 1,
            reasonKey = StarAdjustmentReason.OUTSIDE_FACTOR.key,
            actorName = "Adam"
        ).getOrThrow()
        assertEquals(1, afterAdd.onTimeCompletions)
        assertEquals(1, afterAdd.totalCompletions)
        assertEquals(1L, afterAdd.progressRevision)
        assertEquals(1, afterAdd.starAdjustmentHistory.size)

        // Remove -1 star
        val afterSub = repo.adjustChildStars(
            userId = LocalRoutineRepository.LOCAL_USER_ID,
            childId = initialChild.id,
            newOnTimeCompletions = 0,
            newTotalCompletions = 1,
            reasonKey = StarAdjustmentReason.CORRECTION.key,
            actorName = "Sara"
        ).getOrThrow()
        assertEquals(0, afterSub.onTimeCompletions)
        assertEquals(1, afterSub.totalCompletions)
        assertEquals(2L, afterSub.progressRevision)
        assertEquals(2, afterSub.starAdjustmentHistory.size)
        assertEquals(-1, StarAdjustmentCodec.decode(afterSub.starAdjustmentHistory.first())?.deltaStars)

        // Reload fresh repository from disk to prove persistence
        val reloadedRepo = LocalRoutineRepository(context)
        reloadedRepo.ensureHouseholdReady(LocalRoutineRepository.LOCAL_USER_ID)
        val persisted = reloadedRepo.observeChildren(LocalRoutineRepository.LOCAL_USER_ID).first().single()
        assertEquals(0, persisted.onTimeCompletions)
        assertEquals(1, persisted.totalCompletions)
        assertEquals(2L, persisted.progressRevision)
        assertEquals(2, persisted.starAdjustmentHistory.size)
    }

    @Test
    fun acPc5_activeTimerControllerRealTimeFlexibleStarToggleUpdatesStateAndPersistsCleanly() = runBlocking {
        val repo = LocalRoutineRepository(context)
        repo.ensureHouseholdReady(LocalRoutineRepository.LOCAL_USER_ID)
        val child = repo.observeChildren(LocalRoutineRepository.LOCAL_USER_ID).first().single()
        // Seed child with 5 on-time / 5 total so +1 star levels up from Happy Sapling to Leafy Tree!
        repo.adjustChildStars(
            userId = LocalRoutineRepository.LOCAL_USER_ID,
            childId = child.id,
            newOnTimeCompletions = 5,
            newTotalCompletions = 5,
            reasonKey = StarAdjustmentReason.BONUS_EFFORT.key,
            actorName = "Parent"
        ).getOrThrow()

        val singleStepRoutine = DefaultRoutines.morningPreschool(LocalRoutineRepository.LOCAL_USER_ID).copy(
            id = "r_late_morning",
            segments = listOf(DefaultRoutines.morningPreschool(LocalRoutineRepository.LOCAL_USER_ID).segments.first())
        )
        val routineId = repo.createRoutine(LocalRoutineRepository.LOCAL_USER_ID, singleStepRoutine).getOrThrow()
        val storedRoutine = repo.observeRoutines(LocalRoutineRepository.LOCAL_USER_ID).first().first { it.id == routineId }

        val controller = ActiveTimerController.getInstance(context)
        controller.stopAllRoutines(clearRemoteLiveSession = false)
        // Target deadline already 5 minutes in the past -> routine finishes late
        val pastDeadline = System.currentTimeMillis() - 300_000L
        controller.startRoutine(
            routine = storedRoutine,
            effectiveTargetEpochMillis = pastDeadline,
            currentTotalOnTime = 5,
            currentTotalCompletions = 5,
            ownerId = LocalRoutineRepository.LOCAL_USER_ID,
            isCloudMode = false,
            store = repo,
            child = child.copy(onTimeCompletions = 5, totalCompletions = 5),
            caregiverName = "Adam"
        )
        controller.markStepDone(fromNotification = false)

        val lateState = controller.uiState.value
        assertTrue(lateState.isFinished)
        assertFalse(lateState.finishedOnTime)
        assertFalse(lateState.parentAwardedStarOnCompletion)
        assertFalse(lateState.effectiveEarnedStar)
        assertEquals(5, lateState.updatedTreeState.totalOnTimeCompletions)
        assertFalse(lateState.leveledUpTree)

        val burstsBefore = lateState.starBurstCounter

        // Parent checks "Award Golden Star anyway" right on the Celebration screen!
        controller.setParentAwardedStarOnCompletion(true)

        val awardedState = controller.uiState.value
        assertTrue(awardedState.parentAwardedStarOnCompletion)
        assertTrue(awardedState.effectiveEarnedStar)
        assertEquals(6, awardedState.updatedTreeState.totalOnTimeCompletions)
        assertEquals(6, awardedState.updatedTreeState.totalCompletions)
        assertTrue(awardedState.leveledUpTree)
        assertTrue(awardedState.starBurstCounter > burstsBefore)
        assertEquals(TreeGrowthEngine.evaluate(6, 6).stage, awardedState.updatedTreeState.stage)

        // Wait for async persistence while pumping Robolectric main looper (no main-thread deadlock)
        drainControllerJobs(controller)
        val persistedAwarded = repo.observeChildren(LocalRoutineRepository.LOCAL_USER_ID).first().single()
        assertEquals(6, persistedAwarded.onTimeCompletions)
        assertEquals(6, persistedAwarded.totalCompletions)
        assertNotEquals(0L, persistedAwarded.progressRevision)

        // Parent unchecks -> cleanly reverts to 5 / 6
        controller.setParentAwardedStarOnCompletion(false)
        val revertedState = controller.uiState.value
        assertFalse(revertedState.parentAwardedStarOnCompletion)
        assertEquals(5, revertedState.updatedTreeState.totalOnTimeCompletions)
        assertEquals(6, revertedState.updatedTreeState.totalCompletions)
        assertFalse(revertedState.leveledUpTree)

        drainControllerJobs(controller)
        val persistedReverted = repo.observeChildren(LocalRoutineRepository.LOCAL_USER_ID).first().single()
        assertEquals(5, persistedReverted.onTimeCompletions)
        assertEquals(6, persistedReverted.totalCompletions)

        controller.stopAllRoutines(clearRemoteLiveSession = false)
    }

    private fun drainControllerJobs(controller: ActiveTimerController) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (controller.hasPendingCompletionJobsForTest() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Completion persistence jobs should complete cleanly", controller.hasPendingCompletionJobsForTest())
    }
}
