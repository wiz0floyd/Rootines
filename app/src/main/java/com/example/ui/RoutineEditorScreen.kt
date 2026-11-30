package com.example.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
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
import com.example.data.RoutineSegment
import com.example.domain.MaterialIconCatalog
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import com.example.viewmodel.RoutineEditorState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineEditorScreen(
    state: RoutineEditorState,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onThemeChange: (String) -> Unit,
    onTargetTimeEnabledChange: (Boolean) -> Unit,
    onTargetTimeChange: (Int, Int) -> Unit,
    onMoveSegment: (Int, Int) -> Unit,
    onDuplicateSegment: (Int) -> Unit,
    onDeleteSegment: (Int) -> Unit,
    onUpsertSegment: (RoutineSegment, Int?) -> Unit,
    onPreviewChime: (String) -> Unit,
    onSave: () -> Unit,
    onDeleteRoutine: (() -> Unit)?
) {
    val sketch = LocalSketchbookColors.current
    val haptics = LocalHapticFeedback.current
    val selectedPalette = RoutinePalettes.fromKey(state.themeKey)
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
                            text = if (state.editingRoutineId == null) "New Routine" else "Edit Routine",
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_step_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = selectedPalette.stroke
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(id = R.string.add_step),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        SketchPrimaryButton(
                            onClick = onSave,
                            enabled = !state.isSaving,
                            fillColor = selectedPalette.accent,
                            strokeColor = selectedPalette.stroke,
                            contentColor = Color(0xFFFFFDF7),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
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
                                    seed = 0.9f
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                OutlinedTextField(
                                    value = state.title,
                                    onValueChange = onTitleChange,
                                    label = { Text("Routine name") },
                                    placeholder = { Text("e.g. Morning Preschool or Bedtime") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("routine_title_input")
                                )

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
                                            style = MaterialTheme.typography.labelMedium,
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
                            }
                        }
                    }

                    // Target Finish Time & Auto-Trim Configuration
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
                                                text = "Running late auto-trims flexible steps",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = state.targetTimeEnabled,
                                        onCheckedChange = onTargetTimeEnabledChange,
                                        modifier = Modifier.testTag("target_time_switch")
                                    )
                                }

                                if (state.targetTimeEnabled) {
                                    TargetClockPickerRow(
                                        hour24 = state.targetHour,
                                        minute = state.targetMinute,
                                        onTimeChange = onTargetTimeChange
                                    )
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

                    // Draggable Step Cards (Drag Handle on left, Copy + Delete on right)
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
                }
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
                onPreviewChime = onPreviewChime,
                onSave = { updated ->
                    onUpsertSegment(updated, editingSegmentIndex)
                    showSegmentSheet = false
                }
            )
        }
    }

    if (showDeleteConfirm && onDeleteRoutine != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this routine?") },
            text = { Text("This will remove \"${state.title}\" and its steps.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteRoutine()
                    },
                    modifier = Modifier.testTag("confirm_delete_routine_button")
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(44.dp)
                ) { Text("-1h", style = MaterialTheme.typography.labelLarge) }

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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(44.dp)
                ) { Text("+1h", style = MaterialTheme.typography.labelLarge) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !isPm,
                    onClick = { if (isPm) onTimeChange(hour24 - 12, minute) },
                    label = { Text("AM") }
                )
                FilterChip(
                    selected = isPm,
                    onClick = { if (!isPm) onTimeChange(hour24 + 12, minute) },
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
                    onClick = { onTimeChange(hour24, minOption) },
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
            .clickable(onClick = onEdit)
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
                .padding(start = 4.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Leading drag handle for drag-and-drop ordering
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

            SketchIconBadge(
                icon = MaterialIconCatalog.iconFor(segment.iconKey),
                contentDescription = segment.title,
                swatch = swatch,
                size = 44.dp,
                iconSize = 23.dp,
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
                        append(TreeGrowthEngine.formatDurationHuman(segment.durationSeconds))
                        if (segment.flexible) append(" · Flexible")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (segment.flexible) PencilBox.Lavender.stroke else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Copy icon (replaces the old up/down arrows) + Delete icon
            Row(verticalAlignment = Alignment.CenterVertically) {
                SketchIconButton(
                    onClick = onDuplicate,
                    icon = Icons.Rounded.ContentCopy,
                    contentDescription = "Duplicate ${segment.title}",
                    tint = swatch.stroke,
                    ringColor = swatch.stroke,
                    washColor = swatch.fill,
                    iconSize = 18.dp,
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
                    iconSize = 19.dp,
                    modifier = Modifier.testTag("delete_step_${segment.segmentId}")
                )
            }
        }
    }
}
