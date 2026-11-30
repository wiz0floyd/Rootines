package com.example.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.audio.ChimeCue
import com.example.data.RoutineSegment
import com.example.domain.IconCategory
import com.example.domain.MaterialIconCatalog
import com.example.ui.theme.PencilBox
import com.example.ui.theme.pencilBorder

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SegmentEditorSheetContent(
    initialSegment: RoutineSegment?,
    onPreviewChime: (String) -> Unit,
    onSave: (RoutineSegment) -> Unit
) {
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
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(activeSwatch.fill.copy(alpha = 0.22f))
                    .pencilBorder(color = activeSwatch.stroke, cornerRadius = 27.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = MaterialIconCatalog.iconFor(iconKey),
                    contentDescription = null,
                    tint = activeSwatch.stroke,
                    modifier = Modifier.size(30.dp)
                )
            }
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { if (durationMinutes > 1) durationMinutes-- },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease minutes")
                    }
                    Text(
                        text = "$durationMinutes min",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    IconButton(
                        onClick = { if (durationMinutes < 60) durationMinutes++ },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase minutes")
                    }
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
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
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

        // Colored-pencil swatch picker
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pencil Color", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PencilBox.all.forEach { swatch ->
                    val selected = swatch.key == colorKey
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(swatch.fill)
                            .clickable { colorKey = swatch.key }
                            .pencilBorder(
                                color = if (selected) MaterialTheme.colorScheme.onBackground else swatch.stroke,
                                cornerRadius = 22.dp,
                                strokeWidth = if (selected) 3.dp else 1.5.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = swatch.label,
                                tint = swatch.onFill,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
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

        // Curated Material Icon Library
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Material Icon Library", style = MaterialTheme.typography.titleMedium)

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
                    Surface(
                        modifier = Modifier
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
                            ),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            activeSwatch.fill.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = if (isSelected) activeSwatch.stroke else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Button(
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
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("save_segment_button"),
            shape = RoundedCornerShape(20.dp)
        ) {
            Text(
                text = if (initialSegment == null) "Add Step to Routine" else "Update Step",
                style = MaterialTheme.typography.titleLarge
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
