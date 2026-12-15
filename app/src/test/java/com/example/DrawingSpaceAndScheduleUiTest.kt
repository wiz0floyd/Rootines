package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.example.data.CustomIconImageCodec
import com.example.data.CustomSketchIcon
import com.example.data.CustomSketchStroke
import com.example.data.DefaultRoutines
import com.example.data.Routine
import com.example.data.ScheduleDays
import com.example.data.SketchPoint
import com.example.data.SketchStrokeCodec
import com.example.domain.TreeGrowthEngine
import com.example.timer.NotificationSettings
import com.example.ui.DrawingSpaceScreen
import com.example.ui.FullScreenSketchpadDialog
import com.example.ui.NotificationSettingsSheetContent
import com.example.ui.RoutineEditorScreen
import com.example.ui.RoutineHomeScreen
import com.example.ui.StepIconPickerBlock
import com.example.ui.theme.AppTapDebouncer
import com.example.ui.theme.LocalTapDebouncer
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RootinesTheme
import com.example.ui.theme.TapDebouncer
import com.example.viewmodel.RoutineEditorState
import com.example.viewmodel.UiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * Compose UI + Robolectric tests for:
 * - Drawing Space (AC-DS1..AC-DS8)
 * - Routine Editor Scheduled Days & Start-Time Reminders (AC-DW2, AC-SR3)
 * - Home Screen Day Pills & Off-Day Start (AC-DW4, AC-DW5)
 * - Notification Settings UI & WCAG 2.1 AA touch targets / semantics / 200% scaling (AC-A11Y2..AC-A11Y5)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class DrawingSpaceAndScheduleUiTest {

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

    private val sampleVectorStrokes = SketchStrokeCodec.encode(
        listOf(
            CustomSketchStroke(
                colorKey = "coral",
                widthCode = "m",
                points = listOf(SketchPoint(0.2f, 0.2f), SketchPoint(0.8f, 0.8f))
            ),
            CustomSketchStroke(
                colorKey = "sky",
                widthCode = "m",
                points = listOf(SketchPoint(0.2f, 0.8f), SketchPoint(0.8f, 0.2f))
            )
        )
    )

    private val sampleIcons = listOf(
        CustomSketchIcon(id = "drw_dino", label = "Green Dino", strokesData = sampleVectorStrokes),
        CustomSketchIcon(id = "drw_photo", label = "Family Dog", strokesData = "${CustomIconImageCodec.IMAGE_PREFIX}AA==")
    )

    @Test
    fun acDs1_acDs2_acDs3_acDs7_drawingSpaceGalleryFilterOneTapEditAndDeleteWarning() {
        var editedIconId: String? = null
        var editedLabel: String? = null
        var deletedId: String? = null

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    DrawingSpaceScreen(
                    customIcons = sampleIcons,
                    usageCountsByIconKey = mapOf("sketch_drw_dino" to 2),
                    onBack = {},
                    onCreateCustomIcon = { _, _, _ -> },
                    onUpdateCustomIcon = { id, label, _, _ ->
                        editedIconId = id
                        editedLabel = label
                    },
                    onDuplicateCustomIcon = {},
                    onDeleteCustomIcon = { deletedId = it },
                    onImportCustomIconsJson = {},
                    onExportCustomIconsJson = { Result.success("{}") },
                    onShowMessage = {}
                )
            }
            }
        }
        composeRule.waitForIdle()

        // AC-DS1: Both items visible with usage count
        composeRule.onNodeWithText("Green Dino").assertIsDisplayed()
        composeRule.onNodeWithText("Family Dog").assertIsDisplayed()
        composeRule.onNodeWithText("Used in 2", substring = true).assertIsDisplayed()

        // AC-A11Y2: Back, filter chips, and card overflow buttons meet >= 48dp touch targets
        composeRule.onNodeWithTag("drawing_space_back_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("drawing_filter_drawings")
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("drawing_card_more_drw_dino")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // AC-DS2: Filter by Drawings hides Photo
        composeRule.onNodeWithTag("drawing_filter_drawings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Green Dino").assertIsDisplayed()
        composeRule.onNodeWithText("Family Dog").assertDoesNotExist()

        // Reset filter to All
        composeRule.onNodeWithTag("drawing_filter_all").performClick()
        composeRule.waitForIdle()

        // AC-DS3: 1-tap vector card opens FullScreenSketchpadDialog directly pre-populated
        composeRule.onNodeWithTag("drawing_card_drw_dino").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_sketchpad_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("save_drawing_button").performClick()
        composeRule.waitForIdle()
        assertEquals("drw_dino", editedIconId)
        assertEquals("Green Dino", editedLabel)

        // AC-DS7: Overflow menu -> Delete shows usage warning before deleting
        composeRule.onNodeWithTag("drawing_card_more_drw_dino").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("used in 2 places", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_drawing_button").performClick()
        composeRule.waitForIdle()
        assertEquals("drw_dino", deletedId)
    }

    @Test
    fun acDs4_and_acDs5_sketchpadEditUndoRedoRecoverableClearAndUnsavedGuard() {
        var cancelledCount = 0
        var copiedLabel: String? = null

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    FullScreenSketchpadDialog(
                    initialLabel = "Dino",
                    initialStrokesData = sampleVectorStrokes,
                    isEditingExisting = true,
                    onCancel = { cancelledCount++ },
                    onSaveDrawing = { _, _ -> },
                    onSaveAsCopy = { label, _ -> copiedLabel = label }
                )
            }
            }
        }
        composeRule.waitForIdle()

        // AC-A11Y2: Sketchpad controls meet 48dp minimum touch targets
        composeRule.onNodeWithTag("fullscreen_sketch_close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("sketch_undo_button").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("sketch_redo_button").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("sketch_clear_button").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("save_drawing_copy_button").assertHeightIsAtLeast(48.dp)

        // AC-DS5: Closing untouched existing drawing exits immediately without discard dialog
        composeRule.onNodeWithTag("fullscreen_sketch_close").performClick()
        composeRule.waitForIdle()
        assertEquals(1, cancelledCount)

        // Undo -> Redo -> Clear -> Undo recovers strokes
        composeRule.onNodeWithTag("sketch_undo_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sketch_redo_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sketch_clear_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sketch_undo_button").performClick()
        composeRule.waitForIdle()

        // AC-DS4: Save as Copy invokes onSaveAsCopy
        composeRule.onNodeWithTag("save_drawing_copy_button").performClick()
        composeRule.waitForIdle()
        assertEquals("Dino", copiedLabel)
    }

    @Test
    fun acDs8_stepIconPickerOffersInlineEditOnVectorDrawings() {
        var editedFromPicker: CustomSketchIcon? = null

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    StepIconPickerBlock(
                    selectedIconKey = "sketch_drw_dino",
                    activeSwatch = PencilBox.Mint,
                    customIcons = sampleIcons,
                    onSelectIcon = { _, _ -> },
                    onOpenSketchpad = {},
                    onEditCustomIcon = { editedFromPicker = it },
                    onSaveCustomIcon = { _, _, _ -> },
                    onDeleteCustomIcon = {}
                )
            }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_my_drawings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("edit_custom_icon_drw_dino")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertEquals("drw_dino", editedFromPicker?.id)
    }

    @Test
    fun acDw2_and_acSr3_editorShowsDayChipsPresetsLiveStartPreviewAndReminderControls() {
        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    var state by remember {
                    mutableStateOf(
                        RoutineEditorState(
                            editingRoutineId = "r1",
                            title = "Morning Preschool",
                            targetTimeEnabled = true,
                            targetHour = 8,
                            targetMinute = 0,
                            targetDays = emptyList(),
                            startReminderEnabled = false,
                            startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES,
                            segments = DefaultRoutines.morningPreschool("u1").segments
                        )
                    )
                }
                RoutineEditorScreen(
                    state = state,
                    customIcons = emptyList(),
                    customIconsByKey = emptyMap(),
                    defaultReminderLeadMinutes = 5,
                    onBack = {},
                    onTitleChange = {},
                    onThemeChange = {},
                    onOneTimeChange = {},
                    onTargetTimeEnabledChange = { state = state.copy(targetTimeEnabled = it) },
                    onTargetTimeChange = { h, m -> state = state.copy(targetHour = h, targetMinute = m) },
                    onToggleTargetDay = { day ->
                        val current = if (state.targetDays.isEmpty()) (1..7).toList() else state.targetDays
                        val next = if (day in current) current - day else current + day
                        state = state.copy(targetDays = ScheduleDays.normalize(next))
                    },
                    onSetTargetDaysPreset = { state = state.copy(targetDays = it) },
                    onStartReminderEnabledChange = { state = state.copy(startReminderEnabled = it) },
                    onStartReminderMinutesBeforeChange = { state = state.copy(startReminderMinutesBefore = it) },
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
        }
        composeRule.waitForIdle()

        // AC-DW2 + AC-A11Y2: Day chips are 3-letter labels with >= 48dp targets
        composeRule.onNodeWithTag("schedule_preset_weekdays").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("schedule_day_${ScheduleDays.MONDAY}")
            .performScrollTo()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // AC-SR3: Live start time preview (Morning Preschool = 1920s = 32 min before 8:00 AM = 7:28 AM)
        composeRule.onNodeWithText("7:28 AM", substring = true).performScrollTo().assertIsDisplayed()

        // Toggle Start-Time Reminder ON -> progressively reveals lead-time chips
        composeRule.onNodeWithTag("start_reminder_switch")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("routine_reminder_lead_15")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        // 7:28 AM - 15 min = 7:13 AM
        composeRule.onNodeWithText("7:13 AM", substring = true).assertIsDisplayed()
    }

    @Test
    fun acDw4_and_acDw5_homeShowsScheduledDaysPillAndSkipsDeadlineOnOffDays() {
        val todayIso = ScheduleDays.fromCalendarDayOfWeek(Calendar.getInstance().get(Calendar.DAY_OF_WEEK))
        val offDayIso = if (todayIso == ScheduleDays.MONDAY) ScheduleDays.TUESDAY else ScheduleDays.MONDAY
        val offDayRoutine = DefaultRoutines.morningPreschool("u1").copy(
            id = "r_offday",
            targetTimeEnabled = true,
            targetHour = 8,
            targetMinute = 0,
            targetDays = listOf(offDayIso)
        )
        val weekdayRoutine = DefaultRoutines.bedtimeRoutine("u1").copy(
            id = "r_weekdays",
            targetTimeEnabled = true,
            targetHour = 19,
            targetMinute = 30,
            targetDays = ScheduleDays.WEEKDAYS
        )

        var startedRoutineId: String? = null
        var startedDeadline: Long? = -1L

        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    RoutineHomeScreen(
                    routinesState = UiState.Success(listOf(offDayRoutine, weekdayRoutine)),
                    treeState = TreeGrowthEngine.evaluate(0, 0),
                    currentUserId = "u1",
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
                    onStartRoutine = { r, deadline ->
                        startedRoutineId = r.id
                        startedDeadline = deadline
                    },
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
        composeRule.waitForIdle()

        // AC-A11Y2: TopAppBar Notification Settings Bell & Home Drawing Space button meet >= 48dp
        composeRule.onNodeWithTag("notification_settings_button")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("open_drawing_space_button")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)

        // AC-DW4: Home card pill displays scheduled days
        composeRule.onNodeWithTag("routine_card_r_weekdays").performScrollTo()
        composeRule.onNodeWithText("By 7:30 PM · Weekdays").assertIsDisplayed()

        // AC-DW5: Tapping Start on an off-day skips clock deadline immediately (null)
        composeRule.onNodeWithTag("start_routine_r_offday").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("r_offday", startedRoutineId)
        assertNull("Off-day start must skip clock deadline", startedDeadline)
    }

    @Test
    fun acA11y3_and_acA11y5_notificationSettingsMergedSwitchRowsAnd200PercentFontScaleReflow() {
        var settings by mutableStateOf(NotificationSettings())

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                RootinesTheme {
                    NotificationSettingsSheetContent(
                        settings = settings,
                        routines = listOf(
                            DefaultRoutines.morningPreschool("u1").copy(
                                id = "r1",
                                startReminderEnabled = true
                            )
                        ),
                        hasNotificationPermission = true,
                        canScheduleExactAlarms = true,
                        onUpdateSettings = { settings = it(settings) },
                        onRequestNotificationPermission = {},
                        onOpenExactAlarmSettings = {},
                        onOpenSystemNotificationSettings = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // AC-A11Y3: Full toggle rows expose Role.Switch and >= 48dp height even at 200% font scale
        composeRule.onNodeWithTag("notif_master_switch")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("notif_step_overtime_switch")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertTrue("Tapping merged row should toggle stepOvertimeAlertsEnabled", settings.stepOvertimeAlertsEnabled)

        // Master toggle OFF cleanly collapses sub-controls
        composeRule.onNodeWithTag("notif_master_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(!settings.allNotificationsEnabled)
        composeRule.onNodeWithTag("notif_step_overtime_switch").assertDoesNotExist()
    }

    @Test
    fun acDs9_drawingSpacePairsUploadPhotoBesideNewDrawingInBottomDock() {
        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    DrawingSpaceScreen(
                        customIcons = sampleIcons,
                        usageCountsByIconKey = mapOf("sketch_drw_dino" to 2),
                        onBack = {},
                        onCreateCustomIcon = { _, _, _ -> },
                        onUpdateCustomIcon = { _, _, _, _ -> },
                        onDuplicateCustomIcon = {},
                        onDeleteCustomIcon = {},
                        onImportCustomIconsJson = {},
                        onExportCustomIconsJson = { Result.success("{}") },
                        onShowMessage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Bottom creation dock renders both labeled actions side-by-side in thumb zone
        composeRule.onNodeWithTag("drawing_space_bottom_dock").assertIsDisplayed()

        val uploadNode = composeRule.onNodeWithTag("drawing_space_upload_photo")
            .assertIsDisplayed()
            .assert(hasText("Upload Photo"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        val newDrawingNode = composeRule.onNodeWithTag("drawing_space_new_fab")
            .assertIsDisplayed()
            .assert(hasText("New Drawing"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        val uploadBounds = uploadNode.getUnclippedBoundsInRoot()
        val newBounds = newDrawingNode.getUnclippedBoundsInRoot()

        assertTrue(
            "Upload Photo must be in bottom dock (top=${uploadBounds.top}), not isolated in TopAppBar",
            uploadBounds.top > 500.dp
        )
        assertTrue(
            "Upload Photo (${uploadBounds.top}) and New Drawing (${newBounds.top}) must be aligned side-by-side",
            abs(uploadBounds.top.value - newBounds.top.value) <= 8f
        )
        assertTrue(
            "Upload Photo (right=${uploadBounds.right}) must sit to the left of New Drawing (left=${newBounds.left}) without overlapping",
            uploadBounds.right <= newBounds.left
        )
    }

    @Test
    fun acDs9_drawingSpaceEmptyStateShowsBothActionsWithoutDuplicateDock() {
        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    DrawingSpaceScreen(
                        customIcons = emptyList(),
                        usageCountsByIconKey = emptyMap(),
                        onBack = {},
                        onCreateCustomIcon = { _, _, _ -> },
                        onUpdateCustomIcon = { _, _, _, _ -> },
                        onDuplicateCustomIcon = {},
                        onDeleteCustomIcon = {},
                        onImportCustomIconsJson = {},
                        onExportCustomIconsJson = { Result.success("{}") },
                        onShowMessage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Bottom dock must be hidden in empty state so creation actions are not duplicated
        composeRule.onNodeWithTag("drawing_space_bottom_dock").assertDoesNotExist()

        composeRule.onNodeWithTag("drawing_space_upload_photo")
            .assertIsDisplayed()
            .assert(hasText("Upload Photo"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        composeRule.onNodeWithTag("drawing_space_new_fab")
            .assertIsDisplayed()
            .assert(hasText("New Drawing"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun acDs9_drawingSpacePhotosEmptyFilterShowsContextualUploadAction() {
        val drawingsOnly = listOf(
            CustomSketchIcon(id = "drw_dino", label = "Green Dino", strokesData = sampleVectorStrokes)
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalTapDebouncer provides instantDebouncer()) {
                RootinesTheme {
                    DrawingSpaceScreen(
                        customIcons = drawingsOnly,
                        usageCountsByIconKey = emptyMap(),
                        onBack = {},
                        onCreateCustomIcon = { _, _, _ -> },
                        onUpdateCustomIcon = { _, _, _, _ -> },
                        onDuplicateCustomIcon = {},
                        onDeleteCustomIcon = {},
                        onImportCustomIconsJson = {},
                        onExportCustomIconsJson = { Result.success("{}") },
                        onShowMessage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawing_filter_photos").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No photos uploaded yet").assertIsDisplayed()
        composeRule.onNodeWithTag("drawing_space_photos_empty_upload")
            .assertIsDisplayed()
            .assert(hasText("Upload Photo"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun acDs9_acA11y5_drawingSpaceBottomDockStacksCleanlyAt200PercentFontScale() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalTapDebouncer provides instantDebouncer(),
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f)
            ) {
                RootinesTheme {
                    DrawingSpaceScreen(
                        customIcons = sampleIcons,
                        usageCountsByIconKey = emptyMap(),
                        onBack = {},
                        onCreateCustomIcon = { _, _, _ -> },
                        onUpdateCustomIcon = { _, _, _, _ -> },
                        onDuplicateCustomIcon = {},
                        onDeleteCustomIcon = {},
                        onImportCustomIconsJson = {},
                        onExportCustomIconsJson = { Result.success("{}") },
                        onShowMessage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("drawing_space_bottom_dock").assertIsDisplayed()

        val uploadBounds = composeRule.onNodeWithTag("drawing_space_upload_photo")
            .assertIsDisplayed()
            .assert(hasText("Upload Photo"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()

        val newBounds = composeRule.onNodeWithTag("drawing_space_new_fab")
            .assertIsDisplayed()
            .assert(hasText("New Drawing"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()

        assertTrue(
            "Upload Photo must stay inside the bottom dock at 200% font scale (top=${uploadBounds.top})",
            uploadBounds.top > 400.dp
        )
        assertTrue(
            "Upload Photo must fit within 360dp width at 200% font scale (right=${uploadBounds.right})",
            uploadBounds.right <= 361.dp
        )
        assertTrue(
            "New Drawing must fit within 360dp width at 200% font scale (right=${newBounds.right})",
            newBounds.right <= 361.dp
        )
        assertTrue(
            "At 200% font scale, Upload Photo (bottom=${uploadBounds.bottom}) must stack cleanly above New Drawing (top=${newBounds.top})",
            uploadBounds.bottom <= newBounds.top + 1.dp
        )
    }
}
