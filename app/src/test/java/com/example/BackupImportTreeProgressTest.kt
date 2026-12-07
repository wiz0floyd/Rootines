package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.ChildProfile
import com.example.data.DefaultRoutines
import com.example.data.LocalRoutineRepository
import com.example.data.RoutineBackupCodec
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeStage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupImportTreeProgressTest {

    private lateinit var context: android.content.Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "rootines_local_routines_v1.json").delete()
    }

    @Test
    fun legacyBackupWithoutChildrenRestoresTreeProgressAfterMultiChildInit() = runTest {
        val repo = LocalRoutineRepository(context)
        // Simulate multi-child initialization on a fresh app before importing backup
        repo.ensureHouseholdReady("local_user").getOrThrow()
        val initialChildren = repo.observeChildren("local_user").first()
        assertEquals(1, initialChildren.size)
        assertEquals(0, initialChildren.first().onTimeCompletions)

        // Legacy v1/v2 backup: NO children array, tree progress lives in routines
        val morning = DefaultRoutines.morningPreschool("local_user").copy(
            id = "r_morning",
            onTimeCompletions = 10,
            totalCompletions = 12
        )
        val bedtime = DefaultRoutines.bedtimeRoutine("local_user").copy(
            id = "r_bedtime",
            onTimeCompletions = 4,
            totalCompletions = 6
        )
        val legacyJson = RoutineBackupCodec.encode(
            routines = listOf(morning, bedtime),
            customIcons = emptyList(),
            children = emptyList()
        )

        val result = repo.importBackupJson("local_user", legacyJson)
        assertTrue(result.isSuccess)

        val restoredChildren = repo.observeChildren("local_user").first()
        assertEquals(1, restoredChildren.size)
        assertEquals(14, restoredChildren.first().onTimeCompletions)
        assertEquals(18, restoredChildren.first().totalCompletions)

        val tree = TreeGrowthEngine.evaluate(
            restoredChildren.first().onTimeCompletions,
            restoredChildren.first().totalCompletions
        )
        assertEquals(TreeStage.BLOOMING_ORCHARD, tree.stage)
    }

    @Test
    fun v3BackupWithNonDefaultChildIdReplacesUntouchedDefaultKiddoAfterMultiChildInit() = runTest {
        val repo = LocalRoutineRepository(context)
        // Simulate multi-child init creating untouched default child_primary ("Kiddo", 0, 0)
        repo.ensureHouseholdReady("local_user").getOrThrow()

        val maya = ChildProfile(
            id = "child_maya",
            name = "Maya",
            avatarIconKey = "flower",
            colorKey = "lavender",
            sortOrder = 0,
            onTimeCompletions = 9,
            totalCompletions = 11
        )
        val morning = DefaultRoutines.morningPreschool("local_user").copy(
            id = "r_morning",
            assignedChildIds = listOf("child_maya"),
            onTimeCompletions = 9,
            totalCompletions = 11,
            childOnTimeCounts = mapOf("child_maya" to 9),
            childTotalCounts = mapOf("child_maya" to 11)
        )
        val v3Json = RoutineBackupCodec.encode(
            routines = listOf(morning),
            customIcons = emptyList(),
            children = listOf(maya)
        )

        val result = repo.importBackupJson("local_user", v3Json)
        assertTrue(result.isSuccess)

        val restoredChildren = repo.observeChildren("local_user").first()
        assertEquals(1, restoredChildren.size)
        assertEquals("child_maya", restoredChildren.first().id)
        assertEquals("Maya", restoredChildren.first().name)
        assertEquals(9, restoredChildren.first().onTimeCompletions)
        assertEquals(11, restoredChildren.first().totalCompletions)
    }

    @Test
    fun v3BackupExportedWithZeroStarChildStillRecoversTreeProgressFromRoutines() = runTest {
        val repo = LocalRoutineRepository(context)
        repo.ensureHouseholdReady("local_user").getOrThrow()

        val zeroChild = ChildProfile.defaultChild(
            name = "Kiddo",
            onTimeCompletions = 0,
            totalCompletions = 0
        )
        val morning = DefaultRoutines.morningPreschool("local_user").copy(
            id = "r_morning",
            onTimeCompletions = 7,
            totalCompletions = 9
        )
        val v3Json = RoutineBackupCodec.encode(
            routines = listOf(morning),
            customIcons = emptyList(),
            children = listOf(zeroChild)
        )

        val result = repo.importBackupJson("local_user", v3Json)
        assertTrue(result.isSuccess)

        val restoredChildren = repo.observeChildren("local_user").first()
        assertEquals(1, restoredChildren.size)
        assertEquals(7, restoredChildren.first().onTimeCompletions)
        assertEquals(9, restoredChildren.first().totalCompletions)
    }

    @Test
    fun v3BackupPreservesExistingCustomizedChildrenAlongsideImportedChildren() = runTest {
        val repo = LocalRoutineRepository(context)
        repo.ensureHouseholdReady("local_user").getOrThrow()
        // Customize the default child so it is NOT untouched
        val currentDefault = repo.observeChildren("local_user").first().first()
        repo.updateChild("local_user", currentDefault.copy(name = "Sam")).getOrThrow()

        val maya = ChildProfile(
            id = "child_maya",
            name = "Maya",
            avatarIconKey = "flower",
            colorKey = "lavender",
            sortOrder = 1,
            onTimeCompletions = 12,
            totalCompletions = 14
        )
        val morning = DefaultRoutines.morningPreschool("local_user").copy(
            id = "r_morning",
            onTimeCompletions = 12,
            totalCompletions = 14
        )
        val v3Json = RoutineBackupCodec.encode(
            routines = listOf(morning),
            customIcons = emptyList(),
            children = listOf(maya)
        )

        repo.importBackupJson("local_user", v3Json).getOrThrow()

        val restoredChildren = repo.observeChildren("local_user").first()
        assertEquals(2, restoredChildren.size)
        val byName = restoredChildren.associateBy { it.name }
        assertTrue(byName.containsKey("Sam"))
        assertEquals(12, byName["Maya"]?.onTimeCompletions)
        assertEquals(14, byName["Maya"]?.totalCompletions)
    }

    @Test
    fun backupMergePlannerProducesExactCloudCreateUpdateDeletePlanAndIsIdempotent() {
        val untouchedDefault = ChildProfile.defaultChild(name = "Kiddo", onTimeCompletions = 0, totalCompletions = 0)
        val morning = DefaultRoutines.morningPreschool("uid_1").copy(
            id = "r_1",
            onTimeCompletions = 10,
            totalCompletions = 13
        )

        // 1. Legacy v1/v2 backup into multi-child household updates child_primary monotonically
        val legacyPlan = com.example.data.BackupMergePlanner.planChildMerge(
            existingChildren = listOf(untouchedDefault),
            bundle = com.example.data.RoutineBackupBundle(routines = listOf(morning), children = emptyList())
        )
        assertEquals(0, legacyPlan.childrenToCreate.size)
        assertEquals(1, legacyPlan.childrenToUpdate.size)
        assertEquals(0, legacyPlan.childIdsToDelete.size)
        assertEquals(10, legacyPlan.childrenToUpdate.first().onTimeCompletions)
        assertEquals(13, legacyPlan.childrenToUpdate.first().totalCompletions)

        // 2. Re-importing the exact same legacy backup is idempotent (no duplicate stars or writes)
        val repeatPlan = com.example.data.BackupMergePlanner.planChildMerge(
            existingChildren = legacyPlan.mergedChildren,
            bundle = com.example.data.RoutineBackupBundle(routines = listOf(morning), children = emptyList())
        )
        assertEquals(0, repeatPlan.childrenToUpdate.size)
        assertEquals(10, repeatPlan.mergedChildren.first().onTimeCompletions)
        assertEquals(13, repeatPlan.mergedChildren.first().totalCompletions)

        // 3. v3 backup with non-default child IDs deletes untouched child_primary and creates imported IDs
        val maya = ChildProfile(id = "child_maya", name = "Maya", sortOrder = 0, onTimeCompletions = 8, totalCompletions = 10)
        val leo = ChildProfile(id = "child_leo", name = "Leo", sortOrder = 1, onTimeCompletions = 4, totalCompletions = 5)
        val v3Plan = com.example.data.BackupMergePlanner.planChildMerge(
            existingChildren = listOf(untouchedDefault),
            bundle = com.example.data.RoutineBackupBundle(routines = listOf(morning), children = listOf(maya, leo))
        )
        assertEquals(listOf(ChildProfile.DEFAULT_CHILD_ID), v3Plan.childIdsToDelete)
        assertEquals(listOf("child_maya", "child_leo"), v3Plan.childrenToCreate.map { it.id })
        assertEquals(0, v3Plan.childrenToUpdate.size)

        // 4. Firestore restore payloads preserve routine completions and child progress keys
        val routinePayload = com.example.data.FirestorePayloadCodec.buildRoutineCreatePayload(
            householdId = "hh_1",
            memberUids = listOf("uid_1"),
            uid = "uid_1",
            routine = morning,
            preserveCompletions = true
        )
        assertEquals(10, routinePayload["onTimeCompletions"])
        assertEquals(13, routinePayload["totalCompletions"])

        val childRestorePayload = com.example.data.FirestorePayloadCodec.buildChildRestorePayload(maya)
        assertEquals("Maya", childRestorePayload["name"])
        assertEquals(8, childRestorePayload["onTimeCompletions"])
        assertEquals(10, childRestorePayload["totalCompletions"])
    }
}
