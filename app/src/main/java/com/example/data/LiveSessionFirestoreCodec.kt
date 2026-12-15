package com.example.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import java.security.SecureRandom
import java.util.UUID

/**
 * Pure serialization/deserialization helpers matching firestore.rules byte-for-byte.
 * Kept separate from RoutineRepository so Firestore payloads stay clean, auditable, and modular.
 */
object FirestorePayloadCodec {

    private val ALLOWED_THEMES = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")
    private const val JOIN_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun generateJoinCode(): String {
        val sb = StringBuilder(6)
        repeat(6) {
            sb.append(JOIN_CODE_ALPHABET[secureRandom.nextInt(JOIN_CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun normalizeJoinCode(raw: String): String =
        raw.uppercase().filter { it in JOIN_CODE_ALPHABET }.take(6)

    fun isValidJoinCode(code: String): Boolean =
        code.length == 6 && code.all { it in JOIN_CODE_ALPHABET }

    fun sanitizeThemeKey(raw: String): String =
        if (raw in ALLOWED_THEMES) raw else "meadow"

    fun sanitizeDisplayName(raw: String?): String =
        raw?.trim()?.ifBlank { "Parent" }?.take(40) ?: "Parent"

    fun sanitizeHouseholdName(raw: String?): String =
        raw?.trim()?.ifBlank { "Our Family" }?.take(40) ?: "Our Family"

    fun buildRoutineCreatePayload(
        householdId: String,
        memberUids: List<String>,
        uid: String,
        routine: Routine,
        preserveCompletions: Boolean = false
    ): Map<String, Any> {
        val validatedTitle = routine.title.trim().ifBlank { "My Routine" }.take(60)
        val onTime = if (preserveCompletions) routine.onTimeCompletions.coerceIn(0, 100000) else 0
        val total = if (preserveCompletions) routine.totalCompletions.coerceIn(onTime, 100000) else 0
        val base = mutableMapOf<String, Any>(
            "householdId" to householdId,
            "memberUids" to memberUids.distinct().take(10),
            "userId" to uid,
            "title" to validatedTitle,
            "iconKey" to routine.resolvedIconKey(),
            "themeKey" to sanitizeThemeKey(routine.themeKey),
            "targetTimeEnabled" to routine.targetTimeEnabled,
            "targetHour" to routine.targetHour.coerceIn(0, 23),
            "targetMinute" to routine.targetMinute.coerceIn(0, 59),
            "targetDays" to ScheduleDays.normalize(routine.targetDays),
            "startReminderEnabled" to routine.startReminderEnabled,
            "startReminderMinutesBefore" to routine.startReminderMinutesBefore.coerceIn(
                Routine.USE_DEFAULT_REMINDER_MINUTES,
                120
            ),
            "sortOrder" to routine.sortOrder.coerceIn(0, 1000),
            "oneTime" to routine.oneTime,
            "assignedChildIds" to routine.assignedChildIds.distinct().take(20),
            "onTimeCompletions" to onTime,
            "totalCompletions" to total,
            "lastCompletedOnTime" to if (preserveCompletions) routine.lastCompletedOnTime else false,
            "childOnTimeCounts" to if (preserveCompletions) routine.childOnTimeCounts else emptyMap<String, Int>(),
            "childTotalCounts" to if (preserveCompletions) routine.childTotalCounts else emptyMap<String, Int>(),
            "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        return base
    }

    fun buildRoutineUpdatePayload(routine: Routine): Map<String, Any> {
        val validatedTitle = routine.title.trim().take(60)
        require(validatedTitle.isNotEmpty()) { "Routine title cannot be blank" }
        require(routine.segments.isNotEmpty()) { "Routine must have at least 1 step" }
        return mapOf(
            "title" to validatedTitle,
            "iconKey" to routine.resolvedIconKey(),
            "themeKey" to sanitizeThemeKey(routine.themeKey),
            "targetTimeEnabled" to routine.targetTimeEnabled,
            "targetHour" to routine.targetHour.coerceIn(0, 23),
            "targetMinute" to routine.targetMinute.coerceIn(0, 59),
            "targetDays" to ScheduleDays.normalize(routine.targetDays),
            "startReminderEnabled" to routine.startReminderEnabled,
            "startReminderMinutesBefore" to routine.startReminderMinutesBefore.coerceIn(
                Routine.USE_DEFAULT_REMINDER_MINUTES,
                120
            ),
            "sortOrder" to routine.sortOrder.coerceIn(0, 1000),
            "oneTime" to routine.oneTime,
            "assignedChildIds" to routine.assignedChildIds.distinct().take(20),
            "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun buildChildCreatePayload(
        householdId: String,
        memberUids: List<String>,
        child: ChildProfile
    ): Map<String, Any> {
        val onTime = child.onTimeCompletions.coerceIn(0, 100000)
        val total = child.totalCompletions.coerceIn(onTime, 100000)
        val payload = mutableMapOf<String, Any>(
            "householdId" to householdId,
            "memberUids" to memberUids.distinct().take(10),
            "name" to child.name.trim().ifBlank { "Kiddo" }.take(30),
            "avatarIconKey" to child.avatarIconKey.trim().ifBlank { "star" }.take(40),
            "colorKey" to child.colorKey.trim().ifBlank { "mint" }.take(30),
            "sortOrder" to child.sortOrder.coerceIn(0, 20),
            "onTimeCompletions" to onTime,
            "totalCompletions" to total,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (child.progressRevision > 0L) {
            payload["progressRevision"] = child.progressRevision.coerceIn(0L, 100_000_000L)
        }
        val cleanHistory = com.example.domain.StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory)
        if (cleanHistory.isNotEmpty()) {
            payload["starAdjustmentHistory"] = cleanHistory
        }
        return payload
    }

    fun buildChildUpdatePayload(child: ChildProfile): Map<String, Any> = mapOf(
        "name" to child.name.trim().ifBlank { "Kiddo" }.take(30),
        "avatarIconKey" to child.avatarIconKey.trim().ifBlank { "star" }.take(40),
        "colorKey" to child.colorKey.trim().ifBlank { "mint" }.take(30),
        "sortOrder" to child.sortOrder.coerceIn(0, 20),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun buildChildRestorePayload(child: ChildProfile): Map<String, Any> {
        val onTime = child.onTimeCompletions.coerceIn(0, 100000)
        val total = child.totalCompletions.coerceIn(onTime, 100000)
        return mapOf(
            "name" to child.name.trim().ifBlank { "Kiddo" }.take(30),
            "avatarIconKey" to child.avatarIconKey.trim().ifBlank { "star" }.take(40),
            "colorKey" to child.colorKey.trim().ifBlank { "mint" }.take(30),
            "sortOrder" to child.sortOrder.coerceIn(0, 20),
            "onTimeCompletions" to onTime,
            "totalCompletions" to total,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun buildChildAdjustmentPayload(child: ChildProfile): Map<String, Any> {
        val onTime = child.onTimeCompletions.coerceIn(0, 100000)
        val total = child.totalCompletions.coerceIn(onTime, 100000)
        val rev = child.progressRevision.coerceIn(1L, 100_000_000L)
        val cleanHistory = com.example.domain.StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory)
        return mapOf(
            "name" to child.name.trim().ifBlank { "Kiddo" }.take(30),
            "avatarIconKey" to child.avatarIconKey.trim().ifBlank { "star" }.take(40),
            "colorKey" to child.colorKey.trim().ifBlank { "mint" }.take(30),
            "sortOrder" to child.sortOrder.coerceIn(0, 20),
            "onTimeCompletions" to onTime,
            "totalCompletions" to total,
            "progressRevision" to rev,
            "starAdjustmentHistory" to cleanHistory,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun buildRoutineProgressRestorePayload(routine: Routine): Map<String, Any> {
        val onTime = routine.onTimeCompletions.coerceIn(0, 100000)
        val total = routine.totalCompletions.coerceIn(onTime, 100000)
        val safeChildOnTime = routine.childOnTimeCounts.entries
            .take(20)
            .associate { (k, v) -> k to v.coerceIn(0, 100000) }
        val safeChildTotal = routine.childTotalCounts.entries
            .take(20)
            .associate { (k, v) ->
                val minVal = safeChildOnTime[k] ?: 0
                k to v.coerceIn(minVal, 100000)
            }
        return mapOf(
            "onTimeCompletions" to onTime,
            "totalCompletions" to total,
            "lastCompletedOnTime" to routine.lastCompletedOnTime,
            "childOnTimeCounts" to safeChildOnTime,
            "childTotalCounts" to safeChildTotal,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun buildDeleteRegisterCreatePayload(
        householdId: String,
        memberUids: List<String>,
        entityType: String,
        entityId: String,
        deletedByUid: String,
        deletedAtEpochMillis: Long
    ): Map<String, Any> = mapOf(
        "householdId" to householdId,
        "memberUids" to memberUids.distinct().take(10),
        "entityType" to entityType,
        "entityId" to entityId.trim().take(128),
        "deletedByUid" to deletedByUid.trim().take(128),
        "deletedAtEpochMillis" to deletedAtEpochMillis.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun buildDeleteRegisterUpdatePayload(
        deletedByUid: String,
        deletedAtEpochMillis: Long,
        memberUids: List<String>? = null
    ): Map<String, Any> {
        val payload = mutableMapOf<String, Any>(
            "deletedByUid" to deletedByUid.trim().take(128),
            "deletedAtEpochMillis" to deletedAtEpochMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!memberUids.isNullOrEmpty()) {
            payload["memberUids"] = memberUids.distinct().take(10)
        }
        return payload
    }

    fun buildLiveSessionMap(
        householdId: String,
        memberUids: List<String>,
        session: LiveRoutineSession,
        includeCreateImmutableFields: Boolean
    ): Map<String, Any> {
        val safeSegments = session.routine.segments.take(25).map { it.toFirestoreMap() }
        require(safeSegments.isNotEmpty()) { "Live session requires at least 1 segment" }
        val routineMap = mapOf(
            "id" to session.routine.id.ifBlank { "routine_live" }.take(128),
            "title" to session.routine.title.trim().ifBlank { "Routine" }.take(60),
            "iconKey" to session.routine.resolvedIconKey(),
            "themeKey" to sanitizeThemeKey(session.routine.themeKey),
            "targetTimeEnabled" to session.routine.targetTimeEnabled,
            "targetHour" to session.routine.targetHour.coerceIn(0, 23),
            "targetMinute" to session.routine.targetMinute.coerceIn(0, 59),
            "targetDays" to ScheduleDays.normalize(session.routine.targetDays),
            "startReminderEnabled" to session.routine.startReminderEnabled,
            "startReminderMinutesBefore" to session.routine.startReminderMinutesBefore.coerceIn(
                Routine.USE_DEFAULT_REMINDER_MINUTES,
                120
            ),
            "oneTime" to session.routine.oneTime,
            "segments" to safeSegments
        )

        val savedProgressMap = session.savedProgressBySegmentId.entries
            .take(25)
            .associate { (segId, progress) ->
                segId to mapOf(
                    "remainingMillis" to progress.remainingMillis.coerceAtLeast(0L),
                    "overtimeMillis" to progress.overtimeMillis.coerceAtLeast(0L),
                    "totalMillis" to progress.totalMillis.coerceIn(1_000L, 14_400_000L)
                )
            }

        val overtimeMap = session.segmentOvertimeMillisById.entries
            .take(25)
            .associate { (segId, millis) -> segId to millis.coerceAtLeast(0L) }

        val safeStatus = when (session.status) {
            LiveRoutineSession.STATUS_RUNNING,
            LiveRoutineSession.STATUS_PAUSED,
            LiveRoutineSession.STATUS_FINISHED -> session.status
            else -> LiveRoutineSession.STATUS_RUNNING
        }

        val payload = mutableMapOf<String, Any>(
            "childName" to session.childName.trim().ifBlank { "Kiddo" }.take(30),
            "routine" to routineMap,
            "status" to safeStatus,
            "currentSegmentIndex" to session.currentSegmentIndex.coerceIn(0, (safeSegments.size - 1).coerceAtLeast(0)),
            "currentSegmentActiveItemCount" to session.currentSegmentActiveItemCount.coerceIn(1, 12),
            "totalMillisInSegment" to session.totalMillisInSegment.coerceIn(1_000L, 14_400_000L),
            "segmentEndEpochMillis" to session.segmentEndEpochMillis.coerceAtLeast(0L),
            "pausedRemainingMillis" to session.pausedRemainingMillis.coerceAtLeast(0L),
            "pausedOvertimeMillis" to session.pausedOvertimeMillis.coerceAtLeast(0L),
            "routineStartEpochMillis" to session.routineStartEpochMillis.coerceAtLeast(0L),
            "totalPausedMillis" to session.totalPausedMillis.coerceAtLeast(0L),
            "effectiveTargetEpochMillis" to session.effectiveTargetEpochMillis.coerceAtLeast(0L),
            "completedSegmentIds" to session.completedSegmentIds.distinct().take(25),
            "skippedSegmentIds" to session.skippedSegmentIds.distinct().take(25),
            "savedProgressBySegmentId" to savedProgressMap,
            "segmentOvertimeMillisById" to overtimeMap,
            "finishedOnTime" to session.finishedOnTime,
            "hasLiveRoutineChanges" to session.hasLiveRoutineChanges,
            "updatedByDeviceId" to session.updatedByDeviceId.trim().ifBlank { "device" }.take(64),
            "updatedByName" to sanitizeDisplayName(session.updatedByName),
            "revision" to session.revision.coerceIn(1L, 100_000_000L),
            "watermarkEpochMillis" to session.watermarkEpochMillis.coerceAtLeast(0L),
            "publishedAtClientEpochMillis" to session.publishedAtClientEpochMillis.coerceAtLeast(0L),
            "serverClockCalibrated" to session.serverClockCalibrated,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val cleanRunId = session.runId.trim().take(64)
        if (cleanRunId.isNotEmpty()) {
            payload["runId"] = cleanRunId
        }

        if (includeCreateImmutableFields) {
            payload["householdId"] = householdId
            payload["memberUids"] = memberUids.distinct().take(10)
            payload["childId"] = session.childId.trim().take(128)
            payload["createdAt"] = FieldValue.serverTimestamp()
        }
        return payload
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeLiveSession(doc: DocumentSnapshot): LiveRoutineSession? {
        if (!doc.exists()) return null
        val routineRaw = doc.get("routine") as? Map<String, Any?> ?: return null
        val segmentsRaw = routineRaw["segments"] as? List<Map<String, Any?>> ?: return null
        val segments = segmentsRaw.mapNotNull { segMap ->
            val title = (segMap["title"] as? String)?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            RoutineSegment(
                segmentId = (segMap["segmentId"] as? String).orEmpty()
                    .ifBlank { "seg_${UUID.randomUUID().toString().replace("-", "").take(10)}" },
                title = title,
                iconKey = (segMap["iconKey"] as? String).orEmpty().ifBlank { "star" },
                durationSeconds = ((segMap["durationSeconds"] as? Number)?.toInt() ?: 180).coerceIn(10, 7200),
                colorKey = (segMap["colorKey"] as? String).orEmpty().ifBlank { "mint" },
                flexible = (segMap["flexible"] as? Boolean) ?: false,
                soundCue = (segMap["soundCue"] as? String).orEmpty().ifBlank { "chime" },
                flexUnitCount = ((segMap["flexUnitCount"] as? Number)?.toInt() ?: 1).coerceIn(1, 12),
                flexUnitSeconds = ((segMap["flexUnitSeconds"] as? Number)?.toInt() ?: 0).coerceIn(0, 3600)
            )
        }
        if (segments.isEmpty()) return null

        val rawTargetDays = (routineRaw["targetDays"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toInt() }
            .orEmpty()
        val routine = Routine(
            id = (routineRaw["id"] as? String).orEmpty(),
            title = (routineRaw["title"] as? String).orEmpty().ifBlank { "Routine" },
            iconKey = (routineRaw["iconKey"] as? String).orEmpty().trim().take(40),
            themeKey = sanitizeThemeKey((routineRaw["themeKey"] as? String).orEmpty()),
            targetTimeEnabled = (routineRaw["targetTimeEnabled"] as? Boolean) ?: false,
            targetHour = ((routineRaw["targetHour"] as? Number)?.toInt() ?: 8).coerceIn(0, 23),
            targetMinute = ((routineRaw["targetMinute"] as? Number)?.toInt() ?: 0).coerceIn(0, 59),
            targetDays = ScheduleDays.normalize(rawTargetDays),
            startReminderEnabled = (routineRaw["startReminderEnabled"] as? Boolean) ?: false,
            startReminderMinutesBefore = ((routineRaw["startReminderMinutesBefore"] as? Number)?.toInt()
                ?: Routine.USE_DEFAULT_REMINDER_MINUTES).coerceIn(Routine.USE_DEFAULT_REMINDER_MINUTES, 120),
            oneTime = (routineRaw["oneTime"] as? Boolean) ?: false,
            segments = segments
        )

        val savedRaw = doc.get("savedProgressBySegmentId") as? Map<String, Any?> ?: emptyMap()
        val savedProgress = mutableMapOf<String, LiveSavedStepProgress>()
        savedRaw.forEach { (segId, value) ->
            val m = value as? Map<String, Any?> ?: return@forEach
            savedProgress[segId] = LiveSavedStepProgress(
                remainingMillis = (m["remainingMillis"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                overtimeMillis = (m["overtimeMillis"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                totalMillis = (m["totalMillis"] as? Number)?.toLong()?.coerceAtLeast(1_000L) ?: 60_000L
            )
        }

        val overtimeRaw = doc.get("segmentOvertimeMillisById") as? Map<String, Any?> ?: emptyMap()
        val overtimeMap = overtimeRaw.mapNotNull { (k, v) ->
            val num = (v as? Number)?.toLong() ?: return@mapNotNull null
            k to num.coerceAtLeast(0L)
        }.toMap()

        return LiveRoutineSession(
            id = doc.id,
            householdId = doc.getString("householdId").orEmpty(),
            memberUids = (doc.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            childId = doc.getString("childId").orEmpty().ifBlank { doc.id },
            childName = doc.getString("childName").orEmpty().ifBlank { "Kiddo" },
            routine = routine,
            status = doc.getString("status").orEmpty().ifBlank { LiveRoutineSession.STATUS_RUNNING },
            currentSegmentIndex = (doc.getLong("currentSegmentIndex")?.toInt() ?: 0)
                .coerceIn(0, segments.lastIndex),
            currentSegmentActiveItemCount = (doc.getLong("currentSegmentActiveItemCount")?.toInt() ?: 1)
                .coerceIn(1, 12),
            totalMillisInSegment = (doc.getLong("totalMillisInSegment") ?: 60_000L).coerceAtLeast(1_000L),
            segmentEndEpochMillis = doc.getLong("segmentEndEpochMillis") ?: 0L,
            pausedRemainingMillis = doc.getLong("pausedRemainingMillis") ?: 0L,
            pausedOvertimeMillis = doc.getLong("pausedOvertimeMillis") ?: 0L,
            routineStartEpochMillis = doc.getLong("routineStartEpochMillis") ?: 0L,
            totalPausedMillis = doc.getLong("totalPausedMillis") ?: 0L,
            effectiveTargetEpochMillis = doc.getLong("effectiveTargetEpochMillis") ?: 0L,
            completedSegmentIds = (doc.get("completedSegmentIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            skippedSegmentIds = (doc.get("skippedSegmentIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            savedProgressBySegmentId = savedProgress,
            segmentOvertimeMillisById = overtimeMap,
            finishedOnTime = doc.getBoolean("finishedOnTime") ?: false,
            hasLiveRoutineChanges = doc.getBoolean("hasLiveRoutineChanges") ?: false,
            updatedByDeviceId = doc.getString("updatedByDeviceId").orEmpty(),
            updatedByName = doc.getString("updatedByName").orEmpty(),
            revision = doc.getLong("revision") ?: 1L,
            runId = doc.getString("runId").orEmpty().trim().take(64),
            watermarkEpochMillis = (doc.getLong("watermarkEpochMillis") ?: 0L).coerceAtLeast(0L),
            publishedAtClientEpochMillis = (doc.getLong("publishedAtClientEpochMillis") ?: 0L).coerceAtLeast(0L),
            serverClockCalibrated = doc.getBoolean("serverClockCalibrated") ?: false,
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            isFromCache = doc.metadata.isFromCache,
            hasPendingWrites = doc.metadata.hasPendingWrites(),
            serverUpdatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
        )
    }
}
