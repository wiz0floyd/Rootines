package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.ChildProfile
import com.example.data.CloudLocalVault
import com.example.data.CloudVaultSnapshot
import com.example.data.LiveRoutineSession
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncLogCategory
import com.example.domain.TreeGrowthEngine
import com.example.timer.LiveTimerSyncBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CodeReviewRegressionTest {

    @Test
    fun cloudLocalVault_isolatesHouseholdsAndPreventsCrossHouseholdBleed() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val uid = "uid_isolation_test"
        val hhA = "hh_family_alpha"
        val hhB = "hh_family_beta"

        val fileA = File(context.filesDir, "rootines_cloud_vault_${uid}_${hhA}.json")
        val fileB = File(context.filesDir, "rootines_cloud_vault_${uid}_${hhB}.json")
        fileA.delete()
        fileB.delete()

        val vaultA = CloudLocalVault(context, uid, hhA)
        val vaultB = CloudLocalVault(context, uid, hhB)
        try {
            vaultA.save(
                CloudVaultSnapshot(
                    householdId = hhA,
                    children = listOf(
                        ChildProfile(
                            id = "child_a",
                            householdId = hhA,
                            name = "Maya",
                            onTimeCompletions = 7,
                            totalCompletions = 9
                        )
                    )
                )
            )

            // Loading Household B must NOT see Household A's children
            val loadedB = vaultB.load(uid, expectedHouseholdId = hhB)
            assertEquals(hhB, loadedB.householdId)
            assertTrue(loadedB.children.isEmpty())

            // Loading Household A still restores Household A cleanly
            val loadedA = vaultA.load(uid, expectedHouseholdId = hhA)
            assertEquals(hhA, loadedA.householdId)
            assertEquals(1, loadedA.children.size)
            assertEquals("Maya", loadedA.children.first().name)
        } finally {
            fileA.delete()
            fileB.delete()
        }
    }

    @Test
    fun computeFlexSchedule_capsPartiallyCompletedFlexStepAtSavedRemainingSeconds() {
        val segments = listOf(
            RoutineSegment(segmentId = "s_fixed", title = "Brush", durationSeconds = 120, flexible = false),
            RoutineSegment(segmentId = "s_flex1", title = "Lego", durationSeconds = 300, flexible = true),
            RoutineSegment(segmentId = "s_flex2", title = "Blocks", durationSeconds = 300, flexible = true)
        )

        // Tight budget (360s < 90 + 300): s_flex1 must stay <= 90s (never re-expand toward 180s),
        // leaving the bulk of the budget (>= 270s) for s_flex2, summing cleanly to 360s.
        val tightPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 120,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = 120 + 360,
            savedRemainingSecondsById = mapOf("s_flex1" to 90)
        )
        val tightFlex1 = tightPlan.effectiveDurations.getValue("s_flex1")
        val tightFlex2 = tightPlan.effectiveDurations.getValue("s_flex2")
        assertTrue("s_flex1 should stay capped at <= 90s, got $tightFlex1", tightFlex1 in 60..90)
        assertTrue("s_flex2 should get >= 270s, got $tightFlex2", tightFlex2 >= 270)
        assertEquals(360, tightFlex1 + tightFlex2)
        assertTrue(tightPlan.trimmedSegmentIds.isEmpty())

        // Ample budget (420s >= 90 + 300): s_flex1 stays at 90s and s_flex2 gets its full 300s.
        val amplePlan = TreeGrowthEngine.computeFlexSchedule(
            segments = segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = 120,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = 120 + 420,
            savedRemainingSecondsById = mapOf("s_flex1" to 90)
        )
        assertEquals(90, amplePlan.effectiveDurations["s_flex1"])
        assertEquals(300, amplePlan.effectiveDurations["s_flex2"])
        assertTrue(amplePlan.trimmedSegmentIds.isEmpty())
    }

    @Test
    fun computeTargetEpochMillis_rollsAcrossMidnightWhenLateNightTargetIsTomorrow() {
        val localLateNight = Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 10, 23, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val rolledTarget = TreeGrowthEngine.computeTargetEpochMillis(
            targetHour = 0,
            targetMinute = 15,
            nowMillis = localLateNight.timeInMillis
        )
        // Should be +45 minutes (2,700,000 ms) from 23:30
        assertEquals(45L * 60_000L, rolledTarget - localLateNight.timeInMillis)

        // Whereas 18:50 when it is 19:00 is only 10 minutes in the past -> stays today (-10 min)
        val eveningNow = Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 10, 19, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val sameDayPast = TreeGrowthEngine.computeTargetEpochMillis(
            targetHour = 18,
            targetMinute = 50,
            nowMillis = eveningNow.timeInMillis
        )
        assertEquals(-10L * 60_000L, sameDayPast - eveningNow.timeInMillis)
    }

    @Test
    fun liveTimerSyncBridge_hydratesRealChildTreeAndSkipsTreeGrowthForOneTimeRoutines() {
        val child = ChildProfile(
            id = "child_maya",
            householdId = "hh_1",
            name = "Maya",
            onTimeCompletions = 5,
            totalCompletions = 6
        )
        val seg = RoutineSegment(segmentId = "seg_1", title = "Brush", durationSeconds = 120)
        val regularRoutine = Routine(
            id = "routine_daily",
            householdId = "hh_1",
            title = "Daily",
            oneTime = false,
            onTimeCompletions = 4,
            totalCompletions = 5,
            childOnTimeCounts = mapOf("child_maya" to 4),
            childTotalCounts = mapOf("child_maya" to 5),
            segments = listOf(seg)
        )
        val oneTimeRoutine = regularRoutine.copy(id = "routine_once", title = "Quick Run", oneTime = true)

        val finishedDailySession = LiveRoutineSession(
            childId = child.id,
            householdId = "hh_1",
            childName = child.name,
            routine = regularRoutine,
            status = LiveRoutineSession.STATUS_FINISHED,
            currentSegmentIndex = 0,
            finishedOnTime = true,
            completedSegmentIds = listOf("seg_1"),
            revision = 3L
        )
        val hydratedDailySlot = LiveTimerSyncBridge.fromLiveSession(
            remote = finishedDailySession,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            hydratedChild = child,
            hydratedRoutine = regularRoutine
        )
        assertEquals(5, hydratedDailySlot.uiState.previousTreeState.totalOnTimeCompletions)
        assertEquals(6, hydratedDailySlot.uiState.updatedTreeState.totalOnTimeCompletions)
        assertEquals(5, hydratedDailySlot.uiState.updatedRoutineOnTimeCount)

        val finishedOneTimeSession = finishedDailySession.copy(routine = oneTimeRoutine)
        val hydratedOneTimeSlot = LiveTimerSyncBridge.fromLiveSession(
            remote = finishedOneTimeSession,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            hydratedChild = child,
            hydratedRoutine = oneTimeRoutine
        )
        // One-time routines must NOT falsely show tree growth before user taps Keep as Daily
        assertEquals(5, hydratedOneTimeSlot.uiState.previousTreeState.totalOnTimeCompletions)
        assertEquals(5, hydratedOneTimeSlot.uiState.updatedTreeState.totalOnTimeCompletions)
        assertFalse(
            hydratedOneTimeSlot.uiState.updatedTreeState.totalOnTimeCompletions >
                hydratedOneTimeSlot.uiState.previousTreeState.totalOnTimeCompletions
        )
    }

    @Test
    fun syncDiagnosticsLogger_assignsUniqueMonotonicSequenceIdsUnderRapidBurst() {
        SyncDiagnosticsLogger.clear()
        repeat(15) {
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.SYNC,
                action = "burst_test",
                message = "Rapid identical message"
            )
        }
        val entries = SyncDiagnosticsLogger.entries.value
        assertEquals(15, entries.size)
        val ids = entries.map { it.sequenceId }
        assertEquals(15, ids.toSet().size)
        // Entries are chronological (oldest to newest), so sequenceIds should be strictly ascending
        for (i in 0 until ids.size - 1) {
            assertTrue(ids[i] < ids[i + 1])
        }
        SyncDiagnosticsLogger.clear()
    }
}
