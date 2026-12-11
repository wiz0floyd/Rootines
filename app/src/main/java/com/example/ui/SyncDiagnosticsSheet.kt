package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CloudSyncStatus
import com.example.data.Household
import com.example.data.SyncCheckReport
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncDiagnosticsProbe
import com.example.data.SyncLogCategory
import com.example.data.SyncLogEntry
import com.example.data.SyncLogLevel
import com.example.data.SyncProbeStatus
import com.example.data.SyncProbeStep
import com.example.ui.theme.PencilBox
import com.example.ui.theme.PencilSwatch
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogFilter(val labelRes: Int, val tag: String) {
    ALL(R.string.sync_diag_filter_all, "diag_filter_all"),
    ERRORS(R.string.sync_diag_filter_errors, "diag_filter_errors"),
    SYNC(R.string.sync_diag_filter_sync, "diag_filter_sync"),
    LIVE_TIMER(R.string.sync_diag_filter_live_timer, "diag_filter_live_timer")
}

@Composable
fun SyncDiagnosticsSheetContent(
    isCloudMode: Boolean,
    currentUserId: String,
    userEmail: String?,
    household: Household?,
    syncStatus: CloudSyncStatus,
    liveSyncEnabled: Boolean,
    diagnosticLogs: List<SyncLogEntry>,
    syncCheckReport: SyncCheckReport?,
    isRunningSyncCheck: Boolean,
    onRunSyncCheck: () -> Unit,
    onRestartListeners: () -> Unit,
    onClearLogs: () -> Unit,
    onSaveLogFile: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedFilter by remember { mutableStateOf(LogFilter.ALL) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    val dbId = remember(context) {
        runCatching { context.getString(R.string.firestore_database_id) }.getOrDefault("unknown")
    }
    val firebaseMeta = remember { SyncDiagnosticsProbe.readFirebaseMetadata() }
    val signingInfo = remember(context) { SyncDiagnosticsProbe.readAppSigningInfo(context) }

    val extraEnvironment = remember(
        isCloudMode, currentUserId, userEmail, household, syncStatus, liveSyncEnabled
    ) {
        linkedMapOf(
            "Mode" to if (isCloudMode) "Cloud Firestore" else "On-Device Local Only",
            "User UID" to SyncDiagnosticsLogger.shortUid(currentUserId),
            "Account" to SyncDiagnosticsLogger.maskEmail(userEmail),
            "Household ID" to (household?.id?.ifBlank { "none" } ?: "none"),
            "Household Members" to (household?.memberCount?.toString() ?: "0"),
            "Sync State" to syncStatus.state.name,
            "Online" to syncStatus.isOnline.toString(),
            "From Cache" to syncStatus.isFromCache.toString(),
            "Pending Writes" to "${syncStatus.pendingWriteCount} (flag=${syncStatus.hasPendingWrites})",
            "Pro Live Sync" to if (liveSyncEnabled) "enabled" else "disabled",
            "Last Sync Error" to (syncStatus.lastError ?: "none")
        )
    }

    val filteredLogs = remember(diagnosticLogs, selectedFilter) {
        val reversed = diagnosticLogs.asReversed()
        when (selectedFilter) {
            LogFilter.ALL -> reversed
            LogFilter.ERRORS -> reversed.filter {
                it.level == SyncLogLevel.ERROR || it.level == SyncLogLevel.WARN
            }
            LogFilter.SYNC -> reversed.filter {
                it.category in setOf(
                    SyncLogCategory.SYNC,
                    SyncLogCategory.BOOTSTRAP,
                    SyncLogCategory.LISTENER,
                    SyncLogCategory.WRITE,
                    SyncLogCategory.NETWORK,
                    SyncLogCategory.PROBE
                )
            }
            LogFilter.LIVE_TIMER -> reversed.filter {
                it.category == SyncLogCategory.LIVE_TIMER
            }
        }
    }

    fun buildDumpText(): String = SyncDiagnosticsLogger.buildFormattedDump(
        context = context,
        extraEnvironment = extraEnvironment
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 680.dp)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item(key = "diag_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SketchIconBadge(
                    icon = Icons.Rounded.BugReport,
                    contentDescription = null,
                    swatch = PencilBox.Periwinkle,
                    size = 46.dp,
                    iconSize = 24.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.sync_diag_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            id = R.string.sync_diag_subtitle_format,
                            diagnosticLogs.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SketchIconButton(
                    onClick = onDismiss,
                    icon = Icons.Rounded.Close,
                    contentDescription = stringResource(id = R.string.done),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    ringColor = MaterialTheme.colorScheme.outline,
                    washColor = MaterialTheme.colorScheme.surfaceVariant,
                    buttonSize = 48.dp,
                    ringSize = 38.dp,
                    iconSize = 20.dp,
                    modifier = Modifier.testTag("close_sync_diagnostics_button")
                )
            }
        }

        // Environment Summary Card
        item(key = "diag_env") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilWashBackground(
                        paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        washColor = PencilBox.Sky.fill,
                        cornerRadius = 18.dp,
                        hatchAlpha = 0.1f
                    )
                    .pencilBorder(
                        color = PencilBox.Sky.stroke.copy(alpha = 0.65f),
                        cornerRadius = 18.dp,
                        strokeWidth = 1.6.dp
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.sync_diag_environment_header),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = PencilBox.Sky.stroke
                    )
                    EnvLine("Mode", if (isCloudMode) "Cloud (${syncStatus.state.name})" else "Local Only")
                    EnvLine("Project", firebaseMeta.projectId)
                    EnvLine("Database", dbId)
                    EnvLine("Installer", signingInfo.installer)
                    EnvLine("APK SHA-1", signingInfo.sha1)
                    EnvLine("Household", household?.id?.ifBlank { "none" } ?: "none")
                    EnvLine("UID / Account", "${SyncDiagnosticsLogger.shortUid(currentUserId)} · ${SyncDiagnosticsLogger.maskEmail(userEmail)}")
                    EnvLine(
                        "Network / Live",
                        "${if (syncStatus.isOnline) "Online" else "Offline"} · Live Sync ${if (liveSyncEnabled) "ON" else "OFF"}"
                    )
                }
            }
        }

        // Primary Sync Check Button
        item(key = "diag_run_probe") {
            SketchPrimaryButton(
                onClick = onRunSyncCheck,
                enabled = !isRunningSyncCheck,
                fillColor = PencilBox.Mint.fill,
                strokeColor = PencilBox.Mint.stroke,
                contentColor = PencilBox.Mint.onFill,
                cornerRadius = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("run_sync_check_button")
            ) {
                if (isRunningSyncCheck) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = PencilBox.Mint.onFill
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(id = R.string.sync_diag_running_check),
                        style = MaterialTheme.typography.labelLarge
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.HealthAndSafety,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(id = R.string.sync_diag_run_check),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Sync Check Report Results
        if (syncCheckReport != null) {
            item(key = "diag_probe_report") {
                SyncCheckReportCard(report = syncCheckReport)
            }
            if (syncCheckReport.sdkLogcatLines.isNotEmpty()) {
                item(key = "diag_sdk_logcat") {
                    SdkLogcatTailCard(lines = syncCheckReport.sdkLogcatLines)
                }
            }
        }

        // Export & Utility Actions
        item(key = "diag_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SketchSecondaryButton(
                        onClick = {
                            val dump = buildDumpText()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Rootines Sync Diagnostics", dump))
                            onShowMessage("Sync log dump copied to clipboard!")
                        },
                        tintColor = PencilBox.Sky.fill,
                        strokeColor = PencilBox.Sky.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("copy_sync_log_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = PencilBox.Sky.stroke, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(id = R.string.sync_diag_copy), style = MaterialTheme.typography.labelMedium)
                    }

                    SketchSecondaryButton(
                        onClick = {
                            val dump = buildDumpText()
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Rootines Sync Diagnostic Log")
                                putExtra(Intent.EXTRA_TEXT, dump)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Sync Log Dump"))
                        },
                        tintColor = PencilBox.Mint.fill,
                        strokeColor = PencilBox.Mint.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_sync_log_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = PencilBox.Mint.stroke, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(id = R.string.sync_diag_share), style = MaterialTheme.typography.labelMedium)
                    }

                    SketchSecondaryButton(
                        onClick = { onSaveLogFile(buildDumpText()) },
                        tintColor = PencilBox.Tangerine.fill,
                        strokeColor = PencilBox.Tangerine.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_sync_log_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = PencilBox.Tangerine.stroke, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(id = R.string.sync_diag_save_txt), style = MaterialTheme.typography.labelMedium)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SketchSecondaryButton(
                        onClick = onRestartListeners,
                        enabled = isCloudMode,
                        tintColor = PencilBox.Lavender.fill,
                        strokeColor = PencilBox.Lavender.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("restart_listeners_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = PencilBox.Lavender.stroke, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(id = R.string.sync_diag_restart_listeners), style = MaterialTheme.typography.labelMedium)
                    }

                    SketchSecondaryButton(
                        onClick = onClearLogs,
                        tintColor = PencilBox.Coral.fill,
                        strokeColor = PencilBox.Coral.stroke,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("clear_sync_log_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = PencilBox.Coral.stroke, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(id = R.string.sync_diag_clear), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        item(key = "diag_divider") {
            SketchDivider()
        }

        // Filter Chips
        item(key = "diag_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(id = R.string.sync_diag_events_header, filteredLogs.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LogFilter.entries.forEach { filter ->
                        val isSelected = selectedFilter == filter
                        val swatch = when (filter) {
                            LogFilter.ALL -> PencilBox.Periwinkle
                            LogFilter.ERRORS -> PencilBox.Coral
                            LogFilter.SYNC -> PencilBox.Sky
                            LogFilter.LIVE_TIMER -> PencilBox.Gold
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) swatch.fill else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .pencilBorder(
                                    color = if (isSelected) swatch.stroke else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    cornerRadius = 14.dp,
                                    strokeWidth = if (isSelected) 1.8.dp else 1.dp
                                )
                                .debouncedClickable { selectedFilter = filter }
                                .testTag(filter.tag)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(id = filter.labelRes),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) swatch.onFill else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Log Entries
        if (filteredLogs.isEmpty()) {
            item(key = "diag_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(id = R.string.sync_diag_no_events),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(
                items = filteredLogs,
                key = { entry -> entry.sequenceId }
            ) { entry ->
                SyncLogEntryRow(entry = entry, timeFormatter = timeFormatter)
            }
        }

        item(key = "diag_bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EnvLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SyncCheckReportCard(report: SyncCheckReport) {
    val summarySwatch = when {
        report.hasFailures -> PencilBox.Coral
        report.hasWarnings -> PencilBox.Tangerine
        else -> PencilBox.Mint
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = summarySwatch.fill,
                cornerRadius = 18.dp,
                hatchAlpha = 0.1f
            )
            .pencilBorder(
                color = summarySwatch.stroke,
                cornerRadius = 18.dp,
                strokeWidth = 1.8.dp
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(id = R.string.sync_diag_probe_results_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${report.totalDurationMs}ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = summarySwatch.stroke
                )
            }
            report.steps.forEach { step ->
                SyncProbeStepRow(step = step)
            }
        }
    }
}

@Composable
private fun SyncProbeStepRow(step: SyncProbeStep) {
    val swatch: PencilSwatch = when (step.status) {
        SyncProbeStatus.PASS -> PencilBox.Mint
        SyncProbeStatus.WARN -> PencilBox.Tangerine
        SyncProbeStatus.FAIL -> PencilBox.Coral
    }
    val icon = when (step.status) {
        SyncProbeStatus.PASS -> Icons.Rounded.CheckCircle
        SyncProbeStatus.WARN -> Icons.Rounded.Warning
        SyncProbeStatus.FAIL -> Icons.Rounded.Error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = step.status.name,
            tint = swatch.stroke,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = swatch.fill
                ) {
                    Text(
                        text = "${step.status.name} · ${step.durationMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        color = swatch.onFill,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = step.summary,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!step.detail.isNullOrBlank()) {
                Text(
                    text = step.detail,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    ),
                    color = if (step.status == SyncProbeStatus.FAIL) {
                        PencilBox.Coral.stroke
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun SdkLogcatTailCard(lines: List<String>) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pencilWashBackground(
                paperBase = MaterialTheme.colorScheme.surface,
                washColor = PencilBox.Periwinkle.fill,
                cornerRadius = 18.dp,
                hatchAlpha = 0.08f
            )
            .pencilBorder(
                color = PencilBox.Periwinkle.stroke,
                cornerRadius = 18.dp,
                strokeWidth = 1.6.dp
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(id = R.string.sync_diag_sdk_logcat_title, lines.size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sdk_logcat_tail_box")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    lines.takeLast(25).forEach { line ->
                        val isErrorLine = line.contains("Stream closed", ignoreCase = true) ||
                            line.contains("Status{", ignoreCase = true) ||
                            line.contains("Exception", ignoreCase = true) ||
                            line.contains("UNAVAILABLE", ignoreCase = true) ||
                            line.contains("PERMISSION_DENIED", ignoreCase = true) ||
                            line.contains("UNAUTHENTICATED", ignoreCase = true)
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            ),
                            color = if (isErrorLine) {
                                PencilBox.Coral.stroke
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncLogEntryRow(
    entry: SyncLogEntry,
    timeFormatter: SimpleDateFormat
) {
    val levelSwatch = when (entry.level) {
        SyncLogLevel.INFO -> PencilBox.Sky
        SyncLogLevel.WARN -> PencilBox.Tangerine
        SyncLogLevel.ERROR -> PencilBox.Coral
    }
    val formattedTime = remember(entry.timestampMillis) {
        timeFormatter.format(Date(entry.timestampMillis))
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .pencilBorder(
                color = if (entry.level == SyncLogLevel.ERROR) {
                    PencilBox.Coral.stroke.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                },
                cornerRadius = 12.dp,
                strokeWidth = 1.dp
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = levelSwatch.fill
                ) {
                    Text(
                        text = entry.level.name,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        color = levelSwatch.onFill,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                Text(
                    text = "${entry.category.name}/${entry.action}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (entry.durationMs != null) {
                    Text(
                        text = "${entry.durationMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = entry.message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!entry.errorCode.isNullOrBlank() || !entry.path.isNullOrBlank()) {
                val meta = buildString {
                    if (!entry.errorCode.isNullOrBlank()) append("code=${entry.errorCode}")
                    if (!entry.path.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append("path=${entry.path}")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    ),
                    color = if (entry.level == SyncLogLevel.ERROR) {
                        PencilBox.Coral.stroke
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
