package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class CloudSyncStatus(
    val hasPendingWrites: Boolean = false,
    val lastError: String? = null
)

interface RoutineStore {
    fun observeRoutines(userId: String): Flow<List<Routine>>
    fun observeSyncStatus(): Flow<CloudSyncStatus> = flowOf(CloudSyncStatus())
    fun clearSyncError() {}
    suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit>
    suspend fun createRoutine(userId: String, routine: Routine): Result<String>
    suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit>
    suspend fun updateRoutineOrder(userId: String, orderedRoutines: List<Routine>): Result<Unit>
    suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean
    ): Result<Unit>
    suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit>
    suspend fun exportBackupJson(userId: String): Result<String>
    suspend fun importBackupJson(userId: String, json: String): Result<Int>
}

/**
 * Versioned JSON serializer/deserializer for local on-device storage and manual file backup/restore.
 * Uses Android's built-in org.json to avoid reflection or external library dependencies.
 */
object RoutineBackupCodec {
    private const val BACKUP_VERSION = 1
    private val ALLOWED_THEMES = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")

    fun encode(routines: List<Routine>): String {
        val root = JSONObject().apply {
            put("app", "Rootines")
            put("version", BACKUP_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())
            put("routines", JSONArray().apply {
                routines.forEach { routine ->
                    put(encodeRoutine(routine))
                }
            })
        }
        return root.toString(2)
    }

    fun decode(jsonString: String, targetUserId: String): List<Routine> {
        val trimmed = jsonString.trim()
        require(trimmed.isNotEmpty()) { "Backup file is empty." }

        val root = JSONObject(trimmed)
        val routinesArray = root.optJSONArray("routines")
            ?: throw IllegalArgumentException("Backup file is missing routines list.")

        val decoded = mutableListOf<Routine>()
        for (i in 0 until routinesArray.length()) {
            val obj = routinesArray.optJSONObject(i) ?: continue
            val routine = decodeRoutine(obj, targetUserId, fallbackOrder = i)
            if (routine.title.isNotBlank() && routine.segments.isNotEmpty()) {
                decoded.add(routine)
            }
        }
        require(decoded.isNotEmpty()) { "No valid routines were found in the backup file." }
        return decoded
    }

    private fun encodeRoutine(routine: Routine): JSONObject = JSONObject().apply {
        put("id", routine.id.ifBlank { "local_${UUID.randomUUID().toString().replace("-", "").take(12)}" })
        put("title", routine.title.trim().take(60))
        put("themeKey", sanitizeTheme(routine.themeKey))
        put("targetTimeEnabled", routine.targetTimeEnabled)
        put("targetHour", routine.targetHour.coerceIn(0, 23))
        put("targetMinute", routine.targetMinute.coerceIn(0, 59))
        put("sortOrder", routine.sortOrder.coerceIn(0, 1000))
        put("onTimeCompletions", routine.onTimeCompletions.coerceAtLeast(0))
        put("totalCompletions", routine.totalCompletions.coerceAtLeast(routine.onTimeCompletions.coerceAtLeast(0)))
        put("lastCompletedOnTime", routine.lastCompletedOnTime)
        put("segments", JSONArray().apply {
            routine.segments.take(25).forEach { seg ->
                put(encodeSegment(seg))
            }
        })
    }

    private fun encodeSegment(segment: RoutineSegment): JSONObject = JSONObject().apply {
        put("segmentId", segment.segmentId.ifBlank { "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}" })
        put("title", segment.title.trim().take(40))
        put("iconKey", segment.iconKey.ifBlank { "star" }.take(40))
        put("durationSeconds", segment.durationSeconds.coerceIn(30, 3600))
        put("colorKey", segment.colorKey.ifBlank { "mint" }.take(30))
        put("flexible", segment.flexible)
        put("soundCue", segment.soundCue.ifBlank { "chime" }.take(30))
    }

    private fun decodeRoutine(obj: JSONObject, targetUserId: String, fallbackOrder: Int): Routine {
        val rawId = obj.optString("id", "").trim()
        val id = if (rawId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
            rawId
        } else {
            "routine_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        }

        val title = obj.optString("title", "").trim().take(60)
        val themeKey = sanitizeTheme(obj.optString("themeKey", "meadow"))
        val targetTimeEnabled = obj.optBoolean("targetTimeEnabled", false)
        val targetHour = obj.optInt("targetHour", 8).coerceIn(0, 23)
        val targetMinute = obj.optInt("targetMinute", 0).coerceIn(0, 59)
        val sortOrder = obj.optInt("sortOrder", fallbackOrder).coerceIn(0, 1000)
        val onTime = obj.optInt("onTimeCompletions", 0).coerceIn(0, 100000)
        val total = obj.optInt("totalCompletions", onTime).coerceIn(onTime, 100000)
        val lastOnTime = obj.optBoolean("lastCompletedOnTime", false)

        val segArray = obj.optJSONArray("segments") ?: JSONArray()
        val segments = mutableListOf<RoutineSegment>()
        val maxSegments = minOf(segArray.length(), 25)
        for (j in 0 until maxSegments) {
            val sObj = segArray.optJSONObject(j) ?: continue
            val segTitle = sObj.optString("title", "").trim().take(40).ifBlank { "Step ${j + 1}" }
            val segId = sObj.optString("segmentId", "").trim().take(64)
                .ifBlank { "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
            segments.add(
                RoutineSegment(
                    segmentId = segId,
                    title = segTitle,
                    iconKey = sObj.optString("iconKey", "star").ifBlank { "star" }.take(40),
                    durationSeconds = sObj.optInt("durationSeconds", 180).coerceIn(30, 3600),
                    colorKey = sObj.optString("colorKey", "mint").ifBlank { "mint" }.take(30),
                    flexible = sObj.optBoolean("flexible", false),
                    soundCue = sObj.optString("soundCue", "chime").ifBlank { "chime" }.take(30)
                )
            )
        }

        return Routine(
            id = id,
            userId = targetUserId,
            title = title,
            themeKey = themeKey,
            targetTimeEnabled = targetTimeEnabled,
            targetHour = targetHour,
            targetMinute = targetMinute,
            sortOrder = sortOrder,
            onTimeCompletions = onTime,
            totalCompletions = total,
            lastCompletedOnTime = lastOnTime,
            segments = segments
        )
    }

    private fun sanitizeTheme(raw: String): String =
        if (raw in ALLOWED_THEMES) raw else "meadow"
}
