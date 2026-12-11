package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.pencilBorder
import com.example.viewmodel.SavedStepProgress

/**
 * Compact tactile bottom sheet displayed when tapping any non-active step in the active timer.
 * Lets parents and toddlers switch immediately to that step (saving current progress), mark it
 * already done early, reopen a completed step, skip/unskip it for this run, adjust its length,
 * or customize its icon/color look.
 */
@Composable
fun TimerStepActionSheetContent(
    segment: RoutineSegment,
    isCompleted: Boolean,
    isTrimmed: Boolean,
    isSkipped: Boolean = false,
    effectiveDurationSeconds: Int,
    savedProgress: SavedStepProgress?,
    recordedOvertimeSeconds: Int,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onSwitchToStep: () -> Unit,
    onMarkDoneEarly: () -> Unit,
    onUndoCompleted: () -> Unit,
    onToggleSkip: () -> Unit = {},
    onAdjustDuration: (Int) -> Unit = {},
    onCustomizeLook: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val swatch = PencilBox.fromKey(segment.colorKey)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header with step medallion, title, and status subtitle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SketchStepIconBadge(
                iconKey = segment.iconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = segment.title,
                swatch = swatch,
                size = 56.dp,
                iconSize = 30.dp,
                dashed = isSkipped || segment.flexible
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = segment.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val subtitleText = when {
                    isCompleted && recordedOvertimeSeconds > 0 ->
                        "Completed · +${TreeGrowthEngine.formatDurationHuman(recordedOvertimeSeconds)} overtime"
                    isCompleted -> "Completed · Star earned!"
                    isSkipped -> "Skipped for this run · Kept for next time"
                    savedProgress != null && savedProgress.isOvertime ->
                        "Paused · ${TreeGrowthEngine.formatOvertimeMinutesSeconds(savedProgress.overtimeSeconds)} overtime"
                    savedProgress != null ->
                        "Paused · ${TreeGrowthEngine.formatDurationMinutesSeconds(savedProgress.remainingSeconds)} left"
                    isTrimmed ->
                        "Trimmed (running late) · ${TreeGrowthEngine.formatDurationHuman(segment.effectivePlannedSeconds)}"
                    else ->
                        "Planned · ${TreeGrowthEngine.formatDurationHuman(effectiveDurationSeconds)}"
                }
                val subtitleColor = when {
                    isCompleted -> sketch.starStroke
                    isSkipped || savedProgress?.isOvertime == true || isTrimmed -> PencilBox.Coral.stroke
                    savedProgress != null -> PencilBox.Sky.stroke
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = when {
                            isCompleted -> Icons.Rounded.Star
                            isSkipped -> Icons.Rounded.Block
                            else -> Icons.Rounded.Schedule
                        },
                        contentDescription = null,
                        tint = subtitleColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                }
            }
        }

        if (isCompleted) {
            SketchSecondaryButton(
                onClick = onUndoCompleted,
                tintColor = PencilBox.Tangerine.fill,
                strokeColor = PencilBox.Tangerine.stroke,
                cornerRadius = 22.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("step_action_undo_done")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.undo_done_step),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            SketchPrimaryButton(
                onClick = onSwitchToStep,
                fillColor = swatch.fill,
                strokeColor = swatch.stroke,
                contentColor = swatch.onFill,
                cornerRadius = 22.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("step_action_redo_now")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.do_this_step_now),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        } else if (isSkipped) {
            // Bring skipped step back into the active run
            SketchPrimaryButton(
                onClick = onToggleSkip,
                fillColor = PencilBox.Mint.fill,
                strokeColor = PencilBox.Mint.stroke,
                contentColor = PencilBox.Mint.onFill,
                cornerRadius = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .testTag("step_action_unskip")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.unskip_step),
                    style = MaterialTheme.typography.titleLarge
                )
            }

            SketchSecondaryButton(
                onClick = onSwitchToStep,
                tintColor = swatch.fill,
                strokeColor = swatch.stroke,
                cornerRadius = 22.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("step_action_do_now")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.do_this_step_now),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        } else {
            // Primary action: Switch active timer to this step (saves current step's timer)
            SketchPrimaryButton(
                onClick = onSwitchToStep,
                fillColor = swatch.fill,
                strokeColor = swatch.stroke,
                contentColor = swatch.onFill,
                cornerRadius = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .testTag("step_action_do_now")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (savedProgress != null) {
                        stringResource(id = R.string.resume_this_step_now)
                    } else {
                        stringResource(id = R.string.do_this_step_now)
                    },
                    style = MaterialTheme.typography.titleLarge
                )
            }

            // Secondary row: Mark Done Early + Skip for This Run side by side
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SketchSecondaryButton(
                    onClick = onMarkDoneEarly,
                    tintColor = PencilBox.Mint.fill,
                    strokeColor = PencilBox.Mint.stroke,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    debounceTier = TapDebounceTier.DoneAction,
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .testTag("step_action_mark_done_early")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = PencilBox.Mint.stroke,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.mark_already_done),
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                SketchSecondaryButton(
                    onClick = onToggleSkip,
                    tintColor = PencilBox.Coral.fill,
                    strokeColor = PencilBox.Coral.stroke,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .testTag("step_action_skip")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = null,
                        tint = PencilBox.Coral.stroke,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.skip_for_this_run),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }

            // Inline Step Length Adjuster (-1m / length / +1m)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilBorder(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                        cornerRadius = 18.dp,
                        strokeWidth = 1.6.dp
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(id = R.string.adjust_step_length),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SketchIconButton(
                            onClick = { onAdjustDuration(-60) },
                            enabled = segment.effectivePlannedSeconds > 60,
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Shorten step by 1 minute",
                            tint = PencilBox.Tangerine.stroke,
                            ringColor = PencilBox.Tangerine.stroke,
                            washColor = PencilBox.Tangerine.fill,
                            buttonSize = 48.dp,
                            ringSize = 38.dp,
                            iconSize = 20.dp,
                            debounceTier = TapDebounceTier.Stepper,
                            modifier = Modifier.testTag("step_action_minus_1m")
                        )
                        Text(
                            text = TreeGrowthEngine.formatDurationHuman(segment.effectivePlannedSeconds),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SketchIconButton(
                            onClick = { onAdjustDuration(60) },
                            enabled = segment.effectivePlannedSeconds < 3600,
                            icon = Icons.Rounded.Add,
                            contentDescription = "Extend step by 1 minute",
                            tint = PencilBox.Mint.stroke,
                            ringColor = PencilBox.Mint.stroke,
                            washColor = PencilBox.Mint.fill,
                            buttonSize = 48.dp,
                            ringSize = 38.dp,
                            iconSize = 20.dp,
                            debounceTier = TapDebounceTier.Stepper,
                            modifier = Modifier.testTag("step_action_plus_1m")
                        )
                    }
                }
            }

            // Preserve live Look customization without conflicting with out-of-order taps
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = debouncedClick(onClick = onCustomizeLook),
                        modifier = Modifier.testTag("step_action_customize_look")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = swatch.stroke,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.customize_step_look),
                            style = MaterialTheme.typography.titleSmall,
                            color = swatch.stroke
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}
