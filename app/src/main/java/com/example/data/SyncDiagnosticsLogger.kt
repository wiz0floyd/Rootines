package com.example.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class SyncLogLevel(val code: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERROR");

    companion object {
        fun fromCode(code: String?): SyncLogLevel =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: INFO
    }
}

enum class SyncLogCategory(val label: String) {
    AUTH("AUTH"),
    BOOTSTRAP("BOOTSTRAP"),
    SYNC("SYNC"),
    LISTENER("LISTENER"),
    WRITE("WRITE"),
    LIVE_TIMER("LIVE_TIMER"),
    NETWORK("NETWORK"),
    PROBE("PROBE");

    companion object {
        fun fromLabel(raw: String?): SyncLogCategory =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) } ?: SYNC
    }
}

data class SyncLogEntry(
    val timestampMillis: Long,
    val level: SyncLogLevel,
    val category: SyncLogCategory,
    val action: String,
    val message: String,
    val path: String? = null,
    val errorCode: String? = null,
    val durationMs: Long? = null,
    val sequenceId: Long = 0L
)

enum class SyncProbeStatus(val label: String) {
    PASS("PASS"),
    WARN("WARN"),
    FAIL("FAIL")
}

data class SyncProbeStep(
    val id: String,
    val title: String,
    val status: SyncProbeStatus,
    val summary: String,
    val detail: String? = null,
    val durationMs: Long = 0L
)

data class SyncCheckReport(
    val checkedAtMillis: Long,
    val overallStatus: SyncProbeStatus,
    val environment: Map<String, String>,
    val steps: List<SyncProbeStep>,
    val sdkLogcatLines: List<String> = emptyList()
) {
    val hasFailures: Boolean get() = overallStatus == SyncProbeStatus.FAIL || steps.any { it.status == SyncProbeStatus.FAIL }
    val hasWarnings: Boolean get() = overallStatus == SyncProbeStatus.WARN || steps.any { it.status == SyncProbeStatus.WARN }
    val totalDurationMs: Long get() = steps.sumOf { it.durationMs }
}

/**
 * App-private persistent ring-buffer logger for cloud sync, household bootstrap,
 * Firestore errors, and Pro Live Timer diagnostics. Survives app restarts without
 * requiring any Android storage permissions.
 */
object SyncDiagnosticsLogger {

    private const val TAG = "SyncDiagnostics"
    private const val LOG_FILE_NAME = "rootines_sync_diagnostics.jsonl"
    private const val MAX_ENTRIES = 300

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val initialized = AtomicBoolean(false)
    private val nextSequenceId = AtomicLong(1L)

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var flushScheduled: Boolean = false

    private val ringBuffer = ArrayDeque<SyncLogEntry>(MAX_ENTRIES + 16)

    private val _entries = MutableStateFlow<List<SyncLogEntry>>(emptyList())
    val entries: StateFlow<List<SyncLogEntry>> = _entries.asStateFlow()

    private val _latestReport = MutableStateFlow<SyncCheckReport?>(null)
    val latestReport: StateFlow<SyncCheckReport?> = _latestReport.asStateFlow()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        val targetFile = File(appCtx.filesDir, LOG_FILE_NAME)
        logFile = targetFile
        if (!initialized.compareAndSet(false, true)) return

        ioScope.launch {
            val loaded = readEntriesFromDisk(targetFile)
            synchronized(lock) {
                if (loaded.isNotEmpty()) {
                    val combined = ArrayList<SyncLogEntry>(loaded.size + ringBuffer.size)
                    combined.addAll(loaded)
                    combined.addAll(ringBuffer)
                    ringBuffer.clear()
                    val trimmed = if (combined.size > MAX_ENTRIES) {
                        combined.takeLast(MAX_ENTRIES)
                    } else {
                        combined
                    }
                    trimmed.forEach { ringBuffer.addLast(it) }
                    _entries.value = ringBuffer.toList()
                }
            }
            info(
                category = SyncLogCategory.SYNC,
                action = "logger_init",
                message = "Sync diagnostics ready (app v${BuildConfig.VERSION_NAME}/${BuildConfig.VERSION_CODE}, loaded=${loaded.size})"
            )
        }
    }

    fun info(
        category: SyncLogCategory,
        action: String,
        message: String,
        path: String? = null,
        durationMs: Long? = null
    ) {
        record(
            SyncLogEntry(
                timestampMillis = System.currentTimeMillis(),
                level = SyncLogLevel.INFO,
                category = category,
                action = action,
                message = message,
                path = path,
                durationMs = durationMs
            )
        )
    }

    fun warn(
        category: SyncLogCategory,
        action: String,
        message: String,
        path: String? = null,
        errorCode: String? = null,
        durationMs: Long? = null
    ) {
        record(
            SyncLogEntry(
                timestampMillis = System.currentTimeMillis(),
                level = SyncLogLevel.WARN,
                category = category,
                action = action,
                message = message,
                path = path,
                errorCode = errorCode,
                durationMs = durationMs
            )
        )
    }

    fun error(
        category: SyncLogCategory,
        action: String,
        message: String,
        path: String? = null,
        errorCode: String? = null,
        durationMs: Long? = null
    ) {
        record(
            SyncLogEntry(
                timestampMillis = System.currentTimeMillis(),
                level = SyncLogLevel.ERROR,
                category = category,
                action = action,
                message = message,
                path = path,
                errorCode = errorCode,
                durationMs = durationMs
            )
        )
    }

    fun setLatestReport(report: SyncCheckReport) {
        _latestReport.value = report
    }

    fun clear() {
        val fileToClear: File?
        synchronized(lock) {
            ringBuffer.clear()
            _entries.value = emptyList()
            _latestReport.value = null
            fileToClear = logFile
        }
        if (fileToClear != null) {
            ioScope.launch {
                runCatching {
                    if (fileToClear.exists()) fileToClear.delete()
                }
            }
        }
    }

    fun maskEmail(email: String?): String {
        val raw = email?.trim().orEmpty()
        if (raw.isEmpty()) return "none"
        val atIdx = raw.indexOf('@')
        if (atIdx <= 1) return "***"
        val local = raw.substring(0, atIdx)
        val domain = raw.substring(atIdx)
        return "${local.first()}***${local.last()}$domain"
    }

    fun shortUid(uid: String?): String {
        val raw = uid?.trim().orEmpty()
        if (raw.isEmpty()) return "none"
        return if (raw.length <= 10) raw else "${raw.take(6)}…${raw.takeLast(4)}"
    }

    fun buildFormattedDump(
        context: Context? = null,
        extraEnvironment: Map<String, String> = emptyMap()
    ): String {
        val snapshotEntries: List<SyncLogEntry>
        synchronized(lock) {
            snapshotEntries = ringBuffer.toList()
        }
        val report = _latestReport.value
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val dbId = runCatching {
            context?.applicationContext?.getString(R.string.firestore_database_id)
        }.getOrNull() ?: "unknown"
        val firebaseMeta = SyncDiagnosticsProbe.readFirebaseMetadata()
        val signingInfo = SyncDiagnosticsProbe.readAppSigningInfo(context)

        return buildString {
            appendLine("=== ROOTINES SYNC DIAGNOSTIC DUMP ===")
            appendLine("Generated: ${isoFormatter.format(Date())}")
            appendLine("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Installer: ${signingInfo.installer}")
            appendLine("APK SHA-1: ${signingInfo.sha1}")
            appendLine("Firebase Project: ${firebaseMeta.projectId} (gmpAppId=${firebaseMeta.applicationId}, apiKey=${firebaseMeta.maskedApiKey})")
            appendLine("Firestore DB ID: $dbId")
            extraEnvironment.forEach { (k, v) ->
                appendLine("$k: $v")
            }
            if (report != null) {
                appendLine()
                appendLine("--- LATEST SYNC CHECK (${report.overallStatus.label} at ${isoFormatter.format(Date(report.checkedAtMillis))}) ---")
                report.environment.forEach { (k, v) ->
                    appendLine("  $k: $v")
                }
                report.steps.forEach { step ->
                    appendLine("  [${step.status.label}] ${step.title} (${step.durationMs}ms): ${step.summary}")
                    if (!step.detail.isNullOrBlank()) {
                        appendLine("      detail: ${step.detail}")
                    }
                }
                if (report.sdkLogcatLines.isNotEmpty()) {
                    appendLine()
                    appendLine("--- FIRESTORE SDK LOGCAT TAIL (${report.sdkLogcatLines.size} lines) ---")
                    report.sdkLogcatLines.forEach { line ->
                        appendLine(line)
                    }
                }
            }
            appendLine()
            appendLine("--- EVENT LOG (${snapshotEntries.size} entries, oldest -> newest) ---")
            if (snapshotEntries.isEmpty()) {
                appendLine("(no events recorded yet)")
            } else {
                snapshotEntries.forEach { entry ->
                    append(isoFormatter.format(Date(entry.timestampMillis)))
                    append(" [").append(entry.level.code).append(']')
                    append(" [").append(entry.category.label).append(']')
                    append(' ').append(entry.action)
                    if (!entry.errorCode.isNullOrBlank()) {
                        append(" code=").append(entry.errorCode)
                    }
                    if (!entry.path.isNullOrBlank()) {
                        append(" path=").append(entry.path)
                    }
                    if (entry.durationMs != null) {
                        append(" (").append(entry.durationMs).append("ms)")
                    }
                    append(": ").append(entry.message)
                    appendLine()
                }
            }
            appendLine("=== END OF DUMP ===")
        }
    }

    private fun record(entry: SyncLogEntry) {
        val sanitized = entry.copy(
            sequenceId = nextSequenceId.getAndIncrement(),
            action = entry.action.take(64),
            message = entry.message.replace('\n', ' ').take(400),
            path = entry.path?.take(160),
            errorCode = entry.errorCode?.take(48)
        )
        val shouldScheduleFlush: Boolean
        synchronized(lock) {
            if (ringBuffer.size >= MAX_ENTRIES) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(sanitized)
            _entries.value = ringBuffer.toList()
            shouldScheduleFlush = logFile != null && !flushScheduled
            if (shouldScheduleFlush) {
                flushScheduled = true
            }
        }

        val logLine = "[${sanitized.category.label}] ${sanitized.action}" +
            (sanitized.errorCode?.let { " ($it)" } ?: "") +
            (sanitized.path?.let { " [$it]" } ?: "") +
            ": ${sanitized.message}"
        when (sanitized.level) {
            SyncLogLevel.INFO -> Log.i(TAG, logLine)
            SyncLogLevel.WARN -> Log.w(TAG, logLine)
            SyncLogLevel.ERROR -> Log.e(TAG, logLine)
        }

        if (shouldScheduleFlush) {
            ioScope.launch {
                flushToDisk()
            }
        }
    }

    private fun flushToDisk() {
        val target = logFile ?: run {
            synchronized(lock) { flushScheduled = false }
            return
        }
        val snapshot: List<SyncLogEntry>
        synchronized(lock) {
            snapshot = ringBuffer.toList()
            flushScheduled = false
        }
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                snapshot.forEach { entry ->
                    val obj = JSONObject().apply {
                        put("ts", entry.timestampMillis)
                        put("lvl", entry.level.code)
                        put("cat", entry.category.label)
                        put("act", entry.action)
                        put("msg", entry.message)
                        if (entry.path != null) put("path", entry.path)
                        if (entry.errorCode != null) put("code", entry.errorCode)
                        if (entry.durationMs != null) put("ms", entry.durationMs)
                    }
                    writer.write(obj.toString())
                    writer.newLine()
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed writing sync diagnostic log to disk: ${err.message}")
        }
    }

    private fun readEntriesFromDisk(file: File): List<SyncLogEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                runCatching {
                    val obj = JSONObject(line)
                    SyncLogEntry(
                        timestampMillis = obj.optLong("ts", 0L),
                        level = SyncLogLevel.fromCode(obj.optString("lvl")),
                        category = SyncLogCategory.fromLabel(obj.optString("cat")),
                        action = obj.optString("act", "event"),
                        message = obj.optString("msg", ""),
                        path = obj.optString("path").takeIf { it.isNotBlank() },
                        errorCode = obj.optString("code").takeIf { it.isNotBlank() },
                        durationMs = if (obj.has("ms")) obj.optLong("ms") else null,
                        sequenceId = nextSequenceId.getAndIncrement()
                    )
                }.getOrNull()
            }.takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }
}
