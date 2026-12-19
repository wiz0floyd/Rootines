package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomSketchIcon
import com.example.data.RoutineSegment
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.ClimbingVineProgressBar
import com.example.ui.theme.ColoredPencilCountdownBar
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.StarPopCelebrationOverlay
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.debouncedValueChange
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.FeedbackKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private tailrec fun Context.findActivityForWake(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityForWake()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveTimerScreen(
    state: ActiveTimerUiState,
    allSessions: Map<String, ActiveTimerUiState> = emptyMap(),
    customIcons: List<CustomSketchIcon>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onSwitchActiveChild: (String) -> Unit = {},
    onMinimizeToHome: () -> Unit = {},
    onMarkStepDone: () -> Unit,
    onSwitchToSegment: (String) -> Unit,
    onMarkSegmentDoneEarly: (String) -> Unit,
    onUndoCompletedSegment: (String) -> Unit,
    onToggleSkipSegment: (String) -> Unit = {},
    onAddLiveSegment: (RoutineSegment) -> Unit = {},
    onReorderLiveSegment: (Int, Int) -> Unit = { _, _ -> },
    onAdjustSegmentDuration: (String, Int) -> Unit = { _, _ -> },
    onSetSaveChangesChecked: (Boolean) -> Unit = {},
    onSetParentAwardedStarOnCompletion: (Boolean) -> Unit = {},
    onPreviewChime: (String) -> Unit = {},
    onTogglePause: () -> Unit,
    onAddOneMinute: () -> Unit,
    onPreviousStep: () -> Unit,
    onToggleMute: () -> Unit,
    onUpdateSegmentAppearance: (segmentId: String, iconKey: String, colorKey: String, persistToRoutine: Boolean) -> Unit,
    onSaveCustomIcon: (label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit,
    onUpdateCustomIcon: (iconId: String, label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit = { _, l, s, cb -> onSaveCustomIcon(l, s, cb) },
    onDeleteCustomIcon: (String) -> Unit,
    onImportCustomIconsJson: (String) -> Unit = {},
    onKeepOneTimeAsDaily: () -> Unit,
    onExitRoutine: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var showExitConfirm by remember { mutableStateOf(false) }
    var actionSheetSegmentId by remember { mutableStateOf<String?>(null) }
    var customizingSegmentId by remember { mutableStateOf<String?>(null) }
    var showLiveEditSheet by remember { mutableStateOf(false) }
    var showAddLiveStepSheet by remember { mutableStateOf(false) }
    var showLiveSketchpad by remember { mutableStateOf(false) }
    var editingLiveCustomIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var pendingDrawnIconKey by remember { mutableStateOf<String?>(null) }

    // Keep screen awake while the toddler visual routine timer is active
    DisposableEffect(context) {
        val window = context.findActivityForWake()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(enabled = true) {
        if (state.isFinished) {
            onExitRoutine()
        } else {
            showExitConfirm = true
        }
    }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { innerPadding ->
            if (state.isFinished) {
                RoutineCompleteCelebration(
                    state = state,
                    onKeepAsDaily = onKeepOneTimeAsDaily,
                    onSetSaveChangesChecked = onSetSaveChangesChecked,
                    onSetParentAwardedStarOnCompletion = onSetParentAwardedStarOnCompletion,
                    onDone = onExitRoutine,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    val isExpanded = maxWidth >= 720.dp
                    if (isExpanded) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(0.62f)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                ActiveChildSwitcherBar(
                                    allSessions = allSessions,
                                    focusedChildId = state.childId,
                                    onSelectChild = onSwitchActiveChild
                                )
                                TimerTopBar(
                                    state = state,
                                    customIconsByKey = customIconsByKey,
                                    onOpenLiveEdit = { showLiveEditSheet = true },
                                    onToggleMute = onToggleMute,
                                    onRequestExit = { showExitConfirm = true }
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    GiantActivityCard(
                                        state = state,
                                        customIconsByKey = customIconsByKey,
                                        onCustomizeCurrentCard = { segId -> customizingSegmentId = segId },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    StarPopCelebrationOverlay(triggerKey = state.starBurstCounter)
                                    FloatingFeedbackPill(
                                        state = state,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 8.dp)
                                    )
                                }
                                TimerControlsBar(
                                    state = state,
                                    onMarkStepDone = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onMarkStepDone()
                                    },
                                    onTogglePause = onTogglePause,
                                    onAddOneMinute = onAddOneMinute,
                                    onPreviousStep = onPreviousStep
                                )
                            }

                            // Right pane: Climbing Vine + Vertical Step Checklist
                            Surface(
                                modifier = Modifier
                                    .weight(0.38f)
                                    .fillMaxHeight()
                                    .pencilBorder(
                                        color = MaterialTheme.colorScheme.outline,
                                        cornerRadius = 28.dp
                                    ),
                                shape = RoundedCornerShape(28.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Routine Path",
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                        Text(
                                            text = stringResource(id = R.string.step_path_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    ClimbingVineProgressBar(
                                        completedSteps = state.completedStepsCount,
                                        totalActiveSteps = state.activeTotalStepsCount
                                    )
                                    VerticalStepChecklist(
                                        state = state,
                                        customIconsByKey = customIconsByKey,
                                        onStepTapped = { segId, isCurrent ->
                                            if (isCurrent) {
                                                customizingSegmentId = segId
                                            } else {
                                                actionSheetSegmentId = segId
                                            }
                                        },
                                        onQuickMarkDone = { segId ->
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onMarkSegmentDoneEarly(segId)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    } else {
                        // Compact phone vertical toddler layout
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ActiveChildSwitcherBar(
                                allSessions = allSessions,
                                focusedChildId = state.childId,
                                onSelectChild = onSwitchActiveChild
                            )

                            TimerTopBar(
                                state = state,
                                customIconsByKey = customIconsByKey,
                                onOpenLiveEdit = { showLiveEditSheet = true },
                                onToggleMute = onToggleMute,
                                onRequestExit = { showExitConfirm = true }
                            )

                            ClimbingVineProgressBar(
                                completedSteps = state.completedStepsCount,
                                totalActiveSteps = state.activeTotalStepsCount
                            )

                            HorizontalStepStrip(
                                state = state,
                                customIconsByKey = customIconsByKey,
                                onStepTapped = { segId, isCurrent ->
                                    if (isCurrent) {
                                        customizingSegmentId = segId
                                    } else {
                                        actionSheetSegmentId = segId
                                    }
                                }
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                GiantActivityCard(
                                    state = state,
                                    customIconsByKey = customIconsByKey,
                                    onCustomizeCurrentCard = { segId -> customizingSegmentId = segId },
                                    modifier = Modifier.fillMaxSize()
                                )
                                StarPopCelebrationOverlay(triggerKey = state.starBurstCounter)
                                FloatingFeedbackPill(
                                    state = state,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 8.dp)
                                )
                            }

                            TimerControlsBar(
                                state = state,
                                onMarkStepDone = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onMarkStepDone()
                                },
                                onTogglePause = onTogglePause,
                                onAddOneMinute = onAddOneMinute,
                                onPreviousStep = onPreviousStep
                            )
                        }
                    }
                }
            }
        }
    }

    val actionTargetIndex = actionSheetSegmentId?.let { id ->
        state.routine?.segments?.indexOfFirst { it.segmentId == id }
    }?.takeIf { it >= 0 }
    val actionTargetSegment = actionTargetIndex?.let { idx ->
        state.routine?.segments?.getOrNull(idx)
    }
    if (actionTargetSegment != null && actionTargetIndex != null && !state.isFinished) {
        val segId = actionTargetSegment.segmentId
        ModalBottomSheet(
            onDismissRequest = { actionSheetSegmentId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            TimerStepActionSheetContent(
                segment = actionTargetSegment,
                isCompleted = segId in state.completedSegmentIds,
                isTrimmed = segId in state.trimmedSegmentIds,
                isSkipped = segId in state.skippedSegmentIds,
                effectiveDurationSeconds = state.effectiveDurationFor(actionTargetSegment, actionTargetIndex),
                savedProgress = state.savedProgressFor(segId),
                recordedOvertimeSeconds = state.recordedOvertimeSecondsFor(segId),
                customIconsByKey = customIconsByKey,
                onSwitchToStep = {
                    actionSheetSegmentId = null
                    onSwitchToSegment(segId)
                },
                onMarkDoneEarly = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    actionSheetSegmentId = null
                    onMarkSegmentDoneEarly(segId)
                },
                onUndoCompleted = {
                    actionSheetSegmentId = null
                    onUndoCompletedSegment(segId)
                },
                onToggleSkip = {
                    actionSheetSegmentId = null
                    onToggleSkipSegment(segId)
                },
                onAdjustDuration = { deltaSeconds ->
                    onAdjustSegmentDuration(segId, deltaSeconds)
                },
                onCustomizeLook = {
                    actionSheetSegmentId = null
                    customizingSegmentId = segId
                }
            )
        }
    }

    if (showLiveEditSheet && !state.isFinished) {
        ModalBottomSheet(
            onDismissRequest = { showLiveEditSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            LiveRoutineEditSheetContent(
                state = state,
                customIconsByKey = customIconsByKey,
                onMoveSegment = onReorderLiveSegment,
                onToggleSkipSegment = onToggleSkipSegment,
                onAdjustSegmentDuration = onAdjustSegmentDuration,
                onAddStepClick = {
                    showLiveEditSheet = false
                    showAddLiveStepSheet = true
                },
                onDone = { showLiveEditSheet = false }
            )
        }
    }

    if (showAddLiveStepSheet && !state.isFinished) {
        val defaultColorKey = RoutinePalettes.defaultSegmentColorKeyFor(state.routine?.themeKey ?: "meadow")
        ModalBottomSheet(
            onDismissRequest = { showAddLiveStepSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SegmentEditorSheetContent(
                initialSegment = null,
                defaultColorKey = defaultColorKey,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                pendingSelectedIconKey = pendingDrawnIconKey,
                onConsumePendingIconKey = { pendingDrawnIconKey = null },
                onOpenSketchpad = {
                    editingLiveCustomIcon = null
                    showLiveSketchpad = true
                },
                onEditCustomIcon = { icon ->
                    editingLiveCustomIcon = icon
                    showLiveSketchpad = true
                },
                onSaveCustomIcon = onSaveCustomIcon,
                onImportCustomIconsJson = onImportCustomIconsJson,
                onDeleteCustomIcon = onDeleteCustomIcon,
                onPreviewChime = onPreviewChime,
                onSave = { newSegment ->
                    onAddLiveSegment(newSegment)
                    showAddLiveStepSheet = false
                }
            )
        }
    }

    val targetSegment = customizingSegmentId?.let { id ->
        state.routine?.segments?.firstOrNull { it.segmentId == id }
    }
    if (targetSegment != null && !state.isFinished) {
        ModalBottomSheet(
            onDismissRequest = { customizingSegmentId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            LiveCardCustomizeSheetContent(
                segment = targetSegment,
                canPersistToRoutine = state.routine?.id?.isNotBlank() == true,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                pendingSelectedIconKey = pendingDrawnIconKey,
                onConsumePendingIconKey = { pendingDrawnIconKey = null },
                onOpenSketchpad = {
                    editingLiveCustomIcon = null
                    showLiveSketchpad = true
                },
                onEditCustomIcon = { icon ->
                    editingLiveCustomIcon = icon
                    showLiveSketchpad = true
                },
                onSaveCustomIcon = onSaveCustomIcon,
                onImportCustomIconsJson = onImportCustomIconsJson,
                onDeleteCustomIcon = onDeleteCustomIcon,
                onApply = { iconKey, colorKey, persist ->
                    onUpdateSegmentAppearance(targetSegment.segmentId, iconKey, colorKey, persist)
                    customizingSegmentId = null
                }
            )
        }
    }

    if (showLiveSketchpad) {
        val editTarget = editingLiveCustomIcon
        FullScreenSketchpadDialog(
            initialLabel = editTarget?.label.orEmpty(),
            initialStrokesData = editTarget?.strokesData,
            isEditingExisting = editTarget != null,
            onSaveDrawing = { label, strokesData ->
                if (editTarget != null) {
                    onUpdateCustomIcon(editTarget.id, label, strokesData) { saved ->
                        pendingDrawnIconKey = saved.iconKey
                        showLiveSketchpad = false
                        editingLiveCustomIcon = null
                    }
                } else {
                    onSaveCustomIcon(label, strokesData) { saved ->
                        pendingDrawnIconKey = saved.iconKey
                        showLiveSketchpad = false
                    }
                }
            },
            onSaveAsCopy = if (editTarget != null) {
                { label, strokesData ->
                    onSaveCustomIcon(label, strokesData) { saved ->
                        pendingDrawnIconKey = saved.iconKey
                        showLiveSketchpad = false
                        editingLiveCustomIcon = null
                    }
                }
            } else {
                null
            },
            onCancel = {
                showLiveSketchpad = false
                editingLiveCustomIcon = null
            }
        )
    }

    if (showExitConfirm) {
        val childPrefix = if (state.childName.isNotBlank() && state.childName != "Kiddo") {
            "${state.childName}'s "
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = {
                Text(
                    if (childPrefix.isNotEmpty()) "Stop ${childPrefix}routine?"
                    else stringResource(id = R.string.exit_timer_title)
                )
            },
            text = {
                Text("You can go back to Home while this timer keeps running, or stop ${childPrefix}routine completely.")
            },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        showExitConfirm = false
                        onExitRoutine()
                    },
                    modifier = Modifier.testTag("confirm_exit_timer_button")
                ) {
                    Text(
                        text = "Stop Routine",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = debouncedClick {
                            showExitConfirm = false
                            onMinimizeToHome()
                        },
                        modifier = Modifier.testTag("minimize_timer_home_button")
                    ) {
                        Text("Back to Home")
                    }
                    Button(onClick = debouncedClick { showExitConfirm = false }) {
                        Text(stringResource(id = R.string.keep_going))
                    }
                }
            }
        )
    }
}

@Composable
private fun ActiveChildSwitcherBar(
    allSessions: Map<String, ActiveTimerUiState>,
    focusedChildId: String,
    onSelectChild: (String) -> Unit
) {
    val activeList = remember(allSessions) {
        allSessions.values
            .filter { it.routine != null }
            .sortedBy { it.childName.lowercase(Locale.getDefault()) }
    }
    if (activeList.size <= 1) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .testTag("active_child_switcher_bar")
    ) {
        itemsIndexed(activeList, key = { _, s -> s.childId }) { _, session ->
            val selected = session.childId == focusedChildId
            val swatch = PencilBox.fromKey(session.childColorKey)
            val timeLabel = when {
                session.isFinished -> "Done!"
                session.isOvertime -> TreeGrowthEngine.formatOvertimeMinutesSeconds(session.overtimeSecondsInSegment)
                !session.isRunning -> "Paused"
                else -> TreeGrowthEngine.formatDurationMinutesSeconds(session.remainingSecondsInSegment)
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (selected) swatch.fill else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .debouncedClickable { onSelectChild(session.childId) }
                    .pencilBorder(
                        color = if (selected) swatch.stroke else swatch.stroke.copy(alpha = 0.55f),
                        cornerRadius = 18.dp,
                        strokeWidth = if (selected) 2.3.dp else 1.5.dp
                    )
                    .testTag("switch_child_pill_${session.childId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (selected) swatch.onFill else swatch.fill)
                    )
                    Text(
                        text = "${session.childName} · $timeLabel",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) swatch.onFill else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TimerTopBar(
    state: ActiveTimerUiState,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onOpenLiveEdit: () -> Unit,
    onToggleMute: () -> Unit,
    onRequestExit: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val hasRunEdits = state.hasLiveRoutineChanges || state.skippedSegmentIds.isNotEmpty()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SketchIconButton(
            onClick = onRequestExit,
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(id = R.string.leave_routine),
            tint = MaterialTheme.colorScheme.onBackground,
            ringColor = MaterialTheme.colorScheme.outline,
            buttonSize = 54.dp,
            ringSize = 46.dp,
            iconSize = 24.dp,
            modifier = Modifier.testTag("timer_exit_button")
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.childName.isNotBlank() && state.childName != "Kiddo") {
                    val childSwatch = PencilBox.fromKey(state.childColorKey)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = childSwatch.fill
                    ) {
                        Text(
                            text = state.childName,
                            style = MaterialTheme.typography.labelSmall,
                            color = childSwatch.onFill,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                if (state.isLiveSynced) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = PencilBox.Gold.fill,
                        modifier = Modifier.testTag("timer_live_pro_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sensors,
                                contentDescription = null,
                                tint = PencilBox.Gold.onFill,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(id = R.string.live_sync_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Gold.onFill
                            )
                        }
                    }
                }
            }
            val activeRoutine = state.routine
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (activeRoutine != null) {
                    val routinePalette = RoutinePalettes.fromKey(activeRoutine.themeKey)
                    val routineSwatch = PencilBox.fromKey(routinePalette.defaultSegmentColorKey)
                    SketchStepIconBadge(
                        iconKey = activeRoutine.resolvedIconKey(),
                        customIconsByKey = customIconsByKey,
                        contentDescription = stringResource(id = R.string.routine_icon_cd_format, activeRoutine.title),
                        swatch = routineSwatch,
                        size = 38.dp,
                        iconSize = 21.dp,
                        dashed = activeRoutine.oneTime,
                        modifier = Modifier.testTag("timer_routine_icon_slot")
                    )
                }
                Text(
                    text = activeRoutine?.title ?: "",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val deadline = state.effectiveTargetEpochMillis
            if (deadline != null) {
                val trimmedCount = state.trimmedSegmentIds.size
                val hasShrunk = state.shrunkSegmentIds.isNotEmpty()
                val isLate = state.isOvertime || (state.scheduleDeltaSeconds ?: 0) < -30 || trimmedCount > 0
                val statusText = buildString {
                    append("Goal ")
                    append(timeFormatter.format(Date(deadline)))
                    when {
                        state.isOvertime -> append(" · ${TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)} over")
                        trimmedCount > 0 -> append(" · ${state.keptFlexibleCount}/${state.totalFlexibleCount} flex")
                        hasShrunk -> append(" · Flex shortened")
                        state.totalFlexibleCount > 0 -> append(" · ${state.keptFlexibleCount}/${state.totalFlexibleCount} flex")
                        isLate -> append(" · Running late")
                        else -> append(" · On track")
                    }
                }
                val pillBg = when {
                    isLate -> PencilBox.Coral.fill.copy(alpha = 0.18f)
                    hasShrunk -> PencilBox.Tangerine.fill.copy(alpha = 0.22f)
                    else -> PencilBox.Mint.fill.copy(alpha = 0.20f)
                }
                val pillIconTint = when {
                    isLate -> PencilBox.Coral.stroke
                    hasShrunk -> PencilBox.Tangerine.stroke
                    else -> PencilBox.Mint.stroke
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = pillBg,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = pillIconTint,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            } else if (state.isOvertime || state.totalOvertimeSeconds > 0) {
                val pillText = if (state.isOvertime) {
                    "${stringResource(id = R.string.overtime_label)} ${TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)}"
                } else {
                    "${stringResource(id = R.string.total_overtime_label)}: ${TreeGrowthEngine.formatDurationHuman(state.totalOvertimeSeconds)}"
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = PencilBox.Coral.fill.copy(alpha = 0.18f),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .testTag("top_overtime_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = PencilBox.Coral.stroke,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = pillText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SketchIconButton(
                onClick = onOpenLiveEdit,
                icon = Icons.Rounded.Tune,
                contentDescription = stringResource(id = R.string.edit_run_steps),
                tint = if (hasRunEdits) PencilBox.Tangerine.stroke else MaterialTheme.colorScheme.onBackground,
                ringColor = if (hasRunEdits) PencilBox.Tangerine.stroke else MaterialTheme.colorScheme.outline,
                washColor = if (hasRunEdits) PencilBox.Tangerine.fill else Color.Transparent,
                buttonSize = 50.dp,
                ringSize = 42.dp,
                iconSize = 22.dp,
                modifier = Modifier.testTag("timer_edit_steps_button")
            )
            SketchIconButton(
                onClick = onToggleMute,
                icon = if (state.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                contentDescription = if (state.isMuted) "Unmute chimes" else "Mute chimes",
                tint = MaterialTheme.colorScheme.onBackground,
                ringColor = MaterialTheme.colorScheme.outline,
                buttonSize = 50.dp,
                ringSize = 42.dp,
                iconSize = 22.dp,
                modifier = Modifier.testTag("timer_mute_button")
            )
        }
    }
}

@Composable
private fun HorizontalStepStrip(
    state: ActiveTimerUiState,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onStepTapped: (segmentId: String, isCurrent: Boolean) -> Unit
) {
    val segments = state.routine?.segments ?: return
    val listState = rememberLazyListState()
    val sketch = LocalSketchbookColors.current

    LaunchedEffect(state.currentSegmentIndex) {
        listState.animateScrollToItem(
            index = (state.currentSegmentIndex - 1).coerceAtLeast(0)
        )
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(segments, key = { idx, seg -> "${seg.segmentId}_$idx" }) { index, seg ->
            val isCompleted = seg.segmentId in state.completedSegmentIds
            val isSkipped = seg.segmentId in state.skippedSegmentIds
            val isTrimmed = seg.segmentId in state.trimmedSegmentIds
            val isMutedOut = isTrimmed || isSkipped
            val isShrunk = seg.segmentId in state.shrunkSegmentIds
            val isCurrent = index == state.currentSegmentIndex
            val savedProgress = if (!isCurrent && !isCompleted && !isSkipped) state.savedProgressFor(seg.segmentId) else null
            val swatch = PencilBox.fromKey(seg.colorKey)
            val isCustom = CustomSketchIcon.isCustomIconKey(seg.iconKey) && customIconsByKey.containsKey(seg.iconKey)
            val isCurrentOvertime = isCurrent && state.isOvertime
            val effCount = state.effectiveItemCountFor(seg, index)
            val labelText = when {
                isSkipped -> "${seg.title} · ${stringResource(id = R.string.step_skipped_badge)}"
                isCurrentOvertime -> "${seg.title} ${TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)}"
                savedProgress != null && savedProgress.isOvertime ->
                    "${seg.title} · ${TreeGrowthEngine.formatOvertimeMinutesSeconds(savedProgress.overtimeSeconds)}"
                savedProgress != null ->
                    "${seg.title} · ${TreeGrowthEngine.formatDurationMinutesSeconds(savedProgress.remainingSeconds)}"
                seg.isCountedFlex && !isCompleted -> "${seg.title} ($effCount/${seg.flexUnitCount})"
                else -> seg.title
            }

            val scale by animateFloatAsState(
                targetValue = if (isCurrent) 1.06f else 0.98f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                label = "step_pill_scale"
            )

            Surface(
                modifier = Modifier
                    .scale(scale)
                    .alpha(if (isMutedOut) 0.54f else 1f)
                    .clip(RoundedCornerShape(18.dp))
                    .debouncedClickable { onStepTapped(seg.segmentId, isCurrent) }
                    .pencilBorder(
                        color = when {
                            isCompleted -> sketch.starStroke
                            isMutedOut -> sketch.trimmedStroke
                            isCurrentOvertime -> PencilBox.Coral.stroke
                            isCurrent -> swatch.stroke
                            savedProgress?.isOvertime == true -> PencilBox.Coral.stroke
                            savedProgress != null -> PencilBox.Sky.stroke
                            isShrunk -> PencilBox.Tangerine.stroke
                            else -> swatch.stroke.copy(alpha = 0.55f)
                        },
                        cornerRadius = 18.dp,
                        strokeWidth = if (isCurrent || savedProgress != null) 2.5.dp else 1.8.dp,
                        dashed = isMutedOut || (isShrunk && !isCurrent) || savedProgress != null
                    )
                    .testTag("step_pill_${seg.segmentId}"),
                shape = RoundedCornerShape(18.dp),
                color = when {
                    isCompleted -> MaterialTheme.colorScheme.tertiaryContainer
                    isCurrentOvertime -> PencilBox.Coral.fill
                    isCurrent -> swatch.fill
                    savedProgress?.isOvertime == true -> PencilBox.Coral.fill.copy(alpha = 0.16f)
                    savedProgress != null -> PencilBox.Sky.fill.copy(alpha = 0.18f)
                    isShrunk -> PencilBox.Tangerine.fill.copy(alpha = 0.16f)
                    else -> MaterialTheme.colorScheme.surface
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = seg.title,
                            tint = sketch.starStroke,
                            modifier = Modifier.size(20.dp)
                        )
                    } else if (isSkipped) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = seg.title,
                            tint = sketch.trimmedStroke,
                            modifier = Modifier.size(18.dp)
                        )
                    } else if (savedProgress != null) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = seg.title,
                            tint = if (savedProgress.isOvertime) PencilBox.Coral.stroke else PencilBox.Sky.stroke,
                            modifier = Modifier.size(18.dp)
                        )
                    } else if (isCustom) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFFDF7)),
                            contentAlignment = Alignment.Center
                        ) {
                            StepIconArtwork(
                                iconKey = seg.iconKey,
                                customIconsByKey = customIconsByKey,
                                tint = swatch.stroke,
                                contentDescription = seg.title,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        StepIconArtwork(
                            iconKey = seg.iconKey,
                            customIconsByKey = customIconsByKey,
                            tint = when {
                                isCurrentOvertime -> PencilBox.Coral.onFill
                                isCurrent -> swatch.onFill
                                isTrimmed -> sketch.trimmedStroke
                                else -> swatch.stroke
                            },
                            contentDescription = seg.title,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = labelText,
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            isCompleted -> MaterialTheme.colorScheme.onTertiaryContainer
                            isCurrentOvertime -> PencilBox.Coral.onFill
                            isCurrent -> swatch.onFill
                            savedProgress?.isOvertime == true -> PencilBox.Coral.stroke
                            savedProgress != null -> PencilBox.Sky.stroke
                            isMutedOut -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (isMutedOut) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalStepChecklist(
    state: ActiveTimerUiState,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onStepTapped: (segmentId: String, isCurrent: Boolean) -> Unit,
    onQuickMarkDone: (segmentId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = state.routine?.segments ?: return
    val sketch = LocalSketchbookColors.current

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(segments, key = { idx, seg -> "${seg.segmentId}_$idx" }) { index, seg ->
            val isCompleted = seg.segmentId in state.completedSegmentIds
            val isSkipped = seg.segmentId in state.skippedSegmentIds
            val isTrimmed = seg.segmentId in state.trimmedSegmentIds
            val isMutedOut = isTrimmed || isSkipped
            val isShrunk = seg.segmentId in state.shrunkSegmentIds
            val isCurrent = index == state.currentSegmentIndex
            val isCurrentOvertime = isCurrent && state.isOvertime
            val savedProgress = if (!isCurrent && !isCompleted && !isSkipped) state.savedProgressFor(seg.segmentId) else null
            val swatch = PencilBox.fromKey(seg.colorKey)
            val effDuration = state.effectiveDurationFor(seg, index)
            val effCount = state.effectiveItemCountFor(seg, index)
            val isCustom = CustomSketchIcon.isCustomIconKey(seg.iconKey) && customIconsByKey.containsKey(seg.iconKey)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isMutedOut) 0.56f else 1f)
                    .clip(RoundedCornerShape(18.dp))
                    .debouncedClickable { onStepTapped(seg.segmentId, isCurrent) }
                    .pencilBorder(
                        color = when {
                            isCompleted -> sketch.starStroke
                            isMutedOut -> sketch.trimmedStroke
                            isCurrentOvertime -> PencilBox.Coral.stroke
                            isCurrent -> swatch.stroke
                            savedProgress?.isOvertime == true -> PencilBox.Coral.stroke
                            savedProgress != null -> PencilBox.Sky.stroke
                            isShrunk -> PencilBox.Tangerine.stroke
                            else -> MaterialTheme.colorScheme.outline
                        },
                        cornerRadius = 18.dp,
                        strokeWidth = if (isCurrent || savedProgress != null) 2.5.dp else 1.5.dp,
                        dashed = isMutedOut || isShrunk || savedProgress != null
                    )
                    .testTag("checklist_step_${seg.segmentId}"),
                shape = RoundedCornerShape(18.dp),
                color = when {
                    isCompleted -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    isCurrentOvertime -> PencilBox.Coral.fill.copy(alpha = 0.18f)
                    isCurrent -> swatch.fill.copy(alpha = 0.22f)
                    savedProgress?.isOvertime == true -> PencilBox.Coral.fill.copy(alpha = 0.14f)
                    savedProgress != null -> PencilBox.Sky.fill.copy(alpha = 0.16f)
                    isShrunk -> PencilBox.Tangerine.fill.copy(alpha = 0.14f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = sketch.starStroke,
                            modifier = Modifier.size(26.dp)
                        )
                    } else if (isSkipped) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = null,
                            tint = sketch.trimmedStroke,
                            modifier = Modifier.size(24.dp)
                        )
                    } else if (isCustom) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFFDF7)),
                            contentAlignment = Alignment.Center
                        ) {
                            StepIconArtwork(
                                iconKey = seg.iconKey,
                                customIconsByKey = customIconsByKey,
                                tint = swatch.stroke,
                                contentDescription = seg.title,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    } else {
                        StepIconArtwork(
                            iconKey = seg.iconKey,
                            customIconsByKey = customIconsByKey,
                            tint = swatch.stroke,
                            contentDescription = seg.title,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (seg.isCountedFlex && !isCompleted && !isSkipped) {
                                "${seg.title} ($effCount/${seg.flexUnitCount})"
                            } else {
                                seg.title
                            },
                            style = MaterialTheme.typography.titleMedium,
                            textDecoration = if (isMutedOut) TextDecoration.LineThrough else TextDecoration.None
                        )
                        val recordedOvertimeSec = state.recordedOvertimeSecondsFor(seg.segmentId)
                        when {
                            isSkipped -> Text(
                                text = "Skipped for this run",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                            isCurrent && state.isOvertime -> Text(
                                text = "${stringResource(id = R.string.overtime_label)} ${TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                            savedProgress != null && savedProgress.isOvertime -> Text(
                                text = "Paused · ${TreeGrowthEngine.formatOvertimeMinutesSeconds(savedProgress.overtimeSeconds)} overtime",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                            savedProgress != null -> Text(
                                text = "Paused · ${TreeGrowthEngine.formatDurationMinutesSeconds(savedProgress.remainingSeconds)} left",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Sky.stroke
                            )
                            isCompleted && recordedOvertimeSec > 0 -> Text(
                                text = "+${TreeGrowthEngine.formatDurationHuman(recordedOvertimeSec)} overtime",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                            isTrimmed -> Text(
                                text = "Trimmed (running late)",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                            isShrunk && seg.isCountedFlex -> Text(
                                text = "Shortened · $effCount of ${seg.flexUnitCount} (${TreeGrowthEngine.formatDurationHuman(effDuration)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Tangerine.stroke
                            )
                            isShrunk -> Text(
                                text = "Shortened to ${TreeGrowthEngine.formatDurationHuman(effDuration)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Tangerine.stroke
                            )
                        }
                    }
                    Text(
                        text = when {
                            isCurrent && state.isOvertime ->
                                TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)
                            savedProgress != null && savedProgress.isOvertime ->
                                TreeGrowthEngine.formatOvertimeMinutesSeconds(savedProgress.overtimeSeconds)
                            savedProgress != null ->
                                TreeGrowthEngine.formatDurationMinutesSeconds(savedProgress.remainingSeconds)
                            else -> TreeGrowthEngine.formatDurationHuman(
                                if (isMutedOut) seg.effectivePlannedSeconds else effDuration
                            )
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            (isCurrent && state.isOvertime) || savedProgress?.isOvertime == true -> PencilBox.Coral.stroke
                            savedProgress != null -> PencilBox.Sky.stroke
                            isShrunk -> PencilBox.Tangerine.stroke
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textDecoration = if (isMutedOut) TextDecoration.LineThrough else TextDecoration.None
                    )
                    if (!isCompleted && !isCurrent && !isSkipped) {
                        SketchIconButton(
                            onClick = { onQuickMarkDone(seg.segmentId) },
                            icon = Icons.Rounded.CheckCircle,
                            contentDescription = stringResource(id = R.string.quick_mark_done_cd, seg.title),
                            tint = PencilBox.Mint.stroke,
                            ringColor = PencilBox.Mint.stroke,
                            washColor = PencilBox.Mint.fill,
                            buttonSize = 48.dp,
                            ringSize = 38.dp,
                            iconSize = 20.dp,
                            debounceTier = TapDebounceTier.DoneAction,
                            modifier = Modifier.testTag("quick_done_${seg.segmentId}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GiantActivityCard(
    state: ActiveTimerUiState,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onCustomizeCurrentCard: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val segment = state.currentSegment ?: return
    val sketch = LocalSketchbookColors.current

    AnimatedContent(
        targetState = segment,
        transitionSpec = {
            (fadeIn(spring()) + scaleIn(initialScale = 0.92f)).togetherWith(fadeOut())
        },
        label = "giant_activity_card_transition",
        modifier = modifier
    ) { activeSeg ->
        val activeSwatch = PencilBox.fromKey(activeSeg.colorKey)
        val activeBg = if (sketch.isDark) activeSwatch.tintDark else activeSwatch.tintLight
        val cardShadow = if (sketch.isDark) Color(0x55080A12) else activeSwatch.stroke.copy(alpha = 0.20f)
        val isCustomDrawing = CustomSketchIcon.isCustomIconKey(activeSeg.iconKey) &&
            customIconsByKey.containsKey(activeSeg.iconKey)
        val activeCount = if (activeSeg.isCountedFlex) {
            state.currentSegmentActiveItemCount.coerceIn(1, activeSeg.flexUnitCount)
        } else {
            1
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pencilWashBackground(
                    paperBase = activeBg,
                    washColor = activeSwatch.fill,
                    cornerRadius = 34.dp,
                    shadowColor = cardShadow,
                    hatchAlpha = if (sketch.isDark) 0.16f else 0.15f
                )
                .clip(RoundedCornerShape(34.dp))
                .pencilBorder(
                    color = if (state.isOvertime) PencilBox.Coral.stroke else activeSwatch.stroke,
                    cornerRadius = 34.dp,
                    strokeWidth = 3.2.dp,
                    seed = activeSeg.segmentId.hashCode().toFloat()
                )
                .testTag("giant_activity_card")
        ) {
            // Live Customize Card button in the top-right corner
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = 14.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .debouncedClickable { onCustomizeCurrentCard(activeSeg.segmentId) }
                    .pencilBorder(
                        color = activeSwatch.stroke.copy(alpha = 0.72f),
                        cornerRadius = 18.dp,
                        strokeWidth = 1.8.dp
                    )
                    .testTag("live_customize_current_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = stringResource(id = R.string.customize_card),
                        tint = activeSwatch.stroke,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Look",
                        style = MaterialTheme.typography.labelLarge,
                        color = activeSwatch.stroke
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isUltraCompactHeight = maxHeight < 250.dp
                val isCompactHeight = maxHeight < 340.dp
                val outerMedallionSize = when {
                    isUltraCompactHeight -> 64.dp
                    isCompactHeight -> (maxHeight * 0.30f).coerceIn(84.dp, 128.dp)
                    else -> 164.dp
                }
                val innerMedallionSize = outerMedallionSize * 0.82f
                val iconArtworkSize = outerMedallionSize * if (isCustomDrawing) 0.70f else 0.56f
                val verticalPadding = when {
                    isUltraCompactHeight -> 10.dp
                    isCompactHeight -> 14.dp
                    else -> 20.dp
                }
                val titleStyle = when {
                    isUltraCompactHeight -> MaterialTheme.typography.headlineSmall
                    isCompactHeight -> MaterialTheme.typography.headlineMedium
                    else -> MaterialTheme.typography.displayMedium
                }
                val timerDigitsStyle = when {
                    isUltraCompactHeight -> MaterialTheme.typography.headlineLarge
                    isCompactHeight -> MaterialTheme.typography.displayMedium
                    else -> MaterialTheme.typography.displayLarge
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = maxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = if (isUltraCompactHeight) 16.dp else 24.dp,
                            vertical = verticalPadding
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (isUltraCompactHeight) {
                        Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                    } else {
                        Arrangement.SpaceEvenly
                    }
                ) {
                    // Step counter badge
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                    ) {
                        val badgeSuffix = buildString {
                            if (state.hasEarlierUnfinishedStep) {
                                append(" · ")
                                append(stringResource(id = R.string.doing_early_badge))
                            }
                            if (activeSeg.flexible) {
                                append(" · Bonus Step")
                            }
                        }
                        Text(
                            text = "Step ${state.completedStepsCount + 1} of ${state.activeTotalStepsCount}$badgeSuffix",
                            style = MaterialTheme.typography.labelLarge,
                            color = activeSwatch.stroke,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }

                    val medallion: @Composable () -> Unit = {
                        // Colored-pencil medallion (tap to customize icon/color!)
                        Box(
                            modifier = Modifier
                                .size(outerMedallionSize)
                                .clip(CircleShape)
                                .background(if (isCustomDrawing) Color(0xFFFFFDF7) else MaterialTheme.colorScheme.surface)
                                .debouncedClickable { onCustomizeCurrentCard(activeSeg.segmentId) }
                                .pencilBorder(
                                    color = activeSwatch.fill,
                                    cornerRadius = outerMedallionSize / 2f,
                                    strokeWidth = if (isUltraCompactHeight) 2.6.dp else 4.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(innerMedallionSize)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCustomDrawing) Color(0xFFFFFDF7) else activeSwatch.fill.copy(alpha = 0.18f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                StepIconArtwork(
                                    iconKey = activeSeg.iconKey,
                                    customIconsByKey = customIconsByKey,
                                    tint = activeSwatch.stroke,
                                    contentDescription = activeSeg.title,
                                    modifier = Modifier.size(iconArtworkSize)
                                )
                            }
                        }
                    }

                    val titleAndClock: @Composable () -> Unit = {
                        // Toddler-friendly activity title, counted flex pips & countdown clock
                        Column(
                            horizontalAlignment = if (isUltraCompactHeight) Alignment.Start else Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(if (isUltraCompactHeight) 2.dp else 4.dp)
                        ) {
                            Text(
                                text = activeSeg.title,
                                style = titleStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = if (isUltraCompactHeight) TextAlign.Start else TextAlign.Center,
                                maxLines = if (isUltraCompactHeight) 1 else 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (activeSeg.isCountedFlex) {
                                val isShortened = activeCount < activeSeg.flexUnitCount
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isShortened) {
                                        PencilBox.Tangerine.fill.copy(alpha = 0.22f)
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                    },
                                    modifier = Modifier.testTag("counted_flex_badge")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (isShortened) {
                                                "$activeCount of ${activeSeg.flexUnitCount}"
                                            } else {
                                                "${activeSeg.flexUnitCount} × ${TreeGrowthEngine.formatDurationHuman(activeSeg.flexUnitSeconds)}"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (isShortened) PencilBox.Tangerine.stroke else activeSwatch.stroke
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            repeat(activeSeg.flexUnitCount.coerceAtMost(10)) { idx ->
                                                val earned = idx < activeCount
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (earned) activeSwatch.fill else Color.Transparent
                                                        )
                                                        .pencilBorder(
                                                            color = if (earned) activeSwatch.stroke else activeSwatch.stroke.copy(alpha = 0.35f),
                                                            cornerRadius = 7.dp,
                                                            strokeWidth = 1.6.dp,
                                                            dashed = !earned
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Text(
                                text = if (state.isOvertime) {
                                    TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)
                                } else {
                                    TreeGrowthEngine.formatDurationMinutesSeconds(state.remainingSecondsInSegment)
                                },
                                style = timerDigitsStyle,
                                color = if (state.isOvertime || state.isFinalWarning) PencilBox.Coral.stroke else activeSwatch.stroke,
                                modifier = Modifier.testTag("timer_countdown_digits")
                            )
                            AnimatedVisibility(
                                visible = state.isOvertime,
                                enter = fadeIn(spring()) + scaleIn(initialScale = 0.92f),
                                exit = fadeOut()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = PencilBox.Coral.fill.copy(alpha = 0.20f),
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .pencilBorder(
                                            color = PencilBox.Coral.stroke.copy(alpha = 0.72f),
                                            cornerRadius = 14.dp,
                                            strokeWidth = 1.6.dp
                                        )
                                        .testTag("overtime_badge")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = PencilBox.Coral.stroke,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (state.isRunning) {
                                                stringResource(id = R.string.overtime_tap_done_hint)
                                            } else {
                                                "${stringResource(id = R.string.overtime_label)} · Paused"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = PencilBox.Coral.stroke
                                        )
                                    }
                                }
                            }
                            if (!state.isRunning && !state.isOvertime) {
                                Text(
                                    text = "Paused",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (isUltraCompactHeight) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
                        ) {
                            medallion()
                            titleAndClock()
                        }
                    } else {
                        medallion()
                        titleAndClock()
                    }

                    // Wide colorful colored-pencil countdown bar (with divider notches for counted flex!)
                    ColoredPencilCountdownBar(
                        progress = state.segmentProgress,
                        fillColor = activeSwatch.fill,
                        strokeColor = activeSwatch.stroke,
                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        isFinalWarning = state.isFinalWarning,
                        isOvertime = state.isOvertime,
                        notchCount = if (activeSeg.isCountedFlex) activeCount else 1,
                        modifier = Modifier.testTag("wide_countdown_bar")
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingFeedbackPill(
    state: ActiveTimerUiState,
    modifier: Modifier = Modifier
) {
    val banner = state.feedbackBanner
    AnimatedVisibility(
        visible = banner != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        if (banner != null) {
            val bg = when (banner.kind) {
                FeedbackKind.STAR_EARNED -> MaterialTheme.colorScheme.tertiaryContainer
                FeedbackKind.FLEX_SHRUNK -> PencilBox.Tangerine.fill
                FeedbackKind.BOOK_TRIMMED -> PencilBox.Coral.fill
                FeedbackKind.BOOK_RESTORED -> PencilBox.Mint.fill
                FeedbackKind.CARD_UPDATED -> PencilBox.Sky.fill
                FeedbackKind.OVERTIME_STARTED -> PencilBox.Coral.fill
                FeedbackKind.STEP_SWITCHED -> PencilBox.Sky.fill
                FeedbackKind.STEP_SKIPPED -> PencilBox.Tangerine.fill
                FeedbackKind.STEP_UPDATED -> PencilBox.Sky.fill
                FeedbackKind.LIVE_SYNC_UPDATE -> PencilBox.Gold.fill
            }
            val fg = when (banner.kind) {
                FeedbackKind.STAR_EARNED -> MaterialTheme.colorScheme.onTertiaryContainer
                FeedbackKind.LIVE_SYNC_UPDATE -> PencilBox.Gold.onFill
                else -> Color(0xFFFFFDF7)
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = bg,
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (banner.kind) {
                            FeedbackKind.BOOK_TRIMMED,
                            FeedbackKind.FLEX_SHRUNK,
                            FeedbackKind.OVERTIME_STARTED -> Icons.Rounded.Schedule
                            FeedbackKind.CARD_UPDATED -> Icons.Rounded.Palette
                            FeedbackKind.STEP_SWITCHED -> Icons.Rounded.SwapHoriz
                            FeedbackKind.STEP_SKIPPED -> Icons.Rounded.Block
                            FeedbackKind.STEP_UPDATED -> Icons.Rounded.Tune
                            FeedbackKind.LIVE_SYNC_UPDATE -> Icons.Rounded.Sensors
                            else -> Icons.Rounded.AutoAwesome
                        },
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = banner.message,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg
                    )
                }
            }
        }
    }
}

@Composable
private fun TimerControlsBar(
    state: ActiveTimerUiState,
    onMarkStepDone: () -> Unit,
    onTogglePause: () -> Unit,
    onAddOneMinute: () -> Unit,
    onPreviousStep: () -> Unit
) {
    val sketch = LocalSketchbookColors.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Primary giant oversized toddler-friendly "All Done!" button (82dp)
        SketchPrimaryButton(
            onClick = onMarkStepDone,
            fillColor = MaterialTheme.colorScheme.primary,
            strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
            contentColor = MaterialTheme.colorScheme.onPrimary,
            cornerRadius = 28.dp,
            debounceTier = TapDebounceTier.DoneAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .testTag("all_done_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(id = R.string.all_done_button),
                style = MaterialTheme.typography.headlineMedium
            )
        }

        // Chunky secondary controls row (62dp each)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SketchSecondaryButton(
                onClick = onPreviousStep,
                enabled = state.currentSegmentIndex > 0,
                tintColor = sketch.barkBrown,
                strokeColor = sketch.barkBrown,
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp)
                    .testTag("previous_step_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(id = R.string.previous_step),
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(id = R.string.previous_step), style = MaterialTheme.typography.titleMedium)
            }

            SketchSecondaryButton(
                onClick = onTogglePause,
                tintColor = PencilBox.Sky.fill,
                strokeColor = PencilBox.Sky.stroke,
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1.15f)
                    .height(62.dp)
                    .testTag("pause_resume_button")
            ) {
                Icon(
                    imageVector = if (state.isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (state.isRunning) {
                        stringResource(id = R.string.pause)
                    } else {
                        stringResource(id = R.string.resume)
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }

            SketchSecondaryButton(
                onClick = onAddOneMinute,
                tintColor = PencilBox.Tangerine.fill,
                strokeColor = PencilBox.Tangerine.stroke,
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                debounceTier = TapDebounceTier.Stepper,
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp)
                    .testTag("add_one_minute_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text("1m", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun RoutineCompleteCelebration(
    state: ActiveTimerUiState,
    onKeepAsDaily: () -> Unit,
    onSetSaveChangesChecked: (Boolean) -> Unit,
    onSetParentAwardedStarOnCompletion: (Boolean) -> Unit = {},
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()
    val showPromoteOption = state.routine?.oneTime == true || state.oneTimeKeptAsDaily
    val showFlexibleStarOption = !state.finishedOnTime && state.routine?.oneTime == false
    val showSaveLiveChangesOption = state.hasLiveRoutineChanges &&
        state.routine?.oneTime == false &&
        state.routine.id.isNotBlank()

    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Illustrated Growing Tree celebrating the finish!
            Box(
                modifier = Modifier
                    .size(230.dp)
                    .clip(RoundedCornerShape(34.dp))
                    .background(Color(0xFFFBF6E9))
                    .pencilBorder(
                        color = if (state.effectiveEarnedStar) sketch.starStroke else sketch.vineGreen,
                        cornerRadius = 34.dp,
                        strokeWidth = 3.5.dp
                    )
            ) {
                AsyncDrawableImage(
                    resId = state.updatedTreeState.stage.illustrationFor(sketch.isChristmas),
                    contentDescription = "Growing tree celebration",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    targetMaxSize = 280.dp
                )
                TreeCanopyStarOverlay(starCount = state.updatedTreeState.totalOnTimeCompletions)
                StarPopCelebrationOverlay(triggerKey = state.starBurstCounter)
            }

            if (state.leveledUpTree) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = sketch.starStroke
                        )
                        Text(
                            text = "Tree Grew to ${state.updatedTreeState.stage.title}!",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            val hasCustomChild = state.childName.isNotBlank() && state.childName != "Kiddo"
            Text(
                text = when {
                    state.finishedOnTime -> "On Time! Golden Star!"
                    state.parentAwardedStarOnCompletion -> stringResource(id = R.string.flexible_star_headline)
                    else -> "All Steps Done!"
                },
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Text(
                text = when {
                    state.finishedOnTime -> if (hasCustomChild) {
                        "Way to go, ${state.childName}! You finished ${state.routine?.title ?: "your routine"} right on time and helped ${state.childName}'s tree grow!"
                    } else {
                        "Way to go! You finished ${state.routine?.title ?: "your routine"} right on time and helped your tree grow!"
                    }
                    state.parentAwardedStarOnCompletion -> if (hasCustomChild) {
                        "Way to stay flexible and finish ${state.routine?.title ?: "your routine"}, ${state.childName}! Your tree still grows today!"
                    } else {
                        "Way to stay flexible and finish ${state.routine?.title ?: "your routine"}! Your tree still grows today!"
                    }
                    else -> if (hasCustomChild) {
                        "Great job finishing every step of ${state.routine?.title ?: "your routine"}, ${state.childName}! Let's try to beat the clock next time!"
                    } else {
                        "Great job finishing every step of ${state.routine?.title ?: "your routine"}! Let's try to beat the clock next time!"
                    }
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilBorder(color = sketch.starStroke, cornerRadius = 22.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.completedStepsCount}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = PencilBox.Mint.stroke
                            )
                            Text(
                                text = "Stars Earned",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.updatedRoutineOnTimeCount}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = sketch.starStroke
                            )
                            Text(
                                text = "Routine On-Time",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.updatedTreeState.totalOnTimeCompletions}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Tree Stars",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SketchDivider()

                    val totalOvertimeSec = state.totalOvertimeSeconds
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (totalOvertimeSec > 0) {
                            PencilBox.Coral.fill.copy(alpha = 0.14f)
                        } else {
                            PencilBox.Mint.fill.copy(alpha = 0.15f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("celebration_overtime_summary")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (totalOvertimeSec > 0) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (totalOvertimeSec > 0) PencilBox.Coral.stroke else PencilBox.Mint.stroke,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (totalOvertimeSec > 0) {
                                        "${stringResource(id = R.string.total_overtime_label)}: ${TreeGrowthEngine.formatDurationHuman(totalOvertimeSec)}"
                                    } else {
                                        stringResource(id = R.string.no_overtime_summary)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (totalOvertimeSec > 0) PencilBox.Coral.stroke else PencilBox.Mint.stroke
                                )
                            }
                            if (totalOvertimeSec > 0 && state.finishedOnTime) {
                                Text(
                                    text = stringResource(id = R.string.caught_up_on_time_note),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PencilBox.Mint.stroke
                                )
                            }
                        }
                    }
                }
            }

            if (state.syncError != null) {
                Text(
                    text = state.syncError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (showFlexibleStarOption) {
                val checked = state.parentAwardedStarOnCompletion
                val checkedSubtitle = if (hasCustomChild) {
                    stringResource(id = R.string.award_flexible_star_checked_format, state.childName)
                } else {
                    stringResource(id = R.string.award_flexible_star_checked_default)
                }
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (checked) accessible.selectedChipFill else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .toggleable(
                            value = checked,
                            role = Role.Checkbox,
                            onValueChange = debouncedValueChange(onValueChange = onSetParentAwardedStarOnCompletion)
                        )
                        .pencilBorder(
                            color = if (checked) accessible.selectedChipBorder else accessible.cardBorder,
                            cornerRadius = 22.dp,
                            strokeWidth = 2.2.dp
                        )
                        .testTag("award_flexible_star_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // onCheckedChange = null so the full card owns merged Role.Checkbox semantics
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(
                                checkedColor = accessible.primaryActionFill,
                                checkmarkColor = accessible.onPrimaryAction
                            )
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.award_flexible_star_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (checked) accessible.onSelectedChip else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (checked) checkedSubtitle else stringResource(id = R.string.award_flexible_star_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (checked) accessible.onSelectedChip else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (showSaveLiveChangesOption) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (state.saveChangesChecked) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .debouncedClickable { onSetSaveChangesChecked(!state.saveChangesChecked) }
                        .pencilBorder(
                            color = if (state.saveChangesChecked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                PencilBox.Tangerine.stroke
                            },
                            cornerRadius = 22.dp,
                            strokeWidth = 2.2.dp
                        )
                        .testTag("save_live_changes_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = state.saveChangesChecked,
                            onCheckedChange = debouncedValueChange(onValueChange = onSetSaveChangesChecked),
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("save_live_changes_checkbox")
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.save_changes_checkbox_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(id = R.string.save_changes_checkbox_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.skippedSegmentIds.isNotEmpty()) {
                                Text(
                                    text = stringResource(id = R.string.save_changes_skips_kept_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            if (showPromoteOption) {
                SketchSecondaryButton(
                    onClick = onKeepAsDaily,
                    enabled = !state.oneTimeKeptAsDaily,
                    tintColor = if (state.oneTimeKeptAsDaily) PencilBox.Mint.fill else PencilBox.Tangerine.fill,
                    strokeColor = if (state.oneTimeKeptAsDaily) PencilBox.Mint.stroke else PencilBox.Tangerine.stroke,
                    cornerRadius = 22.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .testTag("keep_one_time_as_daily_button")
                ) {
                    Icon(
                        imageVector = if (state.oneTimeKeptAsDaily) Icons.Rounded.CheckCircle else Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.oneTimeKeptAsDaily) {
                            "Saved to Daily Routines!"
                        } else {
                            stringResource(id = R.string.keep_as_daily_routine)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            SketchPrimaryButton(
                onClick = onDone,
                fillColor = MaterialTheme.colorScheme.primary,
                strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
                contentColor = MaterialTheme.colorScheme.onPrimary,
                cornerRadius = 26.dp,
                debounceTier = TapDebounceTier.DoneAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .testTag("celebration_done_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(id = R.string.back_to_routines),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }
    }
}
