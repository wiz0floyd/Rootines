package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.ChimeCue
import com.example.data.CustomSketchIcon
import com.example.data.RoutineSegment
import com.example.domain.IconCategory
import com.example.domain.MaterialIconCatalog
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.PencilSwatch
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground

private enum class IconPickerFilter {
    ALL,
    MY_DRAWINGS,
    CATEGORY
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SegmentEditorSheetContent(
    initialSegment: RoutineSegment?,
    customIcons: List<CustomSketchIcon>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    pendingSelectedIconKey: String? = null,
    onConsumePendingIconKey: () -> Unit = {},
    onOpenSketchpad: () -> Unit,
    onDeleteCustomIcon: (String) -> Unit,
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
    var countedFlex by remember(initialSegment) {
        mutableStateOf(initialSegment?.isCountedFlex ?: false)
    }
    var flexUnitCount by remember(initialSegment) {
        mutableIntStateOf((initialSegment?.flexUnitCount ?: 4).coerceIn(2, 10))
    }
    var flexUnitMinutes by remember(initialSegment) {
        val rawMin = ((initialSegment?.flexUnitSeconds ?: 300) / 60).coerceIn(1, 30)
        mutableIntStateOf(if ((initialSegment?.flexUnitSeconds ?: 0) >= 60) rawMin else 5)
    }
    var soundCue by remember(initialSegment) { mutableStateOf(initialSegment?.soundCue ?: "chime") }

    if (pendingSelectedIconKey != null && pendingSelectedIconKey != iconKey) {
        iconKey = pendingSelectedIconKey
        val drawnLabel = customIconsByKey[pendingSelectedIconKey]?.label
        if (title.isBlank() && !drawnLabel.isNullOrBlank()) {
            title = drawnLabel
        }
        onConsumePendingIconKey()
    }

    val activeSwatch = PencilBox.fromKey(colorKey)
    val totalPlannedSeconds = if (flexible && countedFlex) {
        (flexUnitCount * flexUnitMinutes * 60).coerceIn(60, 7200)
    } else {
        (durationMinutes * 60).coerceIn(60, 3600)
    }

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
            SketchStepIconBadge(
                iconKey = iconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = null,
                swatch = activeSwatch,
                size = 62.dp,
                iconSize = 32.dp,
                dashed = flexible
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (initialSegment == null) "New Routine Step" else "Customize Step",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = if (flexible && countedFlex) {
                        "$flexUnitCount × ${flexUnitMinutes}m = ${TreeGrowthEngine.formatDurationHuman(totalPlannedSeconds)}"
                    } else {
                        TreeGrowthEngine.formatDurationHuman(totalPlannedSeconds)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = activeSwatch.stroke
                )
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(40) },
            label = { Text("Step name (e.g., Brush Teeth, Books)") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("segment_title_input")
        )

        // Duration stepper + quick chips (hidden when Counted Flex controls duration via count × min)
        if (!(flexible && countedFlex)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        SketchIconButton(
                            onClick = { if (durationMinutes > 1) durationMinutes-- },
                            enabled = durationMinutes > 1,
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Decrease minutes",
                            tint = activeSwatch.stroke,
                            ringColor = activeSwatch.stroke,
                            washColor = activeSwatch.fill,
                            buttonSize = 54.dp,
                            ringSize = 46.dp,
                            iconSize = 24.dp
                        )
                        Text(
                            text = "$durationMinutes min",
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        SketchIconButton(
                            onClick = { if (durationMinutes < 60) durationMinutes++ },
                            enabled = durationMinutes < 60,
                            icon = Icons.Rounded.Add,
                            contentDescription = "Increase minutes",
                            tint = activeSwatch.stroke,
                            ringColor = activeSwatch.stroke,
                            washColor = activeSwatch.fill,
                            buttonSize = 54.dp,
                            ringSize = 46.dp,
                            iconSize = 24.dp
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1, 2, 3, 4, 5, 10, 15, 20).forEach { mins ->
                        FilterChip(
                            selected = durationMinutes == mins,
                            onClick = { durationMinutes = mins },
                            label = { Text("${mins}m", style = MaterialTheme.typography.labelLarge) }
                        )
                    }
                }
            }
        }

        // Flexible step toggle + Combinable Counted Flex (e.g. Books: 4 × 5 min)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pencilWashBackground(
                    paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    washColor = PencilBox.Lavender.fill,
                    cornerRadius = 20.dp,
                    hatchAlpha = if (flexible) 0.16f else 0.06f
                )
                .pencilBorder(
                    color = if (flexible) PencilBox.Lavender.stroke else MaterialTheme.colorScheme.outline,
                    cornerRadius = 20.dp,
                    strokeWidth = 2.dp,
                    dashed = flexible
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Flexible Step (Shrinks if Late)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Shrinks before dropping if running behind your goal time",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = flexible,
                        onCheckedChange = {
                            flexible = it
                            if (!it) countedFlex = false
                        },
                        modifier = Modifier.testTag("segment_flexible_switch")
                    )
                }

                if (flexible) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Combine Repeats (e.g., Books)",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Shows one card with a shrinking count, rounded down to whole items",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = countedFlex,
                                    onCheckedChange = { countedFlex = it },
                                    modifier = Modifier.testTag("segment_counted_flex_switch")
                                )
                            }

                            if (countedFlex) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("How many?", style = MaterialTheme.typography.labelLarge)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SketchIconButton(
                                            onClick = { if (flexUnitCount > 2) flexUnitCount-- },
                                            enabled = flexUnitCount > 2,
                                            icon = Icons.Rounded.Remove,
                                            contentDescription = "Decrease count",
                                            tint = PencilBox.Lavender.stroke,
                                            ringColor = PencilBox.Lavender.stroke,
                                            washColor = PencilBox.Lavender.fill,
                                            modifier = Modifier.testTag("flex_count_minus")
                                        )
                                        Text(
                                            text = "$flexUnitCount",
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        )
                                        SketchIconButton(
                                            onClick = { if (flexUnitCount < 10) flexUnitCount++ },
                                            enabled = flexUnitCount < 10,
                                            icon = Icons.Rounded.Add,
                                            contentDescription = "Increase count",
                                            tint = PencilBox.Lavender.stroke,
                                            ringColor = PencilBox.Lavender.stroke,
                                            washColor = PencilBox.Lavender.fill,
                                            modifier = Modifier.testTag("flex_count_plus")
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Time each", style = MaterialTheme.typography.labelLarge)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        SketchIconButton(
                                            onClick = { if (flexUnitMinutes > 1) flexUnitMinutes-- },
                                            enabled = flexUnitMinutes > 1,
                                            icon = Icons.Rounded.Remove,
                                            contentDescription = "Decrease minutes per item",
                                            tint = PencilBox.Lavender.stroke,
                                            ringColor = PencilBox.Lavender.stroke,
                                            washColor = PencilBox.Lavender.fill,
                                            modifier = Modifier.testTag("flex_unit_min_minus")
                                        )
                                        Text(
                                            text = "${flexUnitMinutes}m",
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        )
                                        SketchIconButton(
                                            onClick = { if (flexUnitMinutes < 20) flexUnitMinutes++ },
                                            enabled = flexUnitMinutes < 20,
                                            icon = Icons.Rounded.Add,
                                            contentDescription = "Increase minutes per item",
                                            tint = PencilBox.Lavender.stroke,
                                            ringColor = PencilBox.Lavender.stroke,
                                            washColor = PencilBox.Lavender.fill,
                                            modifier = Modifier.testTag("flex_unit_min_plus")
                                        )
                                    }
                                }

                                Text(
                                    text = "Full time: $flexUnitCount × ${flexUnitMinutes} min = ${TreeGrowthEngine.formatDurationHuman(totalPlannedSeconds)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PencilBox.Lavender.stroke
                                )
                            }
                        }
                    }
                }
            }
        }

        // Step Color Swatch Picker
        StepColorSwatchRow(
            colorKey = colorKey,
            activeSwatch = activeSwatch,
            onSelectColor = { colorKey = it }
        )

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

        // Icon Picker (101 OOB icons + My Drawings + Draw Your Own Sketchpad)
        StepIconPickerBlock(
            selectedIconKey = iconKey,
            activeSwatch = activeSwatch,
            customIcons = customIcons,
            onSelectIcon = { key, suggestedLabel ->
                iconKey = key
                if (title.isBlank() && suggestedLabel.isNotBlank()) {
                    title = suggestedLabel
                }
            },
            onOpenSketchpad = onOpenSketchpad,
            onDeleteCustomIcon = onDeleteCustomIcon
        )

        SketchPrimaryButton(
            onClick = {
                val resolvedTitle = title.trim().ifBlank {
                    customIconsByKey[iconKey]?.label ?: MaterialIconCatalog.labelFor(iconKey)
                }
                onSave(
                    RoutineSegment(
                        segmentId = initialSegment?.segmentId ?: "",
                        title = resolvedTitle,
                        iconKey = iconKey,
                        durationSeconds = totalPlannedSeconds,
                        colorKey = colorKey,
                        flexible = flexible,
                        soundCue = soundCue,
                        flexUnitCount = if (flexible && countedFlex) flexUnitCount else 1,
                        flexUnitSeconds = if (flexible && countedFlex) flexUnitMinutes * 60 else 0
                    )
                )
            },
            fillColor = activeSwatch.fill,
            strokeColor = activeSwatch.stroke,
            contentColor = activeSwatch.onFill,
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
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

/**
 * Lightweight Quick Look sheet shown during an active routine so kids & parents can change
 * any step card's icon (including drawing a brand-new one!) and color live on the fly.
 */
@Composable
fun LiveCardCustomizeSheetContent(
    segment: RoutineSegment,
    canPersistToRoutine: Boolean,
    customIcons: List<CustomSketchIcon>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    pendingSelectedIconKey: String? = null,
    onConsumePendingIconKey: () -> Unit = {},
    onOpenSketchpad: () -> Unit,
    onDeleteCustomIcon: (String) -> Unit,
    onApply: (iconKey: String, colorKey: String, persistToRoutine: Boolean) -> Unit
) {
    var iconKey by remember(segment.segmentId) { mutableStateOf(segment.iconKey) }
    var colorKey by remember(segment.segmentId) { mutableStateOf(segment.colorKey) }
    var persistToRoutine by remember(segment.segmentId, canPersistToRoutine) {
        mutableStateOf(canPersistToRoutine)
    }

    if (pendingSelectedIconKey != null && pendingSelectedIconKey != iconKey) {
        iconKey = pendingSelectedIconKey
        onConsumePendingIconKey()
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
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SketchStepIconBadge(
                iconKey = iconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = segment.title,
                swatch = activeSwatch,
                size = 64.dp,
                iconSize = 34.dp,
                dashed = segment.flexible
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Customize \"${segment.title}\"",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Pick a new color or icon while the routine keeps going!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        StepColorSwatchRow(
            colorKey = colorKey,
            activeSwatch = activeSwatch,
            onSelectColor = { colorKey = it }
        )

        StepIconPickerBlock(
            selectedIconKey = iconKey,
            activeSwatch = activeSwatch,
            customIcons = customIcons,
            onSelectIcon = { key, _ -> iconKey = key },
            onOpenSketchpad = onOpenSketchpad,
            onDeleteCustomIcon = onDeleteCustomIcon
        )

        if (canPersistToRoutine) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Save to routine",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Keep this icon and color for future runs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = persistToRoutine,
                        onCheckedChange = { persistToRoutine = it },
                        modifier = Modifier.testTag("live_edit_persist_switch")
                    )
                }
            }
        }

        SketchPrimaryButton(
            onClick = { onApply(iconKey, colorKey, persistToRoutine && canPersistToRoutine) },
            fillColor = activeSwatch.fill,
            strokeColor = activeSwatch.stroke,
            contentColor = activeSwatch.onFill,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .testTag("apply_live_card_edit_button")
        ) {
            Text(
                text = "Update Card Look",
                style = MaterialTheme.typography.titleLarge
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun StepColorSwatchRow(
    colorKey: String,
    activeSwatch: PencilSwatch,
    onSelectColor: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Card Color", style = MaterialTheme.typography.titleMedium)
            Text(
                text = activeSwatch.label,
                style = MaterialTheme.typography.labelLarge,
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
                    onClick = { onSelectColor(swatch.key) },
                    modifier = Modifier.testTag("swatch_${swatch.key}")
                )
            }
        }
    }
}

@Composable
private fun StepIconPickerBlock(
    selectedIconKey: String,
    activeSwatch: PencilSwatch,
    customIcons: List<CustomSketchIcon>,
    onSelectIcon: (iconKey: String, suggestedLabel: String) -> Unit,
    onOpenSketchpad: () -> Unit,
    onDeleteCustomIcon: (String) -> Unit
) {
    val sketch = LocalSketchbookColors.current
    var filterMode by remember { mutableStateOf(IconPickerFilter.ALL) }
    var selectedCategory by remember { mutableStateOf<IconCategory?>(null) }
    var iconSearch by remember { mutableStateOf("") }

    val filteredCustomIcons = remember(customIcons, filterMode, iconSearch) {
        if (filterMode == IconPickerFilter.CATEGORY) {
            emptyList()
        } else {
            customIcons.filter { icon ->
                iconSearch.isBlank() || icon.label.contains(iconSearch, ignoreCase = true)
            }
        }
    }

    val filteredBuiltInIcons = remember(filterMode, selectedCategory, iconSearch) {
        if (filterMode == IconPickerFilter.MY_DRAWINGS) {
            emptyList()
        } else {
            MaterialIconCatalog.items.filter { item ->
                val catMatch = filterMode == IconPickerFilter.ALL || item.category == selectedCategory
                val queryMatch = iconSearch.isBlank() ||
                    item.label.contains(iconSearch, ignoreCase = true) ||
                    item.key.contains(iconSearch, ignoreCase = true)
                catMatch && queryMatch
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Choose an Icon", style = MaterialTheme.typography.titleMedium)

            SketchSecondaryButton(
                onClick = onOpenSketchpad,
                tintColor = PencilBox.Berry.fill,
                strokeColor = PencilBox.Berry.stroke,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("open_sketchpad_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Brush,
                    contentDescription = null,
                    tint = PencilBox.Berry.stroke,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.draw_your_own),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        OutlinedTextField(
            value = iconSearch,
            onValueChange = { iconSearch = it },
            placeholder = { Text("Search icons (cookie, oven, book, dino…)") },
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
                selected = filterMode == IconPickerFilter.ALL,
                onClick = {
                    filterMode = IconPickerFilter.ALL
                    selectedCategory = null
                },
                label = { Text("All") }
            )
            FilterChip(
                selected = filterMode == IconPickerFilter.MY_DRAWINGS,
                onClick = {
                    filterMode = IconPickerFilter.MY_DRAWINGS
                    selectedCategory = null
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Brush,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("My Drawings (${customIcons.size})") },
                modifier = Modifier.testTag("filter_my_drawings")
            )
            IconCategory.entries.forEach { cat ->
                FilterChip(
                    selected = filterMode == IconPickerFilter.CATEGORY && selectedCategory == cat,
                    onClick = {
                        filterMode = IconPickerFilter.CATEGORY
                        selectedCategory = cat
                    },
                    label = { Text(cat.label) }
                )
            }
        }

        if (filterMode == IconPickerFilter.MY_DRAWINGS && filteredCustomIcons.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilWashBackground(
                        paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        washColor = PencilBox.Berry.fill,
                        cornerRadius = 20.dp,
                        hatchAlpha = 0.10f
                    )
                    .pencilBorder(
                        color = PencilBox.Berry.stroke.copy(alpha = 0.6f),
                        cornerRadius = 20.dp,
                        dashed = true
                    )
                    .clickable(onClick = onOpenSketchpad)
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Brush,
                        contentDescription = null,
                        tint = PencilBox.Berry.stroke,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "No drawings yet — tap to sketch one!",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 76.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 175.dp, max = 250.dp)
            ) {
                items(filteredCustomIcons, key = { "custom_${it.id}" }) { custom ->
                    val isSelected = custom.iconKey == selectedIconKey
                    Box(
                        modifier = Modifier
                            .pencilWashBackground(
                                paperBase = Color(0xFFFFFDF7),
                                washColor = if (isSelected) activeSwatch.fill else PencilBox.Berry.fill,
                                cornerRadius = 16.dp,
                                hatchAlpha = if (isSelected) 0.22f else 0.06f
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectIcon(custom.iconKey, custom.label) }
                            .pencilBorder(
                                color = if (isSelected) activeSwatch.stroke else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                cornerRadius = 16.dp,
                                strokeWidth = if (isSelected) 2.4.dp else 1.2.dp
                            )
                            .testTag("custom_icon_tile_${custom.id}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CustomSketchArtwork(
                                strokesData = custom.strokesData,
                                contentDescription = custom.label,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = custom.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF2D2926),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (filterMode == IconPickerFilter.MY_DRAWINGS) {
                            IconButton(
                                onClick = { onDeleteCustomIcon(custom.id) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(26.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Delete ${custom.label}",
                                    tint = PencilBox.Coral.stroke,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                items(filteredBuiltInIcons, key = { it.key }) { item ->
                    val isSelected = item.key == selectedIconKey
                    Box(
                        modifier = Modifier
                            .pencilWashBackground(
                                paperBase = if (isSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                washColor = if (isSelected) activeSwatch.fill else Color.Transparent,
                                cornerRadius = 16.dp,
                                hatchAlpha = if (isSelected) 0.22f else 0f
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectIcon(item.key, item.label) }
                            .pencilBorder(
                                color = if (isSelected) activeSwatch.stroke else Color.Transparent,
                                cornerRadius = 16.dp,
                                strokeWidth = 2.2.dp
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 4.dp),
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
                                modifier = Modifier.size(30.dp)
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
    }
}
