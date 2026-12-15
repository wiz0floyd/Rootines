package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
    val hasReceivedAuthoritativeSnapshot: Boolean = false,
    val pendingWriteCount: Int = 0,
    val protectedLocalItemCount: Int = 0,
    val lastSyncedAtMillis: Long? = null,
    val lastError: String? = null,
    val snackbarError: String? = null
)

data class RoutineBackupBundle(
    val routines: List<Routine>,
    val customIcons: List<CustomSketchIcon> = emptyList(),
    val children: List<ChildProfile> = emptyList()
)

data class LiveSessionBatch(
    val sessions: List<LiveRoutineSession> = emptyList(),
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false
)

interface RoutineStore {
    val isCloudBacked: Boolean
        get() = false

    fun observeActiveHouseholdId(): Flow<String?> = flowOf(null)
    fun observeHousehold(userId: String): Flow<Household?> = flowOf(null)
    fun observeChildren(userId: String): Flow<List<ChildProfile>> = flowOf(emptyList())
    fun observeRoutines(userId: String): Flow<List<Routine>>
    fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = flowOf(emptyList())
    fun observeLiveSessions(userId: String): Flow<List<LiveRoutineSession>> = flowOf(emptyList())
    fun observeLiveSessionBatches(userId: String): Flow<LiveSessionBatch> =
        observeLiveSessions(userId).map { list ->
            LiveSessionBatch(
                sessions = list,
                isFromCache = list.isNotEmpty() && list.all { it.isFromCache },
                hasPendingWrites = list.any { it.hasPendingWrites }
            )
        }
    fun observeLiveSyncEnabled(userId: String): Flow<Boolean> = flowOf(false)
    fun observeSyncStatus(): Flow<CloudSyncStatus> = flowOf(CloudSyncStatus())

    fun clearSyncError() {}
    fun clearSnackbarError() {}

    suspend fun ensureHouseholdReady(userId: String, displayName: String? = null): Result<Unit> =
        Result.success(Unit)

    suspend fun syncNow(userId: String): Result<Unit> = Result.success(Unit)
    fun restartSyncListeners() {}
    suspend fun runSyncDiagnostics(userId: String): SyncCheckReport = SyncCheckReport(
        checkedAtMillis = System.currentTimeMillis(),
        overallStatus = SyncProbeStatus.WARN,
        environment = mapOf("Mode" to "On-Device Only (not signed in)"),
        steps = listOf(
            SyncProbeStep(
                id = "mode",
                title = "Cloud Sync Mode",
                status = SyncProbeStatus.WARN,
                summary = "Currently in On-Device Only mode. Sign in with Google to run cloud sync checks."
            )
        )
    )
    suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit>

    // Household & Pro Live Sync management
    suspend fun setLiveSyncEnabled(userId: String, enabled: Boolean): Result<Unit> = Result.success(Unit)
    suspend fun updateHouseholdName(userId: String, name: String): Result<Unit> = Result.success(Unit)
    suspend fun regenerateJoinCode(userId: String): Result<String> =
        Result.failure(UnsupportedOperationException("Sign in with Google to share a household."))
    suspend fun joinHouseholdByCode(
        userId: String,
        joinCode: String,
        displayName: String? = null
    ): Result<Household> =
        Result.failure(UnsupportedOperationException("Sign in with Google to join a household."))
    suspend fun leaveHousehold(userId: String, displayName: String? = null): Result<Unit> =
        Result.failure(UnsupportedOperationException("Sign in with Google to manage households."))

    // Child profile management
    suspend fun createChild(userId: String, child: ChildProfile): Result<String>
    suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit>
    suspend fun adjustChildStars(
        userId: String,
        childId: String,
        newOnTimeCompletions: Int,
        newTotalCompletions: Int,
        reasonKey: String,
        actorName: String = "Parent"
    ): Result<ChildProfile> = Result.failure(UnsupportedOperationException("Star adjustment not supported"))
    suspend fun deleteChild(userId: String, childId: String): Result<Unit>

    // Routine management
    suspend fun createRoutine(userId: String, routine: Routine): Result<String>
    suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit>
    suspend fun updateRoutineOrder(userId: String, orderedRoutines: List<Routine>): Result<Unit>
    suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean,
        childId: String? = null
    ): Result<Unit>
    suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit>

    // Pro Live Routine Sync sessions
    suspend fun publishLiveSession(userId: String, session: LiveRoutineSession): Result<Unit> =
        Result.success(Unit)
    suspend fun publishLiveSessionConflictAware(
        userId: String,
        session: LiveRoutineSession
    ): Result<LiveRoutineSession?> = publishLiveSession(userId, session).map { null }
    suspend fun clearLiveSession(userId: String, childId: String): Result<Unit> =
        Result.success(Unit)
    suspend fun refreshLiveSessions(userId: String): Result<List<LiveRoutineSession>> =
        Result.success(emptyList())
    suspend fun calibrateServerClockOffset(userId: String): Long? = null

    // Custom drawn icons
    suspend fun saveCustomIcon(userId: String, icon: CustomSketchIcon): Result<CustomSketchIcon>
    suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit>

    // Backup & Restore
    suspend fun exportBackupJson(userId: String): Result<String>
    suspend fun importBackupJson(userId: String, json: String): Result<Int>
    suspend fun exportCustomIconsJson(userId: String): Result<String> =
        Result.success(RoutineBackupCodec.encodeCustomIconsOnly(emptyList()))
    suspend fun importCustomIconsJson(userId: String, json: String): Result<Int> =
        Result.success(0)
}

/**
 * Versioned JSON serializer/deserializer (v3, backward-compatible with v1/v2) for local on-device
 * storage and manual file backup/restore. Uses Android's built-in org.json.
 */
object RoutineBackupCodec {
    private const val BACKUP_VERSION = 3
    private val ALLOWED_THEMES = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")

    fun encode(
        routines: List<Routine>,
        customIcons: List<CustomSketchIcon> = emptyList(),
        children: List<ChildProfile> = emptyList()
    ): String {
        val root = JSONObject().apply {
            put("app", "Rootines")
            put("version", BACKUP_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())
            if (children.isNotEmpty()) {
                put("children", JSONArray().apply {
                    children.forEach { child ->
                        put(encodeChild(child))
                    }
                })
            }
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

        val decodedChildren = mutableListOf<ChildProfile>()
        val childrenArray = root.optJSONArray("children")
        if (childrenArray != null) {
            val maxChildren = minOf(childrenArray.length(), 20)
            for (i in 0 until maxChildren) {
                val obj = childrenArray.optJSONObject(i) ?: continue
                decodeChild(obj, fallbackOrder = i)?.let { decodedChildren.add(it) }
            }
        }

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

        require(decodedRoutines.isNotEmpty() || decodedIcons.isNotEmpty() || decodedChildren.isNotEmpty()) {
            "No valid routines were found in the backup file."
        }
        return RoutineBackupBundle(
            routines = decodedRoutines,
            customIcons = decodedIcons,
            children = decodedChildren
        )
    }

    fun encodeRoutineToJson(routine: Routine): JSONObject = encodeRoutine(routine)

    fun decodeRoutineFromJson(
        obj: JSONObject,
        targetUserId: String,
        fallbackOrder: Int = 0
    ): Routine = decodeRoutine(obj, targetUserId, fallbackOrder, preserveEmptyId = true)

    fun encodeChildToJson(child: ChildProfile): JSONObject = encodeChild(child)

    fun decodeChildFromJson(obj: JSONObject, fallbackOrder: Int = 0): ChildProfile? =
        decodeChild(obj, fallbackOrder)

    fun encodeCustomIconToJson(icon: CustomSketchIcon): JSONObject = encodeCustomIcon(icon)

    fun decodeCustomIconFromJson(obj: JSONObject, targetUserId: String): CustomSketchIcon? =
        decodeCustomIcon(obj, targetUserId)

    private fun encodeChild(child: ChildProfile): JSONObject = JSONObject().apply {
        put("id", child.id.ifBlank { "child_${UUID.randomUUID().toString().replace("-", "").take(10)}" })
        put("name", child.name.trim().ifBlank { "Kiddo" }.take(30))
        put("avatarIconKey", child.avatarIconKey.ifBlank { "star" }.take(40))
        put("colorKey", child.colorKey.ifBlank { "mint" }.take(30))
        put("sortOrder", child.sortOrder.coerceIn(0, 20))
        put("onTimeCompletions", child.onTimeCompletions.coerceAtLeast(0))
        put(
            "totalCompletions",
            child.totalCompletions.coerceAtLeast(child.onTimeCompletions.coerceAtLeast(0))
        )
        if (child.progressRevision > 0L) {
            put("progressRevision", child.progressRevision.coerceIn(0L, 100_000_000L))
        }
        if (child.starAdjustmentHistory.isNotEmpty()) {
            put("starAdjustmentHistory", JSONArray().apply {
                com.example.domain.StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory)
                    .forEach { put(it) }
            })
        }
    }

    private fun decodeChild(obj: JSONObject, fallbackOrder: Int): ChildProfile? {
        val name = obj.optString("name", "").trim().take(30)
        if (name.isEmpty()) return null
        val rawId = obj.optString("id", "").trim()
        val id = if (rawId.matches(Regex("^[a-zA-Z0-9_\\-]{1,64}$"))) {
            rawId
        } else {
            "child_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        }
        val onTime = obj.optInt("onTimeCompletions", 0).coerceIn(0, 100000)
        val total = obj.optInt("totalCompletions", onTime).coerceIn(onTime, 100000)
        val progressRevision = obj.optLong("progressRevision", 0L).coerceIn(0L, 100_000_000L)
        val history = mutableListOf<String>()
        val historyArr = obj.optJSONArray("starAdjustmentHistory")
        if (historyArr != null) {
            for (i in 0 until minOf(historyArr.length(), com.example.domain.StarAdjustmentCodec.MAX_HISTORY_ENTRIES)) {
                val raw = historyArr.optString(i, "").trim()
                if (raw.isNotEmpty()) history.add(raw)
            }
        }
        return ChildProfile(
            id = id,
            name = name,
            avatarIconKey = obj.optString("avatarIconKey", "star").ifBlank { "star" }.take(40),
            colorKey = obj.optString("colorKey", "mint").ifBlank { "mint" }.take(30),
            sortOrder = obj.optInt("sortOrder", fallbackOrder).coerceIn(0, 20),
            onTimeCompletions = onTime,
            totalCompletions = total,
            progressRevision = progressRevision,
            starAdjustmentHistory = com.example.domain.StarAdjustmentCodec.sanitizeHistoryList(history)
        )
    }

    private fun encodeRoutine(routine: Routine): JSONObject = JSONObject().apply {
        put("id", routine.id)
        put("title", routine.title.trim().take(60))
        put("iconKey", routine.resolvedIconKey())
        put("themeKey", sanitizeTheme(routine.themeKey))
        put("targetTimeEnabled", routine.targetTimeEnabled)
        put("targetHour", routine.targetHour.coerceIn(0, 23))
        put("targetMinute", routine.targetMinute.coerceIn(0, 59))
        val normalizedDays = ScheduleDays.normalize(routine.targetDays)
        if (normalizedDays.isNotEmpty()) {
            put("targetDays", JSONArray().apply {
                normalizedDays.forEach { put(it) }
            })
        }
        put("startReminderEnabled", routine.startReminderEnabled)
        put("startReminderMinutesBefore", routine.startReminderMinutesBefore.coerceIn(Routine.USE_DEFAULT_REMINDER_MINUTES, 120))
        put("sortOrder", routine.sortOrder.coerceIn(0, 1000))
        put("oneTime", routine.oneTime)
        put("assignedChildIds", JSONArray().apply {
            routine.assignedChildIds.take(20).forEach { put(it) }
        })
        put("onTimeCompletions", routine.onTimeCompletions.coerceAtLeast(0))
        put("totalCompletions", routine.totalCompletions.coerceAtLeast(routine.onTimeCompletions.coerceAtLeast(0)))
        put("lastCompletedOnTime", routine.lastCompletedOnTime)
        if (routine.childOnTimeCounts.isNotEmpty()) {
            put("childOnTimeCounts", JSONObject().apply {
                routine.childOnTimeCounts.forEach { (k, v) -> put(k, v.coerceAtLeast(0)) }
            })
        }
        if (routine.childTotalCounts.isNotEmpty()) {
            put("childTotalCounts", JSONObject().apply {
                routine.childTotalCounts.forEach { (k, v) -> put(k, v.coerceAtLeast(0)) }
            })
        }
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
        put("title", segment.title.trim().ifBlank { "Step" }.take(40))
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
        val iconKey = obj.optString("iconKey", "").trim().take(40)
        val themeKey = sanitizeTheme(obj.optString("themeKey", "meadow"))
        val targetTimeEnabled = obj.optBoolean("targetTimeEnabled", false)
        val targetHour = obj.optInt("targetHour", 8).coerceIn(0, 23)
        val targetMinute = obj.optInt("targetMinute", 0).coerceIn(0, 59)
        val rawTargetDays = mutableListOf<Int>()
        val daysArr = obj.optJSONArray("targetDays")
        if (daysArr != null) {
            for (i in 0 until minOf(daysArr.length(), 7)) {
                val d = daysArr.optInt(i, -1)
                if (d in ScheduleDays.MONDAY..ScheduleDays.SUNDAY) {
                    rawTargetDays.add(d)
                }
            }
        }
        val targetDays = ScheduleDays.normalize(rawTargetDays)
        val startReminderEnabled = obj.optBoolean("startReminderEnabled", false)
        val startReminderMinutesBefore = obj.optInt(
            "startReminderMinutesBefore",
            Routine.USE_DEFAULT_REMINDER_MINUTES
        ).coerceIn(Routine.USE_DEFAULT_REMINDER_MINUTES, 120)
        val sortOrder = obj.optInt("sortOrder", fallbackOrder).coerceIn(0, 1000)
        val oneTime = obj.optBoolean("oneTime", false)

        val assignedChildIds = mutableListOf<String>()
        val assignedArr = obj.optJSONArray("assignedChildIds")
        if (assignedArr != null) {
            for (i in 0 until minOf(assignedArr.length(), 20)) {
                val cid = assignedArr.optString(i, "").trim()
                if (cid.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
                    assignedChildIds.add(cid)
                }
            }
        }

        val onTime = obj.optInt("onTimeCompletions", 0).coerceIn(0, 100000)
        val total = obj.optInt("totalCompletions", onTime).coerceIn(onTime, 100000)
        val lastOnTime = obj.optBoolean("lastCompletedOnTime", false)

        val childOnTimeCounts = mutableMapOf<String, Int>()
        val childOnTimeObj = obj.optJSONObject("childOnTimeCounts")
        if (childOnTimeObj != null) {
            val keys = childOnTimeObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                childOnTimeCounts[k] = childOnTimeObj.optInt(k, 0).coerceIn(0, 100000)
            }
        }
        val childTotalCounts = mutableMapOf<String, Int>()
        val childTotalObj = obj.optJSONObject("childTotalCounts")
        if (childTotalObj != null) {
            val keys = childTotalObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                childTotalCounts[k] = childTotalObj.optInt(k, 0).coerceIn(0, 100000)
            }
        }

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
            iconKey = iconKey,
            themeKey = themeKey,
            targetTimeEnabled = targetTimeEnabled,
            targetHour = targetHour,
            targetMinute = targetMinute,
            targetDays = targetDays,
            startReminderEnabled = startReminderEnabled,
            startReminderMinutesBefore = startReminderMinutesBefore,
            sortOrder = sortOrder,
            oneTime = oneTime,
            assignedChildIds = assignedChildIds.distinct(),
            onTimeCompletions = onTime,
            totalCompletions = total,
            lastCompletedOnTime = lastOnTime,
            childOnTimeCounts = childOnTimeCounts,
            childTotalCounts = childTotalCounts,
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
