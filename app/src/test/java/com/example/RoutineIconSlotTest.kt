package com.example

import com.example.data.ChildProfile
import com.example.data.CustomSketchIcon
import com.example.data.DefaultRoutines
import com.example.data.FirestorePayloadCodec
import com.example.data.LiveRoutineSession
import com.example.data.LocalRoutineRepository
import com.example.data.OneTimeTemplates
import com.example.data.Routine
import com.example.data.RoutineBackupCodec
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.timer.ActiveTimerSessionStore
import com.example.timer.PersistedTimerSession
import com.example.viewmodel.RoutineEditorViewModel
import com.example.viewmodel.RoutineListViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoutineIconSlotTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun ac2_1_blankRoutineIconFallsBackToLastStepIcon() {
        val routine = Routine(
            id = "r_bed",
            title = "Bedtime Routine",
            iconKey = "",
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Potty", iconKey = "potty"),
                RoutineSegment(segmentId = "s2", title = "Sleep", iconKey = "sleep")
            )
        )
        assertEquals("sleep", routine.resolvedIconKey())
    }

    @Test
    fun ac2_2_blankRoutineIconWithEmptyOrBlankLastStepFallsBackToStar() {
        val emptyRoutine = Routine(id = "r_empty", title = "Empty", iconKey = "", segments = emptyList())
        assertEquals("star", emptyRoutine.resolvedIconKey())

        val blankStepRoutine = Routine(
            id = "r_blank",
            title = "Blank Step",
            iconKey = "   ",
            segments = listOf(RoutineSegment(segmentId = "s1", title = "Step", iconKey = "  "))
        )
        assertEquals("star", blankStepRoutine.resolvedIconKey())
    }

    @Test
    fun ac2_3_explicitRoutineIconTakesPrecedenceOverLastStep() {
        val routine = Routine(
            id = "r_dino",
            title = "Morning",
            iconKey = "emoji_🦕",
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Car", iconKey = "car")
            )
        )
        assertEquals("emoji_🦕", routine.resolvedIconKey())
    }

    @Test
    fun ac2_4_defaultRoutinesAndOneTimeTemplatesResolveToFinalStepIcon() {
        assertEquals("car", DefaultRoutines.morningPreschool("u1").resolvedIconKey())
        assertEquals("sleep", DefaultRoutines.bedtimeRoutine("u1").resolvedIconKey())
        assertEquals("cookie", OneTimeTemplates.bakingCookies("u1").resolvedIconKey())
        assertEquals("wash_hands", OneTimeTemplates.artAndCrafts("u1").resolvedIconKey())
        assertEquals("dance", OneTimeTemplates.tidyUpBlitz("u1").resolvedIconKey())
        assertEquals("sparkle", OneTimeTemplates.blankOneTime("u1").resolvedIconKey())
    }

    @Test
    fun ac2_5_editorPrePopulatesExistingRoutineWithoutIconFromLastStep() = runTest {
        val fakeStore = InMemoryRoutineStore()
        val vm = RoutineEditorViewModel(fakeStore, "user_1")
        val existingLegacy = Routine(
            id = "r_existing",
            userId = "user_1",
            title = "Evening Wind Down",
            iconKey = "",
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Bath", iconKey = "bath"),
                RoutineSegment(segmentId = "s2", title = "Book", iconKey = "book")
            )
        )

        vm.initEditRoutine(existingLegacy)
        assertEquals("book", vm.state.value.iconKey)
    }

    @Test
    fun ac3_3_editorUpdatesRoutineIconForBuiltInEmojiAndSketchWithoutChangingSteps() = runTest {
        val fakeStore = InMemoryRoutineStore()
        val vm = RoutineEditorViewModel(fakeStore, "user_1")
        val originalSteps = listOf(
            RoutineSegment(segmentId = "s1", title = "Potty", iconKey = "potty"),
            RoutineSegment(segmentId = "s2", title = "Sleep", iconKey = "sleep")
        )
        vm.initEditRoutine(
            Routine(
                id = "r_1",
                userId = "user_1",
                title = "Bedtime",
                iconKey = "",
                segments = originalSteps
            )
        )

        // Built-in icon
        vm.updateIconKey("sun")
        assertEquals("sun", vm.state.value.iconKey)
        assertEquals(originalSteps.map { it.iconKey }, vm.state.value.segments.map { it.iconKey })

        // Unicode emoji icon
        vm.updateIconKey("emoji_🦕")
        assertEquals("emoji_🦕", vm.state.value.iconKey)

        // Custom drawn sketch icon
        vm.updateIconKey("sketch_drw_rocket")
        assertEquals("sketch_drw_rocket", vm.state.value.iconKey)
        assertEquals(originalSteps.map { it.iconKey }, vm.state.value.segments.map { it.iconKey })

        var savedCalled = false
        vm.saveRoutine { savedCalled = true }
        advanceUntilIdle()

        assertTrue(savedCalled)
        assertEquals("sketch_drw_rocket", fakeStore.lastUpdatedRoutine?.iconKey)
    }

    @Test
    fun ac3_4_newRoutineTracksLastStepUntilCaregiverPicksExplicitIcon() = runTest {
        val fakeStore = InMemoryRoutineStore()
        val vm = RoutineEditorViewModel(fakeStore, "user_1")
        vm.initNewRoutine(nextSortOrder = 0)

        // Initial default last step in initNewRoutine is Brush Teeth ("brush_teeth")
        assertEquals("brush_teeth", vm.state.value.iconKey)

        // Adding a new final step automatically updates routine icon
        vm.upsertSegment(
            RoutineSegment(segmentId = "s_car", title = "Car", iconKey = "car"),
            editIndex = null
        )
        assertEquals("car", vm.state.value.iconKey)

        // Reordering so "brush_teeth" becomes last again updates routine icon
        vm.moveSegment(fromIndex = 2, toIndex = 0)
        assertEquals("brush_teeth", vm.state.value.iconKey)

        // Once caregiver explicitly picks an icon, subsequent step changes do NOT overwrite it
        vm.updateIconKey("emoji_🌟")
        assertEquals("emoji_🌟", vm.state.value.iconKey)

        vm.upsertSegment(
            RoutineSegment(segmentId = "s_cookie", title = "Cookie", iconKey = "cookie"),
            editIndex = null
        )
        assertEquals("emoji_🌟", vm.state.value.iconKey)
    }

    @Test
    fun ac4_2_duplicateRoutinePreservesIconKey() = runTest {
        val fakeStore = InMemoryRoutineStore()
        val original = Routine(
            id = "r_orig",
            userId = "user_1",
            title = "Morning",
            iconKey = "emoji_☀️",
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Brush", iconKey = "brush_teeth")
            )
        )
        fakeStore.routinesFlow.value = listOf(original)

        val listVm = RoutineListViewModel(fakeStore, "user_1")
        advanceUntilIdle()

        listVm.duplicateRoutine(original)
        advanceUntilIdle()

        assertEquals("emoji_☀️", fakeStore.lastCreatedRoutine?.iconKey)
    }

    @Test
    fun ac5_1_and_ac5_2_persistenceCodecsAndLivePayloadsRoundTripAndHandleLegacyMissingIcon() = runTest {
        val routine = Routine(
            id = "r_sync",
            userId = "user_1",
            title = "Craft Time",
            iconKey = "sketch_drw_paint",
            themeKey = "berry",
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Paint", iconKey = "paint"),
                RoutineSegment(segmentId = "s2", title = "Wash", iconKey = "wash_hands")
            )
        )

        // 1. JSON Backup round-trip
        val json = RoutineBackupCodec.encode(listOf(routine))
        val decoded = RoutineBackupCodec.decode(json, "user_1")
        assertEquals("sketch_drw_paint", decoded.first().iconKey)
        assertEquals("sketch_drw_paint", decoded.first().resolvedIconKey())

        // 2. Legacy backup without iconKey decodes cleanly and resolves to last step
        val legacyJson = """
            {
              "app": "Rootines",
              "version": 2,
              "routines": [
                {
                  "id": "r_old",
                  "title": "Old Bedtime",
                  "themeKey": "twilight",
                  "segments": [
                    { "segmentId": "s1", "title": "Bath", "iconKey": "bath", "durationSeconds": 300, "colorKey": "sky", "flexible": false, "soundCue": "chime" },
                    { "segmentId": "s2", "title": "Sleep", "iconKey": "sleep", "durationSeconds": 120, "colorKey": "periwinkle", "flexible": false, "soundCue": "lullaby" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val decodedLegacy = RoutineBackupCodec.decode(legacyJson, "user_1")
        assertEquals(1, decodedLegacy.size)
        assertEquals("sleep", decodedLegacy.first().resolvedIconKey())

        // 3. Firestore create, update, and LiveSession payloads include iconKey
        val createMap = FirestorePayloadCodec.buildRoutineCreatePayload(
            householdId = "hh_1",
            memberUids = listOf("user_1"),
            uid = "user_1",
            routine = routine
        )
        assertEquals("sketch_drw_paint", createMap["iconKey"])

        val updateMap = FirestorePayloadCodec.buildRoutineUpdatePayload(routine)
        assertEquals("sketch_drw_paint", updateMap["iconKey"])

        val liveMap = FirestorePayloadCodec.buildLiveSessionMap(
            householdId = "hh_1",
            memberUids = listOf("user_1"),
            session = LiveRoutineSession(
                childId = "child_1",
                childName = "Maya",
                routine = routine,
                updatedByDeviceId = "dev_1",
                updatedByName = "Alice"
            ),
            includeCreateImmutableFields = true
        )
        @Suppress("UNCHECKED_CAST")
        val liveRoutineMap = liveMap["routine"] as Map<String, Any>
        assertEquals("sketch_drw_paint", liveRoutineMap["iconKey"])

        // 4. LocalRoutineRepository create & update preserve iconKey
        val context = RuntimeEnvironment.getApplication()
        val localRepo = LocalRoutineRepository(context)
        localRepo.ensureHouseholdReady("local_user")
        val createdId = localRepo.createRoutine("local_user", routine).getOrThrow()
        val createdStored = localRepo.observeRoutines("local_user").first().first { it.id == createdId }
        assertEquals("sketch_drw_paint", createdStored.iconKey)

        localRepo.updateRoutine("local_user", createdStored.copy(iconKey = "emoji_🎨")).getOrThrow()
        val updatedStored = localRepo.observeRoutines("local_user").first().first { it.id == createdId }
        assertEquals("emoji_🎨", updatedStored.iconKey)

        // 5. ActiveTimerSessionStore round-trips routine.iconKey
        val tempFile = File.createTempFile("timer_icon_test_", ".json")
        try {
            val now = 1_750_000_000_000L
            val store = ActiveTimerSessionStore(tempFile)
            store.save(
                PersistedTimerSession(
                    routine = routine,
                    currentSegmentIndex = 0,
                    currentSegmentActiveItemCount = 1,
                    totalMillisInSegment = 180_000L,
                    segmentEndEpochMillis = now + 180_000L,
                    pausedRemainingMillis = 0L,
                    pausedOvertimeMillis = 0L,
                    isRunning = true,
                    isMuted = false,
                    routineStartEpochMillis = now,
                    pauseStartedEpochMillis = null,
                    totalPausedMillis = 0L,
                    effectiveTargetEpochMillis = null,
                    completedSegmentIds = emptySet(),
                    savedProgressBySegmentId = emptyMap(),
                    segmentOvertimeMillisById = emptyMap(),
                    warningPlayedSegmentId = null,
                    overtimeChimePlayedSegmentId = null,
                    priorTreeOnTime = 0,
                    priorTreeTotal = 0,
                    sessionOwnerId = "user_1",
                    isCloudMode = false,
                    savedAtEpochMillis = now
                )
            )
            val restored = store.load(now + 1000L)
            assertEquals("sketch_drw_paint", restored?.routine?.iconKey)
        } finally {
            tempFile.delete()
        }
    }
}

private class InMemoryRoutineStore : RoutineStore {
    val routinesFlow = MutableStateFlow<List<Routine>>(emptyList())
    val childrenFlow = MutableStateFlow(listOf(ChildProfile.defaultChild()))
    val iconsFlow = MutableStateFlow<List<CustomSketchIcon>>(emptyList())
    var lastCreatedRoutine: Routine? = null
    var lastUpdatedRoutine: Routine? = null

    override fun observeChildren(userId: String): Flow<List<ChildProfile>> = childrenFlow
    override fun observeRoutines(userId: String): Flow<List<Routine>> = routinesFlow
    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = iconsFlow

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun createChild(userId: String, child: ChildProfile): Result<String> = Result.success("c1")
    override suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit> = Result.success(Unit)
    override suspend fun deleteChild(userId: String, childId: String): Result<Unit> = Result.success(Unit)

    override suspend fun createRoutine(userId: String, routine: Routine): Result<String> {
        val withId = routine.copy(id = routine.id.ifBlank { "r_${routinesFlow.value.size + 1}" })
        lastCreatedRoutine = withId
        routinesFlow.value = routinesFlow.value + withId
        return Result.success(withId.id)
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        lastUpdatedRoutine = routine
        routinesFlow.value = routinesFlow.value.map { if (it.id == routine.id) routine else it }
        return Result.success(Unit)
    }

    override suspend fun updateRoutineOrder(userId: String, orderedRoutines: List<Routine>): Result<Unit> =
        Result.success(Unit)

    override suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean,
        childId: String?
    ): Result<Unit> = Result.success(Unit)

    override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomIcon(userId: String, icon: CustomSketchIcon): Result<CustomSketchIcon> =
        Result.success(icon)
    override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> = Result.success(Unit)
    override suspend fun exportBackupJson(userId: String): Result<String> = Result.success("{}")
    override suspend fun importBackupJson(userId: String, json: String): Result<Int> = Result.success(0)
}
