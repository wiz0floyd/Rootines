package com.example.timer

import android.content.Context
import android.util.Log
import com.example.data.Routine
import com.example.data.RoutineBackupCodec
import com.example.viewmodel.SavedStepProgress
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedTimerSession(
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
    val savedProgressBySegmentId: Map<String, SavedStepProgress>,
    val segmentOvertimeMillisById: Map<String, Long>,
    val warningPlayedSegmentId: String?,
    val overtimeChimePlayedSegmentId: String?,
    val priorTreeOnTime: Int,
    val priorTreeTotal: Int,
    val sessionOwnerId: String,
    val isCloudMode: Boolean,
    val savedAtEpochMillis: Long
)

data class RecalculatedTiming(
    val remainingMillis: Long,
    val overtimeMillis: Long
)

/**
 * Atomic on-device JSON persistence for an active routine timer session.
 * Uses wall-clock epoch timestamps so active routines keep counting across phone restarts
 * and process kills.
 */
class ActiveTimerSessionStore(private val storageFile: File) {

    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, FILE_NAME)
    )

    @Synchronized
    fun save(session: PersistedTimerSession) {
        try {
            val json = encode(session)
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
            Log.e(TAG, "Failed persisting active timer session", e)
        }
    }

    @Synchronized
    fun load(nowEpochMillis: Long = System.currentTimeMillis()): PersistedTimerSession? {
        if (!storageFile.exists()) return null
        return try {
            val raw = storageFile.readText()
            if (raw.isBlank()) return null
            val parsed = decode(raw) ?: return null
            val ageMs = nowEpochMillis - parsed.savedAtEpochMillis
            if (ageMs > MAX_SESSION_AGE_MILLIS || ageMs < -3600_000L) {
                clear()
                return null
            }
            if (parsed.routine.segments.isEmpty()) {
                clear()
                return null
            }
            parsed
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse persisted active timer session; clearing", e)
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
        private const val SCHEMA_VERSION = 1
        const val MAX_SESSION_AGE_MILLIS = 18L * 3600_000L

        /**
         * Recalculates live remaining or overtime milliseconds for a restored session
         * using wall-clock epoch time. If running, time while the phone was powered off
         * is counted accurately.
         */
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

        fun encode(session: PersistedTimerSession): String {
            val root = JSONObject().apply {
                put("version", SCHEMA_VERSION)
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
                put("savedAtEpochMillis", session.savedAtEpochMillis)
            }
            return root.toString()
        }

        fun decode(raw: String): PersistedTimerSession? {
            val root = JSONObject(raw)
            val ownerId = root.optString("sessionOwnerId", "").trim()
            if (ownerId.isEmpty()) return null
            val routineObj = root.optJSONObject("routine") ?: return null
            val routine = RoutineBackupCodec.decodeRoutineFromJson(routineObj, ownerId)
            if (routine.segments.isEmpty()) return null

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
            } else {
                null
            }
            val totalPaused = root.optLong("totalPausedMillis", 0L).coerceAtLeast(0L)
            val targetEpoch = if (root.has("effectiveTargetEpochMillis") && !root.isNull("effectiveTargetEpochMillis")) {
                root.optLong("effectiveTargetEpochMillis")
            } else {
                null
            }

            val completedIds = mutableSetOf<String>()
            val completedArr = root.optJSONArray("completedSegmentIds")
            if (completedArr != null) {
                for (i in 0 until completedArr.length()) {
                    val id = completedArr.optString(i, "")
                    if (id.isNotBlank()) completedIds.add(id)
                }
            }

            val savedProgress = mutableMapOf<String, SavedStepProgress>()
            val savedObj = root.optJSONObject("savedProgressBySegmentId")
            if (savedObj != null) {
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
            val overObj = root.optJSONObject("segmentOvertimeMillisById")
            if (overObj != null) {
                val keys = overObj.keys()
                while (keys.hasNext()) {
                    val segId = keys.next()
                    val ms = overObj.optLong(segId, 0L)
                    if (ms > 0L) overtimeById[segId] = ms
                }
            }

            val warningPlayed = if (root.has("warningPlayedSegmentId") && !root.isNull("warningPlayedSegmentId")) {
                root.optString("warningPlayedSegmentId")
            } else {
                null
            }
            val overtimePlayed = if (root.has("overtimeChimePlayedSegmentId") && !root.isNull("overtimeChimePlayedSegmentId")) {
                root.optString("overtimeChimePlayedSegmentId")
            } else {
                null
            }

            return PersistedTimerSession(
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
                savedProgressBySegmentId = savedProgress,
                segmentOvertimeMillisById = overtimeById,
                warningPlayedSegmentId = warningPlayed,
                overtimeChimePlayedSegmentId = overtimePlayed,
                priorTreeOnTime = root.optInt("priorTreeOnTime", 0).coerceAtLeast(0),
                priorTreeTotal = root.optInt("priorTreeTotal", 0).coerceAtLeast(0),
                sessionOwnerId = ownerId,
                isCloudMode = root.optBoolean("isCloudMode", false),
                savedAtEpochMillis = root.optLong("savedAtEpochMillis", System.currentTimeMillis())
            )
        }
    }
}
