package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.ChildProfile
import com.example.data.CloudSyncState
import com.example.data.CloudSyncStatus
import com.example.data.CustomSketchIcon
import com.example.data.Household
import com.example.data.Routine
import com.example.data.SyncCheckReport
import com.example.data.SyncLogEntry
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.timer.NotificationSettings
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.MiniPencilProgressBar
import com.example.ui.theme.PencilBox
import com.example.ui.theme.RoutinePalettes
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.TreeCanopyStarOverlay
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import com.example.viewmodel.ActiveTimerUiState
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
    children: List<ChildProfile> = emptyList(),
    selectedChild: ChildProfile? = null,
    household: Household? = null,
    liveSyncEnabled: Boolean = true,
    isHouseholdBusy: Boolean = false,
    currentUserId: String,
    customIconsByKey: Map<String, CustomSketchIcon>,
    isCloudMode: Boolean,
    syncStatus: CloudSyncStatus = CloudSyncStatus(),
    isManualSyncing: Boolean = false,
    diagnosticLogs: List<SyncLogEntry> = emptyList(),
    syncCheckReport: SyncCheckReport? = null,
    isRunningSyncCheck: Boolean = false,
    activeTimerState: ActiveTimerUiState = ActiveTimerUiState(),
    activeSessions: Map<String, ActiveTimerUiState> = emptyMap(),
    userEmail: String?,
    isDarkTheme: Boolean,
    isChristmasTheme: Boolean = false,
    notificationSettings: NotificationSettings = NotificationSettings(),
    hasNotificationPermission: Boolean = true,
    canScheduleExactAlarms: Boolean = true,
    actionMessage: String?,
    onClearMessage: () -> Unit,
    onShowMessage: (String) -> Unit,
    onToggleTheme: () -> Unit,
    onToggleChristmasTheme: () -> Unit = {},
    onUpdateNotificationSettings: ((NotificationSettings) -> NotificationSettings) -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onOpenExactAlarmSettings: () -> Unit = {},
    onOpenSystemNotificationSettings: () -> Unit = {},
    onOpenDrawingSpace: () -> Unit = {},
    requireParentGate: Boolean = true,
    onOpenParentsCorner: () -> Unit = {},
    onSyncNow: () -> Unit = {},
    onRunSyncCheck: () -> Unit = {},
    onRestartSyncListeners: () -> Unit = {},
    onClearDiagnosticLogs: () -> Unit = {},
    onToggleLiveSync: (Boolean) -> Unit = {},
    onUpdateHouseholdName: (String) -> Unit = {},
    onRegenerateJoinCode: () -> Unit = {},
    onJoinHouseholdByCode: (String, () -> Unit) -> Unit = { _, _ -> },
    onLeaveHousehold: () -> Unit = {},
    onSelectChild: (String) -> Unit = {},
    onCreateChild: (name: String, avatarIconKey: String, colorKey: String) -> Unit = { _, _, _ -> },
    onUpdateChild: (ChildProfile) -> Unit = {},
    onDeleteChild: (String) -> Unit = {},
    onResumeActiveRoutine: () -> Unit = {},
    onFocusActiveChild: (String) -> Unit = { onResumeActiveRoutine() },
    onExportBackupJson: suspend () -> Result<String>,
    onImportBackupJson: (String) -> Unit,
    onExportCustomIconsJson: suspend () -> Result<String> = { Result.success("") },
    onImportCustomIconsJson: (String) -> Unit = {},
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit,
    onStartRoutine: (Routine, Long?) -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onDuplicateRoutine: (Routine) -> Unit,
    onMoveRoutine: (Int, Int) -> Unit,
    onCommitRoutineOrder: () -> Unit,
    onCreateRoutine: (Int) -> Unit,
    onCreateOneTimeTemplate: (Routine, Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val sketch = LocalSketchbookColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var showSyncBackupSheet by remember { mutableStateOf(false) }
    var showSyncDiagnosticsSheet by remember { mutableStateOf(false) }
    var showNotificationSettingsSheet by remember { mutableStateOf(false) }
    var pendingLogDumpToSave by remember { mutableStateOf<String?>(null) }
    var showTreeGardenSheet by remember { mutableStateOf(false) }
    var showParentGateSheet by remember { mutableStateOf(false) }
    var showOneTimeStarterSheet by remember { mutableStateOf(false) }
    var showAddChildSheet by remember { mutableStateOf(false) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var routinePendingStart by remember { mutableStateOf<Routine?>(null) }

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
            onShowMessage(if (writeResult.isSuccess) "Backup file saved!" else "Could not save backup file.")
        }
    }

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

    val exportCustomIconsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val jsonResult = onExportCustomIconsJson()
            if (jsonResult.isFailure) {
                onShowMessage("Could not prepare custom icons.")
                return@launch
            }
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonResult.getOrThrow().toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open destination file.")
                }
            }
            onShowMessage(if (writeResult.isSuccess) "Custom icons file saved!" else "Could not save custom icons file.")
        }
    }

    val importCustomIconsLauncher = rememberLauncherForActivityResult(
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
                onShowMessage("Could not read selected custom icons file.")
            }
        }
    }

    val exportDiagnosticLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val contentToWrite = pendingLogDumpToSave
        pendingLogDumpToSave = null
        if (uri == null || contentToWrite == null) return@rememberLauncherForActivityResult
        scope.launch {
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(contentToWrite.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open destination log file.")
                }
            }
            onShowMessage(
                if (writeResult.isSuccess) "Sync log saved!" else "Could not save sync log file."
            )
        }
    }

    LaunchedEffect(actionMessage) {
        if (!actionMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(actionMessage)
            onClearMessage()
        }
    }

    val routineList = (routinesState as? UiState.Success)?.data ?: emptyList()
    val selectedChildId = selectedChild?.id
    val childFilteredRoutines = remember(routineList, selectedChildId) {
        routineList.filter { it.isAssignedTo(selectedChildId) }
    }
    val dailyRoutines = remember(childFilteredRoutines) { childFilteredRoutines.filter { !it.oneTime } }
    val oneTimeRoutines = remember(childFilteredRoutines) { childFilteredRoutines.filter { it.oneTime } }
    val dailyRoutineKeys = remember(dailyRoutines) {
        dailyRoutines.mapIndexed { idx, r -> "routine_${r.id.ifBlank { "${idx}_${r.title}" }}" }
    }
    val runningSessions = remember(activeSessions, activeTimerState, selectedChildId) {
        val list = if (activeSessions.isNotEmpty()) {
            activeSessions.values.filter { it.routine != null && !it.isFinished }
        } else if (activeTimerState.routine != null && !activeTimerState.isFinished) {
            listOf(activeTimerState)
        } else {
            emptyList()
        }
        list.sortedWith(
            compareByDescending<ActiveTimerUiState> { it.childId == selectedChildId }
                .thenBy { it.childName.lowercase(Locale.getDefault()) }
        )
    }
    val activeChildIds = remember(runningSessions) { runningSessions.map { it.childId }.toSet() }
    val dragDropState = rememberLazyColumnDragDropState(
        listState = listState,
        keys = dailyRoutineKeys,
        onMove = onMoveRoutine,
        onDragEnd = onCommitRoutineOrder
    )

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SketchIconBadge(
                                icon = Icons.Rounded.Park,
                                contentDescription = null,
                                swatch = PencilBox.Mint,
                                size = 36.dp,
                                iconSize = 20.dp
                            )
                            Text(
                                text = stringResource(id = R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1
                            )
                        }
                    },
                    actions = {
                        val accessible = AccessibleContrast.rememberUiColors()
                        SketchIconButton(
                            onClick = onToggleChristmasTheme,
                            icon = Icons.Rounded.AcUnit,
                            contentDescription = if (isChristmasTheme) {
                                stringResource(id = R.string.christmas_mode_on)
                            } else {
                                stringResource(id = R.string.christmas_mode_off)
                            },
                            tint = if (isChristmasTheme) sketch.hollyRed else sketch.barkBrown,
                            ringColor = if (isChristmasTheme) sketch.hollyRed else sketch.barkBrown,
                            washColor = if (isChristmasTheme) sketch.hollyRed else PencilBox.Sky.fill,
                            buttonSize = 48.dp,
                            ringSize = 40.dp,
                            iconSize = 21.dp,
                            modifier = Modifier.testTag("toggle_christmas_theme_button")
                        )
                        SketchIconButton(
                            onClick = onToggleTheme,
                            icon = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (isDarkTheme) {
                                stringResource(id = R.string.daylight_mode)
                            } else {
                                stringResource(id = R.string.bedtime_dark_mode)
                            },
                            tint = if (isDarkTheme) sketch.starGold else sketch.barkBrown,
                            ringColor = if (isDarkTheme) sketch.starGold else sketch.barkBrown,
                            washColor = if (isDarkTheme) sketch.starGold else PencilBox.Gold.fill,
                            buttonSize = 48.dp,
                            ringSize = 40.dp,
                            iconSize = 21.dp,
                            modifier = Modifier.testTag("toggle_theme_button")
                        )
                        SketchIconButton(
                            onClick = { showNotificationSettingsSheet = true },
                            icon = if (notificationSettings.allNotificationsEnabled) {
                                Icons.Rounded.Notifications
                            } else {
                                Icons.Rounded.NotificationsOff
                            },
                            contentDescription = if (notificationSettings.allNotificationsEnabled) {
                                stringResource(id = R.string.notification_settings_cd)
                            } else {
                                "${stringResource(id = R.string.notification_settings_cd)} (muted)"
                            },
                            tint = if (notificationSettings.allNotificationsEnabled) {
                                accessible.accentIcon
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            ringColor = if (notificationSettings.allNotificationsEnabled) {
                                accessible.cardBorder
                            } else {
                                accessible.unselectedChipBorder
                            },
                            washColor = PencilBox.Lavender.fill,
                            buttonSize = 48.dp,
                            ringSize = 40.dp,
                            iconSize = 21.dp,
                            modifier = Modifier.testTag("notification_settings_button")
                        )
                        val effectiveSyncState = if (isManualSyncing) CloudSyncState.SYNCING else syncStatus.state
                        val syncIcon = when {
                            !isCloudMode -> Icons.Rounded.SaveAlt
                            effectiveSyncState == CloudSyncState.SYNCED -> Icons.Rounded.CloudDone
                            effectiveSyncState == CloudSyncState.SYNCING -> Icons.Rounded.CloudSync
                            effectiveSyncState == CloudSyncState.WAITING_FOR_CONNECTION -> Icons.Rounded.CloudOff
                            else -> Icons.Rounded.SyncProblem
                        }
                        val syncSwatch = when {
                            !isCloudMode -> PencilBox.Sky
                            effectiveSyncState == CloudSyncState.SYNCED -> PencilBox.Mint
                            effectiveSyncState == CloudSyncState.SYNCING -> PencilBox.Sky
                            effectiveSyncState == CloudSyncState.WAITING_FOR_CONNECTION -> PencilBox.Tangerine
                            else -> PencilBox.Coral
                        }
                        val syncContentDesc = when {
                            !isCloudMode -> stringResource(id = R.string.sync_and_backup)
                            effectiveSyncState == CloudSyncState.SYNCED -> stringResource(id = R.string.sync_status_synced)
                            effectiveSyncState == CloudSyncState.SYNCING -> stringResource(id = R.string.sync_status_syncing)
                            effectiveSyncState == CloudSyncState.WAITING_FOR_CONNECTION -> stringResource(id = R.string.sync_status_waiting)
                            else -> stringResource(id = R.string.sync_status_error)
                        }
                        SketchIconButton(
                            onClick = { showSyncBackupSheet = true },
                            icon = syncIcon,
                            contentDescription = syncContentDesc,
                            tint = if (isCloudMode) syncSwatch.stroke else sketch.barkBrown,
                            ringColor = if (isCloudMode) syncSwatch.stroke else sketch.barkBrown,
                            washColor = syncSwatch.fill,
                            buttonSize = 48.dp,
                            ringSize = 40.dp,
                            iconSize = 21.dp,
                            modifier = Modifier.testTag("sync_backup_button")
                        )
                    }
                )
            },
            floatingActionButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SketchPrimaryButton(
                        onClick = { showOneTimeStarterSheet = true },
                        fillColor = PencilBox.Tangerine.fill,
                        strokeColor = PencilBox.Tangerine.stroke,
                        contentColor = PencilBox.Tangerine.onFill,
                        cornerRadius = 24.dp,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                        modifier = Modifier
                            .height(60.dp)
                            .testTag("one_time_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cookie,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.one_time_routine),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    SketchPrimaryButton(
                        onClick = { onCreateRoutine(routineList.size) },
                        fillColor = MaterialTheme.colorScheme.primary,
                        strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        cornerRadius = 24.dp,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        modifier = Modifier
                            .height(60.dp)
                            .testTag("new_routine_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.new_routine),
                            style = MaterialTheme.typography.titleMedium
                        )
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
                                text = "Growing your routines…",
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
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pencilWashBackground(
                                        paperBase = MaterialTheme.colorScheme.errorContainer,
                                        washColor = MaterialTheme.colorScheme.error,
                                        cornerRadius = 24.dp,
                                        hatchAlpha = 0.08f
                                    )
                                    .pencilBorder(
                                        color = MaterialTheme.colorScheme.error,
                                        cornerRadius = 24.dp
                                    )
                                    .padding(20.dp)
                            ) {
                                Text(
                                    text = routinesState.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    is UiState.Success -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 108.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            item(key = "child_profile_strip") {
                                ChildProfileSwitcherStrip(
                                    children = children,
                                    selectedChildId = selectedChildId,
                                    activeChildIds = activeChildIds,
                                    customIconsByKey = customIconsByKey,
                                    onSelectChild = onSelectChild,
                                    onEditChild = { child -> editingChild = child },
                                    onAddChild = { showAddChildSheet = true }
                                )
                            }

                            items(
                                items = runningSessions,
                                key = { session -> "active_session_${session.childId}" }
                            ) { session ->
                                ActiveRoutineResumeBanner(
                                    state = session,
                                    showChildBadge = children.size > 1 || session.childName != "Kiddo",
                                    customIconsByKey = customIconsByKey,
                                    onResume = { onFocusActiveChild(session.childId) }
                                )
                            }

                            item(key = "growing_tree_hero") {
                                GrowingTreeHeroCard(
                                    treeState = treeState,
                                    childName = selectedChild?.name,
                                    onClick = { showTreeGardenSheet = true }
                                )
                            }

                            item(key = "drawing_space_bar") {
                                val accessible = AccessibleContrast.rememberUiColors()
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .debouncedClickable(onClick = onOpenDrawingSpace)
                                        .pencilBorder(
                                            color = accessible.cardBorder,
                                            cornerRadius = 20.dp,
                                            strokeWidth = 1.8.dp,
                                            seed = 5.3f
                                        )
                                        .testTag("open_drawing_space_button")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Brush,
                                            contentDescription = null,
                                            tint = accessible.accentIcon,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (customIconsByKey.isNotEmpty()) {
                                                    "${stringResource(id = R.string.drawing_space_title)} (${customIconsByKey.size})"
                                                } else {
                                                    stringResource(id = R.string.drawing_space_title)
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(id = R.string.drawing_space_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }

                            item(key = "section_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    Column {
                                        Text(
                                            text = if (children.size > 1 && selectedChild != null) {
                                                "${selectedChild.name}'s Routines"
                                            } else {
                                                "Daily Routines"
                                            },
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        if (dailyRoutines.size > 1) {
                                            Text(
                                                text = "Drag handle to reorder",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${dailyRoutines.size} saved",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (dailyRoutines.isEmpty()) {
                                item(key = "empty_routines") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pencilWashBackground(
                                                paperBase = MaterialTheme.colorScheme.surface,
                                                washColor = PencilBox.Mint.fill,
                                                cornerRadius = 26.dp,
                                                hatchAlpha = 0.08f
                                            )
                                            .pencilBorder(
                                                color = MaterialTheme.colorScheme.outline,
                                                cornerRadius = 26.dp,
                                                dashed = true
                                            )
                                            .padding(28.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            SketchIconBadge(
                                                icon = Icons.Rounded.Park,
                                                contentDescription = null,
                                                swatch = PencilBox.Mint,
                                                size = 64.dp,
                                                iconSize = 36.dp
                                            )
                                            Text(
                                                text = "Plant your first routine!",
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = "Tap New Routine or One-Time below to build steps with icons and chimes.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = dailyRoutines,
                                    key = { idx, it -> "routine_${it.id.ifBlank { "${idx}_${it.title}" }}" }
                                ) { idx, routine ->
                                    val itemKey = "routine_${routine.id.ifBlank { "${idx}_${routine.title}" }}"
                                    val isDragging = dragDropState.draggingKey == itemKey
                                    val scale by animateFloatAsState(
                                        targetValue = if (isDragging) 1.025f else 1f,
                                        label = "routine_drag_scale"
                                    )
                                    val elevation by animateDpAsState(
                                        targetValue = if (isDragging) 14.dp else 0.dp,
                                        label = "routine_drag_elevation"
                                    )

                                    RoutineCard(
                                        routine = routine,
                                        children = children,
                                        selectedChildId = selectedChildId,
                                        customIconsByKey = customIconsByKey,
                                        showDragHandle = dailyRoutines.size > 1,
                                        isDragging = isDragging,
                                        modifier = Modifier
                                            .then(if (!isDragging) Modifier.animateItem() else Modifier)
                                            .zIndex(if (isDragging) 10f else 0f)
                                            .graphicsLayer {
                                                translationY = if (isDragging) dragDropState.draggingOffsetY else 0f
                                                scaleX = scale
                                                scaleY = scale
                                                shadowElevation = elevation.toPx()
                                            },
                                        dragHandleModifier = Modifier.pointerInput(itemKey) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    dragDropState.startDrag(itemKey)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val swapped = dragDropState.dragBy(dragAmount.y)
                                                    if (swapped) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                },
                                                onDragEnd = { dragDropState.endDrag() },
                                                onDragCancel = { dragDropState.endDrag() }
                                            )
                                        },
                                        onStart = {
                                            if (!routine.targetTimeEnabled) {
                                                onStartRoutine(routine, null)
                                            } else if (!routine.oneTime && !routine.isScheduledToday()) {
                                                // Off-day start skips enforcing the scheduled clock deadline (AC-DW5)
                                                onStartRoutine(routine, null)
                                            } else {
                                                val scheduled = todayTargetEpochMillis(
                                                    routine.targetHour,
                                                    routine.targetMinute
                                                )
                                                val diffMs = scheduled - System.currentTimeMillis()
                                                if (diffMs in 60_000L..(3 * 3600_000L)) {
                                                    onStartRoutine(routine, scheduled)
                                                } else {
                                                    routinePendingStart = routine
                                                }
                                            }
                                        },
                                        onDuplicate = { onDuplicateRoutine(routine) },
                                        onEdit = { onEditRoutine(routine) }
                                    )
                                }
                            }

                            if (oneTimeRoutines.isNotEmpty()) {
                                item(key = "one_time_section_header") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 4.dp, end = 4.dp, top = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Column {
                                            Text(
                                                text = stringResource(id = R.string.one_time_adventures),
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                            Text(
                                                text = "Auto-clears when finished unless kept",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "${oneTimeRoutines.size} ready",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = PencilBox.Tangerine.stroke
                                        )
                                    }
                                }

                                itemsIndexed(
                                    items = oneTimeRoutines,
                                    key = { idx, it -> "onetime_${it.id.ifBlank { "${idx}_${it.title}" }}" }
                                ) { _, routine ->
                                    RoutineCard(
                                        routine = routine,
                                        children = children,
                                        selectedChildId = selectedChildId,
                                        customIconsByKey = customIconsByKey,
                                        showDragHandle = false,
                                        isDragging = false,
                                        modifier = Modifier.animateItem(),
                                        onStart = {
                                            if (!routine.targetTimeEnabled) {
                                                onStartRoutine(routine, null)
                                            } else if (!routine.oneTime && !routine.isScheduledToday()) {
                                                // Off-day start skips enforcing the scheduled clock deadline (AC-DW5)
                                                onStartRoutine(routine, null)
                                            } else {
                                                val scheduled = todayTargetEpochMillis(
                                                    routine.targetHour,
                                                    routine.targetMinute
                                                )
                                                val diffMs = scheduled - System.currentTimeMillis()
                                                if (diffMs in 60_000L..(3 * 3600_000L)) {
                                                    onStartRoutine(routine, scheduled)
                                                } else {
                                                    routinePendingStart = routine
                                                }
                                            }
                                        },
                                        onDuplicate = { onDuplicateRoutine(routine) },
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
                routines = childFilteredRoutines,
                childName = selectedChild?.name,
                childId = selectedChildId,
                onOpenParentsCorner = {
                    showTreeGardenSheet = false
                    if (requireParentGate) {
                        showParentGateSheet = true
                    } else {
                        onOpenParentsCorner()
                    }
                },
                onDismiss = { showTreeGardenSheet = false }
            )
        }
    }

    if (showParentGateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showParentGateSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ParentGateSheetContent(
                onUnlocked = {
                    showParentGateSheet = false
                    onOpenParentsCorner()
                },
                onCancel = { showParentGateSheet = false }
            )
        }
    }

    if (showAddChildSheet || editingChild != null) {
        val targetChild = editingChild
        ModalBottomSheet(
            onDismissRequest = {
                showAddChildSheet = false
                editingChild = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ChildProfileSheetContent(
                initialChild = targetChild,
                canDelete = targetChild != null && children.size > 1,
                customIconsByKey = customIconsByKey,
                onSave = { name, avatarIconKey, colorKey ->
                    if (targetChild == null) {
                        onCreateChild(name, avatarIconKey, colorKey)
                    } else {
                        onUpdateChild(
                            targetChild.copy(
                                name = name,
                                avatarIconKey = avatarIconKey,
                                colorKey = colorKey
                            )
                        )
                    }
                    showAddChildSheet = false
                    editingChild = null
                },
                onDelete = if (targetChild != null && children.size > 1) {
                    {
                        onDeleteChild(targetChild.id)
                        showAddChildSheet = false
                        editingChild = null
                    }
                } else {
                    null
                }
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

    if (showOneTimeStarterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOneTimeStarterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            OneTimeStarterSheetContent(
                userId = currentUserId,
                customIconsByKey = customIconsByKey,
                onSelectTemplate = { template ->
                    showOneTimeStarterSheet = false
                    onCreateOneTimeTemplate(template, routineList.size)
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
                syncStatus = syncStatus,
                isManualSyncing = isManualSyncing,
                household = household,
                liveSyncEnabled = liveSyncEnabled,
                isHouseholdBusy = isHouseholdBusy,
                customIconCount = customIconsByKey.size,
                userEmail = userEmail,
                onSyncNowClick = onSyncNow,
                onToggleLiveSync = onToggleLiveSync,
                onUpdateHouseholdName = onUpdateHouseholdName,
                onRegenerateJoinCode = onRegenerateJoinCode,
                onJoinHouseholdByCode = onJoinHouseholdByCode,
                onLeaveHousehold = onLeaveHousehold,
                onShowMessage = onShowMessage,
                onOpenSyncDiagnostics = {
                    showSyncBackupSheet = false
                    showSyncDiagnosticsSheet = true
                },
                onExportBackupClick = {
                    exportDocumentLauncher.launch("rootines_backup_$dateStamp.json")
                },
                onRestoreBackupClick = {
                    importDocumentLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onExportCustomIconsClick = {
                    exportCustomIconsLauncher.launch("rootines_icons_$dateStamp.json")
                },
                onImportCustomIconsClick = {
                    importCustomIconsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onOpenDrawingSpace = onOpenDrawingSpace,
                onSignedInFromLocal = onSignedInFromLocal,
                onSignOut = onSignOut,
                onDismiss = { showSyncBackupSheet = false }
            )
        }
    }

    if (showNotificationSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNotificationSettingsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            NotificationSettingsSheetContent(
                settings = notificationSettings,
                routines = routineList,
                hasNotificationPermission = hasNotificationPermission,
                canScheduleExactAlarms = canScheduleExactAlarms,
                onUpdateSettings = onUpdateNotificationSettings,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                onOpenSystemNotificationSettings = onOpenSystemNotificationSettings
            )
        }
    }

    if (showSyncDiagnosticsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSyncDiagnosticsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val logDateStamp = remember {
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            }
            SyncDiagnosticsSheetContent(
                isCloudMode = isCloudMode,
                currentUserId = currentUserId,
                userEmail = userEmail,
                household = household,
                syncStatus = syncStatus,
                liveSyncEnabled = liveSyncEnabled,
                diagnosticLogs = diagnosticLogs,
                syncCheckReport = syncCheckReport,
                isRunningSyncCheck = isRunningSyncCheck,
                onRunSyncCheck = onRunSyncCheck,
                onRestartListeners = onRestartSyncListeners,
                onClearLogs = onClearDiagnosticLogs,
                onSaveLogFile = { dumpText ->
                    pendingLogDumpToSave = dumpText
                    exportDiagnosticLogLauncher.launch("rootines_sync_log_$logDateStamp.txt")
                },
                onShowMessage = onShowMessage,
                onDismiss = { showSyncDiagnosticsSheet = false }
            )
        }
    }
}

@Composable
private fun ChildProfileSwitcherStrip(
    children: List<ChildProfile>,
    selectedChildId: String?,
    activeChildIds: Set<String>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onSelectChild: (String) -> Unit,
    onEditChild: (ChildProfile) -> Unit,
    onAddChild: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        children.forEach { child ->
            val selected = child.id == selectedChildId
            val isRunning = child.id in activeChildIds
            val swatch = PencilBox.fromKey(child.colorKey)

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (selected) swatch.fill else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .debouncedClickable {
                        if (selected) onEditChild(child) else onSelectChild(child.id)
                    }
                    .pencilBorder(
                        color = if (selected) swatch.stroke else swatch.stroke.copy(alpha = 0.55f),
                        cornerRadius = 22.dp,
                        strokeWidth = if (selected) 2.4.dp else 1.6.dp
                    )
                    .testTag("child_pill_${child.id}")
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box {
                        SketchStepIconBadge(
                            iconKey = child.avatarIconKey,
                            customIconsByKey = customIconsByKey,
                            contentDescription = child.name,
                            swatch = swatch,
                            size = 34.dp,
                            iconSize = 18.dp
                        )
                        if (isRunning) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(PencilBox.Coral.fill)
                                    .pencilBorder(
                                        color = Color.White,
                                        cornerRadius = 6.dp,
                                        strokeWidth = 1.5.dp
                                    )
                            )
                        }
                    }
                    Text(
                        text = child.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (selected) swatch.onFill else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit ${child.name}",
                            tint = swatch.onFill.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .debouncedClickable(onClick = onAddChild)
                .pencilBorder(
                    color = MaterialTheme.colorScheme.outline,
                    cornerRadius = 22.dp,
                    strokeWidth = 1.8.dp,
                    dashed = true
                )
                .testTag("add_child_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(id = R.string.add_child_chip),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = stringResource(id = R.string.add_child_chip),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ActiveRoutineResumeBanner(
    state: ActiveTimerUiState,
    showChildBadge: Boolean = false,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onResume: () -> Unit
) {
    val routine = state.routine ?: return
    val currentSegment = state.currentSegment ?: return
    val sketch = LocalSketchbookColors.current
    val swatch = PencilBox.fromKey(currentSegment.colorKey)
    val childSwatch = PencilBox.fromKey(state.childColorKey)
    val palette = RoutinePalettes.fromKey(routine.themeKey)
    val shadowColor = if (sketch.isDark) Color(0x55080A12) else swatch.stroke.copy(alpha = 0.22f)

    val timeStatusText = when {
        state.isOvertime -> "${TreeGrowthEngine.formatOvertimeMinutesSeconds(state.overtimeSecondsInSegment)} overtime"
        !state.isRunning -> "${TreeGrowthEngine.formatDurationMinutesSeconds(state.remainingSecondsInSegment)} · Paused"
        else -> "${TreeGrowthEngine.formatDurationMinutesSeconds(state.remainingSecondsInSegment)} left"
    }

    val progress = if (state.totalMillisInSegment > 0L) {
        if (state.isOvertime) 1f
        else (1f - state.remainingMillisInSegment.toFloat() / state.totalMillisInSegment.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = swatch.fill,
                cornerRadius = 26.dp,
                shadowColor = shadowColor,
                hatchAlpha = if (sketch.isDark) 0.16f else 0.14f,
                accentStripeColor = if (state.isOvertime) PencilBox.Coral.fill else palette.accent
            )
            .clip(RoundedCornerShape(26.dp))
            .debouncedClickable(onClick = onResume)
            .pencilBorder(
                color = if (state.isOvertime) PencilBox.Coral.stroke else swatch.stroke,
                cornerRadius = 26.dp,
                strokeWidth = 2.5.dp,
                seed = 7.1f
            )
            .testTag("active_routine_resume_banner_${state.childId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SketchStepIconBadge(
                    iconKey = currentSegment.iconKey,
                    customIconsByKey = customIconsByKey,
                    contentDescription = currentSegment.title,
                    swatch = swatch,
                    size = 54.dp,
                    iconSize = 28.dp,
                    dashed = currentSegment.flexible
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (showChildBadge && state.childName.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = childSwatch.fill
                            ) {
                                Text(
                                    text = state.childName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = childSwatch.onFill,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (state.isLiveSynced) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = PencilBox.Gold.fill
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sensors,
                                        contentDescription = null,
                                        tint = PencilBox.Gold.onFill,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = stringResource(id = R.string.live_sync_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PencilBox.Gold.onFill
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(id = R.string.active_routine_in_progress).uppercase(Locale.getDefault()),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isOvertime) PencilBox.Coral.stroke else swatch.stroke
                            )
                        }
                    }
                    Text(
                        text = "${currentSegment.title} · ${routine.title}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(timeStatusText)
                            if (state.isLiveSynced && !state.lastUpdatedByName.isNullOrBlank()) {
                                append(" · ${state.lastUpdatedByName}")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isOvertime) PencilBox.Coral.stroke else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                SketchPrimaryButton(
                    onClick = onResume,
                    fillColor = if (state.isOvertime) PencilBox.Coral.fill else palette.accent,
                    strokeColor = if (state.isOvertime) PencilBox.Coral.stroke else palette.stroke,
                    contentColor = Color(0xFFFFFDF7),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("resume_active_routine_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(id = R.string.resume),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            MiniPencilProgressBar(
                progress = progress,
                fillColor = if (state.isOvertime) PencilBox.Coral.fill else swatch.fill,
                strokeColor = if (state.isOvertime) PencilBox.Coral.stroke else swatch.stroke,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun GrowingTreeHeroCard(
    treeState: TreeGrowthState,
    childName: String? = null,
    onClick: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = treeState.progressToNextStage,
        animationSpec = tween(600),
        label = "tree_stage_progress"
    )
    val shadowColor = if (sketch.isDark) Color(0x55080A12) else sketch.vineGreen.copy(alpha = 0.16f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = if (sketch.isChristmas) sketch.hollyRed else PencilBox.Mint.fill,
                cornerRadius = 28.dp,
                shadowColor = shadowColor,
                hatchAlpha = if (sketch.isDark) 0.13f else 0.11f
            )
            .clip(RoundedCornerShape(28.dp))
            .debouncedClickable(onClick = onClick)
            .pencilBorder(
                color = if (sketch.isChristmas) sketch.hollyRed else sketch.vineGreen,
                cornerRadius = 28.dp,
                strokeWidth = 2.5.dp,
                seed = 0.4f
            )
            .testTag("growing_tree_hero_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Storybook framed tree illustration with twinkling canopy stars
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFFFBF6E9))
                    .pencilBorder(
                        color = if (sketch.isChristmas) sketch.starGold else sketch.barkBrown.copy(alpha = 0.65f),
                        cornerRadius = 22.dp,
                        strokeWidth = 2.dp,
                        seed = 2.2f
                    )
            ) {
                AsyncDrawableImage(
                    resId = treeState.stage.illustrationFor(sketch.isChristmas),
                    contentDescription = "Growing tree illustration at stage ${treeState.stage.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    targetMaxSize = 180.dp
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

                if (!childName.isNullOrBlank() && childName != "Kiddo") {
                    Text(
                        text = stringResource(id = R.string.child_tree_title_format, childName),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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

                MiniPencilProgressBar(
                    progress = animatedProgress,
                    fillColor = PencilBox.Mint.fill,
                    strokeColor = sketch.vineGreen,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: Routine,
    children: List<ChildProfile> = emptyList(),
    selectedChildId: String? = null,
    customIconsByKey: Map<String, CustomSketchIcon>,
    showDragHandle: Boolean,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
    onStart: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val palette = RoutinePalettes.fromKey(routine.themeKey)
    val cardBase = if (sketch.isDark) palette.surfaceDark else palette.surfaceLight
    val shadowColor = if (sketch.isDark) {
        Color(0x55080A12)
    } else {
        palette.stroke.copy(alpha = if (isDragging) 0.28f else 0.16f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = cardBase,
                washColor = palette.accent,
                cornerRadius = 28.dp,
                shadowColor = shadowColor,
                hatchAlpha = if (sketch.isDark) 0.16f else 0.14f,
                accentStripeColor = palette.accent
            )
            .pencilBorder(
                color = if (isDragging) MaterialTheme.colorScheme.primary else palette.stroke,
                cornerRadius = 28.dp,
                strokeWidth = if (isDragging) 3.dp else 2.5.dp,
                dashed = routine.oneTime,
                seed = routine.id.hashCode().toFloat()
            )
            .testTag("routine_card_${routine.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val routineSwatch = PencilBox.fromKey(palette.defaultSegmentColorKey)
            val routineIconKey = routine.resolvedIconKey()
            val stepCountText = if (routine.segments.size == 1) {
                stringResource(id = R.string.routine_step_count_singular)
            } else {
                stringResource(id = R.string.routine_step_count_plural, routine.segments.size)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showDragHandle) {
                    Box(
                        modifier = dragHandleModifier
                            .size(44.dp)
                            .testTag("drag_routine_${routine.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = "Drag to reorder ${routine.title}",
                            tint = palette.stroke.copy(alpha = 0.72f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Hero Routine Icon Slot — equal visual weight with routine title for early readers
                SketchStepIconBadge(
                    iconKey = routineIconKey,
                    customIconsByKey = customIconsByKey,
                    contentDescription = stringResource(id = R.string.routine_icon_cd_format, routine.title),
                    swatch = routineSwatch,
                    size = 80.dp,
                    iconSize = 44.dp,
                    dashed = routine.oneTime,
                    modifier = Modifier.testTag("routine_icon_slot_${routine.id}")
                )

                Text(
                    text = routine.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // On-time stars badge
                if (!routine.oneTime) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                            .pencilBorder(
                                color = sketch.starStroke.copy(alpha = 0.65f),
                                cornerRadius = 14.dp,
                                strokeWidth = 1.5.dp
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(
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
                                text = "${routine.onTimeCountFor(selectedChildId)}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                if (routine.oneTime) {
                    InfoPill(
                        icon = Icons.Rounded.Cookie,
                        text = "One-Time",
                        tint = PencilBox.Tangerine.stroke
                    )
                }
                InfoPill(
                    icon = Icons.Rounded.Checklist,
                    text = stepCountText,
                    tint = palette.stroke
                )
                InfoPill(
                    icon = Icons.Rounded.Timer,
                    text = TreeGrowthEngine.formatDurationHuman(routine.totalDurationSeconds),
                    tint = palette.stroke
                )
                if (routine.targetTimeEnabled) {
                    val daysSuffix = if (!routine.oneTime && routine.targetDays.isNotEmpty()) {
                        " · ${routine.formattedTargetDays()}"
                    } else {
                        ""
                    }
                    InfoPill(
                        icon = if (routine.startReminderEnabled) Icons.Rounded.Notifications else Icons.Rounded.Schedule,
                        text = "By ${routine.formattedTargetTime()}$daysSuffix",
                        tint = if (sketch.isDark) palette.accent else palette.stroke
                    )
                }
                if (routine.flexibleSegmentCount > 0) {
                    InfoPill(
                        icon = Icons.Rounded.AutoStories,
                        text = "${routine.flexibleSegmentCount} flex",
                        tint = PencilBox.Lavender.stroke
                    )
                }
                if (children.size > 1) {
                    val assignedLabel = if (routine.assignedChildIds.isEmpty()) {
                        stringResource(id = R.string.all_kids_chip)
                    } else {
                        val names = children.filter { it.id in routine.assignedChildIds }.map { it.name }
                        if (names.isEmpty()) stringResource(id = R.string.all_kids_chip) else names.joinToString(" & ")
                    }
                    InfoPill(
                        icon = if (routine.assignedChildIds.isEmpty()) Icons.Rounded.Group else Icons.Rounded.Person,
                        text = assignedLabel,
                        tint = PencilBox.Mint.stroke
                    )
                }
            }

            // Action row: oversized kid-friendly Start button + Copy icon + Edit button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SketchPrimaryButton(
                    onClick = onStart,
                    fillColor = palette.accent,
                    strokeColor = palette.stroke,
                    contentColor = Color(0xFFFFFDF7),
                    cornerRadius = 22.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(66.dp)
                        .testTag("start_routine_${routine.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.start_routine),
                        style = MaterialTheme.typography.headlineSmall
                    )
                }

                SketchIconButton(
                    onClick = onDuplicate,
                    icon = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy ${routine.title}",
                    tint = palette.stroke,
                    ringColor = palette.stroke,
                    washColor = palette.accent,
                    buttonSize = 58.dp,
                    ringSize = 50.dp,
                    iconSize = 23.dp,
                    modifier = Modifier.testTag("copy_routine_${routine.id}")
                )

                SketchSecondaryButton(
                    onClick = onEdit,
                    tintColor = palette.accent,
                    strokeColor = palette.stroke,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .height(60.dp)
                        .testTag("edit_routine_${routine.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(id = R.string.edit_routine),
                        tint = palette.stroke,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.edit_routine),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoPill(
    icon: ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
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

private fun todayTargetEpochMillis(hour: Int, minute: Int): Long =
    TreeGrowthEngine.computeTargetEpochMillis(targetHour = hour, targetMinute = minute)
