package com.example

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChildProfile
import com.example.data.LiveRoutineSession
import com.example.data.LiveSessionBatch
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.timer.ActiveTimerController
import com.example.timer.ActiveTimerSessionStore
import com.example.timer.ChildTimerSlot
import com.example.timer.LiveTimerSyncBridge
import com.example.timer.LiveTimerSyncPolicy
import com.example.timer.LiveTimerWatermark
import com.example.timer.PersistedTimerSession
import com.example.timer.RoutineNotificationHelper
import com.example.viewmodel.ActiveTimerUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

/**
 * Red-First TDD suite for Live Routine Timer Sync & Epoch Watermark (AC-LTS1..AC-LTS7).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveTimerWatermarkSyncTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        LiveTimerSyncBridge.clearCachedClockOffset(context)
        ActiveTimerController.getInstance(context).stopAllRoutines(clearRemoteLiveSession = false)
        shadowOf(context as android.app.Application).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS
        )
    }

    @After
    fun tearDown() {
        ActiveTimerController.getInstance(context).stopAllRoutines(clearRemoteLiveSession = false)
        LiveTimerSyncBridge.clearCachedClockOffset(context)
    }

    private fun sampleRoutine(id: String = "routine_bed"): Routine = Routine(
        id = id,
        householdId = "hh_fam",
        title = "Bedtime",
        segments = listOf(
            RoutineSegment(segmentId = "s1", title = "Brush Teeth", durationSeconds = 180, colorKey = "mint"),
            RoutineSegment(segmentId = "s2", title = "Books", durationSeconds = 300, colorKey = "gold")
        )
    )

    @Test
    fun acLts1_calibratedClockOffsetsEliminateCountdownDriftAcrossSkewedDevices() {
        // True UTC server time = 1_700_000_000_000L
        val trueServerNow = 1_700_000_000_000L
        // Phone A is 3s fast (offset = -3000ms)
        val offsetA = -3_000L
        val localNowA = trueServerNow - offsetA
        // Phone B is 1s slow (offset = +1000ms)
        val offsetB = +1_000L
        val localNowB = trueServerNow - offsetB
        // Phone C (dcelli) is 30s slow (offset = +30000ms)
        val offsetC = +30_000L
        val localNowC = trueServerNow - offsetC

        val routine = sampleRoutine()
        val durationMs = 180_000L
        val slotA = ChildTimerSlot(
            childId = "child_1",
            childName = "Maya",
            childColorKey = "mint",
            uiState = ActiveTimerUiState(
                childId = "child_1",
                childName = "Maya",
                routine = routine,
                currentSegmentIndex = 0,
                remainingMillisInSegment = durationMs,
                totalMillisInSegment = durationMs,
                effectiveTargetEpochMillis = localNowA + 600_000L,
                isRunning = true,
                isLiveSynced = true
            ),
            segmentEndEpochMillis = localNowA + durationMs,
            warningPlayedSegmentId = null,
            overtimeChimePlayedSegmentId = null,
            routineStartEpochMillis = localNowA,
            pauseStartedEpochMillis = null,
            totalPausedMillis = 0L,
            plannedRoutineMillis = 480_000L,
            revision = 2L,
            runId = "run_alpha",
            watermarkEpochMillis = trueServerNow
        )

        val published = LiveTimerSyncBridge.toLiveSession(
            slot = slotA,
            deviceId = "dev_phone_a",
            caregiverName = "Adam",
            nowLocalEpochMillis = localNowA,
            serverClockOffsetMillis = offsetA,
            isServerClockCalibrated = true
        )!!

        assertTrue(published.serverClockCalibrated)
        assertEquals("run_alpha", published.runId)
        assertEquals(trueServerNow, published.watermarkEpochMillis)
        assertEquals(trueServerNow + durationMs, published.segmentEndEpochMillis)
        assertEquals(localNowA, published.publishedAtClientEpochMillis)

        // 5 real seconds later on Phone B and Phone C (dcelli)
        val elapsedRealMs = 5_000L
        val expectedRemaining = durationMs - elapsedRealMs // 175_000L

        val slotB = LiveTimerSyncBridge.fromLiveSession(
            remote = published,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            nowEpoch = localNowB + elapsedRealMs,
            serverClockOffsetMillis = offsetB,
            isServerClockCalibrated = true
        )
        val slotC = LiveTimerSyncBridge.fromLiveSession(
            remote = published,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            nowEpoch = localNowC + elapsedRealMs,
            serverClockOffsetMillis = offsetC,
            isServerClockCalibrated = true
        )

        assertEquals(expectedRemaining, slotB.uiState.remainingMillisInSegment)
        assertEquals(expectedRemaining, slotC.uiState.remainingMillisInSegment)
        // Chronometer base on Phone C must be converted to Phone C's local clock
        assertEquals((localNowC + elapsedRealMs) + expectedRemaining, slotC.segmentEndEpochMillis)
        // Server end epoch is preserved on the slot so delayed calibration can re-anchor cleanly
        assertTrue(slotC.isServerClockAnchored)
        assertEquals(trueServerNow + durationMs, slotC.serverSegmentEndEpochMillis)
    }

    @Test
    fun acLts1_clockOffsetFromRttComputesMidpointAndRejectsNoisySamples() {
        // Server time = 1_700_000_030_000L, client clock is 30s slow
        val offset = LiveTimerSyncPolicy.computeClockOffsetFromRtt(
            beforeLocalMs = 1_700_000_000_000L,
            afterLocalMs = 1_700_000_000_120L,
            serverTimestampMs = 1_700_000_030_060L,
            rttMs = 120L
        )
        assertEquals(30_000L, offset)

        // Excessive RTT (> 5s) must be rejected so slow mobile hops never poison calibration
        val rejected = LiveTimerSyncPolicy.computeClockOffsetFromRtt(
            beforeLocalMs = 1_700_000_000_000L,
            afterLocalMs = 1_700_000_006_000L,
            serverTimestampMs = 1_700_000_003_000L,
            rttMs = 6_000L
        )
        assertNull(rejected)
    }

    @Test
    fun acLts2_uncalibratedWriterCancelsSkewViaServerUpdatedAtAndLegacySessionFallsBackCleanly() {
        val trueServerWriteTime = 1_700_000_000_000L
        // Writer is uncalibrated and its clock is +20s fast
        val writerLocalNow = trueServerWriteTime + 20_000L
        val remainingAtPublish = 120_000L

        val uncalibratedRemote = LiveRoutineSession(
            id = "child_1",
            childId = "child_1",
            childName = "Maya",
            routine = sampleRoutine(),
            status = LiveRoutineSession.STATUS_RUNNING,
            currentSegmentIndex = 0,
            totalMillisInSegment = 180_000L,
            segmentEndEpochMillis = writerLocalNow + remainingAtPublish,
            routineStartEpochMillis = writerLocalNow - 60_000L,
            publishedAtClientEpochMillis = writerLocalNow,
            serverClockCalibrated = false,
            watermarkEpochMillis = writerLocalNow,
            runId = "run_uncal",
            updatedByDeviceId = "dev_uncal",
            revision = 3L,
            serverUpdatedAtMillis = trueServerWriteTime
        )

        // Receiver is calibrated and 30s slow; receives snapshot 4 real seconds later
        val receiverOffset = +30_000L
        val receiverLocalNow = (trueServerWriteTime + 4_000L) - receiverOffset
        val slot = LiveTimerSyncBridge.fromLiveSession(
            remote = uncalibratedRemote,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            nowEpoch = receiverLocalNow,
            serverClockOffsetMillis = receiverOffset,
            isServerClockCalibrated = true
        )
        // Writer's +20s skew AND receiver's -30s skew BOTH cancelled! Exact remaining = 120s - 4s = 116s
        assertEquals(116_000L, slot.uiState.remainingMillisInSegment)

        // Legacy APK session (no runId, no watermark, no publishedAtClient, serverClockCalibrated=false)
        val legacyNow = 1_700_000_100_000L
        val legacyRemote = LiveRoutineSession(
            id = "child_1",
            childId = "child_1",
            childName = "Maya",
            routine = sampleRoutine(),
            status = LiveRoutineSession.STATUS_RUNNING,
            currentSegmentIndex = 0,
            totalMillisInSegment = 180_000L,
            segmentEndEpochMillis = legacyNow + 90_000L,
            routineStartEpochMillis = legacyNow - 90_000L,
            updatedByDeviceId = "dev_legacy",
            revision = 2L
        )
        val legacySlot = LiveTimerSyncBridge.fromLiveSession(
            remote = legacyRemote,
            existingSlot = null,
            childColorKey = "mint",
            isMuted = false,
            nowEpoch = legacyNow,
            serverClockOffsetMillis = 0L,
            isServerClockCalibrated = false
        )
        assertEquals(90_000L, legacySlot.uiState.remainingMillisInSegment)
    }

    @Test
    fun acLts3_watermarkAndRunIdPrecedenceResolvesSameRunAndCrossRunRegardlessOfClockSkew() {
        val local = LiveTimerWatermark(
            runId = "run_1",
            watermarkEpochMillis = 1_700_000_010_000L,
            routineStartEpochMillis = 1_700_000_000_000L,
            revision = 5L,
            updatedAtMillis = 1_700_000_010_000L,
            updatedByDeviceId = "dev_a"
        )
        // Stale same-run update with older watermark MUST be rejected even if revision somehow matched
        val staleSameRun = local.copy(
            watermarkEpochMillis = 1_700_000_009_000L,
            revision = 6L,
            updatedByDeviceId = "dev_z"
        )
        assertFalse(LiveTimerSyncPolicy.shouldApplyRemote(staleSameRun, local))

        // Newer same-run watermark wins even if revision was behind due to background lag
        val newerSameRun = local.copy(
            watermarkEpochMillis = 1_700_000_015_000L,
            revision = 4L,
            updatedByDeviceId = "dev_b"
        )
        assertTrue(LiveTimerSyncPolicy.shouldApplyRemote(newerSameRun, local))

        // Cross-run: brand new run started on a device whose raw local start epoch was 30s behind,
        // but server-calibrated watermarkEpochMillis is newer -> MUST be applied!
        val newerCrossRun = LiveTimerWatermark(
            runId = "run_2",
            watermarkEpochMillis = 1_700_000_020_000L,
            routineStartEpochMillis = 1_699_999_990_000L, // 10s earlier than local start due to raw skew
            revision = 1L,
            updatedAtMillis = 1_700_000_020_000L,
            updatedByDeviceId = "dev_c"
        )
        assertTrue(LiveTimerSyncPolicy.shouldApplyRemote(newerCrossRun, local))

        // Equal watermark tie-breaks deterministically by revision -> updatedAt -> deviceId
        val tieBreakWin = local.copy(updatedByDeviceId = "dev_z")
        val tieBreakLose = local.copy(updatedByDeviceId = "dev_0")
        assertTrue(LiveTimerSyncPolicy.shouldApplyRemote(tieBreakWin, local))
        assertFalse(LiveTimerSyncPolicy.shouldApplyRemote(tieBreakLose, local))
    }

    @Test
    fun acLts4_conflictRecoveryDropsStaleLocalWriteInsteadOfClobberingNewerServerState() {
        val routine = sampleRoutine()
        val serverNewer = LiveRoutineSession(
            id = "child_1",
            childId = "child_1",
            routine = routine,
            status = LiveRoutineSession.STATUS_RUNNING,
            currentSegmentIndex = 1,
            runId = "run_1",
            watermarkEpochMillis = 1_700_000_050_000L,
            revision = 8L,
            updatedByDeviceId = "dev_phone_a",
            serverUpdatedAtMillis = 1_700_000_050_000L
        )
        val staleLocal = serverNewer.copy(
            currentSegmentIndex = 0,
            watermarkEpochMillis = 1_700_000_040_000L,
            revision = 6L,
            updatedByDeviceId = "dev_phone_c"
        )
        assertTrue(
            "Stale local write must be dropped instead of bumping revision to clobber server",
            LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(staleLocal, serverNewer)
        )

        // Genuinely newer local caregiver action (newer watermark, lagging revision) should NOT be dropped
        val newerLocal = serverNewer.copy(
            status = LiveRoutineSession.STATUS_PAUSED,
            watermarkEpochMillis = 1_700_000_060_000L,
            revision = 7L,
            updatedByDeviceId = "dev_phone_c"
        )
        assertFalse(
            "Newer caregiver action with higher watermark should retry cleanly",
            LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(newerLocal, serverNewer)
        )

        // Terminal lock: cannot overwrite a finished run with an in-place edit from the same runId
        val finishedServer = serverNewer.copy(status = LiveRoutineSession.STATUS_FINISHED)
        val sameRunEdit = newerLocal.copy(runId = "run_1", status = LiveRoutineSession.STATUS_PAUSED)
        assertTrue(
            "Same-run edit against a finished server session must be dropped",
            LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(sameRunEdit, finishedServer)
        )
    }

    @Test
    fun acLts5_cachedEmptySnapshotDoesNotWipeActiveLiveTimerWhileServerConfirmedEmptyDoes() = runBlocking {
        val fakeStore = FakeCloudRoutineStore(initialClockOffset = 0L)
        val controller = ActiveTimerController.getInstance(context)
        val routine = sampleRoutine()
        val child = ChildProfile.defaultChild(name = "Maya")

        controller.bindStore(fakeStore, ownerId = "uid_1", isCloudMode = true, caregiverName = "Adam")
        shadowOf(Looper.getMainLooper()).idle()
        val now = System.currentTimeMillis()

        // Receive server-confirmed active session from another caregiver through observeLiveSessionBatches
        fakeStore.emitBatch(
            sessions = listOf(
                LiveRoutineSession(
                    id = child.id,
                    childId = child.id,
                    childName = child.name,
                    routine = routine,
                    status = LiveRoutineSession.STATUS_RUNNING,
                    currentSegmentIndex = 0,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = now + 180_000L,
                    routineStartEpochMillis = now,
                    runId = "run_remote_1",
                    watermarkEpochMillis = now,
                    serverClockCalibrated = true,
                    updatedByDeviceId = "dev_other",
                    updatedByName = "Partner",
                    revision = 2L,
                    isFromCache = false,
                    hasPendingWrites = false,
                    serverUpdatedAtMillis = now
                )
            ),
            isFromCache = false
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("Remote live session should be active", controller.uiState.value.routine)
        assertTrue(controller.uiState.value.isLiveSynced)

        // Emit a CACHED empty snapshot (e.g., offline cold cache) -> MUST NOT wipe active timer!
        fakeStore.emitBatch(sessions = emptyList(), isFromCache = true)
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("Cached empty snapshot must NEVER wipe active live-synced timer", controller.uiState.value.routine)

        // Now emit a SERVER-CONFIRMED empty snapshot -> MUST close the remote live slot cleanly!
        fakeStore.emitBatch(sessions = emptyList(), isFromCache = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("Server-confirmed empty snapshot must close removed live session", controller.uiState.value.routine)
    }

    @Test
    fun acLts6_notificationComputesLiveTimeFromEpochEvenWhenUiStateIs30SecondsStale() {
        val routine = sampleRoutine()
        val now = 1_700_000_100_000L
        // Simulate a backgrounded phone where uiState froze at 150s remaining (2:30),
        // while segmentEndEpochMillis is actually only 120s away (2:00) -> 30s stale!
        val staleState = ActiveTimerUiState(
            childId = "child_1",
            childName = "Maya",
            routine = routine,
            currentSegmentIndex = 0,
            remainingMillisInSegment = 150_000L,
            overtimeMillisInSegment = 0L,
            totalMillisInSegment = 180_000L,
            isRunning = true,
            isFinished = false
        )
        val trueEndEpoch = now + 120_000L // 2:00 remaining

        // When FGS live ticking IS active: title shows exact live "2:00" (NOT stale "2:30")
        val fgsNotif = RoutineNotificationHelper.buildActiveNotification(
            context = context,
            state = staleState,
            segmentEndEpochMillis = trueEndEpoch,
            otherActiveCount = 0,
            nowEpochMillis = now,
            isLiveTickingActive = true
        )
        val fgsTitle = fgsNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        assertTrue("Expected live 2:00 in notification title, got: $fgsTitle", fgsTitle.contains("2:00"))
        assertFalse("Must NOT show stale 2:30 in notification title, got: $fgsTitle", fgsTitle.contains("2:30"))

        // When FGS live ticking is NOT active (background restricted): omit frozen static MM:SS, rely on Chronometer
        val bgNotif = RoutineNotificationHelper.buildActiveNotification(
            context = context,
            state = staleState,
            segmentEndEpochMillis = trueEndEpoch,
            otherActiveCount = 0,
            nowEpochMillis = now,
            isLiveTickingActive = false
        )
        val bgTitle = bgNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        assertFalse("Background non-FGS title should omit frozen MM:SS countdown, got: $bgTitle", bgTitle.contains("2:00"))
        assertTrue("Background non-FGS title should still show step title, got: $bgTitle", bgTitle.contains("Brush Teeth"))
        assertEquals(trueEndEpoch, bgNotif.`when`)
    }

    @Test
    fun acLts7_persistedTimerSessionRoundTripsWatermarkAndRunMetadata() {
        val tempFile = File.createTempFile("timer_watermark_", ".json")
        tempFile.delete()
        try {
            val store = ActiveTimerSessionStore(tempFile)
            val now = System.currentTimeMillis()
            val session = PersistedTimerSession(
                childId = "child_maya",
                childName = "Maya",
                childColorKey = "mint",
                routine = sampleRoutine(),
                currentSegmentIndex = 1,
                currentSegmentActiveItemCount = 1,
                totalMillisInSegment = 300_000L,
                segmentEndEpochMillis = now + 240_000L,
                pausedRemainingMillis = 240_000L,
                pausedOvertimeMillis = 0L,
                isRunning = true,
                isMuted = false,
                routineStartEpochMillis = now - 60_000L,
                pauseStartedEpochMillis = null,
                totalPausedMillis = 0L,
                effectiveTargetEpochMillis = now + 600_000L,
                completedSegmentIds = setOf("s1"),
                savedProgressBySegmentId = emptyMap(),
                segmentOvertimeMillisById = emptyMap(),
                warningPlayedSegmentId = null,
                overtimeChimePlayedSegmentId = null,
                priorTreeOnTime = 3,
                priorTreeTotal = 4,
                sessionOwnerId = "uid_1",
                isCloudMode = true,
                revision = 9L,
                runId = "run_persisted_42",
                watermarkEpochMillis = now + 500L,
                lastUpdatedByDeviceId = "dev_other",
                lastRemoteUpdatedAtMillis = now + 250L,
                serverSegmentEndEpochMillis = now + 270_000L,
                serverEffectiveTargetEpochMillis = now + 630_000L,
                isServerClockAnchored = true,
                savedAtEpochMillis = now
            )
            store.save(session)
            val loaded = store.load(now + 1_000L)
            assertNotNull(loaded)
            assertEquals("run_persisted_42", loaded!!.runId)
            assertEquals(now + 500L, loaded.watermarkEpochMillis)
            assertEquals("dev_other", loaded.lastUpdatedByDeviceId)
            assertEquals(now + 250L, loaded.lastRemoteUpdatedAtMillis)
            assertEquals(now + 270_000L, loaded.serverSegmentEndEpochMillis)
            assertEquals(now + 630_000L, loaded.serverEffectiveTargetEpochMillis)
            assertTrue(loaded.isServerClockAnchored)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun acLts1_delayedClockCalibrationImmediatelyReanchorsActiveRemoteSlot() {
        val controller = ActiveTimerController.getInstance(context)
        val routine = sampleRoutine()
        val nowLocal = System.currentTimeMillis()
        // Phone C (dcelli) local clock is 30s slow relative to true UTC server time:
        // True server now = nowLocal + 30_000L; server segment ends 120s from true server now.
        val trueServerNow = nowLocal + 30_000L
        val serverSegEnd = trueServerNow + 120_000L

        // Snapshot arrives BEFORE dcelli's initial clock calibration finishes
        controller.applyRemoteLiveSessionsForTest(
            listOf(
                LiveRoutineSession(
                    id = "child_1",
                    childId = "child_1",
                    childName = "Maya",
                    routine = routine,
                    status = LiveRoutineSession.STATUS_RUNNING,
                    currentSegmentIndex = 0,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = serverSegEnd,
                    routineStartEpochMillis = trueServerNow - 60_000L,
                    runId = "run_reanchor",
                    watermarkEpochMillis = trueServerNow,
                    serverClockCalibrated = true,
                    updatedByDeviceId = "dev_phone_a",
                    updatedByName = "Adam",
                    revision = 3L,
                    serverUpdatedAtMillis = trueServerNow
                )
            ),
            snapshotFromCache = false
        )

        // Before calibration, dcelli appears ~30s off (~150s remaining instead of ~120s)
        val beforeRemSec = controller.uiState.value.remainingSecondsInSegment
        assertTrue("Expected ~150s before calibration, got $beforeRemSec", beforeRemSec in 148..152)

        // Calibration completes (+30_000ms offset) -> slot must snap immediately to ~120s remaining!
        controller.applyServerClockOffsetForTest(+30_000L)
        val afterRemSec = controller.uiState.value.remainingSecondsInSegment
        assertTrue("Expected ~120s immediately after re-anchoring, got $afterRemSec", afterRemSec in 118..122)
    }

    @Test
    fun acLts1_localStepSwitchInvalidatesStaleServerAnchorSoLateCalibrationDoesNotJumpTimer() {
        val controller = ActiveTimerController.getInstance(context)
        val routine = sampleRoutine()
        val nowLocal = System.currentTimeMillis()
        val trueServerNow = nowLocal + 30_000L

        // s1 arrives server-anchored (ends 100s from true server now).
        controller.applyRemoteLiveSessionsForTest(
            listOf(
                LiveRoutineSession(
                    id = "child_1",
                    childId = "child_1",
                    childName = "Maya",
                    routine = routine,
                    status = LiveRoutineSession.STATUS_RUNNING,
                    currentSegmentIndex = 0,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = trueServerNow + 100_000L,
                    routineStartEpochMillis = trueServerNow - 60_000L,
                    runId = "run_stale_anchor",
                    watermarkEpochMillis = trueServerNow,
                    serverClockCalibrated = true,
                    updatedByDeviceId = "dev_phone_a",
                    updatedByName = "Adam",
                    revision = 3L,
                    serverUpdatedAtMillis = trueServerNow
                )
            ),
            snapshotFromCache = false
        )

        val s1BeforeSwitchSec = controller.uiState.value.remainingSecondsInSegment

        // Locally switch to s2: s1 is paused in the background, s2 starts fresh (300s).
        controller.switchToSegment("s2")
        assertEquals(1, controller.uiState.value.currentSegmentIndex)

        // A later calibration (offset differs from any prior one by >=250ms, so it re-anchors)
        // must not re-apply s1's stale server end to s2. With s1's stale anchor s2 would drop to
        // ~40s; a fresh s2 anchor may legitimately shift it by the offset change (<= 90s).
        controller.applyServerClockOffsetForTest(+90_000L)
        val s2RemSec = controller.uiState.value.remainingSecondsInSegment
        assertTrue("s2 must not inherit s1's stale server end, got $s2RemSec", s2RemSec in 205..300)

        // Returning to the paused s1 restores the time it had when it was paused.
        controller.switchToSegment("s1")
        val s1RemSec = controller.uiState.value.remainingSecondsInSegment
        assertTrue(
            "s1 should resume at ~${s1BeforeSwitchSec}s saved time, got $s1RemSec",
            s1RemSec in (s1BeforeSwitchSec - 2)..s1BeforeSwitchSec
        )
    }

    @Test
    fun acLts4_and_acLts6_remotePauseRefreshesNotificationAndSupersedingConflictAdoptsServerState() = runBlocking {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
        val fakeStore = FakeCloudRoutineStore(initialClockOffset = 0L)
        val controller = ActiveTimerController.getInstance(context)
        val routine = sampleRoutine()
        val now = System.currentTimeMillis()

        controller.bindStore(fakeStore, ownerId = "uid_1", isCloudMode = true, caregiverName = "Adam")
        controller.applyRemoteLiveSessionsForTest(
            listOf(
                LiveRoutineSession(
                    id = "child_1",
                    childId = "child_1",
                    childName = "Maya",
                    routine = routine,
                    status = LiveRoutineSession.STATUS_RUNNING,
                    currentSegmentIndex = 0,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = now + 150_000L,
                    routineStartEpochMillis = now - 30_000L,
                    runId = "run_pause_test",
                    watermarkEpochMillis = now,
                    serverClockCalibrated = true,
                    updatedByDeviceId = "dev_partner",
                    updatedByName = "Partner",
                    revision = 2L,
                    serverUpdatedAtMillis = now
                )
            ),
            snapshotFromCache = false
        )

        // Remote caregiver pauses the routine -> notification MUST immediately update to Paused
        controller.applyRemoteLiveSessionsForTest(
            listOf(
                LiveRoutineSession(
                    id = "child_1",
                    childId = "child_1",
                    childName = "Maya",
                    routine = routine,
                    status = LiveRoutineSession.STATUS_PAUSED,
                    currentSegmentIndex = 0,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = now + 140_000L,
                    pausedRemainingMillis = 140_000L,
                    pausedOvertimeMillis = 0L,
                    routineStartEpochMillis = now - 30_000L,
                    runId = "run_pause_test",
                    watermarkEpochMillis = now + 5_000L,
                    serverClockCalibrated = true,
                    updatedByDeviceId = "dev_partner",
                    updatedByName = "Partner",
                    revision = 3L,
                    serverUpdatedAtMillis = now + 5_000L
                )
            ),
            snapshotFromCache = false
        )
        assertFalse(controller.uiState.value.isRunning)
        val pausedNotif = shadowOf(nm).getNotification(RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID)
        assertNotNull("Paused notification must be posted immediately on remote pause", pausedNotif)
        val pausedTitle = pausedNotif!!.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        assertTrue("Expected Paused in notification title, got: $pausedTitle", pausedTitle.contains("Paused"))

        // If publishLiveSessionConflictAware returns a newer superseding server session,
        // controller immediately adopts it instead of keeping stale local state
        val superseding = LiveRoutineSession(
            id = "child_1",
            childId = "child_1",
            childName = "Maya",
            routine = routine,
            status = LiveRoutineSession.STATUS_RUNNING,
            currentSegmentIndex = 1,
            totalMillisInSegment = 300_000L,
            segmentEndEpochMillis = now + 300_000L,
            routineStartEpochMillis = now - 30_000L,
            runId = "run_pause_test",
            watermarkEpochMillis = now + 60_000L,
            serverClockCalibrated = true,
            updatedByDeviceId = "dev_partner",
            updatedByName = "Partner",
            revision = 10L,
            serverUpdatedAtMillis = now + 60_000L
        )
        fakeStore.nextConflictSupersedingSession = superseding
        controller.addOneMinute()
        controller.awaitPendingPersistence()
        assertEquals(1, controller.uiState.value.currentSegmentIndex)
        assertEquals("Books", controller.uiState.value.currentSegment?.title)
    }

    @Test
    fun acLts7_onAppResumedTriggersServerRefreshAndCalibration() = runBlocking {
        val fakeStore = FakeCloudRoutineStore(initialClockOffset = 0L)
        val controller = ActiveTimerController.getInstance(context)
        controller.bindStore(fakeStore, ownerId = "uid_1", isCloudMode = true, caregiverName = "Adam")
        controller.onAppResumed()
        kotlinx.coroutines.delay(150L)
        assertTrue("Expected onAppResumed to trigger refreshLiveSessions", fakeStore.refreshCallCount >= 1)
    }

    private class FakeCloudRoutineStore(
        private val initialClockOffset: Long? = 0L
    ) : RoutineStore {
        override val isCloudBacked: Boolean = true
        val liveSessionsFlow = MutableStateFlow<List<LiveRoutineSession>>(emptyList())
        val liveBatchesFlow = MutableStateFlow(LiveSessionBatch(emptyList(), isFromCache = true))
        val publishedSessions: MutableList<LiveRoutineSession> = Collections.synchronizedList(mutableListOf())
        @Volatile var nextConflictSupersedingSession: LiveRoutineSession? = null
        @Volatile var refreshCallCount: Int = 0

        fun emitBatch(sessions: List<LiveRoutineSession>, isFromCache: Boolean, hasPendingWrites: Boolean = false) {
            liveSessionsFlow.value = sessions
            liveBatchesFlow.value = LiveSessionBatch(sessions, isFromCache = isFromCache, hasPendingWrites = hasPendingWrites)
        }

        override fun observeRoutines(userId: String): Flow<List<Routine>> = MutableStateFlow(emptyList())
        override fun observeLiveSessions(userId: String): Flow<List<LiveRoutineSession>> = liveSessionsFlow
        override fun observeLiveSessionBatches(userId: String): Flow<LiveSessionBatch> = liveBatchesFlow
        override fun observeLiveSyncEnabled(userId: String): Flow<Boolean> = MutableStateFlow(true)
        override suspend fun calibrateServerClockOffset(userId: String): Long? = initialClockOffset
        override suspend fun refreshLiveSessions(userId: String): Result<List<LiveRoutineSession>> {
            refreshCallCount++
            return Result.success(liveSessionsFlow.value)
        }
        override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> = Result.success(Unit)
        override suspend fun createChild(userId: String, child: ChildProfile): Result<String> = Result.success("c1")
        override suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit> = Result.success(Unit)
        override suspend fun deleteChild(userId: String, childId: String): Result<Unit> = Result.success(Unit)
        override suspend fun createRoutine(userId: String, routine: Routine): Result<String> = Result.success("r1")
        override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> = Result.success(Unit)
        override suspend fun updateRoutineOrder(userId: String, orderedRoutines: List<Routine>): Result<Unit> = Result.success(Unit)
        override suspend fun recordRoutineCompletion(userId: String, routineId: String, finishedOnTime: Boolean, childId: String?): Result<Unit> = Result.success(Unit)
        override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> = Result.success(Unit)
        override suspend fun publishLiveSession(userId: String, session: LiveRoutineSession): Result<Unit> {
            publishedSessions.add(session)
            return Result.success(Unit)
        }
        override suspend fun publishLiveSessionConflictAware(
            userId: String,
            session: LiveRoutineSession
        ): Result<LiveRoutineSession?> {
            publishedSessions.add(session)
            val sup = nextConflictSupersedingSession
            nextConflictSupersedingSession = null
            return Result.success(sup)
        }
        override suspend fun saveCustomIcon(userId: String, icon: com.example.data.CustomSketchIcon): Result<com.example.data.CustomSketchIcon> = Result.success(icon)
        override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> = Result.success(Unit)
        override suspend fun exportBackupJson(userId: String): Result<String> = Result.success("{}")
        override suspend fun importBackupJson(userId: String, json: String): Result<Int> = Result.success(0)
    }
}
