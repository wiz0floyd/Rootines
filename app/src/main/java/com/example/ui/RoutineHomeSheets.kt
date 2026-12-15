package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomSketchIcon
import com.example.data.OneTimeTemplates
import com.example.data.Routine
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.domain.TreeStage
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.PencilSwatch
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun OneTimeStarterSheetContent(
    userId: String,
    customIconsByKey: Map<String, CustomSketchIcon> = emptyMap(),
    onSelectTemplate: (Routine) -> Unit
) {
    val templates = remember(userId) {
        listOf(
            OneTimeTemplates.bakingCookies(userId),
            OneTimeTemplates.artAndCrafts(userId),
            OneTimeTemplates.tidyUpBlitz(userId),
            OneTimeTemplates.blankOneTime(userId)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Start a One-Time Adventure",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Pick a fun activity or start blank. It auto-clears after you finish so your daily routines stay tidy!",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        templates.forEachIndexed { idx, template ->
            val palette = RoutinePalettes.fromKey(template.themeKey)
            val swatch = PencilBox.fromKey(palette.defaultSegmentColorKey)
            OneTimeTemplateCard(
                title = template.title.ifBlank { "Blank One-Time Adventure" },
                subtitle = if (template.title.isBlank()) {
                    "Build your own quick steps from scratch"
                } else {
                    "${template.segments.size} steps · ${TreeGrowthEngine.formatDurationHuman(template.totalDurationSeconds)}"
                },
                iconKey = template.resolvedIconKey(),
                customIconsByKey = customIconsByKey,
                swatch = swatch,
                onClick = { onSelectTemplate(template) },
                modifier = Modifier.testTag("one_time_template_$idx")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun OneTimeTemplateCard(
    title: String,
    subtitle: String,
    iconKey: String,
    customIconsByKey: Map<String, CustomSketchIcon>,
    swatch: PencilSwatch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val baseBg = if (sketch.isDark) swatch.tintDark else swatch.tintLight

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = baseBg,
                washColor = swatch.fill,
                cornerRadius = 22.dp,
                shadowColor = if (sketch.isDark) Color(0x44090B12) else swatch.stroke.copy(alpha = 0.16f),
                hatchAlpha = 0.14f
            )
            .clip(RoundedCornerShape(22.dp))
            .debouncedClickable(onClick = onClick)
            .pencilBorder(
                color = swatch.stroke,
                cornerRadius = 22.dp,
                strokeWidth = 2.2.dp,
                dashed = true
            )
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SketchStepIconBadge(
                iconKey = iconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = title,
                swatch = swatch,
                size = 56.dp,
                iconSize = 28.dp,
                dashed = true
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun TreeGardenProgressSheet(
    treeState: TreeGrowthState,
    routines: List<Routine>,
    childName: String? = null,
    childId: String? = null,
    onOpenParentsCorner: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()
    val heading = if (!childName.isNullOrBlank() && childName != "Kiddo") {
        stringResource(id = R.string.child_tree_title_format, childName)
    } else {
        stringResource(id = R.string.tree_garden_title)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFFBF6E9))
                    .pencilBorder(color = sketch.vineGreen, cornerRadius = 22.dp)
            ) {
                AsyncDrawableImage(
                    resId = treeState.stage.illustrationFor(sketch.isChristmas),
                    contentDescription = treeState.stage.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    targetMaxSize = 180.dp
                )
                TreeCanopyStarOverlay(starCount = treeState.totalOnTimeCompletions)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = treeState.stage.title,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "${treeState.totalOnTimeCompletions} on-time finishes (${treeState.totalCompletions} total)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = treeState.stage.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TreeStage.entries.forEach { stage ->
                val unlocked = treeState.totalOnTimeCompletions >= stage.minOnTimeCompletions
                Box(
                    modifier = Modifier
                        .pencilWashBackground(
                            paperBase = if (unlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            washColor = if (unlocked) sketch.vineGreen else MaterialTheme.colorScheme.outline,
                            cornerRadius = 14.dp,
                            hatchAlpha = if (unlocked) 0.14f else 0.06f
                        )
                        .pencilBorder(
                            color = if (unlocked) sketch.vineGreen else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            cornerRadius = 14.dp,
                            strokeWidth = 1.6.dp
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${stage.minOnTimeCompletions}★",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stage.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (unlocked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        val dailyRoutines = routines.filter { !it.oneTime }
        if (dailyRoutines.isNotEmpty()) {
            Text(
                text = "On-Time Stars by Routine",
                style = MaterialTheme.typography.titleMedium
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dailyRoutines.forEach { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .pencilBorder(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                cornerRadius = 16.dp,
                                strokeWidth = 1.4.dp
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = r.title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = sketch.starGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${r.onTimeCountFor(childId)} / ${r.totalCountFor(childId)} runs",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        if (onOpenParentsCorner != null) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .debouncedClickable(role = Role.Button, onClick = onOpenParentsCorner)
                    .pencilBorder(
                        color = accessible.cardBorder,
                        cornerRadius = 20.dp,
                        strokeWidth = 1.8.dp,
                        seed = 4.7f
                    )
                    .testTag("tree_sheet_open_parents_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = accessible.accentIcon,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.parents_entry_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(id = R.string.parents_entry_subtitle),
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
        }

        SketchPrimaryButton(
            onClick = onDismiss,
            fillColor = MaterialTheme.colorScheme.primary,
            strokeColor = sketch.vineGreen,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
        ) {
            Text("Keep Growing!", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
internal fun StartDeadlinePromptSheet(
    routine: Routine,
    onStartWithDeadline: (Long?) -> Unit
) {
    val nowMillis = remember(routine.id) { System.currentTimeMillis() }
    val exactFitMillis = nowMillis + routine.totalDurationSeconds * 1000L
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val hasFlexible = routine.flexibleSegmentCount > 0
    val lateTrimMillis = nowMillis + (routine.totalDurationSeconds - 300).coerceAtLeast(120) * 1000L

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Ready for ${routine.title}?",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Your usual goal is ${routine.formattedTargetTime()}. Choose a finish goal for right now so flexible steps adjust accurately:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SketchPrimaryButton(
            onClick = { onStartWithDeadline(exactFitMillis) },
            fillColor = MaterialTheme.colorScheme.primary,
            strokeColor = PencilBox.Mint.stroke,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .testTag("start_goal_exact_fit")
        ) {
            Text(
                text = "Finish by ${timeFormatter.format(Date(exactFitMillis))} (On-Time)",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (hasFlexible) {
            SketchSecondaryButton(
                onClick = { onStartWithDeadline(lateTrimMillis) },
                tintColor = PencilBox.Tangerine.fill,
                strokeColor = PencilBox.Tangerine.stroke,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("start_goal_running_late")
            ) {
                Text(
                    text = "Running 5m Late (Goal ${timeFormatter.format(Date(lateTrimMillis))})",
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }

        SketchSecondaryButton(
            onClick = { onStartWithDeadline(null) },
            tintColor = MaterialTheme.colorScheme.outline,
            strokeColor = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .testTag("start_no_deadline")
        ) {
            Text(
                text = "Run Without Clock Goal",
                style = MaterialTheme.typography.titleSmall
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}
