package com.example

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.data.ChildProfile
import com.example.data.CustomSketchIcon
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.domain.TreeGrowthEngine
import com.example.ui.LazyColumnDragDropState
import com.example.ui.LiveRoutineEditSheetContent
import com.example.ui.RoutineHomeScreen
import com.example.ui.dragDropContainer
import com.example.ui.dragDropHandle
import com.example.ui.rememberLazyColumnDragDropState
import com.example.ui.theme.AppTapDebouncer
import com.example.ui.theme.LocalTapDebouncer
import com.example.ui.theme.RootinesTheme
import com.example.ui.theme.TapDebouncer
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.RoutineListViewModel
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Red-First TDD regression suite for docs/features/drag-reorder.md (AC-DR1 .. AC-DR8).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class DragReorderRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun instantDebouncer(): TapDebouncer {
        var fakeClock = 0L
        return TapDebouncer {
            fakeClock += 2_000L
            fakeClock
        }
    }

    @Before
    fun setUp() {
        AppTapDebouncer.reset()
    }

    @After
    fun tearDown() {
        AppTapDebouncer.reset()
    }

    private fun sampleRoutine(
        id: String,
        title: String,
        sortOrder: Int,
        oneTime: Boolean = false,
        stepCount: Int = 3
    ): Routine = Routine(
        id = id,
        userId = "u1",
        title = title,
        themeKey = "meadow",
        iconKey = "star",
        sortOrder = sortOrder,
        oneTime = oneTime,
        segments = (1..stepCount).map { idx ->
            RoutineSegment(
                segmentId = "${id}_s$idx",
                title = "Step $idx",
                iconKey = "brush_teeth",
                durationSeconds = 120
            )
        }
    )

    private fun sampleLiveSegments(): List<RoutineSegment> = listOf(
        RoutineSegment(segmentId = "seg_1", title = "Wake Up", iconKey = "sun", durationSeconds = 120),
        RoutineSegment(segmentId = "seg_2", title = "Brush Teeth", iconKey = "brush_teeth", durationSeconds = 180),
        RoutineSegment(segmentId = "seg_3", title = "Get Dressed", iconKey = "shirt", durationSeconds = 240),
        RoutineSegment(segmentId = "seg_4", title = "Breakfast", iconKey = "breakfast", durationSeconds = 300),
        RoutineSegment(segmentId = "seg_5", title = "Shoes On", iconKey = "shoes", durationSeconds = 120)
    )

    @Test
    fun acDr1_acDr3_rapidDragAcrossUnequalHeightsDoesNotJumpOrOscillate() {
        val items = mutableStateListOf(
            "a" to 80.dp,
            "b" to 220.dp,
            "c" to 90.dp,
            "d" to 160.dp
        )
        val moves = mutableListOf<Pair<Int, Int>>()
        var dragEndCount = 0
        lateinit var dragState: LazyColumnDragDropState

        composeRule.setContent {
            val listState = rememberLazyListState()
            dragState = rememberLazyColumnDragDropState(
                listState = listState,
                keys = items.map { it.first },
                onMove = { from, to ->
                    moves += from to to
                    val moved = items.removeAt(from)
                    items.add(to, moved)
                },
                onDragEnd = { dragEndCount++ }
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("test_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(items, key = { _, pair -> pair.first }) { _, (key, heightDp) ->
                    val isDragging = dragState.draggingKey == key
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heightDp)
                            .graphicsLayer {
                                translationY = if (isDragging) dragState.draggingOffsetY else 0f
                            }
                            .testTag("item_$key")
                    ) {
                        Text(key)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val initialInfo = dragState.listState.layoutInfo.visibleItemsInfo.first { it.key == "a" }
        val bInfo = dragState.listState.layoutInfo.visibleItemsInfo.first { it.key == "b" }
        val startOffset = initialInfo.offset.toFloat()

        // Drag short item "a" (80dp) downward past tall item "b" (220dp)
        val deltaToCrossB = (bInfo.offset + bInfo.size * 0.60f) - (initialInfo.offset + initialInfo.size / 2f)
        val expectedVisualTopAfterDrag = startOffset + deltaToCrossB

        composeRule.runOnIdle {
            dragState.startDrag("a")
            val swapped = dragState.dragBy(deltaToCrossB)
            assertTrue("Expected swap when dragging past item b midpoint", swapped)
            // Simulate rapid high-frequency touch events arriving BEFORE Compose relayout completes:
            repeat(5) {
                dragState.dragBy(1f)
                dragState.dragBy(-1f)
            }
        }

        // AC-DR3: No duplicate or reverse-oscillation swap before relayout
        assertEquals("Should only perform a single swap before relayout", listOf(0 to 1), moves)

        composeRule.waitForIdle()

        // AC-DR1: After unequal-height swap, visual top (newOffset + draggingOffsetY) must equal expectedVisualTopAfterDrag with zero jump
        val afterInfo = dragState.listState.layoutInfo.visibleItemsInfo.first { it.key == "a" }
        val actualVisualTop = afterInfo.offset.toFloat() + dragState.draggingOffsetY
        assertTrue(
            "Dragged card jumped on unequal-height swap! expected visualTop=$expectedVisualTopAfterDrag, actual=$actualVisualTop (offset=${afterInfo.offset}, draggingOffsetY=${dragState.draggingOffsetY})",
            abs(actualVisualTop - expectedVisualTopAfterDrag) <= 4f
        )

        // AC-DR2: First visible item "b" must remain visible at the top (not scrolled off-screen!)
        val bAfter = dragState.listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "b" }
        assertNotNull("Swapped-in top item 'b' must remain visible at top of viewport", bAfter)
        assertTrue("Swapped-in top item 'b' should sit near top (offset=${bAfter!!.offset})", bAfter.offset >= -4)

        composeRule.runOnIdle { dragState.endDrag() }
        composeRule.waitForIdle()
        assertNull(dragState.draggingKey)
        assertEquals(1, dragEndCount)
    }

    @Test
    fun acDr4_boundedAutoScroll_doesNotScrollPastDraggableBoundsIntoHeaderOrFooter() {
        val items = mutableStateListOf("d1", "d2", "d3")
        lateinit var dragState: LazyColumnDragDropState

        composeRule.setContent {
            val listState = rememberLazyListState()
            dragState = rememberLazyColumnDragDropState(
                listState = listState,
                keys = items.toList(),
                onMove = { from, to ->
                    val moved = items.removeAt(from)
                    items.add(to, moved)
                }
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .testTag("bounded_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "header_hero") {
                    Box(modifier = Modifier.fillMaxWidth().height(360.dp).testTag("header_hero")) {
                        Text("Hero Header")
                    }
                }
                itemsIndexed(items, key = { _, key -> key }) { _, key ->
                    Box(modifier = Modifier.fillMaxWidth().height(110.dp).testTag("card_$key")) {
                        Text(key)
                    }
                }
                item(key = "footer_onetime") {
                    Box(modifier = Modifier.fillMaxWidth().height(360.dp).testTag("footer_onetime")) {
                        Text("One-Time Footer")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Scroll directly so the first draggable item ("d1" at lazy index 1) sits at the top of the viewport
        composeRule.runOnIdle {
            dragState.listState.requestScrollToItem(1, 0)
        }
        composeRule.waitForIdle()
        assertEquals(1, dragState.listState.firstVisibleItemIndex)

        // Drag first draggable item "d1" upward into the top edge zone and hold
        composeRule.runOnIdle {
            dragState.startDrag("d1")
            dragState.dragBy(-80f)
        }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()

        // AC-DR4: Must NOT auto-scroll up into header_hero and must keep d1 mounted/visible
        val d1Visible = dragState.listState.layoutInfo.visibleItemsInfo.any { it.key == "d1" }
        assertTrue("First draggable item 'd1' disappeared after holding near top edge!", d1Visible)
        assertEquals(
            "List auto-scrolled upward into non-draggable header_hero!",
            1,
            dragState.listState.firstVisibleItemIndex
        )
        composeRule.runOnIdle { dragState.endDrag() }
        composeRule.waitForIdle()

        // Now scroll so last draggable item "d3" is near the bottom, and drag it down into the bottom edge zone
        composeRule.runOnIdle {
            dragState.listState.requestScrollToItem(2, 0)
        }
        composeRule.waitForIdle()

        val indexBeforeBottomHold = dragState.listState.firstVisibleItemIndex
        val offsetBeforeBottomHold = dragState.listState.firstVisibleItemScrollOffset
        composeRule.runOnIdle {
            dragState.startDrag("d3")
            dragState.dragBy(120f)
        }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()

        val d3Visible = dragState.listState.layoutInfo.visibleItemsInfo.any { it.key == "d3" }
        assertTrue("Last draggable item 'd3' disappeared after holding near bottom edge!", d3Visible)
        assertEquals(
            "List auto-scrolled downward past last draggable item into footer!",
            indexBeforeBottomHold,
            dragState.listState.firstVisibleItemIndex
        )
        assertEquals(
            "List scroll offset moved past last draggable item into footer!",
            offsetBeforeBottomHold,
            dragState.listState.firstVisibleItemScrollOffset
        )
        composeRule.runOnIdle { dragState.endDrag() }
        composeRule.waitForIdle()
    }

    @Test
    fun acDr4_acDr5_longListAutoScrollAndCancel_neverDisappearsOrGetsStuck() {
        val items = mutableStateListOf(*(1..10).map { "item_$it" }.toTypedArray())
        var endCount = 0
        lateinit var dragState: LazyColumnDragDropState

        composeRule.setContent {
            val listState = rememberLazyListState()
            dragState = rememberLazyColumnDragDropState(
                listState = listState,
                keys = items.toList(),
                onMove = { from, to ->
                    val moved = items.removeAt(from)
                    items.add(to, moved)
                },
                onDragEnd = { endCount++ }
            )
            LazyColumn(
                state = listState,
                userScrollEnabled = dragState.draggingKey == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .dragDropContainer(dragState)
                    .testTag("long_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(items, key = { _, key -> key }) { _, key ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .graphicsLayer {
                                translationY = dragState.itemOffsetY(key)
                            }
                            .dragDropHandle(dragState, key)
                            .testTag("long_card_$key")
                    ) {
                        Text(key)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Drag item_1 down near bottom edge across real frames, hold for auto-scroll, then cancel gesture
        val longListNode = composeRule.onNodeWithTag("long_list")
        composeRule.onNodeWithTag("long_card_item_1").performTouchInput {
            down(center)
        }
        repeat(18) {
            longListNode.performTouchInput {
                moveBy(Offset(0f, 18.dp.toPx()))
            }
            composeRule.mainClock.advanceTimeBy(16L)
        }
        // Hold finger near bottom edge across ~600ms of real animation frames to exercise auto-scroll
        composeRule.mainClock.advanceTimeBy(600L)
        // Confirm item_1 stayed mounted/visible throughout auto-scroll before release
        assertTrue(
            "Dragged item_1 disappeared off-screen during active auto-scroll!",
            dragState.listState.layoutInfo.visibleItemsInfo.any { it.key == "item_1" }
        )
        longListNode.performTouchInput {
            cancel()
        }
        composeRule.waitForIdle()

        // AC-DR5: Cancel must cleanly terminate drag state (never stuck) and commit once
        assertNull("draggingKey must reset to null on gesture cancel", dragState.draggingKey)
        assertEquals(0f, dragState.draggingOffsetY, 0.01f)
        assertEquals(1, endCount)
        assertTrue(
            "Expected item_1 to advance past index 3 during drag+auto-scroll, got index=${items.indexOf("item_1")} ($items)",
            items.indexOf("item_1") >= 3
        )
        // Item must still be visible (never disappeared off-screen during auto-scroll)
        assertTrue(
            "Dragged item_1 must remain visible in viewport after auto-scroll",
            dragState.listState.layoutInfo.visibleItemsInfo.any { it.key == "item_1" }
        )
    }

    @Test
    fun acDr2_acDr6_liveRoutineEditSheet_dragTopStepDownReordersCleanlyAndKeepsTopRowVisible() {
        var currentRoutine by mutableStateOf(
            Routine(
                id = "r_live",
                userId = "u1",
                title = "Morning",
                segments = sampleLiveSegments()
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    LiveRoutineEditSheetContent(
                        state = ActiveTimerUiState(
                            routine = currentRoutine,
                            currentSegmentIndex = 1,
                            completedSegmentIds = setOf("seg_1"), // short row (1 line) vs tall row (2 lines)
                            totalMillisInSegment = 180_000L,
                            remainingMillisInSegment = 120_000L,
                            isRunning = true
                        ),
                        customIconsByKey = emptyMap(),
                        onMoveSegment = { from, to ->
                            val mutable = currentRoutine.segments.toMutableList()
                            val moved = mutable.removeAt(from)
                            mutable.add(to, moved)
                            currentRoutine = currentRoutine.copy(segments = mutable)
                        },
                        onToggleSkipSegment = {},
                        onAdjustSegmentDuration = { _, _ -> },
                        onAddStepClick = {},
                        onDone = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Verify WCAG 48dp handle target on Live Edit
        composeRule.onNodeWithTag("live_drag_handle_seg_1")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Drag top step (seg_1, completed short row) down past seg_2 (current tall row)
        composeRule.onNodeWithTag("live_drag_handle_seg_1").performTouchInput {
            down(center)
            val steps = 12
            val stepDy = 14.dp.toPx()
            repeat(steps) {
                moveBy(Offset(0f, stepDy), delayMillis = 16L)
            }
            up()
        }
        composeRule.waitForIdle()

        val orderedIds = currentRoutine.segments.map { it.segmentId }
        assertEquals(
            "Expected seg_1 to move below seg_2 cleanly",
            listOf("seg_2", "seg_1", "seg_3", "seg_4", "seg_5"),
            orderedIds
        )

        // Both seg_2 (now first) and seg_1 (now second) must remain visible with seg_2 above seg_1
        composeRule.onNodeWithTag("live_edit_row_seg_2").assertIsDisplayed()
        composeRule.onNodeWithTag("live_edit_row_seg_1").assertIsDisplayed()
        val seg2Top = composeRule.onNodeWithTag("live_edit_row_seg_2").getUnclippedBoundsInRoot().top
        val seg1Top = composeRule.onNodeWithTag("live_edit_row_seg_1").getUnclippedBoundsInRoot().top
        assertTrue(
            "Expected seg_2 ($seg2Top) to be rendered above seg_1 ($seg1Top) after swap",
            seg2Top < seg1Top
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun acDr6_liveRoutineEditInsideModalBottomSheet_dragDownDoesNotDismissSheet() {
        var currentRoutine by mutableStateOf(
            Routine(
                id = "r_sheet",
                userId = "u1",
                title = "Bedtime",
                segments = sampleLiveSegments()
            )
        )
        var dismissed by mutableStateOf(false)

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    ModalBottomSheet(
                        onDismissRequest = { dismissed = true },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    ) {
                        LiveRoutineEditSheetContent(
                            state = ActiveTimerUiState(
                                routine = currentRoutine,
                                currentSegmentIndex = 0,
                                totalMillisInSegment = 120_000L,
                                remainingMillisInSegment = 90_000L,
                                isRunning = true
                            ),
                            customIconsByKey = emptyMap(),
                            onMoveSegment = { from, to ->
                                val mutable = currentRoutine.segments.toMutableList()
                                val moved = mutable.removeAt(from)
                                mutable.add(to, moved)
                                currentRoutine = currentRoutine.copy(segments = mutable)
                            },
                            onToggleSkipSegment = {},
                            onAdjustSegmentDuration = { _, _ -> },
                            onAddStepClick = {},
                            onDone = { dismissed = true }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("live_drag_handle_seg_1").performTouchInput {
            down(center)
            repeat(12) {
                moveBy(Offset(0f, 14.dp.toPx()), delayMillis = 16L)
            }
            up()
        }
        composeRule.waitForIdle()

        assertFalse("Dragging a step downward must not dismiss the ModalBottomSheet", dismissed)
        assertEquals(
            "seg_2",
            currentRoutine.segments.first().segmentId
        )
    }

    @Test
    fun acDr6_acDr8_homeScreen_wcagHandleSizeAndSmoothDragReorderAfterScroll() {
        val routines = mutableStateListOf(
            sampleRoutine("r1", "Morning Routine", 0),
            sampleRoutine("r2", "After School", 1),
            sampleRoutine("r3", "Bedtime Routine", 2),
            sampleRoutine("r4", "Weekend Cleanup", 3),
            sampleRoutine("ot1", "Bake Cookies", 4, oneTime = true)
        )
        var commitCount by mutableIntStateOf(0)

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    val defaultChild = ChildProfile.defaultChild()
                    RoutineHomeScreen(
                        routinesState = UiState.Success(routines.toList()),
                        treeState = TreeGrowthEngine.evaluate(3, 4),
                        children = listOf(defaultChild),
                        selectedChild = defaultChild,
                        currentUserId = "u1",
                        customIconsByKey = emptyMap(),
                        isCloudMode = false,
                        activeTimerState = ActiveTimerUiState(),
                        userEmail = null,
                        isDarkTheme = false,
                        isChristmasTheme = false,
                        actionMessage = null,
                        onClearMessage = {},
                        onShowMessage = {},
                        onToggleTheme = {},
                        onToggleChristmasTheme = {},
                        onExportBackupJson = { Result.success("{}") },
                        onImportBackupJson = {},
                        onSignedInFromLocal = {},
                        onSignOut = {},
                        onStartRoutine = { _, _ -> },
                        onEditRoutine = {},
                        onDuplicateRoutine = {},
                        onMoveRoutine = { from, to ->
                            val daily = routines.filter { !it.oneTime }.toMutableList()
                            val oneTime = routines.filter { it.oneTime }
                            val moved = daily.removeAt(from)
                            daily.add(to, moved)
                            routines.clear()
                            routines.addAll(daily + oneTime)
                        },
                        onCommitRoutineOrder = { commitCount++ },
                        onCreateRoutine = {},
                        onCreateOneTimeTemplate = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Scroll to the first daily routine card so it sits near the top of the viewport
        composeRule.onNodeWithTag("routine_card_r2").performScrollToNodeSafeOrScroll()
        composeRule.waitForIdle()

        // AC-DR8: Home screen drag handle must be >= 48dp x 48dp
        composeRule.onNodeWithTag("drag_routine_r1")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Drag r1 downward past r2 and release
        composeRule.onNodeWithTag("drag_routine_r1").performTouchInput {
            down(center)
            repeat(18) {
                moveBy(Offset(0f, 16.dp.toPx()), delayMillis = 16L)
            }
            up()
        }
        composeRule.waitForIdle()

        val dailyIds = routines.filter { !it.oneTime }.map { it.id }
        assertEquals(
            "Expected r1 to reorder below r2 on Home screen",
            listOf("r2", "r1", "r3", "r4"),
            dailyIds
        )
        assertEquals("Expected commitRoutineOrder to be called once on release", 1, commitCount)
        composeRule.onNodeWithTag("routine_card_r2").assertIsDisplayed()
        composeRule.onNodeWithTag("routine_card_r1").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performScrollToNodeSafeOrScroll() {
        // Scroll via the parent LazyColumn semantics action
        try {
            composeRule.onNodeWithTag("routine_home_list")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("routine_card_r2"))
        } catch (_: AssertionError) {
            // Fallback before testTag is added on Home LazyColumn: swipe upward on root
            composeRule.onNodeWithTag("open_drawing_space_button").performTouchInput {
                down(center)
                moveBy(Offset(0f, -380.dp.toPx()), delayMillis = 100L)
                up()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun acDr7_routineListViewModel_backToBackMovesAndCommitPersistLatestOrder() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val store = RecordingOrderRoutineStore(
                initialRoutines = listOf(
                    sampleRoutine("r1", "First", 0),
                    sampleRoutine("r2", "Second", 1),
                    sampleRoutine("r3", "Third", 2)
                )
            )
            val vm = RoutineListViewModel(store, "u1")
            val collectorJob = backgroundScope.launch { vm.routinesState.collect() }
            advanceUntilIdle()

            // Fire two moves AND commit synchronously BEFORE combine(rawRoutinesFlow, _pendingOrderIds) re-emits!
            vm.moveRoutineLocally(0, 1) // [r2, r1, r3]
            vm.moveRoutineLocally(1, 2) // [r2, r3, r1]
            vm.commitRoutineOrder()
            advanceUntilIdle()

            assertEquals(
                "Persisted order must reflect all consecutive moves in sequence",
                listOf("r2", "r3", "r1"),
                store.lastCommittedOrderIds
            )
            collectorJob.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private class RecordingOrderRoutineStore(
    initialRoutines: List<Routine>
) : RoutineStore {
    val routinesFlow = MutableStateFlow(initialRoutines)
    val childrenFlow = MutableStateFlow(listOf(ChildProfile.defaultChild()))
    val iconsFlow = MutableStateFlow<List<CustomSketchIcon>>(emptyList())
    var lastCommittedOrderIds: List<String>? = null

    override fun observeChildren(userId: String): Flow<List<ChildProfile>> = childrenFlow
    override fun observeRoutines(userId: String): Flow<List<Routine>> = routinesFlow
    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = iconsFlow
    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> = Result.success(Unit)
    override suspend fun createChild(userId: String, child: ChildProfile): Result<String> = Result.success("c1")
    override suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit> = Result.success(Unit)
    override suspend fun deleteChild(userId: String, childId: String): Result<Unit> = Result.success(Unit)
    override suspend fun createRoutine(userId: String, routine: Routine): Result<String> = Result.success("r_new")
    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> = Result.success(Unit)

    override suspend fun updateRoutineOrder(userId: String, orderedRoutines: List<Routine>): Result<Unit> {
        lastCommittedOrderIds = orderedRoutines.map { it.id }
        routinesFlow.value = orderedRoutines.mapIndexed { idx, r -> r.copy(sortOrder = idx) }
        return Result.success(Unit)
    }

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
