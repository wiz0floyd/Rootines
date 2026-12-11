package com.example.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.CustomSketchIcon
import com.example.data.RoutineSegment
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import com.example.viewmodel.ActiveTimerUiState

/**
 * Tactile bottom sheet for editing an active routine mid-run:
 * reorder steps, mark future steps for skip (or bring them back), adjust step lengths,
 * or add a brand-new step — all one-time by default with an optional Save Changes checkbox at completion.
 */
@Composable
fun LiveRoutineEditSheetContent(
    state: ActiveTimerUiState,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onMoveSegment: (fromIndex: Int, toIndex: Int) -> Unit,
    onToggleSkipSegment: (segmentId: String) -> Unit,
    onAdjustSegmentDuration: (segmentId: String, deltaSeconds: Int) -> Unit,
    onAddStepClick: () -> Unit,
    onDone: () -> Unit
) {
    val segments = state.routine?.segments.orEmpty()
    val sketch = LocalSketchbookColors.current
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()

    val itemKeys = remember(segments) { segments.map { "live_edit_${it.segmentId}" } }
    val dragDropState = rememberLazyColumnDragDropState(
        listState = listState,
        keys = itemKeys,
        onMove = onMoveSegment
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.edit_run_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(id = R.string.edit_run_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            SketchSecondaryButton(
                onClick = onDone,
                tintColor = sketch.barkBrown,
                strokeColor = sketch.barkBrown,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("live_edit_done_button")
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }

        // Scrollable + draggable list of steps
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            itemsIndexed(
                items = segments,
                key = { _, seg -> "live_edit_${seg.segmentId}" }
            ) { index, segment ->
                val itemKey = "live_edit_${segment.segmentId}"
                val isDragging = dragDropState.draggingKey == itemKey
                val isCurrent = index == state.currentSegmentIndex
                val isCompleted = segment.segmentId in state.completedSegmentIds
                val isSkipped = segment.segmentId in state.skippedSegmentIds
                val isTrimmed = segment.segmentId in state.trimmedSegmentIds

                val scale by animateFloatAsState(
                    targetValue = if (isDragging) 1.03f else 1f,
                    label = "live_step_drag_scale"
                )
                val elevation by animateDpAsState(
                    targetValue = if (isDragging) 10.dp else 0.dp,
                    label = "live_step_drag_elevation"
                )

                LiveEditableStepRow(
                    segment = segment,
                    index = index,
                    totalCount = segments.size,
                    isCurrent = isCurrent,
                    isCompleted = isCompleted,
                    isSkipped = isSkipped,
                    isTrimmed = isTrimmed,
                    isDragging = isDragging,
                    effectiveDurationSeconds = if (isCurrent) {
                        (state.totalMillisInSegment / 1000L).toInt().coerceAtLeast(60)
                    } else {
                        state.effectiveDurationFor(segment, index)
                    },
                    customIconsByKey = customIconsByKey,
                    modifier = Modifier
                        .then(if (!isDragging) Modifier.animateItem() else Modifier)
                        .zIndex(if (isDragging) 10f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragDropState.draggingOffsetY else 0f
                            scaleX = scale
                            scaleY = scale
                            shadowElevation = elevation.toPx()
                        },
                    dragHandleModifier = Modifier.pointerInput(itemKey) {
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
                    onMoveUp = {
                        if (index > 0) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onMoveSegment(index, index - 1)
                        }
                    },
                    onMoveDown = {
                        if (index < segments.lastIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onMoveSegment(index, index + 1)
                        }
                    },
                    onToggleSkip = { onToggleSkipSegment(segment.segmentId) },
                    onAdjustDuration = { delta -> onAdjustSegmentDuration(segment.segmentId, delta) }
                )
            }
        }

        // Bottom Add Step action
        SketchPrimaryButton(
            onClick = onAddStepClick,
            fillColor = MaterialTheme.colorScheme.primary,
            strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
            contentColor = MaterialTheme.colorScheme.onPrimary,
            cornerRadius = 22.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .testTag("live_add_step_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(id = R.string.add_step),
                style = MaterialTheme.typography.titleMedium
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun LiveEditableStepRow(
    segment: RoutineSegment,
    index: Int,
    totalCount: Int,
    isCurrent: Boolean,
    isCompleted: Boolean,
    isSkipped: Boolean,
    isTrimmed: Boolean,
    isDragging: Boolean,
    effectiveDurationSeconds: Int,
    customIconsByKey: Map<String, CustomSketchIcon>,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleSkip: () -> Unit,
    onAdjustDuration: (Int) -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val swatch = PencilBox.fromKey(segment.colorKey)
    val canAdjustDuration = !isCompleted && !isSkipped && !isTrimmed
    val canSkip = !isCompleted && !isCurrent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isSkipped || isTrimmed) 0.72f else 1f)
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = when {
                    isSkipped -> sketch.trimmedStroke
                    isCompleted -> sketch.starGold
                    else -> swatch.fill
                },
                cornerRadius = 20.dp,
                hatchAlpha = if (isDragging) 0.22f else if (isCurrent) 0.18f else 0.09f
            )
            .pencilBorder(
                color = when {
                    isDragging -> MaterialTheme.colorScheme.primary
                    isCurrent -> swatch.stroke
                    isSkipped -> sketch.trimmedStroke
                    isCompleted -> sketch.starStroke
                    else -> swatch.stroke.copy(alpha = 0.65f)
                },
                cornerRadius = 20.dp,
                strokeWidth = if (isCurrent || isDragging) 2.6.dp else 1.8.dp,
                dashed = isSkipped || isTrimmed,
                seed = segment.segmentId.hashCode().toFloat()
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("live_edit_row_${segment.segmentId}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Drag handle
                Box(
                    modifier = dragHandleModifier
                        .size(48.dp)
                        .testTag("live_drag_handle_${segment.segmentId}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = "Drag to reorder ${segment.title}",
                        tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Icon badge
                if (isCompleted) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(21.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = sketch.starStroke,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                } else {
                    SketchStepIconBadge(
                        iconKey = segment.iconKey,
                        customIconsByKey = customIconsByKey,
                        contentDescription = segment.title,
                        swatch = swatch,
                        size = 42.dp,
                        iconSize = 22.dp,
                        dashed = segment.flexible || isSkipped
                    )
                }

                // Title & Status badge
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = segment.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textDecoration = if (isSkipped || isTrimmed) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val statusLabel = when {
                        isCurrent -> "Now · ${TreeGrowthEngine.formatDurationHuman(effectiveDurationSeconds)}"
                        isCompleted -> "Done · Star earned"
                        isSkipped -> stringResource(id = R.string.step_skipped_badge)
                        isTrimmed -> "Trimmed (running late)"
                        else -> TreeGrowthEngine.formatDurationHuman(effectiveDurationSeconds)
                    }
                    val statusColor = when {
                        isCurrent -> swatch.stroke
                        isCompleted -> sketch.starStroke
                        isSkipped || isTrimmed -> PencilBox.Coral.stroke
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Accessible Up / Down reorder buttons
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SketchIconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move ${segment.title} up",
                        tint = if (index > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        ringColor = if (index > 0) MaterialTheme.colorScheme.outline else Color.Transparent,
                        buttonSize = 48.dp,
                        ringSize = 36.dp,
                        iconSize = 18.dp,
                        modifier = Modifier.testTag("live_move_up_${segment.segmentId}")
                    )
                    SketchIconButton(
                        onClick = onMoveDown,
                        enabled = index < totalCount - 1,
                        icon = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move ${segment.title} down",
                        tint = if (index < totalCount - 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        ringColor = if (index < totalCount - 1) MaterialTheme.colorScheme.outline else Color.Transparent,
                        buttonSize = 48.dp,
                        ringSize = 36.dp,
                        iconSize = 18.dp,
                        modifier = Modifier.testTag("live_move_down_${segment.segmentId}")
                    )
                }
            }

            // Secondary row: duration +/- and Skip toggle
            if (canAdjustDuration || canSkip) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canAdjustDuration) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SketchIconButton(
                                onClick = { onAdjustDuration(-60) },
                                enabled = segment.effectivePlannedSeconds > 60,
                                icon = Icons.Rounded.Remove,
                                contentDescription = "Shorten ${segment.title} by 1 minute",
                                tint = PencilBox.Tangerine.stroke,
                                ringColor = PencilBox.Tangerine.stroke,
                                washColor = PencilBox.Tangerine.fill,
                                buttonSize = 48.dp,
                                ringSize = 36.dp,
                                iconSize = 18.dp,
                                debounceTier = TapDebounceTier.Stepper,
                                modifier = Modifier.testTag("live_minus_1m_${segment.segmentId}")
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = TreeGrowthEngine.formatDurationHuman(segment.effectivePlannedSeconds),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            SketchIconButton(
                                onClick = { onAdjustDuration(60) },
                                enabled = segment.effectivePlannedSeconds < 3600,
                                icon = Icons.Rounded.Add,
                                contentDescription = "Extend ${segment.title} by 1 minute",
                                tint = PencilBox.Mint.stroke,
                                ringColor = PencilBox.Mint.stroke,
                                washColor = PencilBox.Mint.fill,
                                buttonSize = 48.dp,
                                ringSize = 36.dp,
                                iconSize = 18.dp,
                                debounceTier = TapDebounceTier.Stepper,
                                modifier = Modifier.testTag("live_plus_1m_${segment.segmentId}")
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    if (canSkip) {
                        SketchSecondaryButton(
                            onClick = onToggleSkip,
                            tintColor = if (isSkipped) PencilBox.Mint.fill else PencilBox.Coral.fill,
                            strokeColor = if (isSkipped) PencilBox.Mint.stroke else PencilBox.Coral.stroke,
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("live_skip_toggle_${segment.segmentId}")
                        ) {
                            Icon(
                                imageVector = if (isSkipped) Icons.Rounded.Restore else Icons.Rounded.Block,
                                contentDescription = null,
                                tint = if (isSkipped) PencilBox.Mint.stroke else PencilBox.Coral.stroke,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSkipped) {
                                    stringResource(id = R.string.unskip_step)
                                } else {
                                    "Skip"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
