package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomIconImageCodec
import com.example.data.CustomSketchIcon
import com.example.data.RoutineBackupCodec
import com.example.domain.EmojiIconCodec
import com.example.domain.IconCategory
import com.example.domain.MaterialIconCatalog
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.GraphiteInkLight
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.PencilSwatch
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class IconPickerFilter {
    ALL,
    EMOJI,
    MY_ICONS,
    CATEGORY
}

@Composable
fun StepIconPickerBlock(
    selectedIconKey: String,
    activeSwatch: PencilSwatch,
    customIcons: List<CustomSketchIcon>,
    onSelectIcon: (iconKey: String, suggestedLabel: String) -> Unit,
    onOpenSketchpad: () -> Unit,
    onEditCustomIcon: ((CustomSketchIcon) -> Unit)? = null,
    onSaveCustomIcon: (label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit,
    onDeleteCustomIcon: (String) -> Unit,
    onImportCustomIconsJson: (String) -> Unit = {},
    onStatusMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sketch = LocalSketchbookColors.current

    val initialParsedEmoji = remember(selectedIconKey) { EmojiIconCodec.parse(selectedIconKey) }
    var filterMode by remember {
        mutableStateOf(
            if (EmojiIconCodec.isEmojiIconKey(selectedIconKey)) IconPickerFilter.EMOJI else IconPickerFilter.ALL
        )
    }
    var selectedCategory by remember { mutableStateOf<IconCategory?>(null) }
    var iconSearch by remember { mutableStateOf("") }
    var emojiInput by remember(selectedIconKey) {
        mutableStateOf(initialParsedEmoji?.emoji ?: "")
    }
    var emojiFontColorKey by remember(selectedIconKey) {
        mutableStateOf(initialParsedEmoji?.fontColorKey ?: EmojiIconCodec.COLOR_KEY_ORIGINAL)
    }
    var localStatusBanner by remember { mutableStateOf<String?>(null) }
    var pendingDownloadJson by remember { mutableStateOf<String?>(null) }

    // Zero-permission Android Photo Picker for uploading image icons
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            localStatusBanner = "Preparing image icon…"
            val encodedResult = withContext(Dispatchers.IO) {
                CustomIconImageCodec.encodeUriToIconData(context, uri)
            }
            if (encodedResult.isSuccess) {
                val encoded = encodedResult.getOrThrow()
                onSaveCustomIcon(encoded.label, encoded.encodedData) { saved ->
                    onSelectIcon(saved.iconKey, saved.label)
                    filterMode = IconPickerFilter.MY_ICONS
                    localStatusBanner = "Uploaded \"${saved.label}\"!"
                    onStatusMessage("Uploaded icon \"${saved.label}\"!")
                }
            } else {
                val msg = encodedResult.exceptionOrNull()?.localizedMessage ?: "Could not load selected image."
                localStatusBanner = msg
                onStatusMessage(msg)
            }
        }
    }

    // Zero-permission SAF export for downloading a single custom icon or all custom icons as JSON
    val exportIconsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val jsonToSave = pendingDownloadJson
        pendingDownloadJson = null
        if (uri == null || jsonToSave == null) return@rememberLauncherForActivityResult
        scope.launch {
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonToSave.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to write icon file.")
                }
            }
            val msg = if (writeResult.isSuccess) "Custom icons downloaded!" else "Could not save icon file."
            localStatusBanner = msg
            onStatusMessage(msg)
        }
    }

    // Zero-permission SAF import for uploading custom icon JSON packs
    val importIconsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to open selected file.")
                }
            }
            if (readResult.isSuccess) {
                onImportCustomIconsJson(readResult.getOrThrow())
                filterMode = IconPickerFilter.MY_ICONS
                localStatusBanner = "Importing custom icons…"
            } else {
                val msg = "Could not read selected icon file."
                localStatusBanner = msg
                onStatusMessage(msg)
            }
        }
    }

    val filteredCustomIcons = remember(customIcons, filterMode, iconSearch) {
        if (filterMode == IconPickerFilter.CATEGORY || filterMode == IconPickerFilter.EMOJI) {
            emptyList()
        } else {
            customIcons.filter { icon ->
                iconSearch.isBlank() || icon.label.contains(iconSearch, ignoreCase = true)
            }
        }
    }

    val filteredBuiltInIcons = remember(filterMode, selectedCategory, iconSearch) {
        if (filterMode == IconPickerFilter.MY_ICONS || filterMode == IconPickerFilter.EMOJI) {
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

    val filteredStarterEmojis = remember(iconSearch) {
        EmojiIconCodec.starterEmojis.filter { item ->
            iconSearch.isBlank() ||
                item.label.contains(iconSearch, ignoreCase = true) ||
                item.emoji.contains(iconSearch)
        }
    }

    val dateStamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Choose an Icon", style = MaterialTheme.typography.titleMedium)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SketchSecondaryButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    tintColor = PencilBox.Sky.fill,
                    strokeColor = PencilBox.Sky.stroke,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("upload_image_icon_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = PencilBox.Sky.stroke,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Upload",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                SketchSecondaryButton(
                    onClick = onOpenSketchpad,
                    tintColor = PencilBox.Berry.fill,
                    strokeColor = PencilBox.Berry.stroke,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Draw",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        if (!localStatusBanner.isNullOrBlank()) {
            Text(
                text = localStatusBanner ?: "",
                style = MaterialTheme.typography.labelMedium,
                color = PencilBox.Sky.stroke
            )
        }

        if (filterMode != IconPickerFilter.EMOJI) {
            OutlinedTextField(
                value = iconSearch,
                onValueChange = { iconSearch = it },
                placeholder = { Text("Search icons (cookie, oven, book, dino…)") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = filterMode == IconPickerFilter.ALL,
                onClick = debouncedClick {
                    filterMode = IconPickerFilter.ALL
                    selectedCategory = null
                },
                label = { Text("All") }
            )
            FilterChip(
                selected = filterMode == IconPickerFilter.EMOJI,
                onClick = debouncedClick {
                    filterMode = IconPickerFilter.EMOJI
                    selectedCategory = null
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEmotions,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Emoji") },
                modifier = Modifier.testTag("filter_emoji_icons")
            )
            FilterChip(
                selected = filterMode == IconPickerFilter.MY_ICONS,
                onClick = debouncedClick {
                    filterMode = IconPickerFilter.MY_ICONS
                    selectedCategory = null
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Brush,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("My Icons (${customIcons.size})") },
                modifier = Modifier.testTag("filter_my_drawings")
            )
            IconCategory.entries.forEach { cat ->
                FilterChip(
                    selected = filterMode == IconPickerFilter.CATEGORY && selectedCategory == cat,
                    onClick = debouncedClick {
                        filterMode = IconPickerFilter.CATEGORY
                        selectedCategory = cat
                    },
                    label = { Text(cat.label) }
                )
            }
        }

        when (filterMode) {
            IconPickerFilter.EMOJI -> {
                EmojiPickerPanel(
                    emojiInput = emojiInput,
                    emojiFontColorKey = emojiFontColorKey,
                    selectedIconKey = selectedIconKey,
                    activeSwatch = activeSwatch,
                    starterEmojis = filteredStarterEmojis,
                    onEmojiTyped = { raw ->
                        val grapheme = EmojiIconCodec.extractFirstGrapheme(raw)
                        emojiInput = grapheme
                        val encoded = EmojiIconCodec.encode(grapheme, emojiFontColorKey)
                        if (encoded != null) {
                            onSelectIcon(encoded, EmojiIconCodec.labelFor(encoded))
                        }
                    },
                    onPickStarterEmoji = { option ->
                        emojiInput = option.emoji
                        val encoded = EmojiIconCodec.encode(option.emoji, emojiFontColorKey)
                        if (encoded != null) {
                            onSelectIcon(encoded, option.label)
                        }
                    },
                    onSelectFontColorKey = { nextColorKey ->
                        emojiFontColorKey = nextColorKey
                        val activeEmoji = emojiInput.ifBlank {
                            EmojiIconCodec.parse(selectedIconKey)?.emoji ?: "⭐"
                        }
                        emojiInput = activeEmoji
                        val encoded = EmojiIconCodec.encode(activeEmoji, nextColorKey)
                        if (encoded != null) {
                            onSelectIcon(encoded, EmojiIconCodec.labelFor(encoded))
                        }
                    }
                )
            }

            IconPickerFilter.MY_ICONS -> {
                // Upload / Download custom icon JSON pack toolbar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SketchSecondaryButton(
                        onClick = {
                            importIconsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        tintColor = PencilBox.Tangerine.fill,
                        strokeColor = PencilBox.Tangerine.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("import_icons_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UploadFile,
                            contentDescription = null,
                            tint = PencilBox.Tangerine.stroke,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import Pack", style = MaterialTheme.typography.labelLarge)
                    }

                    SketchSecondaryButton(
                        onClick = {
                            if (customIcons.isNotEmpty()) {
                                pendingDownloadJson = RoutineBackupCodec.encodeCustomIconsOnly(customIcons)
                                exportIconsLauncher.launch("rootines_icons_$dateStamp.json")
                            }
                        },
                        enabled = customIcons.isNotEmpty(),
                        tintColor = PencilBox.Mint.fill,
                        strokeColor = PencilBox.Mint.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("export_icons_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = PencilBox.Mint.stroke,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download All", style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (filteredCustomIcons.isEmpty()) {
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
                            .debouncedClickable(onClick = onOpenSketchpad)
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
                                text = "No custom icons yet — Draw, Upload Image, or Import Pack!",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                    }
                } else {
                    CustomAndBuiltInGrid(
                        customIcons = filteredCustomIcons,
                        builtInIcons = emptyList(),
                        selectedIconKey = selectedIconKey,
                        activeSwatch = activeSwatch,
                        showCustomTileActions = true,
                        onSelectIcon = onSelectIcon,
                        onEditCustomIcon = onEditCustomIcon,
                        onDownloadCustomIcon = { custom ->
                            val safeName = custom.label
                                .lowercase(Locale.US)
                                .replace(Regex("[^a-z0-9]+"), "_")
                                .trim('_')
                                .ifBlank { "custom" }
                            pendingDownloadJson = RoutineBackupCodec.encodeCustomIconsOnly(listOf(custom))
                            exportIconsLauncher.launch("rootines_icon_${safeName}.json")
                        },
                        onDeleteCustomIcon = onDeleteCustomIcon
                    )
                }
            }

            else -> {
                CustomAndBuiltInGrid(
                    customIcons = filteredCustomIcons,
                    builtInIcons = filteredBuiltInIcons,
                    selectedIconKey = selectedIconKey,
                    activeSwatch = activeSwatch,
                    showCustomTileActions = false,
                    onSelectIcon = onSelectIcon,
                    onEditCustomIcon = null,
                    onDownloadCustomIcon = {},
                    onDeleteCustomIcon = onDeleteCustomIcon
                )
            }
        }
    }
}

@Composable
private fun EmojiPickerPanel(
    emojiInput: String,
    emojiFontColorKey: String,
    selectedIconKey: String,
    activeSwatch: PencilSwatch,
    starterEmojis: List<com.example.domain.EmojiStarterOption>,
    onEmojiTyped: (String) -> Unit,
    onPickStarterEmoji: (com.example.domain.EmojiStarterOption) -> Unit,
    onSelectFontColorKey: (String) -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val cardTint = if (sketch.isDark) activeSwatch.fill else activeSwatch.stroke
    val previewColor = EmojiIconCodec.resolveColor(emojiFontColorKey, cardTint)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = emojiInput,
            onValueChange = onEmojiTyped,
            label = { Text("Type or paste any Unicode emoji") },
            placeholder = { Text("e.g., 🦕 🎸 🧸 ★ ☀️") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = {
                if (emojiInput.isNotBlank()) {
                    EmojiGlyphArtwork(
                        emoji = emojiInput,
                        fontColor = previewColor,
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    Icon(Icons.Rounded.EmojiEmotions, contentDescription = null)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("unicode_emoji_input")
        )

        // Font Color selector for Emoji (Original full-color font, Card Color, Graphite, or any colored-pencil color)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Emoji Font Color",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = emojiFontColorKey == EmojiIconCodec.COLOR_KEY_ORIGINAL,
                    onClick = debouncedClick { onSelectFontColorKey(EmojiIconCodec.COLOR_KEY_ORIGINAL) },
                    label = { Text("Original") },
                    modifier = Modifier.testTag("emoji_color_original")
                )
                FilterChip(
                    selected = emojiFontColorKey == EmojiIconCodec.COLOR_KEY_CARD,
                    onClick = debouncedClick { onSelectFontColorKey(EmojiIconCodec.COLOR_KEY_CARD) },
                    label = { Text("Card Color") },
                    modifier = Modifier.testTag("emoji_color_card")
                )
                ColoredPencilSwatchCircle(
                    fillColor = GraphiteInkLight,
                    strokeColor = Color(0xFF1A1715),
                    selected = emojiFontColorKey == EmojiIconCodec.COLOR_KEY_INK,
                    label = "Graphite",
                    checkTint = Color(0xFFFFFDF7),
                    onClick = { onSelectFontColorKey(EmojiIconCodec.COLOR_KEY_INK) },
                    modifier = Modifier.testTag("emoji_color_ink")
                )
                PencilBox.all.forEach { swatch ->
                    ColoredPencilSwatchCircle(
                        fillColor = swatch.fill,
                        strokeColor = swatch.stroke,
                        selected = emojiFontColorKey == swatch.key,
                        label = swatch.label,
                        checkTint = swatch.onFill,
                        onClick = { onSelectFontColorKey(swatch.key) },
                        modifier = Modifier.testTag("emoji_color_${swatch.key}")
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 62.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 165.dp, max = 230.dp)
        ) {
            items(starterEmojis, key = { "emoji_${it.emoji}_${it.label}" }) { option ->
                val parsedSelected = EmojiIconCodec.parse(selectedIconKey)
                val isSelected = parsedSelected?.emoji == option.emoji
                Box(
                    modifier = Modifier
                        .pencilWashBackground(
                            paperBase = if (isSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            washColor = if (isSelected) activeSwatch.fill else Color.Transparent,
                            cornerRadius = 16.dp,
                            hatchAlpha = if (isSelected) 0.22f else 0f
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .debouncedClickable { onPickStarterEmoji(option) }
                        .pencilBorder(
                            color = if (isSelected) activeSwatch.stroke else Color.Transparent,
                            cornerRadius = 16.dp,
                            strokeWidth = 2.2.dp
                        )
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        EmojiGlyphArtwork(
                            emoji = option.emoji,
                            fontColor = previewColor,
                            contentDescription = option.label,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = option.label,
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

@Composable
private fun CustomAndBuiltInGrid(
    customIcons: List<CustomSketchIcon>,
    builtInIcons: List<com.example.domain.MaterialIconItem>,
    selectedIconKey: String,
    activeSwatch: PencilSwatch,
    showCustomTileActions: Boolean,
    onSelectIcon: (iconKey: String, suggestedLabel: String) -> Unit,
    onEditCustomIcon: ((CustomSketchIcon) -> Unit)? = null,
    onDownloadCustomIcon: (CustomSketchIcon) -> Unit,
    onDeleteCustomIcon: (String) -> Unit
) {
    val sketch = LocalSketchbookColors.current

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (showCustomTileActions) 112.dp else 80.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 175.dp, max = 250.dp)
    ) {
        items(customIcons, key = { "custom_${it.id}" }) { custom ->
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
                    .debouncedClickable { onSelectIcon(custom.iconKey, custom.label) }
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
                        .padding(
                            top = if (showCustomTileActions) 44.dp else 8.dp,
                            bottom = 8.dp,
                            start = 4.dp,
                            end = 4.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CustomSketchArtwork(
                        strokesData = custom.strokesData,
                        contentDescription = custom.label,
                        modifier = Modifier.size(38.dp)
                    )
                    Text(
                        text = custom.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF2D2926),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showCustomTileActions) {
                    val isVector = !CustomIconImageCodec.isImageIconData(custom.strokesData)
                    if (isVector && onEditCustomIcon != null) {
                        IconButton(
                            onClick = debouncedClick { onEditCustomIcon(custom) },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .size(48.dp)
                                .testTag("edit_custom_icon_${custom.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit ${custom.label}",
                                tint = PencilBox.Sky.stroke,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = debouncedClick { onDownloadCustomIcon(custom) },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .size(48.dp)
                                .testTag("download_custom_icon_${custom.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download ${custom.label}",
                                tint = PencilBox.Sky.stroke,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = debouncedClick { onDeleteCustomIcon(custom.id) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp)
                            .testTag("delete_custom_icon_${custom.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Delete ${custom.label}",
                            tint = PencilBox.Coral.stroke,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        items(builtInIcons, key = { it.key }) { item ->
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
                    .debouncedClickable { onSelectIcon(item.key, item.label) }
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
