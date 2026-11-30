package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.ChimeCue
import com.example.data.RoutineSegment
import com.example.domain.IconCategory
import com.example.domain.MaterialIconCatalog
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SegmentEditorSheetContent(
    initialSegment: RoutineSegment?,
    onPreviewChime: (String) -> Unit,
    onSave: (RoutineSegment) -> Unit
) {
    val sketch = LocalSketchbookColors.current

    var title by remember(initialSegment) { mutableStateOf(initialSegment?.title ?: "") }
    var durationMinutes by remember(initialSegment) {
        mutableIntStateOf(((initialSegment?.durationSeconds ?: 180) / 60).coerceIn(1, 60))
    }
    var iconKey by remember(initialSegment) { mutableStateOf(initialSegment?.iconKey ?: "star") }
    var colorKey by remember(initialSegment) { mutableStateOf(initialSegment?.colorKey ?: "mint") }
    var flexible by remember(initialSegment) { mutableStateOf(initialSegment?.flexible ?: false) }
    var soundCue by remember(initialSegment) { mutableStateOf(initialSegment?.soundCue ?: "chime") }

    var selectedCategory by remember { mutableStateOf<IconCategory?>(null) }
    var iconSearch by remember { mutableStateOf("") }

    val filteredIcons = remember(selectedCategory, iconSearch) {
        MaterialIconCatalog.items.filter { item ->
            val catMatch = selectedCategory == null || item.category == selectedCategory
            val queryMatch = iconSearch.isBlank() ||
                item.label.contains(iconSearch, ignoreCase = true) ||
                item.key.contains(iconSearch, ignoreCase = true)
            catMatch && queryMatch
        }
    }

    val activeSwatch = PencilBox.fromKey(colorKey)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SketchIconBadge(
                icon = MaterialIconCatalog.iconFor(iconKey),
                contentDescription = null,
                swatch = activeSwatch,
                size = 56.dp,
                iconSize = 30.dp,
                dashed = flexible
            )
            Text(
                text = if (initialSegment == null) "New Routine Step" else "Customize Step",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(40) },
            label = { Text("Step name (e.g., Brush Teeth, Book 1)") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("segment_title_input")
        )

        // Duration stepper + quick chips
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Duration", style = MaterialTheme.typography.titleMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SketchIconButton(
                        onClick = { if (durationMinutes > 1) durationMinutes-- },
                        enabled = durationMinutes > 1,
                        icon = Icons.Rounded.Remove,
                        contentDescription = "Decrease minutes",
                        tint = activeSwatch.stroke,
                        ringColor = activeSwatch.stroke,
                        washColor = activeSwatch.fill
                    )
                    Text(
                        text = "$durationMinutes min",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    SketchIconButton(
                        onClick = { if (durationMinutes < 60) durationMinutes++ },
                        enabled = durationMinutes < 60,
                        icon = Icons.Rounded.Add,
                        contentDescription = "Increase minutes",
                        tint = activeSwatch.stroke,
                        ringColor = activeSwatch.stroke,
                        washColor = activeSwatch.fill
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1, 2, 3, 4, 5, 10, 15).forEach { mins ->
                    FilterChip(
                        selected = durationMinutes == mins,
                        onClick = { durationMinutes = mins },
                        label = { Text("${mins}m") }
                    )
                }
            }
        }

        // Flexible step toggle (Auto-trim when running late)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pencilWashBackground(
                    paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    washColor = PencilBox.Lavender.fill,
                    cornerRadius = 18.dp,
                    hatchAlpha = if (flexible) 0.16f else 0.06f
                )
                .pencilBorder(
                    color = if (flexible) PencilBox.Lavender.stroke else MaterialTheme.colorScheme.outline,
                    cornerRadius = 18.dp,
                    strokeWidth = 1.8.dp,
                    dashed = flexible
                )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Flexible Step (Auto-Trim)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Automatically trims if running late (great for extra bedtime books!)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = flexible,
                    onCheckedChange = { flexible = it },
                    modifier = Modifier.testTag("segment_flexible_switch")
                )
            }
        }

        // Step Color Swatch Picker
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Step Color", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = activeSwatch.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = activeSwatch.stroke
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PencilBox.all.forEach { swatch ->
                    ColoredPencilSwatchCircle(
                        fillColor = swatch.fill,
                        strokeColor = swatch.stroke,
                        selected = swatch.key == colorKey,
                        label = swatch.label,
                        checkTint = swatch.onFill,
                        onClick = { colorKey = swatch.key }
                    )
                }
            }
        }

        // Chime audio cue selector with live preview
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Chime Sound (tap to hear)", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ChimeCue.entries.forEach { cue ->
                    FilterChip(
                        selected = soundCue == cue.key,
                        onClick = {
                            soundCue = cue.key
                            onPreviewChime(cue.key)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(cue.label) }
                    )
                }
            }
        }

        // Icon Picker
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Choose an Icon", style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(
                value = iconSearch,
                onValueChange = { iconSearch = it },
                placeholder = { Text("Search icons (potty, teeth, book, car…)") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All") }
                )
                IconCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.label) }
                    )
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 68.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 230.dp)
            ) {
                items(filteredIcons, key = { it.key }) { item ->
                    val isSelected = item.key == iconKey
                    Box(
                        modifier = Modifier
                            .pencilWashBackground(
                                paperBase = if (isSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                washColor = if (isSelected) activeSwatch.fill else Color.Transparent,
                                cornerRadius = 16.dp,
                                hatchAlpha = if (isSelected) 0.22f else 0f
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                iconKey = item.key
                                if (title.isBlank()) {
                                    title = item.label
                                }
                            }
                            .pencilBorder(
                                color = if (isSelected) activeSwatch.stroke else Color.Transparent,
                                cornerRadius = 16.dp,
                                strokeWidth = 2.dp
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = if (isSelected) {
                                    if (sketch.isDark) activeSwatch.fill else activeSwatch.stroke
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        SketchPrimaryButton(
            onClick = {
                onSave(
                    RoutineSegment(
                        segmentId = initialSegment?.segmentId ?: "",
                        title = title.trim().ifBlank { MaterialIconCatalog.labelFor(iconKey) },
                        iconKey = iconKey,
                        durationSeconds = durationMinutes * 60,
                        colorKey = colorKey,
                        flexible = flexible,
                        soundCue = soundCue
                    )
                )
            },
            fillColor = activeSwatch.fill,
            strokeColor = activeSwatch.stroke,
            contentColor = activeSwatch.onFill,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("save_segment_button")
        ) {
            Text(
                text = if (initialSegment == null) "Add Step to Routine" else "Update Step",
                style = MaterialTheme.typography.titleLarge
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
