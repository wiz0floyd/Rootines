package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.DefaultRoutines
import com.example.domain.TreeGrowthEngine
import com.example.ui.ActiveTimerScreen
import com.example.ui.RoutineEditorScreen
import com.example.ui.RoutineHomeScreen
import com.example.ui.theme.RootinesTheme
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.RoutineEditorState
import com.example.viewmodel.UiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class RoutineIconSlotUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ac1_1_and_ac1_2_homeRoutineCardShowsHeroRoutineIconAndDropsIndividualStepIcons() {
        val morning = DefaultRoutines.morningPreschool("user_1").copy(id = "r_morning")

        composeRule.setContent {
            RootinesTheme {
                RoutineHomeScreen(
                    routinesState = UiState.Success(listOf(morning)),
                    treeState = TreeGrowthEngine.evaluate(0, 0),
                    currentUserId = "user_1",
                    customIconsByKey = emptyMap(),
                    isCloudMode = false,
                    userEmail = null,
                    isDarkTheme = false,
                    actionMessage = null,
                    onClearMessage = {},
                    onShowMessage = {},
                    onToggleTheme = {},
                    onExportBackupJson = { Result.success("{}") },
                    onImportBackupJson = {},
                    onSignedInFromLocal = {},
                    onSignOut = {},
                    onStartRoutine = { _, _ -> },
                    onEditRoutine = {},
                    onDuplicateRoutine = {},
                    onMoveRoutine = { _, _ -> },
                    onCommitRoutineOrder = {},
                    onCreateRoutine = {},
                    onCreateOneTimeTemplate = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        // AC1.1: Dedicated hero routine icon slot exists and is displayed beside title
        composeRule.onNodeWithTag("routine_card_r_morning").performScrollTo()
        composeRule.onNodeWithTag("routine_icon_slot_r_morning").assertIsDisplayed()
        composeRule.onNodeWithText("Morning Preschool").assertIsDisplayed()

        // AC1.2: Compact step count pill is shown, and individual step icons are dropped from card
        composeRule.onNodeWithText("7 steps").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Potty").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Brush Teeth").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Get Dressed").assertCountEquals(0)
    }

    @Test
    fun ac3_1_and_ac3_2_editorShowsTappableRoutineIconSlotAndOpensFullPicker() {
        val bedtime = DefaultRoutines.bedtimeRoutine("user_1").copy(id = "r_bed")

        composeRule.setContent {
            RootinesTheme {
                var selectedIcon by remember { mutableStateOf("sleep") }
                RoutineEditorScreen(
                    state = RoutineEditorState(
                        editingRoutineId = bedtime.id,
                        title = bedtime.title,
                        iconKey = selectedIcon,
                        themeKey = bedtime.themeKey,
                        segments = bedtime.segments
                    ),
                    customIcons = emptyList(),
                    customIconsByKey = emptyMap(),
                    onBack = {},
                    onTitleChange = {},
                    onIconChange = { selectedIcon = it },
                    onThemeChange = {},
                    onOneTimeChange = {},
                    onTargetTimeEnabledChange = {},
                    onTargetTimeChange = { _, _ -> },
                    onMoveSegment = { _, _ -> },
                    onDuplicateSegment = {},
                    onDeleteSegment = {},
                    onUpsertSegment = { _, _ -> },
                    onSaveCustomIcon = { _, _, _ -> },
                    onDeleteCustomIcon = {},
                    onPreviewChime = {},
                    onSave = {},
                    onStartOneTimeNow = {},
                    onDeleteRoutine = null
                )
            }
        }
        composeRule.waitForIdle()

        // AC3.1: Tappable routine icon slot sits in editor header
        composeRule.onNodeWithTag("routine_editor_icon_slot").assertIsDisplayed()
        composeRule.onNodeWithTag("routine_editor_icon_slot").performClick()
        composeRule.waitForIdle()

        // AC3.2: Routine Icon Picker opens with Emoji, Draw pad, and My Icons controls
        composeRule.onNodeWithTag("routine_icon_picker_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_emoji_icons").assertIsDisplayed()
        composeRule.onNodeWithTag("open_sketchpad_button").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_my_drawings").assertIsDisplayed()
    }

    @Test
    fun ac4_1_activeTimerShowsRoutineIconInHeaderWhileKeepingStepIcons() {
        val morning = DefaultRoutines.morningPreschool("user_1").copy(id = "r_morning")

        composeRule.setContent {
            RootinesTheme {
                ActiveTimerScreen(
                    state = ActiveTimerUiState(
                        routine = morning,
                        currentSegmentIndex = 0,
                        remainingMillisInSegment = 120_000L,
                        totalMillisInSegment = 180_000L,
                        isRunning = true
                    ),
                    customIcons = emptyList(),
                    customIconsByKey = emptyMap(),
                    onMarkStepDone = {},
                    onSwitchToSegment = {},
                    onMarkSegmentDoneEarly = {},
                    onUndoCompletedSegment = {},
                    onTogglePause = {},
                    onAddOneMinute = {},
                    onPreviousStep = {},
                    onToggleMute = {},
                    onUpdateSegmentAppearance = { _, _, _, _ -> },
                    onSaveCustomIcon = { _, _, _ -> },
                    onDeleteCustomIcon = {},
                    onKeepOneTimeAsDaily = {},
                    onExitRoutine = {}
                )
            }
        }
        composeRule.waitForIdle()

        // AC4.1: Top bar displays routine icon slot next to title, and active step keeps its own icon
        composeRule.onNodeWithTag("timer_routine_icon_slot").assertIsDisplayed()
        composeRule.onNode(hasTestTag("giant_activity_card")).assertIsDisplayed()
        composeRule.onAllNodes(hasContentDescription("Potty"))
            .fetchSemanticsNodes()
            .let { nodes -> assert(nodes.isNotEmpty()) { "Expected active step icon 'Potty' to remain visible in timer" } }
    }
}
