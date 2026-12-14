package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.ChildProfile
import com.example.data.CustomSketchIcon
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.ScheduleDays
import com.example.domain.RoutineReminderCalculator
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.debouncedValueChange
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import com.example.viewmodel.RoutineEditorState

private enum class EditorSketchpadTarget {
    SEGMENT,
    ROUTINE
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoutineEditorScreen(
    state: RoutineEditorState,
    children: List<ChildProfile> = emptyList(),
    customIcons: List<CustomSketchIcon>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    defaultReminderLeadMinutes: Int = 5,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onIconChange: (String) -> Unit = {},
    onThemeChange: (String) -> Unit,
    onToggleAssignedChild: (String) -> Unit = {},
    onSelectAllChildren: () -> Unit = {},
    onOneTimeChange: (Boolean) -> Unit,
    onTargetTimeEnabledChange: (Boolean) -> Unit,
    onTargetTimeChange: (Int, Int) -> Unit,
    onToggleTargetDay: (Int) -> Unit = {},
    onSetTargetDaysPreset: (List<Int>) -> Unit = {},
    onStartReminderEnabledChange: (Boolean) -> Unit = {},
    onStartReminderMinutesBeforeChange: (Int) -> Unit = {},
    onMoveSegment: (Int, Int) -> Unit,
    onDuplicateSegment: (Int) -> Unit,
    onDeleteSegment: (Int) -> Unit,
    onUpsertSegment: (RoutineSegment, Int?) -> Unit,
    onSaveCustomIcon: (label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit,
    onUpdateCustomIcon: (iconId: String, label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit = { _, l, s, cb -> onSaveCustomIcon(l, s, cb) },
    onDeleteCustomIcon: (String) -> Unit,
    onImportCustomIconsJson: (String) -> Unit = {},
    onPreviewChime: (String) -> Unit,
    onSave: () -> Unit,
    onStartOneTimeNow: () -> Unit,
    onDeleteRoutine: (() -> Unit)?
) {
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()
    val haptics = LocalHapticFeedback.current
    val selectedPalette = RoutinePalettes.fromKey(state.themeKey)
    val selectedRoutineSwatch = PencilBox.fromKey(selectedPalette.defaultSegmentColorKey)
    val listState = rememberLazyListState()

    val segmentKeys = remember(state.segments) {
        state.segments.map { "seg_${it.segmentId}" }
    }
    val dragDropState = rememberLazyColumnDragDropState(
        listState = listState,
        keys = segmentKeys,
        onMove = onMoveSegment
    )

    var editingSegmentIndex by remember { mutableStateOf<Int?>(null) }
    var showSegmentSheet by remember { mutableStateOf(false) }
    var showRoutineIconPicker by remember { mutableStateOf(false) }
    var showSketchpadSheet by remember { mutableStateOf(false) }
    var editingExistingIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var sketchpadTarget by remember { mutableStateOf(EditorSketchpadTarget.SEGMENT) }
    var pendingDrawnIconKey by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        SketchIconButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            ringColor = sketch.barkBrown,
                            modifier = Modifier.testTag("editor_back_button")
                        )
                    },
                    title = {
                        Text(
                            text = when {
                                state.editingRoutineId != null -> "Edit Routine"
                                state.oneTime -> "One-Time Adventure"
                                else -> "New Routine"
                            },
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    actions = {
                        if (onDeleteRoutine != null) {
                            SketchIconButton(
                                onClick = { showDeleteConfirm = true },
                                icon = Icons.Rounded.Delete,
                                contentDescription = stringResource(id = R.string.delete_routine),
                                tint = MaterialTheme.colorScheme.error,
                                ringColor = MaterialTheme.colorScheme.error,
                                washColor = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("delete_routine_button")
                            )
                        }
                    }
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                ) {
                    SketchDivider(color = selectedPalette.stroke.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SketchSecondaryButton(
                            onClick = {
                                editingSegmentIndex = null
                                showSegmentSheet = true
                            },
                            tintColor = selectedPalette.accent,
                            strokeColor = selectedPalette.stroke,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(62.dp)
                                .testTag("add_step_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = selectedPalette.stroke,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(id = R.string.add_step),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        if (state.oneTime && state.editingRoutineId == null) {
                            SketchPrimaryButton(
                                onClick = onStartOneTimeNow,
                                enabled = !state.isSaving,
                                fillColor = selectedPalette.accent,
                                strokeColor = selectedPalette.stroke,
                                contentColor = Color(0xFFFFFDF7),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(62.dp)
                                    .testTag("start_one_time_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(id = R.string.start_now),
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        } else {
                            SketchPrimaryButton(
                                onClick = onSave,
                                enabled = !state.isSaving,
                                fillColor = selectedPalette.accent,
                                strokeColor = selectedPalette.stroke,
                                contentColor = Color(0xFFFFFDF7),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(62.dp)
                                    .testTag("save_routine_button")
                            ) {
                                if (state.isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = Color(0xFFFFFDF7),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(
                                        text = stringResource(id = R.string.save_routine),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (state.errorMessage != null) {
                        item(key = "error_banner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pencilWashBackground(
                                        paperBase = MaterialTheme.colorScheme.errorContainer,
                                        washColor = MaterialTheme.colorScheme.error,
                                        cornerRadius = 18.dp,
                                        hatchAlpha = 0.08f
                                    )
                                    .pencilBorder(
                                        color = MaterialTheme.colorScheme.error,
                                        cornerRadius = 18.dp,
                                        strokeWidth = 2.dp
                                    )
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Routine Name & Card Color Swatches
                    item(key = "routine_meta") {
                        val cardShadow = if (sketch.isDark) Color(0x44080A12) else selectedPalette.stroke.copy(alpha = 0.14f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilWashBackground(
                                    paperBase = MaterialTheme.colorScheme.surface,
                                    washColor = selectedPalette.accent,
                                    cornerRadius = 26.dp,
                                    shadowColor = cardShadow,
                                    hatchAlpha = if (sketch.isDark) 0.14f else 0.10f,
                                    accentStripeColor = selectedPalette.accent
                                )
                                .pencilBorder(
                                    color = selectedPalette.stroke,
                                    cornerRadius = 26.dp,
                                    strokeWidth = 2.3.dp,
                                    dashed = state.oneTime,
                                    seed = 0.9f
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(82.dp)
                                            .debouncedClickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = ripple(bounded = false, radius = 42.dp)
                                            ) { showRoutineIconPicker = true }
                                            .testTag("routine_editor_icon_slot"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        SketchStepIconBadge(
                                            iconKey = state.iconKey.ifBlank {
                                                state.segments.lastOrNull()?.iconKey ?: "star"
                                            },
                                            customIconsByKey = customIconsByKey,
                                            contentDescription = stringResource(id = R.string.tap_to_change_icon),
                                            swatch = selectedRoutineSwatch,
                                            size = 78.dp,
                                            iconSize = 40.dp,
                                            dashed = state.oneTime
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = selectedPalette.stroke,
                                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                                            shadowElevation = 2.dp,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Edit,
                                                    contentDescription = null,
                                                    tint = Color(0xFFFFFDF7),
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = state.title,
                                            onValueChange = onTitleChange,
                                            label = { Text("Routine name") },
                                            placeholder = {
                                                Text(
                                                    if (state.oneTime) "e.g. Baking Cookies or Craft Time"
                                                    else "e.g. Morning Preschool or Bedtime"
                                                )
                                            },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("routine_title_input")
                                        )
                                        Text(
                                            text = stringResource(id = R.string.tap_to_change_icon),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Card Color",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = selectedPalette.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = selectedPalette.stroke
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        RoutinePalettes.all.forEach { pal ->
                                            ColoredPencilSwatchCircle(
                                                fillColor = pal.accent,
                                                strokeColor = pal.stroke,
                                                selected = pal.key == state.themeKey,
                                                label = pal.label,
                                                onClick = { onThemeChange(pal.key) }
                                            )
                                        }
                                    }
                                }

                                if (children.size > 1) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = stringResource(id = R.string.assign_to_children_title),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val allSelected = state.assignedChildIds.isEmpty()
                                            FilterChip(
                                                selected = allSelected,
                                                onClick = debouncedClick(onClick = onSelectAllChildren),
                                                label = { Text(stringResource(id = R.string.all_kids_chip)) },
                                                modifier = Modifier.testTag("assign_child_all")
                                            )
                                            children.forEach { child ->
                                                val isAssigned = child.id in state.assignedChildIds
                                                FilterChip(
                                                    selected = isAssigned,
                                                    onClick = debouncedClick { onToggleAssignedChild(child.id) },
                                                    label = { Text(child.name) },
                                                    modifier = Modifier.testTag("assign_child_${child.id}")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // One-Time Routine toggle card
                    item(key = "one_time_card") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilWashBackground(
                                    paperBase = MaterialTheme.colorScheme.surface,
                                    washColor = PencilBox.Tangerine.fill,
                                    cornerRadius = 24.dp,
                                    hatchAlpha = if (state.oneTime) 0.14f else 0.05f
                                )
                                .pencilBorder(
                                    color = if (state.oneTime) PencilBox.Tangerine.stroke else MaterialTheme.colorScheme.outline,
                                    cornerRadius = 24.dp,
                                    strokeWidth = 2.dp,
                                    dashed = state.oneTime,
                                    seed = 2.4f
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = PencilBox.Tangerine.stroke
                                    )
                                    Column {
                                        Text(
                                            text = "One-Time Adventure",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "Auto-clears after finishing (great for baking cookies!)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = state.oneTime,
                                    onCheckedChange = debouncedValueChange(onValueChange = onOneTimeChange),
                                    modifier = Modifier.testTag("one_time_routine_switch")
                                )
                            }
                        }
                    }

                    // Target Finish Time & Smart Flex Configuration
                    item(key = "target_time_card") {
                        val cardShadow = if (sketch.isDark) Color(0x44080A12) else sketch.barkBrown.copy(alpha = 0.12f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilWashBackground(
                                    paperBase = MaterialTheme.colorScheme.surface,
                                    washColor = sketch.barkBrown,
                                    cornerRadius = 24.dp,
                                    shadowColor = cardShadow,
                                    hatchAlpha = if (sketch.isDark) 0.10f else 0.06f
                                )
                                .pencilBorder(
                                    color = MaterialTheme.colorScheme.outline,
                                    cornerRadius = 24.dp,
                                    strokeWidth = 2.dp,
                                    seed = 1.8f
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Column {
                                            Text(
                                                text = "Target Finish Time",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                text = "Running late shrinks flexible time before dropping steps",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = state.targetTimeEnabled,
                                        onCheckedChange = debouncedValueChange(onValueChange = onTargetTimeEnabledChange),
                                        modifier = Modifier.testTag("target_time_switch")
                                    )
                                }

                                if (state.targetTimeEnabled) {
                                    TargetClockPickerRow(
                                        hour24 = state.targetHour,
                                        minute = state.targetMinute,
                                        onTimeChange = onTargetTimeChange
                                    )

                                    if (!state.oneTime) {
                                        SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))

                                        val normalizedDays = ScheduleDays.normalize(state.targetDays)
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(id = R.string.scheduled_days_title),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = ScheduleDays.formatSummary(normalizedDays),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = accessible.accentText
                                                )
                                            }

                                            // Quick presets
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                AccessibleChoicePill(
                                                    label = "Every Day",
                                                    selected = normalizedDays.isEmpty(),
                                                    onClick = { onSetTargetDaysPreset(emptyList()) },
                                                    modifier = Modifier.testTag("schedule_preset_daily")
                                                )
                                                AccessibleChoicePill(
                                                    label = "Weekdays",
                                                    selected = normalizedDays == ScheduleDays.WEEKDAYS,
                                                    onClick = { onSetTargetDaysPreset(ScheduleDays.WEEKDAYS) },
                                                    modifier = Modifier.testTag("schedule_preset_weekdays")
                                                )
                                                AccessibleChoicePill(
                                                    label = "Weekends",
                                                    selected = normalizedDays == ScheduleDays.WEEKENDS,
                                                    onClick = { onSetTargetDaysPreset(ScheduleDays.WEEKENDS) },
                                                    modifier = Modifier.testTag("schedule_preset_weekends")
                                                )
                                            }

                                            // 7 WCAG-compliant >= 48dp 3-letter day chips in FlowRow
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                ScheduleDays.UI_ORDER.forEach { isoDay ->
                                                    val isDaySelected = normalizedDays.isEmpty() || isoDay in normalizedDays
                                                    AccessibleChoicePill(
                                                        label = ScheduleDays.shortLabel(isoDay),
                                                        selected = isDaySelected,
                                                        onClick = { onToggleTargetDay(isoDay) },
                                                        contentDesc = ScheduleDays.fullLabel(isoDay),
                                                        modifier = Modifier.testTag("schedule_day_$isoDay")
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))

                                    // Section B: Calculated Start Time & Configurable Start-Time Reminder
                                    val (recStartH, recStartM) = RoutineReminderCalculator.computeRecommendedStartClock(
                                        targetHour = state.targetHour,
                                        targetMinute = state.targetMinute,
                                        totalDurationSeconds = state.totalDurationSeconds
                                    )
                                    val recStartText = RoutineReminderCalculator.formatClock12Hour(recStartH, recStartM)
                                    val targetFinishText = RoutineReminderCalculator.formatClock12Hour(
                                        state.targetHour,
                                        state.targetMinute
                                    )
                                    val effectiveLead = if (state.startReminderMinutesBefore == Routine.USE_DEFAULT_REMINDER_MINUTES) {
                                        defaultReminderLeadMinutes
                                    } else {
                                        state.startReminderMinutesBefore.coerceIn(0, 120)
                                    }
                                    val (remH, remM) = RoutineReminderCalculator.computeReminderClock(
                                        targetHour = state.targetHour,
                                        targetMinute = state.targetMinute,
                                        totalDurationSeconds = state.totalDurationSeconds,
                                        leadMinutes = effectiveLead
                                    )
                                    val reminderTimeText = RoutineReminderCalculator.formatClock12Hour(remH, remM)

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Start by $recStartText to finish by $targetFinishText (${TreeGrowthEngine.formatDurationHuman(state.totalDurationSeconds)})",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                            )
                                        }

                                        NotificationToggleRow(
                                            title = stringResource(id = R.string.start_reminder_title),
                                            subtitle = if (state.startReminderEnabled) {
                                                if (effectiveLead == 0) {
                                                    "Notifies at $reminderTimeText (at start time)"
                                                } else {
                                                    "Notifies at $reminderTimeText ($effectiveLead min early)"
                                                }
                                            } else {
                                                "Get a reminder when it's time to begin"
                                            },
                                            checked = state.startReminderEnabled,
                                            onCheckedChange = onStartReminderEnabledChange,
                                            modifier = Modifier.testTag("start_reminder_switch")
                                        )

                                        AnimatedVisibility(visible = state.startReminderEnabled) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                AccessibleChoicePill(
                                                    label = if (defaultReminderLeadMinutes == 0) {
                                                        "Default (At start)"
                                                    } else {
                                                        "Default (${defaultReminderLeadMinutes}m)"
                                                    },
                                                    selected = state.startReminderMinutesBefore == Routine.USE_DEFAULT_REMINDER_MINUTES,
                                                    onClick = {
                                                        onStartReminderMinutesBeforeChange(Routine.USE_DEFAULT_REMINDER_MINUTES)
                                                    },
                                                    modifier = Modifier.testTag("routine_reminder_lead_default")
                                                )
                                                Routine.REMINDER_LEAD_OPTIONS.forEach { mins ->
                                                    val label = if (mins == 0) "At start" else "${mins}m early"
                                                    AccessibleChoicePill(
                                                        label = label,
                                                        selected = state.startReminderMinutesBefore == mins,
                                                        onClick = { onStartReminderMinutesBeforeChange(mins) },
                                                        modifier = Modifier.testTag("routine_reminder_lead_$mins")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Steps Header
                    item(key = "steps_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "Steps (${state.segments.size})",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Drag handle to reorder · Tap a step to edit",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = TreeGrowthEngine.formatDurationHuman(state.totalDurationSeconds),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    // Draggable Step Cards
                    itemsIndexed(
                        items = state.segments,
                        key = { _, seg -> "seg_${seg.segmentId}" }
                    ) { index, segment ->
                        val itemKey = "seg_${segment.segmentId}"
                        val isDragging = dragDropState.draggingKey == itemKey
                        val scale by animateFloatAsState(
                            targetValue = if (isDragging) 1.03f else 1f,
                            label = "step_drag_scale"
                        )
                        val elevation by animateDpAsState(
                            targetValue = if (isDragging) 12.dp else 0.dp,
                            label = "step_drag_elevation"
                        )

                        EditableSegmentRow(
                            segment = segment,
                            customIconsByKey = customIconsByKey,
                            totalCount = state.segments.size,
                            isDragging = isDragging,
                            modifier = Modifier
                                .then(if (!isDragging) Modifier.animateItem() else Modifier)
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragDropState.draggingOffsetY else 0f
                                    scaleX = scale
                                    scaleY = scale
                                    shadowElevation = elevation.toPx()
                                },
                            dragHandleModifier = Modifier
                                .pointerInput(itemKey) {
                                    detectDragGestures(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragDropState.startDrag(itemKey)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val swapped = dragDropState.dragBy(dragAmount.y)
                                            if (swapped) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        },
                                        onDragEnd = { dragDropState.endDrag() },
                                        onDragCancel = { dragDropState.endDrag() }
                                    )
                                },
                            onEdit = {
                                editingSegmentIndex = index
                                showSegmentSheet = true
                            },
                            onDuplicate = { onDuplicateSegment(index) },
                            onDelete = { onDeleteSegment(index) }
                        )
                    }

                    if (state.oneTime && state.editingRoutineId == null) {
                        item(key = "save_one_time_later") {
                            SketchSecondaryButton(
                                onClick = onSave,
                                enabled = !state.isSaving,
                                tintColor = selectedPalette.accent,
                                strokeColor = selectedPalette.stroke,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("save_one_time_later_button")
                            ) {
                                Text(
                                    text = "Save to One-Time List for Later",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRoutineIconPicker) {
        ModalBottomSheet(
            onDismissRequest = { showRoutineIconPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("routine_icon_picker_sheet"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        SketchStepIconBadge(
                            iconKey = state.iconKey.ifBlank {
                                state.segments.lastOrNull()?.iconKey ?: "star"
                            },
                            customIconsByKey = customIconsByKey,
                            contentDescription = stringResource(id = R.string.routine_icon_label),
                            swatch = selectedRoutineSwatch,
                            size = 56.dp,
                            iconSize = 30.dp,
                            dashed = state.oneTime
                        )
                        Column {
                            Text(
                                text = stringResource(id = R.string.choose_routine_icon_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = state.title.ifBlank { stringResource(id = R.string.routine_icon_label) },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    SketchPrimaryButton(
                        onClick = { showRoutineIconPicker = false },
                        fillColor = selectedPalette.accent,
                        strokeColor = selectedPalette.stroke,
                        contentColor = Color(0xFFFFFDF7),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("routine_icon_picker_done_button")
                    ) {
                        Text(
                            text = stringResource(id = R.string.done),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }

                StepIconPickerBlock(
                    selectedIconKey = state.iconKey,
                    activeSwatch = selectedRoutineSwatch,
                    customIcons = customIcons,
                    onSelectIcon = { iconKey, _ ->
                        onIconChange(iconKey)
                    },
                    onOpenSketchpad = {
                        editingExistingIcon = null
                        sketchpadTarget = EditorSketchpadTarget.ROUTINE
                        showSketchpadSheet = true
                    },
                    onEditCustomIcon = { icon ->
                        editingExistingIcon = icon
                        sketchpadTarget = EditorSketchpadTarget.ROUTINE
                        showSketchpadSheet = true
                    },
                    onSaveCustomIcon = onSaveCustomIcon,
                    onDeleteCustomIcon = onDeleteCustomIcon,
                    onImportCustomIconsJson = onImportCustomIconsJson
                )

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showSegmentSheet) {
        val initial = editingSegmentIndex?.let { state.segments.getOrNull(it) }
        ModalBottomSheet(
            onDismissRequest = { showSegmentSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SegmentEditorSheetContent(
                initialSegment = initial,
                defaultColorKey = selectedPalette.defaultSegmentColorKey,
                customIcons = customIcons,
                customIconsByKey = customIconsByKey,
                pendingSelectedIconKey = pendingDrawnIconKey,
                onConsumePendingIconKey = { pendingDrawnIconKey = null },
                onOpenSketchpad = {
                    editingExistingIcon = null
                    sketchpadTarget = EditorSketchpadTarget.SEGMENT
                    showSketchpadSheet = true
                },
                onEditCustomIcon = { icon ->
                    editingExistingIcon = icon
                    sketchpadTarget = EditorSketchpadTarget.SEGMENT
                    showSketchpadSheet = true
                },
                onSaveCustomIcon = onSaveCustomIcon,
                onImportCustomIconsJson = onImportCustomIconsJson,
                onDeleteCustomIcon = onDeleteCustomIcon,
                onPreviewChime = onPreviewChime,
                onSave = { updated ->
                    onUpsertSegment(updated, editingSegmentIndex)
                    showSegmentSheet = false
                }
            )
        }
    }

    if (showSketchpadSheet) {
        val editIcon = editingExistingIcon
        FullScreenSketchpadDialog(
            initialLabel = editIcon?.label.orEmpty(),
            initialStrokesData = editIcon?.strokesData,
            isEditingExisting = editIcon != null,
            onCancel = {
                showSketchpadSheet = false
                editingExistingIcon = null
            },
            onSaveDrawing = { label, strokesData ->
                val target = sketchpadTarget
                if (editIcon != null) {
                    onUpdateCustomIcon(editIcon.id, label, strokesData) { saved ->
                        if (target == EditorSketchpadTarget.ROUTINE) {
                            onIconChange(saved.iconKey)
                        } else {
                            pendingDrawnIconKey = saved.iconKey
                        }
                    }
                } else {
                    onSaveCustomIcon(label, strokesData) { saved ->
                        if (target == EditorSketchpadTarget.ROUTINE) {
                            onIconChange(saved.iconKey)
                        } else {
                            pendingDrawnIconKey = saved.iconKey
                        }
                    }
                }
                showSketchpadSheet = false
                editingExistingIcon = null
            },
            onSaveAsCopy = if (editIcon != null) {
                { label, strokesData ->
                    val target = sketchpadTarget
                    onSaveCustomIcon(label, strokesData) { saved ->
                        if (target == EditorSketchpadTarget.ROUTINE) {
                            onIconChange(saved.iconKey)
                        } else {
                            pendingDrawnIconKey = saved.iconKey
                        }
                    }
                    showSketchpadSheet = false
                    editingExistingIcon = null
                }
            } else {
                null
            }
        )
    }

    if (showDeleteConfirm && onDeleteRoutine != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this routine?") },
            text = { Text("This will remove \"${state.title}\" and its steps.") },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        showDeleteConfirm = false
                        onDeleteRoutine()
                    },
                    modifier = Modifier.testTag("confirm_delete_routine_button")
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = debouncedClick { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TargetClockPickerRow(
    hour24: Int,
    minute: Int,
    onTimeChange: (Int, Int) -> Unit
) {
    val isPm = hour24 >= 12
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SketchSecondaryButton(
                    onClick = {
                        val nextHour = (hour24 + 23) % 24
                        onTimeChange(nextHour, minute)
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    debounceTier = TapDebounceTier.Stepper,
                    modifier = Modifier.height(50.dp)
                ) { Text("-1h", style = MaterialTheme.typography.titleSmall) }

                Text(
                    text = "%d:%02d %s".format(hour12, minute, if (isPm) "PM" else "AM"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )

                SketchSecondaryButton(
                    onClick = {
                        val nextHour = (hour24 + 1) % 24
                        onTimeChange(nextHour, minute)
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    debounceTier = TapDebounceTier.Stepper,
                    modifier = Modifier.height(50.dp)
                ) { Text("+1h", style = MaterialTheme.typography.titleSmall) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !isPm,
                    onClick = debouncedClick { if (isPm) onTimeChange(hour24 - 12, minute) },
                    label = { Text("AM") }
                )
                FilterChip(
                    selected = isPm,
                    onClick = debouncedClick { if (!isPm) onTimeChange(hour24 + 12, minute) },
                    label = { Text("PM") }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0, 15, 30, 45).forEach { minOption ->
                FilterChip(
                    selected = minute == minOption,
                    onClick = debouncedClick { onTimeChange(hour24, minOption) },
                    label = { Text(":%02d".format(minOption)) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun EditableSegmentRow(
    segment: RoutineSegment,
    customIconsByKey: Map<String, CustomSketchIcon>,
    totalCount: Int,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val swatch = PencilBox.fromKey(segment.colorKey)
    val shadowColor = if (sketch.isDark) {
        Color(0x55080A12)
    } else {
        swatch.stroke.copy(alpha = if (isDragging) 0.28f else 0.14f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = swatch.fill,
                cornerRadius = 22.dp,
                shadowColor = shadowColor,
                hatchAlpha = if (isDragging) 0.22f else if (sketch.isDark) 0.15f else 0.11f
            )
            .clip(RoundedCornerShape(22.dp))
            .debouncedClickable(onClick = onEdit)
            .pencilBorder(
                color = if (isDragging) MaterialTheme.colorScheme.primary else swatch.stroke,
                cornerRadius = 22.dp,
                strokeWidth = if (isDragging) 3.dp else 2.dp,
                dashed = segment.flexible && !isDragging,
                seed = segment.segmentId.hashCode().toFloat()
            )
            .testTag("editable_step_${segment.segmentId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = dragHandleModifier
                    .size(48.dp)
                    .testTag("drag_handle_${segment.segmentId}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragIndicator,
                    contentDescription = "Drag to reorder ${segment.title}",
                    tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }

            SketchStepIconBadge(
                iconKey = segment.iconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = segment.title,
                swatch = swatch,
                size = 48.dp,
                iconSize = 25.dp,
                dashed = segment.flexible
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = segment.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        if (segment.isCountedFlex) {
                            val unitMin = (segment.flexUnitSeconds / 60).coerceAtLeast(1)
                            append("${segment.flexUnitCount} × ${unitMin}m (${TreeGrowthEngine.formatDurationHuman(segment.effectivePlannedSeconds)}) · Flex")
                        } else {
                            append(TreeGrowthEngine.formatDurationHuman(segment.effectivePlannedSeconds))
                            if (segment.flexible) append(" · Flexible")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (segment.flexible) PencilBox.Lavender.stroke else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                SketchIconButton(
                    onClick = onDuplicate,
                    icon = Icons.Rounded.ContentCopy,
                    contentDescription = "Duplicate ${segment.title}",
                    tint = swatch.stroke,
                    ringColor = swatch.stroke,
                    washColor = swatch.fill,
                    iconSize = 19.dp,
                    modifier = Modifier.testTag("copy_step_${segment.segmentId}")
                )
                SketchIconButton(
                    onClick = onDelete,
                    enabled = totalCount > 1,
                    icon = Icons.Rounded.Delete,
                    contentDescription = "Remove ${segment.title}",
                    tint = if (totalCount > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                    ringColor = if (totalCount > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                    washColor = if (totalCount > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                    iconSize = 20.dp,
                    modifier = Modifier.testTag("delete_step_${segment.segmentId}")
                )
            }
        }
    }
}
