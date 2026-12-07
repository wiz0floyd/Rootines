package com.example

import com.example.data.ChildProfile
import com.example.data.CloudDeleteEntry
import com.example.data.CloudSnapshotBundle
import com.example.data.CloudVaultSnapshot
import com.example.data.CustomSketchIcon
import com.example.data.LocalTombstone
import com.example.data.NonDestructiveSyncMerger
import com.example.data.Routine
import com.example.data.RoutineBackupBundle
import com.example.data.RoutineSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NonDestructiveCloudSyncTest {

    private fun sampleSegment(id: String = "seg_1", title: String = "Brush Teeth") = RoutineSegment(
        segmentId = id,
        title = title,
        iconKey = "teeth",
        durationSeconds = 120,
        colorKey = "mint"
    )

    private fun sampleChild(
        id: String = "child_maya",
        name: String = "Maya",
        onTime: Int = 12,
        total: Int = 15,
        sortOrder: Int = 0
    ) = ChildProfile(
        id = id,
        householdId = "hh_1",
        name = name,
        avatarIconKey = "sprout",
        colorKey = "mint",
        sortOrder = sortOrder,
        onTimeCompletions = onTime,
        totalCompletions = total
    )

    private fun sampleRoutine(
        id: String = "routine_morning",
        title: String = "Morning Routine",
        onTime: Int = 6,
        total: Int = 8,
        childOnTime: Map<String, Int> = mapOf("child_maya" to 6),
        childTotal: Map<String, Int> = mapOf("child_maya" to 8),
        sortOrder: Int = 0
    ) = Routine(
        id = id,
        householdId = "hh_1",
        userId = "uid_alice",
        title = title,
        iconKey = "sun",
        themeKey = "sunny",
        sortOrder = sortOrder,
        onTimeCompletions = onTime,
        totalCompletions = total,
        lastCompletedOnTime = true,
        childOnTimeCounts = childOnTime,
        childTotalCounts = childTotal,
        segments = listOf(sampleSegment())
    )

    private fun sampleIcon(
        id: String = "drw_dino",
        label: String = "Dino",
        strokes: String = "mint|m|0.100,0.200;0.400,0.600"
    ) = CustomSketchIcon(
        id = id,
        householdId = "hh_1",
        userId = "uid_alice",
        label = label,
        strokesData = strokes
    )

    @Test
    fun badEmptyCloudSnapshot_preservesAllLocalChildrenRoutinesDrawingsAndProgress() {
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            children = listOf(sampleChild(onTime = 14, total = 18)),
            routines = listOf(sampleRoutine(onTime = 9, total = 11)),
            customIcons = listOf(sampleIcon())
        )

        // Simulate a bad/empty cloud snapshot with NO explicit deleteRegister entries
        val result = NonDestructiveSyncMerger.merge(
            localVault = localVault,
            cloudBundle = CloudSnapshotBundle(
                children = emptyList(),
                routines = emptyList(),
                customIcons = emptyList(),
                deleteRegister = emptyList()
            ),
            householdId = "hh_1"
        )

        assertEquals(1, result.mergedVault.children.size)
        assertEquals(14, result.mergedVault.children.first().onTimeCompletions)
        assertEquals(18, result.mergedVault.children.first().totalCompletions)

        assertEquals(1, result.mergedVault.routines.size)
        assertEquals("routine_morning", result.mergedVault.routines.first().id)
        assertEquals(9, result.mergedVault.routines.first().onTimeCompletions)

        assertEquals(1, result.mergedVault.customIcons.size)
        assertEquals("drw_dino", result.mergedVault.customIcons.first().id)

        assertEquals(listOf("child_maya"), result.protectedMissingChildIds)
        assertEquals(listOf("routine_morning"), result.protectedMissingRoutineIds)
        assertEquals(listOf("drw_dino"), result.protectedMissingIconIds)
        assertEquals(3, result.totalProtectedItems)
        assertTrue(result.executedExplicitDeletes.isEmpty())
    }

    @Test
    fun partialCloudSnapshot_preservesMissingLocalItemsAndAddsNewCloudItems() {
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            children = listOf(sampleChild(id = "child_maya", name = "Maya", onTime = 5, total = 6)),
            routines = listOf(sampleRoutine(id = "routine_local", title = "Local Bedtime")),
            customIcons = listOf(sampleIcon(id = "drw_local", label = "Star"))
        )

        val cloudBundle = CloudSnapshotBundle(
            children = listOf(sampleChild(id = "child_leo", name = "Leo", onTime = 2, total = 2, sortOrder = 1)),
            routines = listOf(sampleRoutine(id = "routine_cloud", title = "Cloud School", sortOrder = 1)),
            customIcons = listOf(sampleIcon(id = "drw_cloud", label = "Rocket")),
            deleteRegister = emptyList()
        )

        val result = NonDestructiveSyncMerger.merge(localVault, cloudBundle, "hh_1")

        assertEquals(setOf("child_maya", "child_leo"), result.mergedVault.children.map { it.id }.toSet())
        assertEquals(setOf("routine_local", "routine_cloud"), result.mergedVault.routines.map { it.id }.toSet())
        assertEquals(setOf("drw_local", "drw_cloud"), result.mergedVault.customIcons.map { it.id }.toSet())
        assertEquals(3, result.totalProtectedItems)
    }

    @Test
    fun staleLowerProgressInCloud_neverDecreasesLocalProgressAndFlagsMonotonicPush() {
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            children = listOf(sampleChild(id = "child_maya", onTime = 10, total = 14)),
            routines = listOf(
                sampleRoutine(
                    id = "routine_morning",
                    onTime = 7,
                    total = 9,
                    childOnTime = mapOf("child_maya" to 7),
                    childTotal = mapOf("child_maya" to 9)
                )
            )
        )

        // Cloud sends stale/reset counters (lower than local)
        val staleCloud = CloudSnapshotBundle(
            children = listOf(sampleChild(id = "child_maya", onTime = 3, total = 4)),
            routines = listOf(
                sampleRoutine(
                    id = "routine_morning",
                    onTime = 2,
                    total = 3,
                    childOnTime = mapOf("child_maya" to 2),
                    childTotal = mapOf("child_maya" to 3)
                )
            )
        )

        val result = NonDestructiveSyncMerger.merge(localVault, staleCloud, "hh_1")

        val mergedChild = result.mergedVault.children.single()
        assertEquals(10, mergedChild.onTimeCompletions)
        assertEquals(14, mergedChild.totalCompletions)
        assertEquals(1, result.childrenNeedingProgressPush.size)

        val mergedRoutine = result.mergedVault.routines.single()
        assertEquals(7, mergedRoutine.onTimeCompletions)
        assertEquals(9, mergedRoutine.totalCompletions)
        assertEquals(7, mergedRoutine.childOnTimeCounts["child_maya"])
        assertEquals(9, mergedRoutine.childTotalCounts["child_maya"])
        assertEquals(1, result.routinesNeedingProgressPush.size)
    }

    @Test
    fun explicitCloudDeleteRegisterEntries_executeDeletesCleanly() {
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            children = listOf(
                sampleChild(id = "child_maya", name = "Maya"),
                sampleChild(id = "child_leo", name = "Leo", sortOrder = 1)
            ),
            routines = listOf(
                sampleRoutine(id = "routine_morning", title = "Morning"),
                sampleRoutine(id = "routine_bedtime", title = "Bedtime", sortOrder = 1)
            ),
            customIcons = listOf(
                sampleIcon(id = "drw_dino", label = "Dino"),
                sampleIcon(id = "drw_moon", label = "Moon")
            )
        )

        val deleteEntries = listOf(
            CloudDeleteEntry(
                id = "child_child_leo",
                householdId = "hh_1",
                entityType = CloudDeleteEntry.TYPE_CHILD,
                entityId = "child_leo",
                deletedByUid = "uid_bob",
                deletedAtEpochMillis = 1_700_000_000_000L
            ),
            CloudDeleteEntry(
                id = "routine_routine_bedtime",
                householdId = "hh_1",
                entityType = CloudDeleteEntry.TYPE_ROUTINE,
                entityId = "routine_bedtime",
                deletedByUid = "uid_bob",
                deletedAtEpochMillis = 1_700_000_000_000L
            ),
            CloudDeleteEntry(
                id = "icon_drw_moon",
                householdId = "hh_1",
                entityType = CloudDeleteEntry.TYPE_ICON,
                entityId = "drw_moon",
                deletedByUid = "uid_bob",
                deletedAtEpochMillis = 1_700_000_000_000L
            )
        )

        val result = NonDestructiveSyncMerger.merge(
            localVault = localVault,
            cloudBundle = CloudSnapshotBundle(
                children = listOf(sampleChild(id = "child_maya", name = "Maya")),
                routines = listOf(sampleRoutine(id = "routine_morning", title = "Morning")),
                customIcons = listOf(sampleIcon(id = "drw_dino", label = "Dino")),
                deleteRegister = deleteEntries
            ),
            householdId = "hh_1"
        )

        assertEquals(listOf("child_maya"), result.mergedVault.children.map { it.id })
        assertEquals(listOf("routine_morning"), result.mergedVault.routines.map { it.id })
        assertEquals(listOf("drw_dino"), result.mergedVault.customIcons.map { it.id })
        assertEquals(0, result.totalProtectedItems)
        assertEquals(3, result.executedExplicitDeletes.size)
        assertTrue(result.mergedVault.isExplicitlyDeleted(CloudDeleteEntry.TYPE_ROUTINE, "routine_bedtime"))
    }

    @Test
    fun pendingLocalExplicitDelete_staysDeletedEvenIfStaleCloudStillContainsItem() {
        val tombstone = LocalTombstone(
            entityType = CloudDeleteEntry.TYPE_ROUTINE,
            entityId = "routine_old",
            deletedAtEpochMillis = 1_700_000_000_000L,
            deletedByUid = "uid_alice",
            pendingCloudSync = true
        )
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            routines = listOf(sampleRoutine(id = "routine_keep")),
            tombstones = mapOf(tombstone.entryId to tombstone)
        )

        // Stale cloud snapshot still sends routine_old before our offline delete reached Firestore
        val result = NonDestructiveSyncMerger.merge(
            localVault = localVault,
            cloudBundle = CloudSnapshotBundle(
                routines = listOf(
                    sampleRoutine(id = "routine_keep"),
                    sampleRoutine(id = "routine_old", title = "Old Deleted Routine")
                )
            ),
            householdId = "hh_1"
        )

        assertEquals(listOf("routine_keep"), result.mergedVault.routines.map { it.id })
        assertTrue(result.mergedVault.tombstones[tombstone.entryId]?.pendingCloudSync == true)
    }

    @Test
    fun locallyRevivedCustomIcon_isNotDeletedByOlderCloudTombstone() {
        val revivedIcon = sampleIcon(id = "drw_dino", label = "Dino Revived")
        val localVault = CloudVaultSnapshot(
            householdId = "hh_1",
            customIcons = listOf(revivedIcon),
            pendingIconUpserts = setOf("drw_dino")
        )

        val result = NonDestructiveSyncMerger.merge(
            localVault = localVault,
            cloudBundle = CloudSnapshotBundle(
                customIcons = emptyList(),
                deleteRegister = listOf(
                    CloudDeleteEntry(
                        id = "icon_drw_dino",
                        householdId = "hh_1",
                        entityType = CloudDeleteEntry.TYPE_ICON,
                        entityId = "drw_dino",
                        deletedByUid = "uid_alice",
                        deletedAtEpochMillis = 1_600_000_000_000L
                    )
                )
            ),
            householdId = "hh_1"
        )

        assertEquals(1, result.mergedVault.customIcons.size)
        assertEquals("Dino Revived", result.mergedVault.customIcons.first().label)
        assertFalse(result.mergedVault.isExplicitlyDeleted(CloudDeleteEntry.TYPE_ICON, "drw_dino"))
        assertTrue("drw_dino" in result.protectedMissingIconIds)
    }

    @Test
    fun mergeLocalModeBundle_absorbsLocalWorkWithoutResurrectingExplicitlyDeletedItems() {
        val deletedKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, "routine_deleted")
        val existingVault = CloudVaultSnapshot(
            householdId = "hh_1",
            children = listOf(sampleChild(id = "child_maya", onTime = 4, total = 5)),
            routines = listOf(sampleRoutine(id = "routine_cloud", title = "Cloud Routine")),
            tombstones = mapOf(
                deletedKey to LocalTombstone(
                    entityType = CloudDeleteEntry.TYPE_ROUTINE,
                    entityId = "routine_deleted",
                    deletedAtEpochMillis = 1_700_000_000_000L,
                    deletedByUid = "uid_alice",
                    pendingCloudSync = false
                )
            )
        )

        val localModeBundle = RoutineBackupBundle(
            routines = listOf(
                sampleRoutine(id = "routine_local_new", title = "Local New Routine"),
                sampleRoutine(id = "routine_deleted", title = "Previously Deleted")
            ),
            customIcons = listOf(sampleIcon(id = "drw_local_sketch")),
            children = listOf(sampleChild(id = "child_maya", onTime = 9, total = 11))
        )

        val merged = NonDestructiveSyncMerger.mergeLocalModeBundle(existingVault, localModeBundle)

        // Higher local progress on Maya is absorbed monotonically
        assertEquals(9, merged.children.single { it.id == "child_maya" }.onTimeCompletions)
        assertEquals(11, merged.children.single { it.id == "child_maya" }.totalCompletions)
        assertTrue("child_maya" in merged.pendingChildUpserts)

        // New local routine + drawing are absorbed, while explicitly deleted routine stays deleted
        assertEquals(setOf("routine_cloud", "routine_local_new"), merged.routines.map { it.id }.toSet())
        assertTrue("routine_local_new" in merged.pendingRoutineUpserts)
        assertEquals(listOf("drw_local_sketch"), merged.customIcons.map { it.id })
        assertTrue("drw_local_sketch" in merged.pendingIconUpserts)
    }
}
