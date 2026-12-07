package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.ChildProfile
import com.example.data.CloudDeleteEntry
import com.example.data.CloudLocalVault
import com.example.data.CloudVaultSnapshot
import com.example.data.CustomSketchIcon
import com.example.data.LocalTombstone
import com.example.data.Routine
import com.example.data.RoutineSegment
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudLocalVaultRobolectricTest {

    @Test
    fun cloudLocalVault_roundTripsChildrenRoutinesIconsTombstonesAndPendingSets() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.filesDir, "test_vault_roundtrip.json")
        file.delete()
        try {
            val storage = CloudLocalVault(file)
            val tombstone = LocalTombstone(
                entityType = CloudDeleteEntry.TYPE_ICON,
                entityId = "drw_removed",
                deletedAtEpochMillis = 1_700_000_123_456L,
                deletedByUid = "uid_alice",
                pendingCloudSync = true
            )
            val original = CloudVaultSnapshot(
                householdId = "hh_test",
                children = listOf(
                    ChildProfile(
                        id = "child_maya",
                        householdId = "hh_test",
                        name = "Maya",
                        avatarIconKey = "sprout",
                        colorKey = "mint",
                        sortOrder = 0,
                        onTimeCompletions = 8,
                        totalCompletions = 10
                    )
                ),
                routines = listOf(
                    Routine(
                        id = "routine_morning",
                        householdId = "hh_test",
                        userId = "uid_alice",
                        title = "Morning",
                        iconKey = "sun",
                        themeKey = "sunny",
                        onTimeCompletions = 4,
                        totalCompletions = 5,
                        segments = listOf(
                            RoutineSegment(
                                segmentId = "seg_1",
                                title = "Brush Teeth",
                                iconKey = "teeth",
                                durationSeconds = 120,
                                colorKey = "mint"
                            )
                        )
                    )
                ),
                customIcons = listOf(
                    CustomSketchIcon(
                        id = "drw_dino",
                        householdId = "hh_test",
                        userId = "uid_alice",
                        label = "Dino",
                        strokesData = "mint|m|0.100,0.200;0.400,0.600"
                    )
                ),
                tombstones = mapOf(tombstone.entryId to tombstone),
                pendingChildUpserts = setOf("child_maya"),
                pendingRoutineUpserts = setOf("routine_morning"),
                pendingIconUpserts = setOf("drw_dino")
            )

            storage.save(original)
            val restored = storage.load("uid_alice")

            assertEquals("hh_test", restored.householdId)
            assertEquals(1, restored.children.size)
            assertEquals(8, restored.children.first().onTimeCompletions)
            assertEquals(10, restored.children.first().totalCompletions)
            assertEquals(1, restored.routines.size)
            assertEquals(4, restored.routines.first().onTimeCompletions)
            assertEquals(5, restored.routines.first().totalCompletions)
            assertEquals(1, restored.customIcons.size)
            assertEquals("drw_dino", restored.customIcons.first().id)
            assertEquals(tombstone, restored.tombstones[tombstone.entryId])
            assertEquals(setOf("child_maya"), restored.pendingChildUpserts)
            assertEquals(setOf("routine_morning"), restored.pendingRoutineUpserts)
            assertEquals(setOf("drw_dino"), restored.pendingIconUpserts)
        } finally {
            file.delete()
        }
    }
}
