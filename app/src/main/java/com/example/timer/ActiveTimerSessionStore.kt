package com.example.timer

import android.content.Context
import android.util.Log
import com.example.data.ChildProfile
import com.example.data.Routine
import com.example.data.RoutineBackupCodec
import com.example.viewmodel.SavedStepProgress
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedTimerSession(
    val childId: String = ChildProfile.DEFAULT_CHILD_ID,
    val childName: String = "Kiddo",
    val childColorKey: String = "mint",
    val routine: Routine,
    val currentSegmentIndex: Int,
    val currentSegmentActiveItemCount: Int,
    val totalMillisInSegment: Long,
    val segmentEndEpochMillis: Long,
    val pausedRemainingMillis: Long,
    val pausedOvertimeMillis: Long,
    val isRunning: Boolean,
    val isMuted: Boolean,
    val routineStartEpochMillis: Long,
    val pauseStartedEpochMillis: Long?,
    val totalPausedMillis: Long,
    val effectiveTargetEpochMillis: Long?,
    val completedSegmentIds: Set<String>,
    val skippedSegmentIds: Set<String> = emptySet(),
    val hasLiveRoutineChanges: Boolean = false,
    val savedProgressBySegmentId: Map<String, SavedStepProgress>,
    val segmentOvertimeMillisById: Map<String, Long>,
    val warningPlayedSegmentId: String?,
    val overtimeChimePlayedSegmentId: String?,
    val priorTreeOnTime: Int,
    val priorTreeTotal: Int,
    val sessionOwnerId: String,
    val isCloudMode: Boolean,
    val revision: Long = 1L,
    val runId: String = "",
    val watermarkEpochMillis: Long = 0L,
    val lastUpdatedByDeviceId: String = "",
    val lastRemoteUpdatedAtMillis: Long = 0L,
    val serverSegmentEndEpochMillis: Long = 0L,
    val serverEffectiveTargetEpochMillis: Long = 0L,
    val isServerClockAnchored: Boolean = false,
    val savedAtEpochMillis: Long
)

data class PersistedMultiTimerState(
    val focusedChildId: String?,
    val sessions: List<PersistedTimerSession>
)

data class RecalculatedTiming(
    val remainingMillis: Long,
    val overtimeMillis: Long
)

/**
 * Atomic on-device JSON persistence (v2, backward-compatible with v1) for simultaneous
 * multi-child active routine timer sessions.
 */
class ActiveTimerSessionStore(private val storageFile: File) {

    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, FILE_NAME)
    )

    @Synchronized
    fun save(session: PersistedTimerSession) {
        saveAll(focusedChildId = session.childId, sessions = listOf(session))
    }

    @Synchronized
    fun saveAll(focusedChildId: String?, sessions: List<PersistedTimerSession>) {
        if (sessions.isEmpty()) {
            clear()
            return
        }
        try {
            val json = encodeAll(focusedChildId, sessions)
            val parent = storageFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tmpFile = File(parent, "$FILE_NAME.tmp")
            tmpFile.writeText(json)
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeText(json)
                tmpFile.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed persisting active timer sessions", e)
        }
    }

    @Synchronized
    fun load(nowEpochMillis: Long = System.currentTimeMillis()): PersistedTimerSession? {
        val multi = loadAll(nowEpochMillis) ?: return null
        return multi.sessions.firstOrNull { it.childId == multi.focusedChildId }
            ?: multi.sessions.firstOrNull()
    }

    @Synchronized
    fun loadAll(nowEpochMillis: Long = System.currentTimeMillis()): PersistedMultiTimerState? {
        if (!storageFile.exists()) return null
        return try {
            val raw = storageFile.readText()
            if (raw.isBlank()) return null
            val parsed = decodeAll(raw) ?: return null
            val validSessions = parsed.sessions.filter { session ->
                val ageMs = nowEpochMillis - session.savedAtEpochMillis
                ageMs <= MAX_SESSION_AGE_MILLIS && ageMs >= -3600_000L && session.routine.segments.isNotEmpty()
            }
            if (validSessions.isEmpty()) {
                clear()
                return null
            }
            val validFocus = parsed.focusedChildId?.takeIf { fid -> validSessions.any { it.childId == fid } }
                ?: validSessions.first().childId
            PersistedMultiTimerState(focusedChildId = validFocus, sessions = validSessions)
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse persisted active timer sessions; clearing", e)
            clear()
            null
        }
    }

    @Synchronized
    fun clear() {
        try {
            if (storageFile.exists()) {
                storageFile.delete()
            }
            val tmpFile = File(storageFile.parentFile, "$FILE_NAME.tmp")
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing active timer session file", e)
        }
    }

    companion object {
        private const val TAG = "ActiveTimerStore"
        private const val FILE_NAME = "active_timer_session.json"
        private const val SCHEMA_VERSION = 2
        const val MAX_SESSION_AGE_MILLIS = 18L * 3600_000L

        fun recalculateTiming(
            session: PersistedTimerSession,
            nowEpochMillis: Long
        ): RecalculatedTiming {
            return if (session.isRunning) {
                val signedRemaining = session.segmentEndEpochMillis - nowEpochMillis
                if (signedRemaining > 0L) {
                    RecalculatedTiming(remainingMillis = signedRemaining, overtimeMillis = 0L)
                } else {
                    RecalculatedTiming(
                        remainingMillis = 0L,
                        overtimeMillis = (-signedRemaining).coerceAtLeast(1L)
                    )
                }
            } else {
                RecalculatedTiming(
                    remainingMillis = session.pausedRemainingMillis.coerceAtLeast(0L),
                    overtimeMillis = session.pausedOvertimeMillis.coerceAtLeast(0L)
                )
            }
        }

        fun encodeAll(focusedChildId: String?, sessions: List<PersistedTimerSession>): String {
            val root = JSONObject().apply {
                put("version", SCHEMA_VERSION)
                if (!focusedChildId.isNullOrBlank()) {
                    put("focusedChildId", focusedChildId)
                }
                put("sessions", JSONArray().apply {
                    sessions.forEach { put(encodeSessionObject(it)) }
                })
            }
            return root.toString()
        }

        fun encode(session: PersistedTimerSession): String = encodeSessionObject(session).toString()

        private fun encodeSessionObject(session: PersistedTimerSession): JSONObject = JSONObject().apply {
            put("version", SCHEMA_VERSION)
            put("childId", session.childId)
            put("childName", session.childName)
            put("childColorKey", session.childColorKey)
            put("routine", RoutineBackupCodec.encodeRoutineToJson(session.routine))
            put("currentSegmentIndex", session.currentSegmentIndex)
            put("currentSegmentActiveItemCount", session.currentSegmentActiveItemCount)
            put("totalMillisInSegment", session.totalMillisInSegment)
            put("segmentEndEpochMillis", session.segmentEndEpochMillis)
            put("pausedRemainingMillis", session.pausedRemainingMillis)
            put("pausedOvertimeMillis", session.pausedOvertimeMillis)
            put("isRunning", session.isRunning)
            put("isMuted", session.isMuted)
            put("routineStartEpochMillis", session.routineStartEpochMillis)
            if (session.pauseStartedEpochMillis != null) {
                put("pauseStartedEpochMillis", session.pauseStartedEpochMillis)
            }
            put("totalPausedMillis", session.totalPausedMillis)
            if (session.effectiveTargetEpochMillis != null) {
                put("effectiveTargetEpochMillis", session.effectiveTargetEpochMillis)
            }
            put("completedSegmentIds", JSONArray().apply {
                session.completedSegmentIds.forEach { put(it) }
            })
            put("skippedSegmentIds", JSONArray().apply {
                session.skippedSegmentIds.forEach { put(it) }
            })
            put("hasLiveRoutineChanges", session.hasLiveRoutineChanges)
            put("savedProgressBySegmentId", JSONObject().apply {
                session.savedProgressBySegmentId.forEach { (segId, progress) ->
                    put(segId, JSONObject().apply {
                        put("remainingMillis", progress.remainingMillis)
                        put("overtimeMillis", progress.overtimeMillis)
                        put("totalMillis", progress.totalMillis)
                        put("activeItemCount", progress.activeItemCount)
                        put("warningPlayed", progress.warningPlayed)
                        put("overtimeChimePlayed", progress.overtimeChimePlayed)
                    })
                }
            })
            put("segmentOvertimeMillisById", JSONObject().apply {
                session.segmentOvertimeMillisById.forEach { (segId, ms) ->
                    put(segId, ms)
                }
            })
            if (session.warningPlayedSegmentId != null) {
                put("warningPlayedSegmentId", session.warningPlayedSegmentId)
            }
            if (session.overtimeChimePlayedSegmentId != null) {
                put("overtimeChimePlayedSegmentId", session.overtimeChimePlayedSegmentId)
            }
            put("priorTreeOnTime", session.priorTreeOnTime)
            put("priorTreeTotal", session.priorTreeTotal)
            put("sessionOwnerId", session.sessionOwnerId)
            put("isCloudMode", session.isCloudMode)
            put("revision", session.revision)
            if (session.runId.isNotBlank()) {
                put("runId", session.runId)
            }
            put("watermarkEpochMillis", session.watermarkEpochMillis)
            if (session.lastUpdatedByDeviceId.isNotBlank()) {
                put("lastUpdatedByDeviceId", session.lastUpdatedByDeviceId)
            }
            put("lastRemoteUpdatedAtMillis", session.lastRemoteUpdatedAtMillis)
            put("serverSegmentEndEpochMillis", session.serverSegmentEndEpochMillis)
            put("serverEffectiveTargetEpochMillis", session.serverEffectiveTargetEpochMillis)
            put("isServerClockAnchored", session.isServerClockAnchored)
            put("savedAtEpochMillis", session.savedAtEpochMillis)
        }

        fun decodeAll(raw: String): PersistedMultiTimerState? {
            val root = JSONObject(raw)
            val sessionsArr = root.optJSONArray("sessions")
            return if (sessionsArr != null) {
                val list = mutableListOf<PersistedTimerSession>()
                for (i in 0 until sessionsArr.length()) {
                    val obj = sessionsArr.optJSONObject(i) ?: continue
                    decodeSessionObject(obj)?.let { list.add(it) }
                }
                if (list.isEmpty()) return null
                val focus = root.optString("focusedChildId", "").takeIf { it.isNotBlank() }
                    ?: list.first().childId
                PersistedMultiTimerState(focusedChildId = focus, sessions = list)
            } else {
                // v1 single-session fallback
                val single = decodeSessionObject(root) ?: return null
                PersistedMultiTimerState(focusedChildId = single.childId, sessions = listOf(single))
            }
        }

        fun decode(raw: String): PersistedTimerSession? =
            decodeAll(raw)?.sessions?.firstOrNull()

        private fun decodeSessionObject(root: JSONObject): PersistedTimerSession? {
            val ownerId = root.optString("sessionOwnerId", "").trim()
            if (ownerId.isEmpty()) return null
            val routineObj = root.optJSONObject("routine") ?: return null
            val routine = RoutineBackupCodec.decodeRoutineFromJson(routineObj, ownerId)
            if (routine.segments.isEmpty()) return null

            val childId = root.optString("childId", ChildProfile.DEFAULT_CHILD_ID)
                .ifBlank { ChildProfile.DEFAULT_CHILD_ID }
            val childName = root.optString("childName", "Kiddo").ifBlank { "Kiddo" }
            val childColorKey = root.optString("childColorKey", "mint").ifBlank { "mint" }

            val segIndex = root.optInt("currentSegmentIndex", 0)
                .coerceIn(0, routine.segments.lastIndex)
            val activeItemCount = root.optInt("currentSegmentActiveItemCount", 1).coerceAtLeast(1)
            val totalMillis = root.optLong("totalMillisInSegment", 60_000L).coerceAtLeast(1_000L)
            val segmentEndEpoch = root.optLong("segmentEndEpochMillis", 0L)
            val pausedRem = root.optLong("pausedRemainingMillis", 0L).coerceAtLeast(0L)
            val pausedOver = root.optLong("pausedOvertimeMillis", 0L).coerceAtLeast(0L)
            val isRunning = root.optBoolean("isRunning", false)
            val isMuted = root.optBoolean("isMuted", false)
            val routineStart = root.optLong("routineStartEpochMillis", System.currentTimeMillis())
            val pauseStarted = if (root.has("pauseStartedEpochMillis") && !root.isNull("pauseStartedEpochMillis")) {
                root.optLong("pauseStartedEpochMillis")
            } else null
            val totalPaused = root.optLong("totalPausedMillis", 0L).coerceAtLeast(0L)
            val targetEpoch = if (root.has("effectiveTargetEpochMillis") && !root.isNull("effectiveTargetEpochMillis")) {
                root.optLong("effectiveTargetEpochMillis")
            } else null

            val completedIds = mutableSetOf<String>()
            root.optJSONArray("completedSegmentIds")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "")
                    if (id.isNotBlank()) completedIds.add(id)
                }
            }

            val skippedIds = mutableSetOf<String>()
            root.optJSONArray("skippedSegmentIds")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "")
                    if (id.isNotBlank()) skippedIds.add(id)
                }
            }
            val hasLiveRoutineChanges = root.optBoolean("hasLiveRoutineChanges", false)

            val savedProgress = mutableMapOf<String, SavedStepProgress>()
            root.optJSONObject("savedProgressBySegmentId")?.let { savedObj ->
                val keys = savedObj.keys()
                while (keys.hasNext()) {
                    val segId = keys.next()
                    val pObj = savedObj.optJSONObject(segId) ?: continue
                    savedProgress[segId] = SavedStepProgress(
                        remainingMillis = pObj.optLong("remainingMillis", 0L).coerceAtLeast(0L),
                        overtimeMillis = pObj.optLong("overtimeMillis", 0L).coerceAtLeast(0L),
                        totalMillis = pObj.optLong("totalMillis", 60_000L).coerceAtLeast(1_000L),
                        activeItemCount = pObj.optInt("activeItemCount", 1).coerceAtLeast(1),
                        warningPlayed = pObj.optBoolean("warningPlayed", false),
                        overtimeChimePlayed = pObj.optBoolean("overtimeChimePlayed", false)
                    )
                }
            }

            val overtimeById = mutableMapOf<String, Long>()
            root.optJSONObject("segmentOvertimeMillisById")?.let { overObj ->
                val keys = overObj.keys()
                while (keys.hasNext()) {
                    val segId = keys.next()
                    val ms = overObj.optLong(segId, 0L)
                    if (ms > 0L) overtimeById[segId] = ms
                }
            }

            val warningPlayed = if (root.has("warningPlayedSegmentId") && !root.isNull("warningPlayedSegmentId")) {
                root.optString("warningPlayedSegmentId")
            } else null
            val overtimePlayed = if (root.has("overtimeChimePlayedSegmentId") && !root.isNull("overtimeChimePlayedSegmentId")) {
                root.optString("overtimeChimePlayedSegmentId")
            } else null

            return PersistedTimerSession(
                childId = childId,
                childName = childName,
                childColorKey = childColorKey,
                routine = routine,
                currentSegmentIndex = segIndex,
                currentSegmentActiveItemCount = activeItemCount,
                totalMillisInSegment = totalMillis,
                segmentEndEpochMillis = segmentEndEpoch,
                pausedRemainingMillis = pausedRem,
                pausedOvertimeMillis = pausedOver,
                isRunning = isRunning,
                isMuted = isMuted,
                routineStartEpochMillis = routineStart,
                pauseStartedEpochMillis = pauseStarted,
                totalPausedMillis = totalPaused,
                effectiveTargetEpochMillis = targetEpoch,
                completedSegmentIds = completedIds,
                skippedSegmentIds = skippedIds,
                hasLiveRoutineChanges = hasLiveRoutineChanges,
                savedProgressBySegmentId = savedProgress,
                segmentOvertimeMillisById = overtimeById,
                warningPlayedSegmentId = warningPlayed,
                overtimeChimePlayedSegmentId = overtimePlayed,
                priorTreeOnTime = root.optInt("priorTreeOnTime", 0).coerceAtLeast(0),
                priorTreeTotal = root.optInt("priorTreeTotal", 0).coerceAtLeast(0),
                sessionOwnerId = ownerId,
                isCloudMode = root.optBoolean("isCloudMode", false),
                revision = root.optLong("revision", 1L).coerceAtLeast(1L),
                runId = root.optString("runId", "").trim().take(64),
                watermarkEpochMillis = root.optLong("watermarkEpochMillis", 0L).coerceAtLeast(0L),
                lastUpdatedByDeviceId = root.optString("lastUpdatedByDeviceId", "").trim().take(64),
                lastRemoteUpdatedAtMillis = root.optLong("lastRemoteUpdatedAtMillis", 0L).coerceAtLeast(0L),
                serverSegmentEndEpochMillis = root.optLong("serverSegmentEndEpochMillis", 0L).coerceAtLeast(0L),
                serverEffectiveTargetEpochMillis = root.optLong("serverEffectiveTargetEpochMillis", 0L).coerceAtLeast(0L),
                isServerClockAnchored = root.optBoolean("isServerClockAnchored", false),
                savedAtEpochMillis = root.optLong("savedAtEpochMillis", System.currentTimeMillis())
            )
        }
    }
}
