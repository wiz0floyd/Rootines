package com.example

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.ChildProfile
import com.example.data.DefaultRoutines
import com.example.domain.ParentGateChallenge
import com.example.domain.StarAdjustmentCodec
import com.example.domain.StarAdjustmentEntry
import com.example.domain.StarAdjustmentReason
import com.example.domain.TreeGrowthEngine
import com.example.ui.ActiveTimerScreen
import com.example.ui.ParentGateSheetContent
import com.example.ui.ParentsCornerScreen
import com.example.ui.RoutineHomeScreen
import com.example.ui.TreeGardenProgressSheet
import com.example.ui.theme.AppTapDebouncer
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.LocalTapDebouncer
import com.example.ui.theme.RootinesTheme
import com.example.ui.theme.TapDebouncer
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.UiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose Robolectric UI + WCAG 2.1 AA tests for:
 * - AC-PC1: Parents entry exclusively inside TreeGardenProgressSheet (Home stays clean)
 * - AC-PC2: ParentGateSheet math check, wrong answer retry, and >= 48dp targets
 * - AC-PC3, AC-PC4, AC-PC6: ParentsCornerScreen star adjustments, history, merged Role.Switch, shortcuts
 * - AC-PC5: Real-time flexible star Role.Checkbox card on late RoutineCompleteCelebration
 * - AC-PC8: WCAG 2.1 AA touch targets, semantics, and 200% fontScale reflow on 360dp
 * - AC-PC9: AsyncDrawableImage redraws when resId changes (theme / child / stage switch)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class ParentsCornerUiTest {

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
    fun resetDebouncerBefore() {
        AppTapDebouncer.reset()
    }

    @After
    fun resetDebouncerAfter() {
        AppTapDebouncer.reset()
    }

    private fun sampleChildren(): List<ChildProfile> = listOf(
        ChildProfile(
            id = "child_maya",
            name = "Maya",
            avatarIconKey = "star",
            colorKey = "mint",
            sortOrder = 0,
            onTimeCompletions = 5,
            totalCompletions = 6,
            progressRevision = 1L,
            starAdjustmentHistory = listOf(
                StarAdjustmentCodec.encode(
                    StarAdjustmentEntry(
                        timestampEpochMillis = System.currentTimeMillis() - 60_000L,
                        deltaStars = 1,
                        resultingStars = 5,
                        reasonKey = StarAdjustmentReason.OUTSIDE_FACTOR.key,
                        actorName = "Adam"
                    )
                )
            )
        ),
        ChildProfile(
            id = "child_leo",
            name = "Leo",
            avatarIconKey = "rocket",
            colorKey = "sky",
            sortOrder = 1,
            onTimeCompletions = 2,
            totalCompletions = 2
        )
    )

    @Test
    fun acPc1_homeHasNoTopLevelParentsEntry_andTreeProgressSheetProvidesAccessibleParentsEntry() {
        var parentsOpened = false
        val children = sampleChildren()
        val routines = listOf(DefaultRoutines.morningPreschool("u1").copy(id = "r1"))

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    RoutineHomeScreen(
                        routinesState = UiState.Success(routines),
                        treeState = TreeGrowthEngine.evaluate(5, 6),
                        children = children,
                        selectedChild = children.first(),
                        currentUserId = "u1",
                        customIconsByKey = emptyMap(),
                        isCloudMode = false,
                        userEmail = null,
                        isDarkTheme = false,
                        actionMessage = null,
                        onClearMessage = {},
                        onShowMessage = {},
                        onToggleTheme = {},
                        onOpenParentsCorner = { parentsOpened = true },
                        onExportBackupJson = { Result.success("") },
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
        }

        // Home screen must NOT show a top-level Parents card
        composeRule.onNodeWithTag("tree_sheet_open_parents_button").assertDoesNotExist()

        // Tap Growing Tree hero card to open TreeGardenProgressSheet
        composeRule.onNodeWithTag("growing_tree_hero_card").performClick()
        composeRule.onNodeWithTag("tree_sheet_open_parents_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()

        // Gate is enabled by default -> ParentGateSheet appears instead of jumping straight in
        composeRule.onNodeWithTag("parent_gate_sheet").assertIsDisplayed()
        assertFalse(parentsOpened)
    }

    @Test
    fun acPc2_parentGateBlocksWrongAnswerAndUnlocksOnCorrectAnswerWith48dpTargets() {
        var unlocked = false
        val firstChallenge = ParentGateChallenge(
            questionText = "What is 8 + 5?",
            correctAnswer = 13,
            options = listOf(11, 13, 14, 16)
        )
        val secondChallenge = ParentGateChallenge(
            questionText = "What is 7 + 6?",
            correctAnswer = 13,
            options = listOf(10, 12, 13, 15)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    ParentGateSheetContent(
                        initialChallenge = firstChallenge,
                        nextChallenge = { secondChallenge },
                        onUnlocked = { unlocked = true },
                        onCancel = {}
                    )
                }
            }
        }

        // Verify all 4 answer pills are >= 48dp x 48dp
        for (idx in 0 until 4) {
            composeRule.onNodeWithTag("parent_gate_option_$idx")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
        }

        // Tap wrong answer (11) -> stays locked, shows error, and regenerates fresh challenge
        composeRule.onNodeWithText("11").performClick()
        assertFalse(unlocked)
        composeRule.onNodeWithTag("parent_gate_error_text").assertIsDisplayed()
        composeRule.onNodeWithText("What is 7 + 6?").assertIsDisplayed()

        // Tap correct answer on the regenerated challenge -> unlocks!
        composeRule.onNodeWithText("13").performClick()
        assertTrue(unlocked)
    }

    @Test
    fun acPc3_acPc4_acPc6_acPc8_parentsCornerAdjustsStarsShowsHistoryAndMeetsWcagAt200FontScale() {
        val children = sampleChildren()
        var savedChildId: String? = null
        var savedOnTime = -1
        var savedTotal = -1
        var savedReason: String? = null
        var gateToggledTo: Boolean? = null
        var openedNotif = false
        var openedSync = false
        var openedDiag = false
        var openedChildProfiles = false

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            var requireGate by remember { mutableStateOf(true) }
            CompositionLocalProvider(
                LocalTapDebouncer provides instantDebouncer(),
                LocalDensity provides Density(baseDensity.density, fontScale = 2.0f)
            ) {
                RootinesTheme(darkTheme = true) {
                    ParentsCornerScreen(
                        children = children,
                        initialChildId = "child_maya",
                        customIconsByKey = emptyMap(),
                        requireParentGate = requireGate,
                        onBack = {},
                        onSaveStarAdjustment = { cid, onTime, total, reason ->
                            savedChildId = cid
                            savedOnTime = onTime
                            savedTotal = total
                            savedReason = reason
                        },
                        onToggleRequireParentGate = { next ->
                            requireGate = next
                            gateToggledTo = next
                        },
                        onOpenChildProfiles = { openedChildProfiles = true },
                        onOpenNotificationSettings = { openedNotif = true },
                        onOpenSyncAndBackup = { openedSync = true },
                        onOpenSyncDiagnostics = { openedDiag = true }
                    )
                }
            }
        }

        // Verify back button and steppers meet >= 48dp touch targets even at fontScale = 2.0f
        composeRule.onNodeWithTag("parents_back_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("parents_star_minus_button")
            .performScrollTo()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("parents_star_plus_button")
            .performScrollTo()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        // Live preview shows level up to Leafy Tree (5 -> 6 stars)
        composeRule.onNodeWithTag("parents_star_delta_badge").assertIsDisplayed()

        // Select reason chip & save
        composeRule.onNodeWithTag("parents_reason_${StarAdjustmentReason.OUTSIDE_FACTOR.key}")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithTag("parents_save_adjustment_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals("child_maya", savedChildId)
        assertEquals(6, savedOnTime)
        assertEquals(6, savedTotal)
        assertEquals(StarAdjustmentReason.OUTSIDE_FACTOR.key, savedReason)

        // History entry rendered
        composeRule.onNodeWithTag("parents_recent_adjustments_card")
            .performScrollTo()
            .assertIsDisplayed()

        // Parent Gate row uses merged Role.Switch semantics and >= 48dp height
        composeRule.onNodeWithTag("parents_require_gate_switch_row")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .performClick()
        assertEquals(false, gateToggledTo)

        // Admin shortcuts work and meet >= 48dp
        composeRule.onNodeWithTag("parents_tool_children").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithTag("parents_tool_notifications").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithTag("parents_tool_sync").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithTag("parents_tool_diagnostics").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()

        assertTrue(openedChildProfiles)
        assertTrue(openedNotif)
        assertTrue(openedSync)
        assertTrue(openedDiag)
    }

    @Test
    fun acPc5_lateCompletionShowsMergedCheckboxCardAndUpdatesHeadlineAndStarsInRealTime() {
        val routine = DefaultRoutines.morningPreschool("u1").copy(id = "r1")
        val prior = TreeGrowthEngine.evaluate(5, 5)
        val lateAfter = TreeGrowthEngine.evaluate(5, 6)
        val awardedAfter = TreeGrowthEngine.evaluate(6, 6)

        composeRule.setContent {
            var awarded by remember { mutableStateOf(false) }
            val uiState = ActiveTimerUiState(
                childId = "child_maya",
                childName = "Maya",
                routine = routine,
                isFinished = true,
                finishedOnTime = false,
                parentAwardedStarOnCompletion = awarded,
                previousTreeState = prior,
                updatedTreeState = if (awarded) awardedAfter else lateAfter,
                leveledUpTree = awarded
            )
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    ActiveTimerScreen(
                        state = uiState,
                        customIcons = emptyList(),
                        customIconsByKey = emptyMap(),
                        onMinimizeToHome = {},
                        onMarkStepDone = {},
                        onSwitchToSegment = {},
                        onMarkSegmentDoneEarly = {},
                        onUndoCompletedSegment = {},
                        onToggleSkipSegment = {},
                        onAddLiveSegment = {},
                        onReorderLiveSegment = { _, _ -> },
                        onAdjustSegmentDuration = { _, _ -> },
                        onSetSaveChangesChecked = {},
                        onSetParentAwardedStarOnCompletion = { awarded = it },
                        onPreviewChime = {},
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
        }

        // Before checking: late completion copy & unchecked merged Role.Checkbox card
        composeRule.onNodeWithText("All Steps Done!").assertIsDisplayed()
        composeRule.onNodeWithTag("award_flexible_star_card")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .performClick()

        // Immediately after checking: headline and level-up badge update live!
        composeRule.onNodeWithText("Flexible & Focused! Golden Star!").assertIsDisplayed()
        composeRule.onNodeWithText("Tree Grew to Leafy Tree!").assertIsDisplayed()
    }

    @Test
    fun acPc5_onTimeCompletionHidesFlexibleStarCheckbox() {
        val routine = DefaultRoutines.morningPreschool("u1").copy(id = "r1")
        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    ActiveTimerScreen(
                        state = ActiveTimerUiState(
                            childId = "child_maya",
                            childName = "Maya",
                            routine = routine,
                            isFinished = true,
                            finishedOnTime = true,
                            updatedTreeState = TreeGrowthEngine.evaluate(6, 6)
                        ),
                        customIcons = emptyList(),
                        customIconsByKey = emptyMap(),
                        onMinimizeToHome = {},
                        onMarkStepDone = {},
                        onSwitchToSegment = {},
                        onMarkSegmentDoneEarly = {},
                        onUndoCompletedSegment = {},
                        onToggleSkipSegment = {},
                        onAddLiveSegment = {},
                        onReorderLiveSegment = { _, _ -> },
                        onAdjustSegmentDuration = { _, _ -> },
                        onSetSaveChangesChecked = {},
                        onSetParentAwardedStarOnCompletion = {},
                        onPreviewChime = {},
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
        }

        composeRule.onNodeWithTag("award_flexible_star_card").assertDoesNotExist()
    }

    @Test
    fun acPc9_asyncDrawableImageRedrawsWhenResIdChanges() {
        val firstRes = R.drawable.img_tree_sprout_1795998646369
        val secondRes = R.drawable.img_xmas_tree_blooming_1796220470936
        val currentRes = mutableIntStateOf(firstRes)
        var renderedResId: Int? = null

        composeRule.setContent {
            AsyncDrawableImage(
                resId = currentRes.intValue,
                contentDescription = "Tree",
                modifier = Modifier.size(116.dp),
                onBitmapLoadedForTest = { loadedResId -> renderedResId = loadedResId }
            )
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) { renderedResId == firstRes }
        assertEquals(firstRes, renderedResId)

        // Switch resId (simulating Christmas theme toggle or switching children across stages)
        composeRule.runOnUiThread { currentRes.intValue = secondRes }
        composeRule.waitUntil(timeoutMillis = 5_000L) { renderedResId == secondRes }
        assertEquals(secondRes, renderedResId)
    }
}
