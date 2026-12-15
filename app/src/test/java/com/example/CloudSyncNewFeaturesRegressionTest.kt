package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CloudDeleteEntry
import com.example.data.CloudLocalVault
import com.example.data.CloudSnapshotBundle
import com.example.data.CloudVaultSnapshot
import com.example.data.CustomSketchIcon
import com.example.data.CustomSketchStroke
import com.example.data.DefaultRoutines
import com.example.data.FirestorePayloadCodec
import com.example.data.LocalTombstone
import com.example.data.NonDestructiveSyncMerger
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.ScheduleDays
import com.example.data.SketchPoint
import com.example.data.SketchStrokeCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Cloud sync regression suite protecting against the highest-risk sync failure modes for:
 * - In-place edits to existing custom drawings (Drawing Space / Icon Picker)
 * - Scheduled Days of the Week (targetDays)
 * - Configurable Start-Time Reminders (startReminderEnabled, startReminderMinutesBefore)
 * - Strict key-allowlist parity between FirestorePayloadCodec and firestore.rules
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudSyncNewFeaturesRegressionTest {

    private val strokesV1 = SketchStrokeCodec.encode(
        listOf(CustomSketchStroke("coral", "m", listOf(SketchPoint(0.1f, 0.1f), SketchPoint(0.5f, 0.5f))))
    )
    private val strokesV2 = SketchStrokeCodec.encode(
        listOf(
            CustomSketchStroke("coral", "m", listOf(SketchPoint(0.1f, 0.1f), SketchPoint(0.5f, 0.5f))),
            CustomSketchStroke("mint", "l", listOf(SketchPoint(0.2f, 0.8f), SketchPoint(0.8f, 0.2f)))
        )
    )

    private fun routineWithSchedule(
        id: String = "routine_school",
        targetDays: List<Int> = ScheduleDays.WEEKDAYS,
        startReminderEnabled: Boolean = true,
        startReminderMinutesBefore: Int = 10,
        onTime: Int = 4,
        total: Int = 5
    ): Routine = Routine(
        id = id,
        householdId = "hh_sync",
        memberUids = listOf("uid_a", "uid_b"),
        userId = "uid_a",
        title = "Morning Preschool",
        iconKey = "sketch_drw_bus",
        themeKey = "sunrise",
        targetTimeEnabled = true,
        targetHour = 8,
        targetMinute = 0,
        targetDays = targetDays,
        startReminderEnabled = startReminderEnabled,
        startReminderMinutesBefore = startReminderMinutesBefore,
        sortOrder = 0,
        onTimeCompletions = onTime,
        totalCompletions = total,
        lastCompletedOnTime = true,
        childOnTimeCounts = mapOf("child_1" to onTime),
        childTotalCounts = mapOf("child_1" to total),
        segments = listOf(
            RoutineSegment(
                segmentId = "seg_1",
                title = "Brush Teeth",
                iconKey = "sketch_drw_bus",
                durationSeconds = 180,
                colorKey = "mint"
            )
        )
    )

    @Test
    fun pendingInPlaceDrawingEdit_isNeverOverwrittenByStaleCloudSnapshot() {
        val localEdited = CustomSketchIcon(
            id = "drw_bus",
            householdId = "hh_sync",
            userId = "uid_a",
            label = "Yellow School Bus",
            strokesData = strokesV2
        )
        val staleCloud = CustomSketchIcon(
            id = "drw_bus",
            householdId = "hh_sync",
            userId = "uid_a",
            label = "Bus",
            strokesData = strokesV1
        )

        val localVault = CloudVaultSnapshot(
            householdId = "hh_sync",
            customIcons = listOf(localEdited),
            pendingIconUpserts = setOf("drw_bus")
        )
        val cloudBundle = CloudSnapshotBundle(
            customIcons = listOf(staleCloud)
        )

        val merged = NonDestructiveSyncMerger.merge(localVault, cloudBundle, "hh_sync")
        val resultingIcon = merged.mergedVault.customIcons.single()
        assertEquals("drw_bus", resultingIcon.id)
        assertEquals("Yellow School Bus", resultingIcon.label)
        assertEquals(strokesV2, resultingIcon.strokesData)
    }

    @Test
    fun partnerDrawingEditInCloud_updatesLocalInPlaceWhenNoLocalEditPending() {
        val localOld = CustomSketchIcon(
            id = "drw_bus",
            householdId = "hh_sync",
            userId = "uid_a",
            label = "Bus",
            strokesData = strokesV1
        )
        val partnerEdited = CustomSketchIcon(
            id = "drw_bus",
            householdId = "hh_sync",
            userId = "uid_b",
            label = "Super Bus",
            strokesData = strokesV2
        )

        val localVault = CloudVaultSnapshot(
            householdId = "hh_sync",
            customIcons = listOf(localOld),
            pendingIconUpserts = emptySet()
        )
        val cloudBundle = CloudSnapshotBundle(
            customIcons = listOf(partnerEdited)
        )

        val merged = NonDestructiveSyncMerger.merge(localVault, cloudBundle, "hh_sync")
        val resultingIcon = merged.mergedVault.customIcons.single()
        assertEquals("drw_bus", resultingIcon.id)
        assertEquals("Super Bus", resultingIcon.label)
        assertEquals(strokesV2, resultingIcon.strokesData)
    }

    @Test
    fun pendingEditedDrawing_survivesEmptyCloudSnapshotAndStaleDeleteTombstone() {
        val localEdited = CustomSketchIcon(
            id = "drw_bus",
            householdId = "hh_sync",
            userId = "uid_a",
            label = "Repainted Bus",
            strokesData = strokesV2
        )
        val tombstoneKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, "drw_bus")

        // Case 1: Empty cloud snapshot without tombstone protects edited drawing
        val emptyMerge = NonDestructiveSyncMerger.merge(
            localVault = CloudVaultSnapshot(
                householdId = "hh_sync",
                customIcons = listOf(localEdited),
                pendingIconUpserts = setOf("drw_bus")
            ),
            cloudBundle = CloudSnapshotBundle(customIcons = emptyList(), deleteRegister = emptyList()),
            householdId = "hh_sync"
        )
        assertEquals(1, emptyMerge.mergedVault.customIcons.size)
        assertEquals(listOf("drw_bus"), emptyMerge.protectedMissingIconIds)

        // Case 2: Stale cloud tombstone exists, but local has a newer pending upsert -> still protected
        val staleTombstoneMerge = NonDestructiveSyncMerger.merge(
            localVault = CloudVaultSnapshot(
                householdId = "hh_sync",
                customIcons = listOf(localEdited),
                pendingIconUpserts = setOf("drw_bus")
            ),
            cloudBundle = CloudSnapshotBundle(
                customIcons = emptyList(),
                deleteRegister = listOf(
                    CloudDeleteEntry(
                        id = tombstoneKey,
                        householdId = "hh_sync",
                        entityType = CloudDeleteEntry.TYPE_ICON,
                        entityId = "drw_bus",
                        deletedByUid = "uid_b",
                        deletedAtEpochMillis = 1_000L
                    )
                )
            ),
            householdId = "hh_sync"
        )
        assertEquals(1, staleTombstoneMerge.mergedVault.customIcons.size)
        assertEquals("Repainted Bus", staleTombstoneMerge.mergedVault.customIcons.single().label)

        // Case 3: Explicit delete tombstone with NO pending local edit deletes cleanly
        val cleanDeleteMerge = NonDestructiveSyncMerger.merge(
            localVault = CloudVaultSnapshot(
                householdId = "hh_sync",
                customIcons = listOf(localEdited),
                pendingIconUpserts = emptySet(),
                tombstones = mapOf(
                    tombstoneKey to LocalTombstone(CloudDeleteEntry.TYPE_ICON, "drw_bus", 2_000L)
                )
            ),
            cloudBundle = CloudSnapshotBundle(customIcons = emptyList(), deleteRegister = emptyList()),
            householdId = "hh_sync"
        )
        assertTrue(cleanDeleteMerge.mergedVault.customIcons.isEmpty())
        assertTrue(tombstoneKey in cleanDeleteMerge.executedExplicitDeletes)
    }

    @Test
    fun pendingLocalScheduleAndReminderEdit_mergesWithPartnerHigherTreeProgressWithoutDataLoss() {
        val localEdited = routineWithSchedule(
            targetDays = listOf(ScheduleDays.MONDAY, ScheduleDays.WEDNESDAY, ScheduleDays.FRIDAY),
            startReminderEnabled = true,
            startReminderMinutesBefore = 15,
            onTime = 4,
            total = 5
        )
        val cloudPartnerProgress = routineWithSchedule(
            targetDays = emptyList(),
            startReminderEnabled = false,
            startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES,
            onTime = 9,
            total = 11
        )

        val merged = NonDestructiveSyncMerger.merge(
            localVault = CloudVaultSnapshot(
                householdId = "hh_sync",
                routines = listOf(localEdited),
                pendingRoutineUpserts = setOf("routine_school")
            ),
            cloudBundle = CloudSnapshotBundle(routines = listOf(cloudPartnerProgress)),
            householdId = "hh_sync"
        )

        val resultRoutine = merged.mergedVault.routines.single()
        // Local pending schedule & reminder edits win
        assertEquals(listOf(1, 3, 5), resultRoutine.targetDays)
        assertTrue(resultRoutine.startReminderEnabled)
        assertEquals(15, resultRoutine.startReminderMinutesBefore)
        // Partner's higher monotonic tree completions are also preserved!
        assertEquals(9, resultRoutine.onTimeCompletions)
        assertEquals(11, resultRoutine.totalCompletions)
    }

    @Test
    fun partnerCloudScheduleUpdate_appliesCleanlyWhileProtectingHigherLocalProgress() {
        val localHigherProgress = routineWithSchedule(
            targetDays = emptyList(),
            startReminderEnabled = false,
            startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES,
            onTime = 12,
            total = 14
        )
        val partnerScheduleUpdate = routineWithSchedule(
            targetDays = ScheduleDays.WEEKDAYS,
            startReminderEnabled = true,
            startReminderMinutesBefore = 5,
            onTime = 8,
            total = 10
        )

        val merged = NonDestructiveSyncMerger.merge(
            localVault = CloudVaultSnapshot(
                householdId = "hh_sync",
                routines = listOf(localHigherProgress),
                pendingRoutineUpserts = emptySet()
            ),
            cloudBundle = CloudSnapshotBundle(routines = listOf(partnerScheduleUpdate)),
            householdId = "hh_sync"
        )

        val resultRoutine = merged.mergedVault.routines.single()
        // Cloud metadata update applies
        assertEquals(ScheduleDays.WEEKDAYS, resultRoutine.targetDays)
        assertTrue(resultRoutine.startReminderEnabled)
        assertEquals(5, resultRoutine.startReminderMinutesBefore)
        // Higher local progress is NEVER decreased and is flagged for monotonic push
        assertEquals(12, resultRoutine.onTimeCompletions)
        assertEquals(14, resultRoutine.totalCompletions)
        assertEquals(1, merged.routinesNeedingProgressPush.size)
    }

    @Test
    fun cloudLocalVault_roundTripsScheduledDaysReminderFieldsAndPendingIconEdits() {
        val tempFile = File.createTempFile("cloud_vault_reg_", ".json")
        tempFile.delete()
        val vault = CloudLocalVault(storageFile = tempFile)
        try {
            val routine = routineWithSchedule(
                targetDays = listOf(ScheduleDays.TUESDAY, ScheduleDays.THURSDAY),
                startReminderEnabled = true,
                startReminderMinutesBefore = 30
            )
            val icon = CustomSketchIcon(
                id = "drw_bus",
                householdId = "hh_sync",
                userId = "uid_a",
                label = "Edited Bus",
                strokesData = strokesV2
            )
            val snapshot = CloudVaultSnapshot(
                householdId = "hh_sync",
                routines = listOf(routine),
                customIcons = listOf(icon),
                pendingRoutineUpserts = setOf(routine.id),
                pendingIconUpserts = setOf(icon.id)
            )
            vault.save(snapshot)

            val loaded = vault.load("uid_a")
            assertEquals("hh_sync", loaded.householdId)
            val loadedRoutine = loaded.routines.single()
            assertEquals(listOf(2, 4), loadedRoutine.targetDays)
            assertTrue(loadedRoutine.startReminderEnabled)
            assertEquals(30, loadedRoutine.startReminderMinutesBefore)

            val loadedIcon = loaded.customIcons.single()
            assertEquals("drw_bus", loadedIcon.id)
            assertEquals("Edited Bus", loadedIcon.label)
            assertEquals(strokesV2, loadedIcon.strokesData)
            assertEquals(setOf(routine.id), loaded.pendingRoutineUpserts)
            assertEquals(setOf(icon.id), loaded.pendingIconUpserts)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun firestorePayloadCodec_keysStayStrictlyWithinFirestoreRulesAllowlists() {
        val routine = DefaultRoutines.morningPreschool("uid_a").copy(
            id = "r_check",
            targetDays = ScheduleDays.WEEKDAYS,
            startReminderEnabled = true,
            startReminderMinutesBefore = 10
        )

        val createPayload = FirestorePayloadCodec.buildRoutineCreatePayload(
            householdId = "hh_sync",
            memberUids = listOf("uid_a"),
            uid = "uid_a",
            routine = routine
        )
        val updatePayload = FirestorePayloadCodec.buildRoutineUpdatePayload(routine)

        // Verify new fields are properly encoded & normalized
        assertEquals(ScheduleDays.WEEKDAYS, createPayload["targetDays"])
        assertEquals(true, createPayload["startReminderEnabled"])
        assertEquals(10, createPayload["startReminderMinutesBefore"])
        assertEquals(ScheduleDays.WEEKDAYS, updatePayload["targetDays"])
        assertEquals(true, updatePayload["startReminderEnabled"])
        assertEquals(10, updatePayload["startReminderMinutesBefore"])

        // Verify all-7-days normalizes to emptyList in Firestore payloads
        val allSevenPayload = FirestorePayloadCodec.buildRoutineUpdatePayload(
            routine.copy(targetDays = listOf(1, 2, 3, 4, 5, 6, 7))
        )
        assertEquals(emptyList<Int>(), allSevenPayload["targetDays"])

        // Strictly verify every emitted key exists in firestore.rules allowlists!
        val rulesFile = listOf(File("firestore.rules"), File("../firestore.rules")).firstOrNull { it.exists() }
        if (rulesFile != null) {
            val rulesText = rulesFile.readText()
            createPayload.keys.forEach { key ->
                assertTrue(
                    "Create payload key '$key' must be explicitly listed in firestore.rules",
                    rulesText.contains("'$key'")
                )
            }
            updatePayload.keys.forEach { key ->
                assertTrue(
                    "Update payload key '$key' must be explicitly listed in firestore.rules",
                    rulesText.contains("'$key'")
                )
            }

            // AC-LTS8: Live session create & update payloads (including epoch watermark fields)
            // must stay strictly within activeSessions firestore.rules allowlists!
            val liveSession = com.example.data.LiveRoutineSession(
                id = "child_1",
                childId = "child_1",
                childName = "Maya",
                routine = routine,
                status = com.example.data.LiveRoutineSession.STATUS_RUNNING,
                currentSegmentIndex = 0,
                totalMillisInSegment = 180_000L,
                segmentEndEpochMillis = 1_700_000_180_000L,
                routineStartEpochMillis = 1_700_000_000_000L,
                updatedByDeviceId = "dev_1",
                updatedByName = "Adam",
                revision = 2L,
                runId = "run_test_1",
                watermarkEpochMillis = 1_700_000_000_500L,
                publishedAtClientEpochMillis = 1_700_000_000_000L,
                serverClockCalibrated = true
            )
            val liveCreatePayload = FirestorePayloadCodec.buildLiveSessionMap(
                householdId = "hh_sync",
                memberUids = listOf("uid_a"),
                session = liveSession,
                includeCreateImmutableFields = true
            )
            val liveUpdatePayload = FirestorePayloadCodec.buildLiveSessionMap(
                householdId = "hh_sync",
                memberUids = listOf("uid_a"),
                session = liveSession,
                includeCreateImmutableFields = false
            )
            assertEquals("run_test_1", liveCreatePayload["runId"])
            assertEquals(1_700_000_000_500L, liveCreatePayload["watermarkEpochMillis"])
            assertEquals(1_700_000_000_000L, liveCreatePayload["publishedAtClientEpochMillis"])
            assertEquals(true, liveCreatePayload["serverClockCalibrated"])

            liveCreatePayload.keys.forEach { key ->
                assertTrue(
                    "Live session create payload key '$key' must be explicitly listed in firestore.rules",
                    rulesText.contains("'$key'")
                )
            }
            liveUpdatePayload.keys.forEach { key ->
                assertTrue(
                    "Live session update payload key '$key' must be explicitly listed in firestore.rules",
                    rulesText.contains("'$key'")
                )
            }
        }
    }
}
