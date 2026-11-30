package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Routine
import com.example.domain.TreeGrowthState
import com.example.domain.TreeStage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TreeGardenProgressSheet(
    treeState: TreeGrowthState,
    routines: List<Routine>,
    onDismiss: () -> Unit
) {
    val sketch = LocalSketchbookColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(id = R.string.tree_garden_title),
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
                Image(
                    painter = painterResource(id = treeState.stage.illustrationRes),
                    contentDescription = treeState.stage.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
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

        if (routines.isNotEmpty()) {
            Text(
                text = "On-Time Stars by Routine",
                style = MaterialTheme.typography.titleMedium
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routines.forEach { r ->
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
                                text = "${r.onTimeCompletions} / ${r.totalCompletions} runs",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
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
                .height(54.dp)
        ) {
            Text("Keep Growing!", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
internal fun StartDeadlinePromptSheet(
    routine: Routine,
    onStartWithDeadline: (Long?) -> Unit
) {
    val nowMillis = System.currentTimeMillis()
    val exactFitMillis = nowMillis + routine.totalDurationSeconds * 1000L
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val hasFlexible = routine.flexibleSegmentCount > 0
    val lateTrimMillis = nowMillis + (routine.totalDurationSeconds - 300).coerceAtLeast(120) * 1000L

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Ready for ${routine.title}?",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Your usual goal is ${routine.formattedTargetTime()}. Choose a finish goal for right now so flexible steps trim accurately:",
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
                .height(56.dp)
                .testTag("start_goal_exact_fit")
        ) {
            Text(
                text = "Finish by ${timeFormatter.format(Date(exactFitMillis))} (On-Time Goal)",
                style = MaterialTheme.typography.labelLarge
            )
        }

        if (hasFlexible) {
            SketchSecondaryButton(
                onClick = { onStartWithDeadline(lateTrimMillis) },
                tintColor = PencilBox.Coral.fill,
                strokeColor = PencilBox.Coral.stroke,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("start_goal_running_late")
            ) {
                Text(
                    text = "Running 5m Late (Goal ${timeFormatter.format(Date(lateTrimMillis))})",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        SketchSecondaryButton(
            onClick = { onStartWithDeadline(null) },
            tintColor = MaterialTheme.colorScheme.outline,
            strokeColor = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("start_no_deadline")
        ) {
            Text(
                text = "Run Without Clock Goal",
                style = MaterialTheme.typography.labelLarge
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}
