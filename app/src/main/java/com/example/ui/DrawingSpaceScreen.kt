package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomIconImageCodec
import com.example.data.CustomSketchIcon
import com.example.data.RoutineBackupCodec
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.SketchCardLight
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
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

private enum class DrawingSpaceFilter(val label: String, val tag: String) {
    ALL("All", "drawing_filter_all"),
    DRAWINGS("Drawings", "drawing_filter_drawings"),
    PHOTOS("Photos", "drawing_filter_photos")
}

/**
 * Dedicated Drawing Space gallery and studio for browsing, 1-tap editing existing vector drawings,
 * inspecting/renaming uploaded photos, duplicating, importing/exporting, and deleting custom icons.
 * Designed for WCAG 2.1 AA contrast, >= 48dp touch targets, and 200% font-scale reflow.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DrawingSpaceScreen(
    customIcons: List<CustomSketchIcon>,
    usageCountsByIconKey: Map<String, Int>,
    onBack: () -> Unit,
    onCreateCustomIcon: (label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit,
    onUpdateCustomIcon: (iconId: String, label: String, strokesData: String, onSaved: (CustomSketchIcon) -> Unit) -> Unit,
    onDuplicateCustomIcon: (CustomSketchIcon) -> Unit,
    onDeleteCustomIcon: (String) -> Unit,
    onImportCustomIconsJson: (String) -> Unit,
    onExportCustomIconsJson: suspend () -> Result<String>,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()

    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(DrawingSpaceFilter.ALL) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    var showCreateSketchpad by remember { mutableStateOf(false) }
    var editingVectorIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var viewingPhotoIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var renamingIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var pendingDeleteIcon by remember { mutableStateOf<CustomSketchIcon?>(null) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }

    val dateStamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val encodedResult = withContext(Dispatchers.IO) {
                CustomIconImageCodec.encodeUriToIconData(context, uri)
            }
            if (encodedResult.isSuccess) {
                val encoded = encodedResult.getOrThrow()
                onCreateCustomIcon(encoded.label, encoded.encodedData) { saved ->
                    onShowMessage("Uploaded \"${saved.label}\"!")
                }
            } else {
                onShowMessage(encodedResult.exceptionOrNull()?.localizedMessage ?: "Could not load selected image.")
            }
        }
    }

    val exportIconsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val jsonToWrite = pendingExportJson
        pendingExportJson = null
        if (uri == null || jsonToWrite == null) return@rememberLauncherForActivityResult
        scope.launch {
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonToWrite.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to write icon file.")
                }
            }
            onShowMessage(if (writeResult.isSuccess) "Custom icons exported!" else "Could not save icon file.")
        }
    }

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
            } else {
                onShowMessage("Could not read selected icon file.")
            }
        }
    }

    val vectorCount = remember(customIcons) {
        customIcons.count { !CustomIconImageCodec.isImageIconData(it.strokesData) }
    }
    val photoCount = remember(customIcons) {
        customIcons.count { CustomIconImageCodec.isImageIconData(it.strokesData) }
    }

    val filteredIcons = remember(customIcons, filter, searchQuery) {
        customIcons.filter { icon ->
            val isPhoto = CustomIconImageCodec.isImageIconData(icon.strokesData)
            val matchesFilter = when (filter) {
                DrawingSpaceFilter.ALL -> true
                DrawingSpaceFilter.DRAWINGS -> !isPhoto
                DrawingSpaceFilter.PHOTOS -> isPhoto
            }
            val matchesQuery = searchQuery.isBlank() ||
                icon.label.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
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
                            modifier = Modifier.testTag("drawing_space_back_button")
                        )
                    },
                    title = {
                        Text(
                            text = stringResource(id = R.string.drawing_space_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    },
                    actions = {
                        Box {
                            SketchIconButton(
                                onClick = { showOverflowMenu = true },
                                icon = Icons.Rounded.MoreVert,
                                contentDescription = "More drawing space options",
                                tint = MaterialTheme.colorScheme.onBackground,
                                ringColor = accessible.cardBorder,
                                buttonSize = 48.dp,
                                ringSize = 42.dp,
                                iconSize = 22.dp,
                                modifier = Modifier.testTag("drawing_space_more_button")
                            )
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Import Icon Pack (.json)") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.UploadFile, contentDescription = null)
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        importIconsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                                DropdownMenuItem(
                                    text = { Text("Export All Icons (.json)") },
                                    enabled = customIcons.isNotEmpty(),
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Download, contentDescription = null)
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        scope.launch {
                                            val res = onExportCustomIconsJson()
                                            if (res.isSuccess) {
                                                pendingExportJson = res.getOrThrow()
                                                exportIconsLauncher.launch("rootines_icons_$dateStamp.json")
                                            } else {
                                                onShowMessage("Could not prepare icon export.")
                                            }
                                        }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (customIcons.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drawing_space_bottom_dock")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            HorizontalDivider(
                                thickness = 1.5.dp,
                                color = accessible.unselectedChipBorder.copy(alpha = 0.7f)
                            )
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 720.dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                DrawingSpaceCreationButtons(
                                    onUploadPhoto = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onNewDrawing = { showCreateSketchpad = true }
                                )
                            }
                        }
                    }
                }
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
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (customIcons.isNotEmpty()) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search drawings and photos…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drawing_space_search_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DrawingSpaceFilter.entries.forEach { option ->
                                val count = when (option) {
                                    DrawingSpaceFilter.ALL -> customIcons.size
                                    DrawingSpaceFilter.DRAWINGS -> vectorCount
                                    DrawingSpaceFilter.PHOTOS -> photoCount
                                }
                                val isSelected = filter == option
                                AccessibleChoicePill(
                                    label = "${option.label} ($count)",
                                    selected = isSelected,
                                    onClick = { filter = option },
                                    modifier = Modifier.testTag(option.tag)
                                )
                            }
                        }
                    }

                    if (customIcons.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 20.dp, bottom = 24.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pencilWashBackground(
                                        paperBase = MaterialTheme.colorScheme.surface,
                                        washColor = accessible.primaryActionFill,
                                        cornerRadius = 26.dp,
                                        hatchAlpha = 0.08f
                                    )
                                    .pencilBorder(
                                        color = accessible.cardBorder,
                                        cornerRadius = 26.dp,
                                        strokeWidth = 2.dp,
                                        dashed = true
                                    )
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Brush,
                                        contentDescription = null,
                                        tint = accessible.accentIcon,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Text(
                                        text = "Your Drawing Space is empty",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Sketch your own colored-pencil icons or upload a photo to personalize routines and steps.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    DrawingSpaceCreationButtons(
                                        onUploadPhoto = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        onNewDrawing = { showCreateSketchpad = true }
                                    )
                                }
                            }
                        }
                    } else if (filteredIcons.isEmpty()) {
                        if (filter == DrawingSpaceFilter.PHOTOS && searchQuery.isBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .pencilWashBackground(
                                        paperBase = MaterialTheme.colorScheme.surface,
                                        washColor = accessible.cardBorder,
                                        cornerRadius = 24.dp,
                                        hatchAlpha = 0.07f
                                    )
                                    .pencilBorder(
                                        color = accessible.cardBorder,
                                        cornerRadius = 24.dp,
                                        strokeWidth = 1.8.dp,
                                        dashed = true
                                    )
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = accessible.accentIcon,
                                        modifier = Modifier.size(38.dp)
                                    )
                                    Text(
                                        text = "No photos uploaded yet",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Pick a photo from your device to use as a custom routine or step icon.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    SketchSecondaryButton(
                                        onClick = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        tintColor = accessible.cardBorder,
                                        strokeColor = accessible.cardBorder,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        cornerRadius = 20.dp,
                                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
                                            .testTag("drawing_space_photos_empty_upload")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = null,
                                            tint = accessible.accentIcon,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Upload Photo",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No matching drawings found.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 152.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredIcons, key = { it.id }) { icon ->
                                val isPhoto = CustomIconImageCodec.isImageIconData(icon.strokesData)
                                val usageCount = usageCountsByIconKey[icon.iconKey] ?: 0
                                DrawingGalleryCard(
                                    icon = icon,
                                    isPhoto = isPhoto,
                                    usageCount = usageCount,
                                    onTapCard = {
                                        if (isPhoto) {
                                            viewingPhotoIcon = icon
                                        } else {
                                            editingVectorIcon = icon
                                        }
                                    },
                                    onRename = { renamingIcon = icon },
                                    onDuplicate = { onDuplicateCustomIcon(icon) },
                                    onExportSingle = {
                                        val safeName = icon.label
                                            .lowercase(Locale.US)
                                            .replace(Regex("[^a-z0-9]+"), "_")
                                            .trim('_')
                                            .ifBlank { "drawing" }
                                        pendingExportJson = RoutineBackupCodec.encodeCustomIconsOnly(listOf(icon))
                                        exportIconsLauncher.launch("rootines_icon_${safeName}.json")
                                    },
                                    onDelete = { pendingDeleteIcon = icon }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSketchpad) {
        FullScreenSketchpadDialog(
            onCancel = { showCreateSketchpad = false },
            onSaveDrawing = { label, strokesData ->
                onCreateCustomIcon(label, strokesData) {}
                showCreateSketchpad = false
            }
        )
    }

    val targetEdit = editingVectorIcon
    if (targetEdit != null) {
        FullScreenSketchpadDialog(
            initialLabel = targetEdit.label,
            initialStrokesData = targetEdit.strokesData,
            isEditingExisting = true,
            onCancel = { editingVectorIcon = null },
            onSaveDrawing = { label, strokesData ->
                onUpdateCustomIcon(targetEdit.id, label, strokesData) {}
                editingVectorIcon = null
            },
            onSaveAsCopy = { label, strokesData ->
                val copyLabel = if (label == targetEdit.label) {
                    val base = label.trim().ifBlank { "My Drawing" }
                    if (base.length + 7 <= 30) "$base (Copy)" else "${base.take(23).trimEnd()} (Copy)"
                } else {
                    label
                }
                onCreateCustomIcon(copyLabel, strokesData) {}
                editingVectorIcon = null
            }
        )
    }

    val photoTarget = viewingPhotoIcon
    if (photoTarget != null) {
        ModalBottomSheet(
            onDismissRequest = { viewingPhotoIcon = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PhotoDetailSheetContent(
                icon = photoTarget,
                usageCount = usageCountsByIconKey[photoTarget.iconKey] ?: 0,
                onRename = { newLabel ->
                    onUpdateCustomIcon(photoTarget.id, newLabel, photoTarget.strokesData) {}
                    viewingPhotoIcon = null
                },
                onExport = {
                    val safeName = photoTarget.label.lowercase(Locale.US)
                        .replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "photo" }
                    pendingExportJson = RoutineBackupCodec.encodeCustomIconsOnly(listOf(photoTarget))
                    exportIconsLauncher.launch("rootines_icon_${safeName}.json")
                },
                onDelete = {
                    viewingPhotoIcon = null
                    pendingDeleteIcon = photoTarget
                }
            )
        }
    }

    val renameTarget = renamingIcon
    if (renameTarget != null) {
        var draft by remember(renameTarget.id) { mutableStateOf(renameTarget.label) }
        AlertDialog(
            onDismissRequest = { renamingIcon = null },
            title = { Text("Rename Drawing") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(30) },
                    label = { Text("Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_drawing_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        val cleaned = draft.trim().ifBlank { "My Drawing" }
                        onUpdateCustomIcon(renameTarget.id, cleaned, renameTarget.strokesData) {}
                        renamingIcon = null
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("confirm_rename_drawing_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = debouncedClick { renamingIcon = null },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val deleteTarget = pendingDeleteIcon
    if (deleteTarget != null) {
        val usageCount = usageCountsByIconKey[deleteTarget.iconKey] ?: 0
        AlertDialog(
            onDismissRequest = { pendingDeleteIcon = null },
            title = { Text("Delete \"${deleteTarget.label}\"?") },
            text = {
                Text(
                    if (usageCount > 0) {
                        "This icon is currently used in $usageCount ${if (usageCount == 1) "place" else "places"} across your routines. Deleting it will replace those icons with a default star."
                    } else {
                        "This will permanently remove \"${deleteTarget.label}\" from your Drawing Space."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        onDeleteCustomIcon(deleteTarget.id)
                        pendingDeleteIcon = null
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("confirm_delete_drawing_button")
                ) {
                    Text("Delete", color = accessible.destructiveText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = debouncedClick { pendingDeleteIcon = null },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DrawingSpaceCreationButtons(
    onUploadPhoto: () -> Unit,
    onNewDrawing: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    val stackVertically = LocalDensity.current.fontScale >= 1.5f

    @Composable
    fun UploadPhotoButton(modifier: Modifier) {
        SketchSecondaryButton(
            onClick = onUploadPhoto,
            tintColor = accessible.cardBorder,
            strokeColor = accessible.cardBorder,
            contentColor = MaterialTheme.colorScheme.onSurface,
            cornerRadius = 20.dp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                .testTag("drawing_space_upload_photo")
        ) {
            Icon(
                imageVector = Icons.Rounded.AddPhotoAlternate,
                contentDescription = null,
                tint = accessible.accentIcon,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Upload Photo",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    @Composable
    fun NewDrawingButton(modifier: Modifier) {
        SketchPrimaryButton(
            onClick = onNewDrawing,
            fillColor = accessible.primaryActionFill,
            strokeColor = accessible.selectedChipBorder,
            contentColor = accessible.onPrimaryAction,
            cornerRadius = 20.dp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                .testTag("drawing_space_new_fab")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "New Drawing",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            UploadPhotoButton(modifier = Modifier.fillMaxWidth())
            NewDrawingButton(modifier = Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UploadPhotoButton(modifier = Modifier.weight(1f).fillMaxHeight())
            NewDrawingButton(modifier = Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun DrawingGalleryCard(
    icon: CustomSketchIcon,
    isPhoto: Boolean,
    usageCount: Int,
    onTapCard: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExportSingle: () -> Unit,
    onDelete: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    var menuExpanded by remember { mutableStateOf(false) }

    val usageLabel = if (usageCount > 0) {
        "Used in $usageCount"
    } else {
        if (isPhoto) "Photo" else "Drawing"
    }
    val cardActionHint = if (isPhoto) {
        "${icon.label}, Photo, $usageLabel. Double tap to view."
    } else {
        "${icon.label}, Drawing, $usageLabel. Double tap to edit."
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .semantics { contentDescription = cardActionHint }
            .debouncedClickable(onClick = onTapCard)
            .pencilBorder(
                color = accessible.cardBorder,
                cornerRadius = 22.dp,
                strokeWidth = 2.dp,
                seed = icon.id.hashCode().toFloat()
            )
            .testTag("drawing_card_${icon.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SketchCardLight)
                    .pencilBorder(
                        color = accessible.unselectedChipBorder.copy(alpha = 0.65f),
                        cornerRadius = 16.dp,
                        strokeWidth = 1.4.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                CustomSketchArtwork(
                    strokesData = icon.strokesData,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .pencilBorder(
                            color = accessible.unselectedChipBorder,
                            cornerRadius = 10.dp,
                            strokeWidth = 1.dp
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (isPhoto) Icons.Rounded.Image else Icons.Rounded.Brush,
                            contentDescription = null,
                            tint = accessible.accentIcon,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isPhoto) "Photo" else "Edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = icon.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = usageLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    IconButton(
                        onClick = debouncedClick { menuExpanded = true },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("drawing_card_more_${icon.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More actions for ${icon.label}",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (!isPhoto) {
                            DropdownMenuItem(
                                text = { Text("Edit Strokes") },
                                leadingIcon = { Icon(Icons.Rounded.Brush, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onTapCard()
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                        DropdownMenuItem(
                            text = { Text("Duplicate") },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                        DropdownMenuItem(
                            text = { Text("Export JSON") },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onExportSingle()
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = accessible.destructiveText) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = null,
                                    tint = accessible.destructiveText
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoDetailSheetContent(
    icon: CustomSketchIcon,
    usageCount: Int,
    onRename: (String) -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    var labelDraft by remember(icon.id) { mutableStateOf(icon.label) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = icon.label,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )

        Box(
            modifier = Modifier
                .size(180.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(SketchCardLight)
                .pencilBorder(color = accessible.cardBorder, cornerRadius = 24.dp, strokeWidth = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            CustomSketchArtwork(
                strokesData = icon.strokesData,
                contentDescription = icon.label,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            )
        }

        if (usageCount > 0) {
            Text(
                text = "Used in $usageCount ${if (usageCount == 1) "place" else "places"} across your routines",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = labelDraft,
            onValueChange = { labelDraft = it.take(30) },
            label = { Text("Photo icon name") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        SketchPrimaryButton(
            onClick = { onRename(labelDraft.trim().ifBlank { "Custom Icon" }) },
            fillColor = accessible.primaryActionFill,
            strokeColor = accessible.selectedChipBorder,
            contentColor = accessible.onPrimaryAction,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
        ) {
            Text("Save Name", style = MaterialTheme.typography.titleMedium)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SketchSecondaryButton(
                onClick = onExport,
                tintColor = accessible.cardBorder,
                strokeColor = accessible.cardBorder,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export", style = MaterialTheme.typography.labelLarge)
            }
            SketchSecondaryButton(
                onClick = onDelete,
                tintColor = accessible.destructiveText,
                strokeColor = accessible.destructiveText,
                contentColor = accessible.destructiveText,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete", style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

/**
 * Shared WCAG 2.1 AA selectable pill with >= 48dp touch height, >= 4.5:1 text contrast,
 * >= 3.0:1 border contrast, and explicit checkmark + semantic selected state (WCAG 1.4.1).
 */
@Composable
fun AccessibleChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDesc: String? = null
) {
    val accessible = AccessibleContrast.rememberUiColors()
    val bgColor = if (selected) accessible.selectedChipFill else MaterialTheme.colorScheme.surface
    val textColor = if (selected) accessible.onSelectedChip else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) accessible.selectedChipBorder else accessible.unselectedChipBorder

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .semantics {
                role = Role.Checkbox
                this.selected = selected
                if (contentDesc != null) {
                    contentDescription = contentDesc
                }
            }
            .debouncedClickable(onClick = onClick)
            .pencilBorder(
                color = borderColor,
                cornerRadius = 16.dp,
                strokeWidth = if (selected) 2.2.dp else 1.5.dp
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = textColor
            )
        }
    }
}
