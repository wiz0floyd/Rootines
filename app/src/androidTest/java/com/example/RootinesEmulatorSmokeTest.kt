package com.example

import android.Manifest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * End-to-end automated UI smoke tests running on a real Android 16 (API 36) emulator
 * across standard (Pixel 6) and compact 360dp (Small Phone) device profiles.
 */
@RunWith(AndroidJUnit4::class)
class RootinesEmulatorSmokeTest {

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: RuleChain = RuleChain
        .outerRule(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(RootinesTestStateRule())
        .around(composeRule)

    private fun hasTestTagPrefix(prefix: String): SemanticsMatcher =
        SemanticsMatcher("TestTag starts with '$prefix'") { node ->
            val tag = node.config.getOrElse(SemanticsProperties.TestTag) { "" }
            tag.startsWith(prefix)
        }

    private fun enterLocalMode() {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithTag("skip_sign_in_button")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("skip_sign_in_button")
            .performScrollTo()
            .performTestClick()

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithTag("growing_tree_hero_card")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun skipSignIn_loadsHomeWithDefaultRoutinesAndAccessibleTargets() {
        enterLocalMode()

        composeRule.onNodeWithTag("growing_tree_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("routine_home_list").assertIsDisplayed()

        // Verify key controls meet WCAG 2.5.8 minimum 48dp touch targets on real rendering
        composeRule.onNodeWithTag("new_routine_fab")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("toggle_theme_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Verify both default routines are loaded in the home list
        composeRule.onNodeWithTag("routine_home_list")
            .performScrollToNode(hasText("Morning Preschool"))
        composeRule.onNodeWithText("Morning Preschool").assertIsDisplayed()

        composeRule.onNodeWithTag("routine_home_list")
            .performScrollToNode(hasText("Bedtime Routine"))
        composeRule.onNodeWithText("Bedtime Routine").assertIsDisplayed()
    }

    @Test
    fun createNewRoutine_savesAndDisplaysOnHome() {
        enterLocalMode()

        composeRule.onNodeWithTag("new_routine_fab").performTestClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("routine_title_input")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag("routine_title_input")
            .performTextInput("After School Snack")
        Espresso.closeSoftKeyboard()

        composeRule.onNodeWithTag("save_routine_button").performTestClick()

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("routine_home_list")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("routine_home_list")
            .performScrollToNode(hasText("After School Snack"))
        composeRule.onNodeWithText("After School Snack").assertIsDisplayed()
    }

    @Test
    fun startRoutine_rendersActiveTimerAndExitsCleanly() {
        enterLocalMode()

        // Scroll past the first routine card so its Start button sits well above the floating bottom FABs
        // even on compact 360dp x 640dp screens.
        composeRule.onNodeWithTag("routine_home_list")
            .performScrollToNode(hasText("Bedtime Routine"))
        val startButtonMatcher = hasTestTagPrefix("start_routine_")
        composeRule.onAllNodes(startButtonMatcher)
            .onFirst()
            .performTestClick()

        // Depending on time of day, Morning Preschool may present the Start Goal sheet first.
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("start_no_deadline").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("giant_activity_card").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeRule.onAllNodesWithTag("start_no_deadline").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("start_no_deadline")
                .performScrollTo()
                .performTestClick()
        }

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("giant_activity_card")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("giant_activity_card").assertIsDisplayed()
        composeRule.onNodeWithTag("timer_countdown_digits").assertIsDisplayed()
        composeRule.onNodeWithTag("all_done_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        // Pause, then exit back to Home cleanly
        composeRule.onNodeWithTag("pause_resume_button").performTestClick()
        composeRule.onNodeWithTag("timer_exit_button").performTestClick()

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("confirm_exit_timer_button")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_exit_timer_button").performTestClick()

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("routine_home_list")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("routine_home_list").assertIsDisplayed()
    }

    @Test
    fun openTreeSheet_launchesParentGateWithAccessibleTargets() {
        enterLocalMode()

        composeRule.onNodeWithTag("growing_tree_hero_card").performTestClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("tree_sheet_open_parents_button")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag("tree_sheet_open_parents_button")
            .performScrollTo()
            .performTestClick()

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag("parent_gate_sheet")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("parent_gate_question").assertIsDisplayed()

        // Verify all 4 answer options satisfy WCAG 2.5.8 >= 48dp targets
        for (idx in 0..3) {
            composeRule.onNodeWithTag("parent_gate_option_$idx")
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }

        composeRule.onNodeWithTag("parent_gate_cancel_button")
            .performScrollTo()
            .performTestClick()

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodes(hasTestTag("parent_gate_sheet"))
                .fetchSemanticsNodes()
                .isEmpty()
        }
    }
}
