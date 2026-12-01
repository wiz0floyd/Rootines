package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class CloudSyncState {
    SYNCED,
    SYNCING,
    WAITING_FOR_CONNECTION,
    ERROR
}

data class CloudSyncStatus(
    val state: CloudSyncState = CloudSyncState.SYNCED,
    val hasPendingWrites: Boolean = false,
    val isFromCache: Boolean = false,
    val isOnline: Boolean = true,
    val pendingWriteCount: Int = 0,
    val lastSyncedAtMillis: Long? = null,
    val lastError: String? = null,
    val snackbarError: String? = null
)

data class RoutineBackupBundle(
    val routines: List<Routine>,
    val customIcons: List<CustomSketchIcon> = emptyList()
)

interface RoutineStore {
    fun observeRoutines(userId: String): Flow<List<Routine>>
    fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = flowOf(emptyList())
    fun observeSyncStatus(): Flow<CloudSyncStatus> = flowOf(CloudSyncStatus())
    fun clearSyncError() {}
    fun clearSnackbarError() {}
    suspend fun syncNow(userId: String): Result<Unit> = Result.success(Unit)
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
    suspend fun saveCustomIcon(userId: String, icon: CustomSketchIcon): Result<CustomSketchIcon>
    suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit>
    suspend fun exportBackupJson(userId: String): Result<String>
    suspend fun importBackupJson(userId: String, json: String): Result<Int>
    suspend fun exportCustomIconsJson(userId: String): Result<String> = Result.success(RoutineBackupCodec.encodeCustomIconsOnly(emptyList()))
    suspend fun importCustomIconsJson(userId: String, json: String): Result<Int> = Result.success(0)
}

/**
 * Versioned JSON serializer/deserializer for local on-device storage and manual file backup/restore.
 * Uses Android's built-in org.json to avoid reflection or external library dependencies.
 */
object RoutineBackupCodec {
    private const val BACKUP_VERSION = 2
    private val ALLOWED_THEMES = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")

    fun encode(
        routines: List<Routine>,
        customIcons: List<CustomSketchIcon> = emptyList()
    ): String {
        val root = JSONObject().apply {
            put("app", "Rootines")
            put("version", BACKUP_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())
            put("routines", JSONArray().apply {
                routines.forEach { routine ->
                    put(encodeRoutine(routine))
                }
            })
            if (customIcons.isNotEmpty()) {
                put("customIcons", JSONArray().apply {
                    customIcons.forEach { icon ->
                        put(encodeCustomIcon(icon))
                    }
                })
            }
        }
        return root.toString(2)
    }

    fun encodeCustomIconsOnly(customIcons: List<CustomSketchIcon>): String {
        val root = JSONObject().apply {
            put("app", "Rootines")
            put("type", "custom_icons")
            put("version", BACKUP_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())
            put("customIcons", JSONArray().apply {
                customIcons.forEach { icon ->
                    put(encodeCustomIcon(icon))
                }
            })
        }
        return root.toString(2)
    }

    fun decodeCustomIconsOnly(jsonString: String, targetUserId: String): List<CustomSketchIcon> {
        val trimmed = jsonString.trim()
        require(trimmed.isNotEmpty()) { "Icon file is empty." }

        val decodedIcons = mutableListOf<CustomSketchIcon>()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            val maxIcons = minOf(arr.length(), 100)
            for (i in 0 until maxIcons) {
                val obj = arr.optJSONObject(i) ?: continue
                decodeCustomIcon(obj, targetUserId)?.let { decodedIcons.add(it) }
            }
        } else {
            val root = JSONObject(trimmed)
            val iconsArray = root.optJSONArray("customIcons")
            if (iconsArray != null) {
                val maxIcons = minOf(iconsArray.length(), 100)
                for (i in 0 until maxIcons) {
                    val obj = iconsArray.optJSONObject(i) ?: continue
                    decodeCustomIcon(obj, targetUserId)?.let { decodedIcons.add(it) }
                }
            } else if (root.has("strokesData")) {
                decodeCustomIcon(root, targetUserId)?.let { decodedIcons.add(it) }
            }
        }

        require(decodedIcons.isNotEmpty()) {
            "No valid custom icons were found in that file."
        }
        return decodedIcons
    }

    fun decode(jsonString: String, targetUserId: String): List<Routine> =
        decodeBundle(jsonString, targetUserId).routines

    fun decodeBundle(jsonString: String, targetUserId: String): RoutineBackupBundle {
        val trimmed = jsonString.trim()
        require(trimmed.isNotEmpty()) { "Backup file is empty." }

        val root = JSONObject(trimmed)
        val routinesArray = root.optJSONArray("routines")
            ?: throw IllegalArgumentException("Backup file is missing routines list.")

        val decodedRoutines = mutableListOf<Routine>()
        for (i in 0 until routinesArray.length()) {
            val obj = routinesArray.optJSONObject(i) ?: continue
            val routine = decodeRoutine(obj, targetUserId, fallbackOrder = i, preserveEmptyId = false)
            if (routine.title.isNotBlank() && routine.segments.isNotEmpty()) {
                decodedRoutines.add(routine)
            }
        }

        val iconsArray = root.optJSONArray("customIcons")
        val decodedIcons = mutableListOf<CustomSketchIcon>()
        if (iconsArray != null) {
            val maxIcons = minOf(iconsArray.length(), 100)
            for (i in 0 until maxIcons) {
                val obj = iconsArray.optJSONObject(i) ?: continue
                val icon = decodeCustomIcon(obj, targetUserId)
                if (icon != null) decodedIcons.add(icon)
            }
        }

        require(decodedRoutines.isNotEmpty() || decodedIcons.isNotEmpty()) {
            "No valid routines were found in the backup file."
        }
        return RoutineBackupBundle(routines = decodedRoutines, customIcons = decodedIcons)
    }

    fun encodeRoutineToJson(routine: Routine): JSONObject = encodeRoutine(routine)

    fun decodeRoutineFromJson(
        obj: JSONObject,
        targetUserId: String,
        fallbackOrder: Int = 0
    ): Routine = decodeRoutine(obj, targetUserId, fallbackOrder, preserveEmptyId = true)

    private fun encodeRoutine(routine: Routine): JSONObject = JSONObject().apply {
        put("id", routine.id)
        put("title", routine.title.trim().take(60))
        put("themeKey", sanitizeTheme(routine.themeKey))
        put("targetTimeEnabled", routine.targetTimeEnabled)
        put("targetHour", routine.targetHour.coerceIn(0, 23))
        put("targetMinute", routine.targetMinute.coerceIn(0, 59))
        put("sortOrder", routine.sortOrder.coerceIn(0, 1000))
        put("oneTime", routine.oneTime)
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
        val safeUnitCount = if (segment.flexible) segment.flexUnitCount.coerceIn(1, 12) else 1
        val safeUnitSeconds = if (safeUnitCount > 1) segment.flexUnitSeconds.coerceIn(30, 3600) else 0
        val safeDuration = if (safeUnitCount > 1 && safeUnitSeconds >= 30) {
            (safeUnitCount * safeUnitSeconds).coerceIn(30, 7200)
        } else {
            segment.durationSeconds.coerceIn(30, 7200)
        }
        put("segmentId", segment.segmentId.ifBlank { "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}" })
        put("title", segment.title.trim().take(40))
        put("iconKey", segment.iconKey.ifBlank { "star" }.take(40))
        put("durationSeconds", safeDuration)
        put("colorKey", segment.colorKey.ifBlank { "mint" }.take(30))
        put("flexible", segment.flexible)
        put("soundCue", segment.soundCue.ifBlank { "chime" }.take(30))
        put("flexUnitCount", safeUnitCount)
        put("flexUnitSeconds", safeUnitSeconds)
    }

    private fun encodeCustomIcon(icon: CustomSketchIcon): JSONObject = JSONObject().apply {
        put("id", icon.id.ifBlank { "drw_${UUID.randomUUID().toString().replace("-", "").take(10)}" })
        put("label", icon.label.trim().take(30).ifBlank { "My Drawing" })
        put("strokesData", icon.strokesData.take(SketchStrokeCodec.MAX_ENCODED_LENGTH))
    }

    private fun decodeRoutine(
        obj: JSONObject,
        targetUserId: String,
        fallbackOrder: Int,
        preserveEmptyId: Boolean
    ): Routine {
        val rawId = obj.optString("id", "").trim()
        val id = when {
            rawId.isEmpty() && preserveEmptyId -> ""
            rawId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) -> rawId
            else -> "routine_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        }

        val title = obj.optString("title", "").trim().take(60)
        val themeKey = sanitizeTheme(obj.optString("themeKey", "meadow"))
        val targetTimeEnabled = obj.optBoolean("targetTimeEnabled", false)
        val targetHour = obj.optInt("targetHour", 8).coerceIn(0, 23)
        val targetMinute = obj.optInt("targetMinute", 0).coerceIn(0, 59)
        val sortOrder = obj.optInt("sortOrder", fallbackOrder).coerceIn(0, 1000)
        val oneTime = obj.optBoolean("oneTime", false)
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
            val flexible = sObj.optBoolean("flexible", false)
            val flexUnitCount = if (flexible) sObj.optInt("flexUnitCount", 1).coerceIn(1, 12) else 1
            val flexUnitSeconds = if (flexUnitCount > 1) sObj.optInt("flexUnitSeconds", 300).coerceIn(30, 3600) else 0
            val rawDur = sObj.optInt("durationSeconds", 180).coerceIn(30, 7200)
            val effectiveDur = if (flexUnitCount > 1 && flexUnitSeconds >= 30) {
                (flexUnitCount * flexUnitSeconds).coerceIn(30, 7200)
            } else {
                rawDur
            }
            segments.add(
                RoutineSegment(
                    segmentId = segId,
                    title = segTitle,
                    iconKey = sObj.optString("iconKey", "star").ifBlank { "star" }.take(40),
                    durationSeconds = effectiveDur,
                    colorKey = sObj.optString("colorKey", "mint").ifBlank { "mint" }.take(30),
                    flexible = flexible,
                    soundCue = sObj.optString("soundCue", "chime").ifBlank { "chime" }.take(30),
                    flexUnitCount = flexUnitCount,
                    flexUnitSeconds = flexUnitSeconds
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
            oneTime = oneTime,
            onTimeCompletions = onTime,
            totalCompletions = total,
            lastCompletedOnTime = lastOnTime,
            segments = segments
        )
    }

    private fun decodeCustomIcon(obj: JSONObject, targetUserId: String): CustomSketchIcon? {
        val rawId = obj.optString("id", "").trim()
        val id = if (rawId.matches(Regex("^[a-zA-Z0-9_\\-]{1,30}$"))) {
            rawId
        } else {
            "drw_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        }
        val strokesData = obj.optString("strokesData", "").trim()
            .take(SketchStrokeCodec.MAX_ENCODED_LENGTH)
        if (strokesData.isEmpty()) return null
        val label = obj.optString("label", "My Drawing").trim().take(30).ifBlank { "My Drawing" }
        return CustomSketchIcon(
            id = id,
            userId = targetUserId,
            label = label,
            strokesData = strokesData
        )
    }

    private fun sanitizeTheme(raw: String): String =
        if (raw in ALLOWED_THEMES) raw else "meadow"
}
