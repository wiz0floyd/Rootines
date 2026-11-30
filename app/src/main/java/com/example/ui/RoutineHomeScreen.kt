package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Routine
import com.example.domain.MaterialIconCatalog
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.domain.TreeStage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.pencilBorder
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineHomeScreen(
    routinesState: UiState<List<Routine>>,
    treeState: TreeGrowthState,
    isCloudMode: Boolean,
    userEmail: String?,
    isDarkTheme: Boolean,
    actionMessage: String?,
    onClearMessage: () -> Unit,
    onShowMessage: (String) -> Unit,
    onToggleTheme: () -> Unit,
    onExportBackupJson: suspend () -> Result<String>,
    onImportBackupJson: (String) -> Unit,
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit,
    onStartRoutine: (Routine, Long?) -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onCreateRoutine: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSyncBackupSheet by remember { mutableStateOf(false) }
    var showTreeGardenSheet by remember { mutableStateOf(false) }
    var routinePendingStart by remember { mutableStateOf<Routine?>(null) }

    // Zero-permission Storage Access Framework (SAF) launcher to save JSON backup
    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val jsonResult = onExportBackupJson()
            if (jsonResult.isFailure) {
                onShowMessage("Could not prepare backup data.")
                return@launch
            }
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonResult.getOrThrow().toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open destination file.")
                }
            }
            if (writeResult.isSuccess) {
                onShowMessage("Backup file saved!")
            } else {
                onShowMessage("Could not save backup file.")
            }
        }
    }

    // Zero-permission SAF launcher to restore JSON backup
    val importDocumentLauncher = rememberLauncherForActivityResult(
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
                onImportBackupJson(readResult.getOrThrow())
            } else {
                onShowMessage("Could not read selected backup file.")
            }
        }
    }

    LaunchedEffect(actionMessage) {
        if (!actionMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(actionMessage)
            onClearMessage()
        }
    }

    val routineList = (routinesState as? UiState.Success)?.data ?: emptyList()

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Park,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Text(
                                text = stringResource(id = R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = if (isDarkTheme) {
                                    stringResource(id = R.string.daylight_mode)
                                } else {
                                    stringResource(id = R.string.bedtime_dark_mode)
                                },
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(
                            onClick = { showSyncBackupSheet = true },
                            modifier = Modifier.testTag("sync_backup_button")
                        ) {
                            Icon(
                                imageVector = if (isCloudMode) Icons.Rounded.CloudDone else Icons.Rounded.SaveAlt,
                                contentDescription = stringResource(id = R.string.sync_and_backup),
                                tint = if (isCloudMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { onCreateRoutine(routineList.size) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.testTag("new_routine_fab"),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(id = R.string.new_routine),
                            style = MaterialTheme.typography.labelLarge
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
                when (routinesState) {
                    is UiState.Loading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Opening your sketchbook…",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is UiState.Error -> {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 520.dp)
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = routinesState.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    }

                    is UiState.Success -> {
                        LazyColumn(
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 104.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            item(key = "growing_tree_hero") {
                                GrowingTreeHeroCard(
                                    treeState = treeState,
                                    onClick = { showTreeGardenSheet = true }
                                )
                            }

                            item(key = "section_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Daily Routines",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = "${routineList.size} saved",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (routineList.isEmpty()) {
                                item(key = "empty_routines") {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pencilBorder(
                                                color = MaterialTheme.colorScheme.outline,
                                                cornerRadius = 26.dp,
                                                dashed = true
                                            ),
                                        shape = RoundedCornerShape(26.dp),
                                        color = MaterialTheme.colorScheme.surface
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(28.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Park,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Text(
                                                text = "Plant your first routine!",
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = "Tap New Routine below to build steps with fun icons and chimes.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(routineList, key = { it.id.ifBlank { it.title } }) { routine ->
                                    RoutineCard(
                                        routine = routine,
                                        onStart = {
                                            if (!routine.targetTimeEnabled) {
                                                onStartRoutine(routine, null)
                                            } else {
                                                val scheduled = todayTargetEpochMillis(
                                                    routine.targetHour,
                                                    routine.targetMinute
                                                )
                                                val diffMs = scheduled - System.currentTimeMillis()
                                                // If within 3 hours before scheduled goal, launch directly;
                                                // otherwise let parent pick today's target or start fresh for now
                                                if (diffMs in 60_000L..(3 * 3600_000L)) {
                                                    onStartRoutine(routine, scheduled)
                                                } else {
                                                    routinePendingStart = routine
                                                }
                                            }
                                        },
                                        onEdit = { onEditRoutine(routine) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTreeGardenSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTreeGardenSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            TreeGardenProgressSheet(
                treeState = treeState,
                routines = routineList,
                onDismiss = { showTreeGardenSheet = false }
            )
        }
    }

    val pending = routinePendingStart
    if (pending != null) {
        ModalBottomSheet(
            onDismissRequest = { routinePendingStart = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            StartDeadlinePromptSheet(
                routine = pending,
                onStartWithDeadline = { deadlineMillis ->
                    routinePendingStart = null
                    onStartRoutine(pending, deadlineMillis)
                }
            )
        }
    }

    if (showSyncBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSyncBackupSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val dateStamp = remember {
                SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            }
            SyncAndBackupSheetContent(
                isCloudMode = isCloudMode,
                userEmail = userEmail,
                onExportBackupClick = {
                    exportDocumentLauncher.launch("rootines_backup_$dateStamp.json")
                },
                onRestoreBackupClick = {
                    importDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onSignedInFromLocal = onSignedInFromLocal,
                onSignOut = onSignOut,
                onDismiss = { showSyncBackupSheet = false }
            )
        }
    }
}

@Composable
private fun GrowingTreeHeroCard(
    treeState: TreeGrowthState,
    onClick: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = treeState.progressToNextStage,
        animationSpec = tween(600),
        label = "tree_stage_progress"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onClick)
            .pencilBorder(
                color = sketch.vineGreen,
                cornerRadius = 28.dp,
                strokeWidth = 2.5.dp
            )
            .testTag("growing_tree_hero_card"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Framed colored-pencil growing tree illustration with live twinkling canopy stars
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFFBF6E9))
                    .pencilBorder(
                        color = sketch.barkBrown.copy(alpha = 0.45f),
                        cornerRadius = 22.dp,
                        strokeWidth = 2.dp
                    )
            ) {
                Image(
                    painter = painterResource(id = treeState.stage.illustrationRes),
                    contentDescription = "Growing tree illustration at stage ${treeState.stage.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                TreeCanopyStarOverlay(
                    starCount = treeState.totalOnTimeCompletions,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = sketch.starStroke,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    id = R.string.on_time_count_format,
                                    treeState.totalOnTimeCompletions
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                Text(
                    text = treeState.stage.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = if (treeState.stage.nextMilestone != null) {
                        "${treeState.remainingToNextStage} more on-time finish${if (treeState.remainingToNextStage == 1) "" else "es"} to grow!"
                    } else {
                        treeState.stage.subtitle
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // Colored-pencil growth bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceAtLeast(0.06f))
                            .height(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(sketch.vineGreen)
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: Routine,
    onStart: () -> Unit,
    onEdit: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val palette = RoutinePalettes.fromKey(routine.themeKey)
    val cardBg = if (sketch.isDark) palette.surfaceDark else palette.surfaceLight

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pencilBorder(
                color = palette.stroke,
                cornerRadius = 28.dp,
                strokeWidth = 2.5.dp
            )
            .testTag("routine_card_${routine.id}"),
        shape = RoundedCornerShape(28.dp),
        color = cardBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = routine.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        InfoPill(
                            icon = Icons.Rounded.Timer,
                            text = TreeGrowthEngine.formatDurationHuman(routine.totalDurationSeconds),
                            tint = palette.stroke
                        )
                        if (routine.targetTimeEnabled) {
                            InfoPill(
                                icon = Icons.Rounded.Schedule,
                                text = "By ${routine.formattedTargetTime()}",
                                tint = palette.stroke
                            )
                        }
                        if (routine.flexibleSegmentCount > 0) {
                            InfoPill(
                                icon = Icons.Rounded.AutoStories,
                                text = "${routine.flexibleSegmentCount} flex",
                                tint = PencilBox.Lavender.stroke
                            )
                        }
                    }
                }

                // On-time stars badge
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = "On-time completions",
                            tint = sketch.starGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${routine.onTimeCompletions}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Colorful Material icon preview trail
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                routine.segments.forEach { seg ->
                    val swatch = PencilBox.fromKey(seg.colorKey)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(swatch.fill.copy(alpha = 0.22f))
                            .pencilBorder(
                                color = swatch.stroke,
                                cornerRadius = 20.dp,
                                strokeWidth = 1.6.dp,
                                dashed = seg.flexible
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = MaterialIconCatalog.iconFor(seg.iconKey),
                            contentDescription = seg.title,
                            tint = swatch.stroke,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            // Action row: giant Start button + Edit button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("start_routine_${routine.id}"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color(0xFFFFFDF7)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.start_routine),
                        style = MaterialTheme.typography.titleLarge
                    )
                }

                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("edit_routine_${routine.id}"),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(id = R.string.edit_routine),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.edit_routine),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TreeGardenProgressSheet(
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

        // Growth stages tracker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TreeStage.entries.forEach { stage ->
                val unlocked = treeState.totalOnTimeCompletions >= stage.minOnTimeCompletions
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (unlocked) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    }
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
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
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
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

        Button(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text("Keep Growing!", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun StartDeadlinePromptSheet(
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

        Button(
            onClick = { onStartWithDeadline(exactFitMillis) },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("start_goal_exact_fit"),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(
                text = "Finish by ${timeFormatter.format(Date(exactFitMillis))} (On-Time Goal)",
                style = MaterialTheme.typography.labelLarge
            )
        }

        if (hasFlexible) {
            OutlinedButton(
                onClick = { onStartWithDeadline(lateTrimMillis) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("start_goal_running_late"),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text(
                    text = "Running 5m Late (Goal ${timeFormatter.format(Date(lateTrimMillis))})",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        OutlinedButton(
            onClick = { onStartWithDeadline(null) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("start_no_deadline"),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(
                text = "Run Without Clock Goal",
                style = MaterialTheme.typography.labelLarge
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

private fun todayTargetEpochMillis(hour: Int, minute: Int): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, hour)
    cal.set(Calendar.MINUTE, minute)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
