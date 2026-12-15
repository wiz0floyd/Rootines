package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.data.ChildProfile
import com.example.data.CloudSyncStatus
import com.example.data.CustomSketchIcon
import com.example.data.Household
import com.example.data.Routine
import com.example.data.SyncCheckReport
import com.example.data.SyncLogEntry
import com.example.timer.NotificationSettings
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Navigation host wrapper for ROUTE_PARENTS that attaches existing admin sheets
 * (Child Profiles, Notification Settings, Sync & Backup, Sync Diagnostics) directly over
 * ParentsCornerScreen so dismissing any sheet keeps the parent right in Parents Corner.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentsCornerRouteHost(
    children: List<ChildProfile>,
    selectedChildId: String?,
    routines: List<Routine>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    household: Household?,
    liveSyncEnabled: Boolean,
    isHouseholdBusy: Boolean,
    currentUserId: String,
    isCloudMode: Boolean,
    syncStatus: CloudSyncStatus,
    isManualSyncing: Boolean,
    diagnosticLogs: List<SyncLogEntry>,
    syncCheckReport: SyncCheckReport?,
    isRunningSyncCheck: Boolean,
    userEmail: String?,
    notificationSettings: NotificationSettings,
    hasNotificationPermission: Boolean,
    canScheduleExactAlarms: Boolean,
    requireParentGate: Boolean,
    actionMessage: String?,
    onClearMessage: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    onSaveStarAdjustment: (childId: String, newOnTime: Int, newTotal: Int, reasonKey: String) -> Unit,
    onToggleRequireParentGate: (Boolean) -> Unit,
    onCreateChild: (name: String, avatarIconKey: String, colorKey: String) -> Unit,
    onUpdateChild: (ChildProfile) -> Unit,
    onDeleteChild: (String) -> Unit,
    onUpdateNotificationSettings: ((NotificationSettings) -> NotificationSettings) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenSystemNotificationSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onRunSyncCheck: () -> Unit,
    onRestartSyncListeners: () -> Unit,
    onClearDiagnosticLogs: () -> Unit,
    onToggleLiveSync: (Boolean) -> Unit,
    onUpdateHouseholdName: (String) -> Unit,
    onRegenerateJoinCode: () -> Unit,
    onJoinHouseholdByCode: (String, () -> Unit) -> Unit,
    onLeaveHousehold: () -> Unit,
    onExportBackupJson: suspend () -> Result<String>,
    onImportBackupJson: (String) -> Unit,
    onExportCustomIconsJson: suspend () -> Result<String>,
    onImportCustomIconsJson: (String) -> Unit,
    onOpenDrawingSpace: () -> Unit,
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showChildProfilesListSheet by remember { mutableStateOf(false) }
    var showAddChildSheet by remember { mutableStateOf(false) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var showNotificationSettingsSheet by remember { mutableStateOf(false) }
    var showSyncBackupSheet by remember { mutableStateOf(false) }
    var showSyncDiagnosticsSheet by remember { mutableStateOf(false) }
    var pendingLogDumpToSave by remember { mutableStateOf<String?>(null) }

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
            onShowMessage(if (writeResult.isSuccess) "Sync log saved!" else "Could not save sync log file.")
        }
    }

    ParentsCornerScreen(
        children = children,
        initialChildId = selectedChildId,
        customIconsByKey = customIconsByKey,
        requireParentGate = requireParentGate,
        actionMessage = actionMessage,
        onClearMessage = onClearMessage,
        onBack = onBack,
        onSaveStarAdjustment = onSaveStarAdjustment,
        onToggleRequireParentGate = onToggleRequireParentGate,
        onOpenChildProfiles = { showChildProfilesListSheet = true },
        onOpenNotificationSettings = { showNotificationSettingsSheet = true },
        onOpenSyncAndBackup = { showSyncBackupSheet = true },
        onOpenSyncDiagnostics = { showSyncDiagnosticsSheet = true }
    )

    if (showChildProfilesListSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChildProfilesListSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ChildProfilesManagerSheetContent(
                children = children,
                customIconsByKey = customIconsByKey,
                onEditChild = { child ->
                    showChildProfilesListSheet = false
                    editingChild = child
                },
                onAddChild = {
                    showChildProfilesListSheet = false
                    showAddChildSheet = true
                }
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

    if (showNotificationSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNotificationSettingsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            NotificationSettingsSheetContent(
                settings = notificationSettings,
                routines = routines,
                hasNotificationPermission = hasNotificationPermission,
                canScheduleExactAlarms = canScheduleExactAlarms,
                onUpdateSettings = onUpdateNotificationSettings,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                onOpenSystemNotificationSettings = onOpenSystemNotificationSettings
            )
        }
    }

    if (showSyncBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSyncBackupSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val dateStamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }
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

    if (showSyncDiagnosticsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSyncDiagnosticsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val logDateStamp = remember { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) }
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
private fun ChildProfilesManagerSheetContent(
    children: List<ChildProfile>,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onEditChild: (ChildProfile) -> Unit,
    onAddChild: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Child Profiles",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = "Tap any child to edit their name, avatar, or pencil color.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        children.forEach { child ->
            val swatch = PencilBox.fromKey(child.colorKey)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .debouncedClickable(role = Role.Button) { onEditChild(child) }
                    .pencilBorder(
                        color = accessible.cardBorder,
                        cornerRadius = 18.dp,
                        strokeWidth = 1.6.dp
                    )
                    .testTag("parents_manage_child_${child.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SketchStepIconBadge(
                        iconKey = child.avatarIconKey,
                        customIconsByKey = customIconsByKey,
                        contentDescription = child.name,
                        swatch = swatch,
                        size = 44.dp,
                        iconSize = 22.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = child.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${child.onTimeCompletions} ★ earned · ${child.totalCompletions} runs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit ${child.name}",
                        tint = accessible.accentIcon,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        SketchPrimaryButton(
            onClick = onAddChild,
            fillColor = accessible.primaryActionFill,
            strokeColor = accessible.selectedChipBorder,
            contentColor = accessible.onPrimaryAction,
            cornerRadius = 20.dp,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                .testTag("parents_add_child_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add Child", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
