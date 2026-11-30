package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RoutineSegment
import com.example.domain.MaterialIconCatalog
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.pencilBorder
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
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onDuplicateSegment: (Int) -> Unit,
    onDeleteSegment: (Int) -> Unit,
    onUpsertSegment: (RoutineSegment, Int?) -> Unit,
    onPreviewChime: (String) -> Unit,
    onSave: () -> Unit,
    onDeleteRoutine: (() -> Unit)?
) {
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
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("editor_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    title = {
                        Text(
                            text = if (state.editingRoutineId == null) "New Routine" else "Edit Routine",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    actions = {
                        if (onDeleteRoutine != null) {
                            IconButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier.testTag("delete_routine_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = stringResource(id = R.string.delete_routine),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                editingSegmentIndex = null
                                showSegmentSheet = true
                            },
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_step_button"),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(id = R.string.add_step),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Button(
                            onClick = onSave,
                            enabled = !state.isSaving,
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("save_routine_button"),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            if (state.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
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
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }

                    // Routine Name & Pencil Theme Palette
                    item(key = "routine_meta") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilBorder(
                                    color = RoutinePalettes.fromKey(state.themeKey).stroke,
                                    cornerRadius = 24.dp
                                ),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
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
                                    Text(
                                        text = "Colored-Pencil Card Theme",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RoutinePalettes.all.forEach { pal ->
                                            val selected = pal.key == state.themeKey
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(CircleShape)
                                                    .background(pal.accent)
                                                    .clickable { onThemeChange(pal.key) }
                                                    .pencilBorder(
                                                        color = if (selected) {
                                                            MaterialTheme.colorScheme.onBackground
                                                        } else {
                                                            pal.stroke
                                                        },
                                                        cornerRadius = 22.dp,
                                                        strokeWidth = if (selected) 3.dp else 1.5.dp
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = pal.label,
                                                        tint = Color(0xFFFFFDF7)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Target Finish Time & Auto-Trim Configuration
                    item(key = "target_time_card") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilBorder(
                                    color = MaterialTheme.colorScheme.outline,
                                    cornerRadius = 24.dp
                                ),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface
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
                                                text = "Running late auto-trims flexible steps (like extra books)",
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

                    // Segments Header
                    item(key = "steps_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Steps (${state.segments.size})",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Total: ${TreeGrowthEngine.formatDurationHuman(state.totalDurationSeconds)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Ordered Segment Cards
                    itemsIndexed(
                        items = state.segments,
                        key = { index, seg -> "${seg.segmentId}_$index" }
                    ) { index, segment ->
                        EditableSegmentRow(
                            segment = segment,
                            index = index,
                            totalCount = state.segments.size,
                            onEdit = {
                                editingSegmentIndex = index
                                showSegmentSheet = true
                            },
                            onMoveUp = { onMoveUp(index) },
                            onMoveDown = { onMoveDown(index) },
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
            text = { Text("This will remove \"${state.title}\" and its steps from your account.") },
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
                FilledTonalButton(
                    onClick = {
                        val nextHour = (hour24 + 23) % 24
                        onTimeChange(nextHour, minute)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("-1h") }

                Text(
                    text = "%d:%02d %s".format(hour12, minute, if (isPm) "PM" else "AM"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )

                FilledTonalButton(
                    onClick = {
                        val nextHour = (hour24 + 1) % 24
                        onTimeChange(nextHour, minute)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("+1h") }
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

        // Minute quick selector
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
    index: Int,
    totalCount: Int,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val swatch = PencilBox.fromKey(segment.colorKey)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onEdit)
            .pencilBorder(
                color = swatch.stroke,
                cornerRadius = 22.dp,
                strokeWidth = 2.dp,
                dashed = segment.flexible
            ),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(swatch.fill.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = MaterialIconCatalog.iconFor(segment.iconKey),
                    contentDescription = segment.title,
                    tint = swatch.stroke,
                    modifier = Modifier.size(26.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = segment.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = buildString {
                        append(TreeGrowthEngine.formatDurationHuman(segment.durationSeconds))
                        if (segment.flexible) append(" · Flexible (auto-trims)")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (segment.flexible) PencilBox.Lavender.stroke else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move up",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move down",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDuplicate) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Duplicate step",
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    enabled = totalCount > 1
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Remove step",
                        tint = if (totalCount > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
