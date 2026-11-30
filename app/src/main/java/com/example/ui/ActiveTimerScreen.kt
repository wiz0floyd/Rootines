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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RoutineSegment
import com.example.domain.MaterialIconCatalog
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.ClimbingVineProgressBar
import com.example.ui.theme.ColoredPencilCountdownBar
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.StarPopCelebrationOverlay
import com.example.ui.theme.TreeCanopyStarOverlay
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

@Composable
fun ActiveTimerScreen(
    state: ActiveTimerUiState,
    onMarkStepDone: () -> Unit,
    onTogglePause: () -> Unit,
    onAddOneMinute: () -> Unit,
    onPreviousStep: () -> Unit,
    onToggleMute: () -> Unit,
    onExitRoutine: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var showExitConfirm by remember { mutableStateOf(false) }

    // Keep screen awake while the toddler visual routine timer is active
    DisposableEffect(context) {
        val window = context.findActivityForWake()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(enabled = !state.isFinished) {
        showExitConfirm = true
    }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { innerPadding ->
            if (state.isFinished) {
                RoutineCompleteCelebration(
                    state = state,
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
                                TimerTopBar(
                                    state = state,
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
                                    Text(
                                        text = "Routine Path",
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    ClimbingVineProgressBar(
                                        completedSteps = state.completedStepsCount,
                                        totalActiveSteps = state.activeTotalStepsCount
                                    )
                                    VerticalStepChecklist(
                                        state = state,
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
                            TimerTopBar(
                                state = state,
                                onToggleMute = onToggleMute,
                                onRequestExit = { showExitConfirm = true }
                            )

                            ClimbingVineProgressBar(
                                completedSteps = state.completedStepsCount,
                                totalActiveSteps = state.activeTotalStepsCount
                            )

                            HorizontalStepStrip(state = state)

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                GiantActivityCard(
                                    state = state,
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

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text(stringResource(id = R.string.exit_timer_title)) },
            text = { Text(stringResource(id = R.string.exit_timer_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirm = false
                        onExitRoutine()
                    },
                    modifier = Modifier.testTag("confirm_exit_timer_button")
                ) {
                    Text(
                        text = stringResource(id = R.string.leave_routine),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                Button(onClick = { showExitConfirm = false }) {
                    Text(stringResource(id = R.string.keep_going))
                }
            }
        )
    }
}

@Composable
private fun TimerTopBar(
    state: ActiveTimerUiState,
    onToggleMute: () -> Unit,
    onRequestExit: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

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
            modifier = Modifier.testTag("timer_exit_button")
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = state.routine?.title ?: "",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val deadline = state.effectiveTargetEpochMillis
            if (deadline != null) {
                val trimmedCount = state.trimmedSegmentIds.size
                val isLate = (state.scheduleDeltaSeconds ?: 0) < -30 || trimmedCount > 0
                val statusText = buildString {
                    append("Goal ")
                    append(timeFormatter.format(Date(deadline)))
                    if (state.totalFlexibleCount > 0) {
                        append(" · ${state.keptFlexibleCount}/${state.totalFlexibleCount} flex")
                    } else if (isLate) {
                        append(" · Running late")
                    } else {
                        append(" · On track")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isLate) {
                        PencilBox.Coral.fill.copy(alpha = 0.18f)
                    } else {
                        PencilBox.Mint.fill.copy(alpha = 0.20f)
                    },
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
                            tint = if (isLate) PencilBox.Coral.stroke else PencilBox.Mint.stroke,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        SketchIconButton(
            onClick = onToggleMute,
            icon = if (state.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
            contentDescription = if (state.isMuted) "Unmute chimes" else "Mute chimes",
            tint = MaterialTheme.colorScheme.onBackground,
            ringColor = MaterialTheme.colorScheme.outline,
            modifier = Modifier.testTag("timer_mute_button")
        )
    }
}

@Composable
private fun HorizontalStepStrip(state: ActiveTimerUiState) {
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
            val isTrimmed = seg.segmentId in state.trimmedSegmentIds
            val isCurrent = index == state.currentSegmentIndex
            val swatch = PencilBox.fromKey(seg.colorKey)

            val scale by animateFloatAsState(
                targetValue = if (isCurrent) 1.08f else 0.96f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                label = "step_pill_scale"
            )

            Surface(
                modifier = Modifier
                    .scale(scale)
                    .alpha(if (isTrimmed) 0.48f else 1f)
                    .pencilBorder(
                        color = when {
                            isCompleted -> sketch.starStroke
                            isTrimmed -> sketch.trimmedStroke
                            isCurrent -> swatch.stroke
                            else -> swatch.stroke.copy(alpha = 0.5f)
                        },
                        cornerRadius = 18.dp,
                        strokeWidth = if (isCurrent) 2.5.dp else 1.8.dp,
                        dashed = isTrimmed
                    ),
                shape = RoundedCornerShape(18.dp),
                color = when {
                    isCompleted -> MaterialTheme.colorScheme.tertiaryContainer
                    isCurrent -> swatch.fill
                    else -> MaterialTheme.colorScheme.surface
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isCompleted) Icons.Rounded.Star else MaterialIconCatalog.iconFor(seg.iconKey),
                        contentDescription = seg.title,
                        tint = when {
                            isCompleted -> sketch.starStroke
                            isCurrent -> swatch.onFill
                            isTrimmed -> sketch.trimmedStroke
                            else -> swatch.stroke
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = seg.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isCompleted -> MaterialTheme.colorScheme.onTertiaryContainer
                            isCurrent -> swatch.onFill
                            isTrimmed -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (isTrimmed) TextDecoration.LineThrough else TextDecoration.None,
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
            val isTrimmed = seg.segmentId in state.trimmedSegmentIds
            val isCurrent = index == state.currentSegmentIndex
            val swatch = PencilBox.fromKey(seg.colorKey)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isTrimmed) 0.52f else 1f)
                    .pencilBorder(
                        color = when {
                            isCompleted -> sketch.starStroke
                            isTrimmed -> sketch.trimmedStroke
                            isCurrent -> swatch.stroke
                            else -> MaterialTheme.colorScheme.outline
                        },
                        cornerRadius = 18.dp,
                        strokeWidth = if (isCurrent) 2.5.dp else 1.5.dp,
                        dashed = isTrimmed
                    ),
                shape = RoundedCornerShape(18.dp),
                color = when {
                    isCompleted -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    isCurrent -> swatch.fill.copy(alpha = 0.22f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isCompleted) Icons.Rounded.Star else MaterialIconCatalog.iconFor(seg.iconKey),
                        contentDescription = null,
                        tint = if (isCompleted) sketch.starStroke else swatch.stroke,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = seg.title,
                            style = MaterialTheme.typography.titleMedium,
                            textDecoration = if (isTrimmed) TextDecoration.LineThrough else TextDecoration.None
                        )
                        if (isTrimmed) {
                            Text(
                                text = "Trimmed (running late)",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Coral.stroke
                            )
                        }
                    }
                    Text(
                        text = TreeGrowthEngine.formatDurationHuman(seg.durationSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun GiantActivityCard(
    state: ActiveTimerUiState,
    modifier: Modifier = Modifier
) {
    val segment = state.currentSegment ?: return
    val sketch = LocalSketchbookColors.current
    val swatch = PencilBox.fromKey(segment.colorKey)
    val cardTint = if (sketch.isDark) swatch.tintDark else swatch.tintLight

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
                    color = activeSwatch.stroke,
                    cornerRadius = 34.dp,
                    strokeWidth = 3.2.dp,
                    seed = activeSeg.segmentId.hashCode().toFloat()
                )
                .testTag("giant_activity_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                // Step counter badge
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                ) {
                    Text(
                        text = "Step ${state.completedStepsCount + 1} of ${state.activeTotalStepsCount}" +
                            if (activeSeg.flexible) " · Bonus Step" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = activeSwatch.stroke,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                // Giant colored-pencil medallion with Material icon
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .pencilBorder(
                            color = activeSwatch.fill,
                            cornerRadius = 82.dp,
                            strokeWidth = 4.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(134.dp)
                            .clip(CircleShape)
                            .background(activeSwatch.fill.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = MaterialIconCatalog.iconFor(activeSeg.iconKey),
                            contentDescription = activeSeg.title,
                            tint = activeSwatch.stroke,
                            modifier = Modifier.size(92.dp)
                        )
                    }
                }

                // Huge toddler-friendly activity title & countdown clock
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeSeg.title,
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = TreeGrowthEngine.formatDurationMinutesSeconds(state.remainingSecondsInSegment),
                        style = MaterialTheme.typography.displayLarge,
                        color = if (state.isFinalWarning) PencilBox.Coral.stroke else activeSwatch.stroke,
                        modifier = Modifier.testTag("timer_countdown_digits")
                    )
                    if (!state.isRunning) {
                        Text(
                            text = "Paused",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Wide colorful colored-pencil countdown bar
                ColoredPencilCountdownBar(
                    progress = state.segmentProgress,
                    fillColor = activeSwatch.fill,
                    strokeColor = activeSwatch.stroke,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    isFinalWarning = state.isFinalWarning,
                    modifier = Modifier.testTag("wide_countdown_bar")
                )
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
                FeedbackKind.BOOK_TRIMMED -> PencilBox.Coral.fill
                FeedbackKind.BOOK_RESTORED -> PencilBox.Mint.fill
            }
            val fg = when (banner.kind) {
                FeedbackKind.STAR_EARNED -> MaterialTheme.colorScheme.onTertiaryContainer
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
                        imageVector = if (banner.kind == FeedbackKind.BOOK_TRIMMED) {
                            Icons.Rounded.Schedule
                        } else {
                            Icons.Rounded.AutoAwesome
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary giant toddler-friendly "All Done!" button
        SketchPrimaryButton(
            onClick = onMarkStepDone,
            fillColor = MaterialTheme.colorScheme.primary,
            strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
            contentColor = MaterialTheme.colorScheme.onPrimary,
            cornerRadius = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .testTag("all_done_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(id = R.string.all_done_button),
                style = MaterialTheme.typography.headlineSmall
            )
        }

        // Secondary parent controls row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SketchSecondaryButton(
                onClick = onPreviousStep,
                enabled = state.currentSegmentIndex > 0,
                tintColor = sketch.barkBrown,
                strokeColor = sketch.barkBrown,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("previous_step_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(id = R.string.previous_step),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(id = R.string.previous_step), style = MaterialTheme.typography.labelLarge)
            }

            SketchSecondaryButton(
                onClick = onTogglePause,
                tintColor = PencilBox.Sky.fill,
                strokeColor = PencilBox.Sky.stroke,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1.1f)
                    .height(50.dp)
                    .testTag("pause_resume_button")
            ) {
                Icon(
                    imageVector = if (state.isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (state.isRunning) {
                        stringResource(id = R.string.pause)
                    } else {
                        stringResource(id = R.string.resume)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }

            SketchSecondaryButton(
                onClick = onAddOneMinute,
                tintColor = PencilBox.Tangerine.fill,
                strokeColor = PencilBox.Tangerine.stroke,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("add_one_minute_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text("1m", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun RoutineCompleteCelebration(
    state: ActiveTimerUiState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current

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
                        color = if (state.finishedOnTime) sketch.starStroke else sketch.vineGreen,
                        cornerRadius = 34.dp,
                        strokeWidth = 3.5.dp
                    )
            ) {
                Image(
                    painter = painterResource(id = state.updatedTreeState.stage.illustrationRes),
                    contentDescription = "Growing tree celebration",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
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

            Text(
                text = if (state.finishedOnTime) "On Time! Golden Star!" else "All Steps Done!",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (state.finishedOnTime) {
                    "Way to go! You finished ${state.routine?.title ?: "your routine"} right on time and helped your tree grow!"
                } else {
                    "Great job finishing every step of ${state.routine?.title ?: "your routine"}! Let's try to beat the clock next time!"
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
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
            }

            if (state.syncError != null) {
                Text(
                    text = state.syncError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            SketchPrimaryButton(
                onClick = onDone,
                fillColor = MaterialTheme.colorScheme.primary,
                strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
                contentColor = MaterialTheme.colorScheme.onPrimary,
                cornerRadius = 22.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("celebration_done_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.back_to_routines),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        }
    }
}
