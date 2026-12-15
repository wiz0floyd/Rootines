package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChildProfile
import com.example.data.CustomSketchIcon
import com.example.domain.StarAdjustmentCodec
import com.example.domain.StarAdjustmentEntry
import com.example.domain.StarAdjustmentMath
import com.example.domain.StarAdjustmentReason
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.MiniPencilProgressBar
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated Parents Corner backend screen for manual star adjustments, synced adjustment history,
 * Parent Gate control, and quick shortcuts to existing family admin tools.
 * Designed strictly for WCAG 2.1 Level AA across all 4 themes and 200% font scale on 360dp width.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ParentsCornerScreen(
    children: List<ChildProfile>,
    initialChildId: String? = null,
    customIconsByKey: Map<String, CustomSketchIcon> = emptyMap(),
    requireParentGate: Boolean = true,
    actionMessage: String? = null,
    onClearMessage: () -> Unit = {},
    onBack: () -> Unit,
    onSaveStarAdjustment: (childId: String, newOnTime: Int, newTotal: Int, reasonKey: String) -> Unit,
    onToggleRequireParentGate: (Boolean) -> Unit,
    onOpenChildProfiles: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenSyncAndBackup: () -> Unit,
    onOpenSyncDiagnostics: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()
    val snackbarHostState = remember { SnackbarHostState() }
    val stackSteppers = LocalDensity.current.fontScale >= 1.5f

    LaunchedEffect(actionMessage) {
        if (!actionMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(actionMessage)
            onClearMessage()
        }
    }

    var selectedChildId by remember(initialChildId, children) {
        mutableStateOf(
            initialChildId?.takeIf { id -> children.any { it.id == id } }
                ?: children.firstOrNull()?.id
                ?: ChildProfile.DEFAULT_CHILD_ID
        )
    }
    val activeChild = children.firstOrNull { it.id == selectedChildId } ?: children.firstOrNull()

    var draftStars by remember(activeChild?.id, activeChild?.onTimeCompletions, activeChild?.progressRevision) {
        mutableIntStateOf(activeChild?.onTimeCompletions ?: 0)
    }
    var selectedReason by remember(activeChild?.id, activeChild?.progressRevision) {
        mutableStateOf(StarAdjustmentReason.OUTSIDE_FACTOR)
    }
    var showMoreStarOptions by remember(activeChild?.id) { mutableStateOf(false) }
    var exactStarsInput by remember(activeChild?.id, activeChild?.onTimeCompletions) {
        mutableStateOf((activeChild?.onTimeCompletions ?: 0).toString())
    }
    var showResetConfirm by remember { mutableStateOf(false) }

    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    val allRecentAdjustments = remember(children) {
        children.flatMap { child ->
            val childName = child.name.ifBlank { "Child" }
            child.starAdjustmentHistory.mapNotNull { raw ->
                StarAdjustmentCodec.decode(raw)?.let { entry -> childName to entry }
            }
        }
            .sortedByDescending { it.second.timestampEpochMillis }
            .take(10)
    }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        SketchIconButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to Home",
                            tint = MaterialTheme.colorScheme.onBackground,
                            ringColor = accessible.cardBorder,
                            buttonSize = 48.dp,
                            ringSize = 42.dp,
                            iconSize = 22.dp,
                            modifier = Modifier.testTag("parents_back_button")
                        )
                    },
                    title = {
                        Text(
                            text = stringResource(id = R.string.parents_corner_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (children.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            children.forEach { child ->
                                val isSelected = child.id == activeChild?.id
                                AccessibleChoicePill(
                                    label = "${child.name} ★ ${child.onTimeCompletions}",
                                    selected = isSelected,
                                    onClick = { selectedChildId = child.id },
                                    contentDesc = "${child.name}, ${child.onTimeCompletions} stars earned",
                                    modifier = Modifier.testTag("parents_child_pill_${child.id}")
                                )
                            }
                        }
                    }

                    if (activeChild != null) {
                        val currentStars = activeChild.onTimeCompletions
                        val currentTotal = activeChild.totalCompletions
                        val currentTree = TreeGrowthEngine.evaluate(currentStars, currentTotal)
                        val previewCounts = StarAdjustmentMath.computeNextCounts(
                            currentOnTime = currentStars,
                            currentTotal = currentTotal,
                            targetOnTime = draftStars,
                            resetTotal = false
                        )
                        val previewTree = TreeGrowthEngine.evaluate(
                            previewCounts.onTimeCompletions,
                            previewCounts.totalCompletions
                        )
                        val delta = previewCounts.onTimeCompletions - currentStars
                        val stageChanged = previewTree.stage != currentTree.stage
                        val childDisplayName = activeChild.name.ifBlank { "Child" }

                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilBorder(
                                    color = accessible.cardBorder,
                                    cornerRadius = 24.dp,
                                    strokeWidth = 2.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text(
                                    text = "Star Adjustments",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.semantics { heading() }
                                )

                                // Live Growing Tree preview header
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(88.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(Color(0xFFFBF6E9))
                                            .pencilBorder(
                                                color = if (delta > 0) accessible.selectedChipBorder else accessible.cardBorder,
                                                cornerRadius = 20.dp,
                                                strokeWidth = 2.dp
                                            )
                                    ) {
                                        AsyncDrawableImage(
                                            resId = previewTree.stage.illustrationFor(sketch.isChristmas),
                                            contentDescription = "${childDisplayName}'s tree at stage ${previewTree.stage.title}",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop,
                                            targetMaxSize = 160.dp
                                        )
                                        TreeCanopyStarOverlay(
                                            starCount = previewTree.totalOnTimeCompletions,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (childDisplayName != "Kiddo") "$childDisplayName's Tree" else "Growing Tree",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = previewTree.stage.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = accessible.accentText
                                        )
                                        Text(
                                            text = "$currentStars ★ earned · $currentTotal runs",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        MiniPencilProgressBar(
                                            progress = previewTree.progressToNextStage,
                                            fillColor = PencilBox.Mint.fill,
                                            strokeColor = sketch.vineGreen,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        Text(
                                            text = if (previewTree.stage.nextMilestone != null) {
                                                "${previewTree.remainingToNextStage} more ★ to next stage"
                                            } else {
                                                "Max stage unlocked!"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                // Stepper controls (-1 ★, live count, +1 ★) — stacks gracefully at >= 1.5x font scale
                                @Composable
                                fun MinusButton(modifier: Modifier) {
                                    SketchSecondaryButton(
                                        onClick = {
                                            draftStars = (draftStars - 1).coerceAtLeast(0)
                                            exactStarsInput = draftStars.toString()
                                        },
                                        enabled = draftStars > 0,
                                        tintColor = accessible.cardBorder,
                                        strokeColor = accessible.cardBorder,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        cornerRadius = 18.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        debounceTier = TapDebounceTier.Stepper,
                                        modifier = modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                                            .semantics { contentDescription = "Subtract 1 star" }
                                            .testTag("parents_star_minus_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Remove,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("1 ★", style = MaterialTheme.typography.titleMedium)
                                    }
                                }

                                @Composable
                                fun PlusButton(modifier: Modifier) {
                                    SketchPrimaryButton(
                                        onClick = {
                                            draftStars = (draftStars + 1).coerceAtMost(StarAdjustmentMath.MAX_STARS)
                                            exactStarsInput = draftStars.toString()
                                        },
                                        fillColor = accessible.primaryActionFill,
                                        strokeColor = accessible.selectedChipBorder,
                                        contentColor = accessible.onPrimaryAction,
                                        cornerRadius = 18.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        debounceTier = TapDebounceTier.Stepper,
                                        modifier = modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                                            .semantics { contentDescription = "Add 1 star" }
                                            .testTag("parents_star_plus_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("1 ★", style = MaterialTheme.typography.titleMedium)
                                    }
                                }

                                @Composable
                                fun CountReadout() {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "$draftStars",
                                                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.testTag("parents_star_preview_count")
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.Star,
                                                contentDescription = null,
                                                tint = sketch.starGold,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                        if (delta != 0) {
                                            val deltaPrefix = if (delta > 0) "+$delta ★" else "$delta ★"
                                            val badgeText = when {
                                                stageChanged && delta > 0 -> "$deltaPrefix · Level up to ${previewTree.stage.title}!"
                                                stageChanged && delta < 0 -> "$deltaPrefix · ${previewTree.stage.title}"
                                                else -> deltaPrefix
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (delta > 0) accessible.selectedChipFill else MaterialTheme.colorScheme.errorContainer
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (delta > 0) accessible.onSelectedChip else MaterialTheme.colorScheme.onErrorContainer,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                                        .testTag("parents_star_delta_badge")
                                                )
                                            }
                                        }
                                    }
                                }

                                if (stackSteppers) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CountReadout()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            MinusButton(modifier = Modifier.weight(1f))
                                            PlusButton(modifier = Modifier.weight(1f))
                                        }
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            MinusButton(modifier = Modifier.weight(1f))
                                            Box(
                                                modifier = Modifier.weight(1f),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "$draftStars",
                                                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.testTag("parents_star_preview_count")
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Rounded.Star,
                                                        contentDescription = null,
                                                        tint = sketch.starGold,
                                                        modifier = Modifier.size(26.dp)
                                                    )
                                                }
                                            }
                                            PlusButton(modifier = Modifier.weight(1f))
                                        }
                                        if (delta != 0) {
                                            val deltaPrefix = if (delta > 0) "+$delta ★" else "$delta ★"
                                            val badgeText = when {
                                                stageChanged && delta > 0 -> "$deltaPrefix · Level up to ${previewTree.stage.title}!"
                                                stageChanged && delta < 0 -> "$deltaPrefix · ${previewTree.stage.title}"
                                                else -> deltaPrefix
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (delta > 0) accessible.selectedChipFill else MaterialTheme.colorScheme.errorContainer
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (delta > 0) accessible.onSelectedChip else MaterialTheme.colorScheme.onErrorContainer,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                                        .testTag("parents_star_delta_badge")
                                                )
                                            }
                                        }
                                    }
                                }

                                // Optional reason presets
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Reason (optional)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        StarAdjustmentReason.QUICK_PICK_OPTIONS.forEach { reason ->
                                            AccessibleChoicePill(
                                                label = reason.label,
                                                selected = selectedReason == reason,
                                                onClick = { selectedReason = reason },
                                                modifier = Modifier.testTag("parents_reason_${reason.key}")
                                            )
                                        }
                                    }
                                }

                                // Primary Save CTA
                                val saveLabel = when {
                                    delta > 0 -> "Save +$delta ★ for $childDisplayName"
                                    delta < 0 -> "Save $delta ★ for $childDisplayName"
                                    else -> "Tap −1 or +1 to adjust stars"
                                }
                                SketchPrimaryButton(
                                    onClick = {
                                        onSaveStarAdjustment(
                                            activeChild.id,
                                            previewCounts.onTimeCompletions,
                                            previewCounts.totalCompletions,
                                            selectedReason.key
                                        )
                                    },
                                    enabled = delta != 0,
                                    fillColor = accessible.primaryActionFill,
                                    strokeColor = accessible.selectedChipBorder,
                                    contentColor = accessible.onPrimaryAction,
                                    cornerRadius = 20.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                                        .testTag("parents_save_adjustment_button")
                                ) {
                                    Text(
                                        text = saveLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))

                                // Progressive disclosure: exact star count & reset tree
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .debouncedClickable(role = Role.Button) {
                                            showMoreStarOptions = !showMoreStarOptions
                                        }
                                        .padding(horizontal = 4.dp, vertical = 8.dp)
                                        .testTag("parents_more_star_options_toggle"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "More options: set exact count or reset tree",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = accessible.accentText,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (showMoreStarOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (showMoreStarOptions) "Collapse more star options" else "Expand more star options",
                                        tint = accessible.accentText
                                    )
                                }

                                AnimatedVisibility(visible = showMoreStarOptions) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = exactStarsInput,
                                                onValueChange = { raw ->
                                                    exactStarsInput = raw.filter { it.isDigit() }.take(4)
                                                },
                                                label = { Text("Exact star count") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("parents_exact_stars_input")
                                            )
                                            val parsedExact = exactStarsInput.toIntOrNull()?.coerceIn(0, StarAdjustmentMath.MAX_STARS)
                                            SketchSecondaryButton(
                                                onClick = {
                                                    if (parsedExact != null) {
                                                        val counts = StarAdjustmentMath.computeNextCounts(
                                                            currentOnTime = currentStars,
                                                            currentTotal = currentTotal,
                                                            targetOnTime = parsedExact,
                                                            resetTotal = false
                                                        )
                                                        draftStars = counts.onTimeCompletions
                                                        onSaveStarAdjustment(
                                                            activeChild.id,
                                                            counts.onTimeCompletions,
                                                            counts.totalCompletions,
                                                            selectedReason.key
                                                        )
                                                    }
                                                },
                                                enabled = parsedExact != null && parsedExact != currentStars,
                                                tintColor = accessible.cardBorder,
                                                strokeColor = accessible.cardBorder,
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                                cornerRadius = 16.dp,
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
                                                    .testTag("parents_apply_exact_stars_button")
                                            ) {
                                                Text("Apply", style = MaterialTheme.typography.titleSmall)
                                            }
                                        }

                                        TextButton(
                                            onClick = debouncedClick { showResetConfirm = true },
                                            enabled = currentStars > 0 || currentTotal > 0,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .testTag("parents_reset_tree_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.RestartAlt,
                                                contentDescription = null,
                                                tint = accessible.destructiveText,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Reset $childDisplayName's Tree to 0 ★",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = accessible.destructiveText
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (showResetConfirm) {
                            AlertDialog(
                                onDismissRequest = { showResetConfirm = false },
                                title = { Text("Reset $childDisplayName's tree?") },
                                text = {
                                    Text("This resets $childDisplayName's Growing Tree to 0 ★ (0 runs) for a fresh start. Routines and custom icons stay intact.")
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = debouncedClick {
                                            showResetConfirm = false
                                            draftStars = 0
                                            exactStarsInput = "0"
                                            onSaveStarAdjustment(
                                                activeChild.id,
                                                0,
                                                0,
                                                StarAdjustmentReason.TREE_RESET.key
                                            )
                                        },
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .testTag("parents_confirm_reset_tree_button")
                                    ) {
                                        Text("Reset to 0 ★", color = accessible.destructiveText)
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = debouncedClick { showResetConfirm = false },
                                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    ) {
                                        Text("Cancel")
                                    }
                                }
                            )
                        }
                    }

                    // Recent Adjustments Section
                    Text(
                        text = "Recent Adjustments",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .semantics { heading() }
                    )

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .pencilBorder(
                                color = accessible.cardBorder,
                                cornerRadius = 22.dp,
                                strokeWidth = 1.8.dp
                            )
                            .testTag("parents_recent_adjustments_card")
                    ) {
                        if (allRecentAdjustments.isEmpty()) {
                            Text(
                                text = "No manual star adjustments yet. Any adjustments you or a co-parent make will appear here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                allRecentAdjustments.forEachIndexed { idx, (childName, entry) ->
                                    if (idx > 0) {
                                        SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                                    }
                                    RecentAdjustmentRow(
                                        childName = childName,
                                        entry = entry,
                                        formattedTime = timeFormatter.format(Date(entry.timestampEpochMillis))
                                    )
                                }
                            }
                        }
                    }

                    // Parent Controls & Tools Section
                    Text(
                        text = "Parent Controls & Tools",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .semantics { heading() }
                    )

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .pencilBorder(
                                color = accessible.cardBorder,
                                cornerRadius = 22.dp,
                                strokeWidth = 1.8.dp
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            NotificationToggleRow(
                                title = "Require Parent Gate",
                                subtitle = "Ask a quick math check before opening Parents on this device",
                                checked = requireParentGate,
                                onCheckedChange = onToggleRequireParentGate,
                                modifier = Modifier.testTag("parents_require_gate_switch_row")
                            )
                            SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                            ParentAdminToolRow(
                                icon = Icons.Rounded.Group,
                                title = "Child Profiles (${children.size})",
                                subtitle = "Add, edit, or remove children",
                                onClick = onOpenChildProfiles,
                                modifier = Modifier.testTag("parents_tool_children")
                            )
                            SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                            ParentAdminToolRow(
                                icon = Icons.Rounded.Notifications,
                                title = "Notifications & Reminders",
                                subtitle = "Device alerts & start reminders",
                                onClick = onOpenNotificationSettings,
                                modifier = Modifier.testTag("parents_tool_notifications")
                            )
                            SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                            ParentAdminToolRow(
                                icon = Icons.Rounded.CloudSync,
                                title = "Family Sync & Backups",
                                subtitle = "Household sharing & JSON files",
                                onClick = onOpenSyncAndBackup,
                                modifier = Modifier.testTag("parents_tool_sync")
                            )
                            SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                            ParentAdminToolRow(
                                icon = Icons.Rounded.Build,
                                title = "Sync Diagnostics",
                                subtitle = "Run sync check & view logs",
                                onClick = onOpenSyncDiagnostics,
                                modifier = Modifier.testTag("parents_tool_diagnostics")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun RecentAdjustmentRow(
    childName: String,
    entry: StarAdjustmentEntry,
    formattedTime: String
) {
    val accessible = AccessibleContrast.rememberUiColors()
    val isPositive = entry.deltaStars >= 0
    val deltaLabel = if (entry.deltaStars > 0) "+${entry.deltaStars} ★" else "${entry.deltaStars} ★"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isPositive) accessible.selectedChipFill else MaterialTheme.colorScheme.errorContainer
        ) {
            Text(
                text = deltaLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isPositive) accessible.onSelectedChip else MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "$childName · ${entry.reason.label}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$formattedTime · ${entry.actorName} · Now ${entry.resultingStars} ★",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ParentAdminToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accessible = AccessibleContrast.rememberUiColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .debouncedClickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accessible.accentIcon,
            modifier = Modifier.size(24.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}
