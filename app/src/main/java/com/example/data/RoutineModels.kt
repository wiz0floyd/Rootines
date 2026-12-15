package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * ISO-8601 days of the week (1 = Monday .. 7 = Sunday) used for scheduled Target Finish Times
 * and Start-Time Reminders. An empty list means "Every Day" for 100% backwards compatibility.
 */
object ScheduleDays {
    const val MONDAY = 1
    const val TUESDAY = 2
    const val WEDNESDAY = 3
    const val THURSDAY = 4
    const val FRIDAY = 5
    const val SATURDAY = 6
    const val SUNDAY = 7

    val WEEKDAYS: List<Int> = listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    val WEEKENDS: List<Int> = listOf(SATURDAY, SUNDAY)
    val UI_ORDER: List<Int> = listOf(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY)

    fun fromCalendarDayOfWeek(calDay: Int): Int = when (calDay) {
        Calendar.MONDAY -> MONDAY
        Calendar.TUESDAY -> TUESDAY
        Calendar.WEDNESDAY -> WEDNESDAY
        Calendar.THURSDAY -> THURSDAY
        Calendar.FRIDAY -> FRIDAY
        Calendar.SATURDAY -> SATURDAY
        Calendar.SUNDAY -> SUNDAY
        else -> MONDAY
    }

    /**
     * Sanitizes a day list to sorted unique ISO days (1..7), collapsing all 7 days to emptyList ("Daily").
     */
    fun normalize(days: List<Int>): List<Int> {
        val clean = days.filter { it in MONDAY..SUNDAY }.distinct().sorted()
        return if (clean.size == 7) emptyList() else clean
    }

    fun shortLabel(isoDay: Int): String = when (isoDay) {
        MONDAY -> "Mon"
        TUESDAY -> "Tue"
        WEDNESDAY -> "Wed"
        THURSDAY -> "Thu"
        FRIDAY -> "Fri"
        SATURDAY -> "Sat"
        SUNDAY -> "Sun"
        else -> "Mon"
    }

    fun fullLabel(isoDay: Int): String = when (isoDay) {
        MONDAY -> "Monday"
        TUESDAY -> "Tuesday"
        WEDNESDAY -> "Wednesday"
        THURSDAY -> "Thursday"
        FRIDAY -> "Friday"
        SATURDAY -> "Saturday"
        SUNDAY -> "Sunday"
        else -> "Monday"
    }

    fun formatSummary(days: List<Int>): String {
        val normalized = normalize(days)
        return when {
            normalized.isEmpty() -> "Daily"
            normalized == WEEKDAYS -> "Weekdays"
            normalized == WEEKENDS -> "Weekends"
            else -> normalized.joinToString(", ") { shortLabel(it) }
        }
    }
}

enum class SketchStrokeWidth(val code: String, val label: String, val widthFraction: Float) {
    FINE("s", "Fine", 0.036f),
    MEDIUM("m", "Medium", 0.064f),
    CHUNKY("l", "Chunky", 0.102f);

    companion object {
        fun fromCode(code: String): SketchStrokeWidth =
            entries.firstOrNull { it.code == code } ?: MEDIUM
    }
}

data class SketchPoint(val x: Float, val y: Float)

data class CustomSketchStroke(
    val colorKey: String,
    val widthCode: String = SketchStrokeWidth.MEDIUM.code,
    val points: List<SketchPoint>
)

/**
 * Compact string codec for vector colored-pencil strokes so custom icons serialize cleanly
 * inside Firestore (avoiding nested arrays), local storage, and JSON backups.
 * Format: colorKey|widthCode|x,y;x,y#colorKey|widthCode|x,y;x,y
 */
object SketchStrokeCodec {
    private val ALLOWED_COLOR_KEYS = setOf(
        "coral", "tangerine", "gold", "mint", "sky", "periwinkle", "berry", "lavender", "ink", "eraser"
    )
    const val MAX_ENCODED_LENGTH = 16_000
    const val MAX_STROKES = 60
    const val MAX_POINTS_PER_STROKE = 64

    fun encode(strokes: List<CustomSketchStroke>): String {
        val sb = StringBuilder()
        val boundedStrokes = strokes.take(MAX_STROKES)
        for (stroke in boundedStrokes) {
            if (stroke.points.isEmpty()) continue
            val color = if (stroke.colorKey in ALLOWED_COLOR_KEYS) stroke.colorKey else "ink"
            val width = SketchStrokeWidth.fromCode(stroke.widthCode).code
            val part = StringBuilder()
            part.append(color).append('|').append(width).append('|')
            val pts = downsample(stroke.points, MAX_POINTS_PER_STROKE)
            pts.forEachIndexed { idx, pt ->
                if (idx > 0) part.append(';')
                val cx = pt.x.coerceIn(0f, 1f)
                val cy = pt.y.coerceIn(0f, 1f)
                part.append(String.format(Locale.US, "%.3f,%.3f", cx, cy))
            }
            if (sb.isNotEmpty() && sb.length + 1 + part.length > MAX_ENCODED_LENGTH) {
                break
            }
            if (sb.isNotEmpty()) sb.append('#')
            sb.append(part)
        }
        return sb.toString()
    }

    fun decode(raw: String): List<CustomSketchStroke> {
        if (raw.isBlank()) return emptyList()
        val result = mutableListOf<CustomSketchStroke>()
        val chunks = raw.split('#')
        for (chunk in chunks) {
            if (result.size >= MAX_STROKES) break
            val parts = chunk.split('|')
            if (parts.size != 3) continue
            val color = if (parts[0] in ALLOWED_COLOR_KEYS) parts[0] else "ink"
            val width = SketchStrokeWidth.fromCode(parts[1]).code
            val points = mutableListOf<SketchPoint>()
            for (ptStr in parts[2].split(';')) {
                val coords = ptStr.split(',')
                if (coords.size != 2) continue
                val x = coords[0].toFloatOrNull() ?: continue
                val y = coords[1].toFloatOrNull() ?: continue
                points.add(SketchPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)))
            }
            if (points.isNotEmpty()) {
                result.add(CustomSketchStroke(colorKey = color, widthCode = width, points = points))
            }
        }
        return result
    }

    private fun downsample(points: List<SketchPoint>, maxCount: Int): List<SketchPoint> {
        if (points.size <= maxCount) return points
        val out = ArrayList<SketchPoint>(maxCount)
        val step = (points.size - 1).toFloat() / (maxCount - 1).toFloat()
        for (i in 0 until maxCount) {
            val idx = (i * step).toInt().coerceIn(0, points.lastIndex)
            out.add(points[idx])
        }
        return out
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val activeHouseholdId: String = "",
    val displayName: String = "Parent",
    val liveSyncEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Household(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "Our Family",
    val joinCode: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val proLiveSyncEnabled: Boolean = true,
    val childIds: List<String> = emptyList(),
    val routineIds: List<String> = emptyList(),
    val iconIds: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val memberCount: Int
        get() = memberUids.size.coerceAtLeast(1)

    @get:Exclude
    val formattedJoinCode: String
        get() = if (joinCode.length == 6) "${joinCode.take(3)}-${joinCode.drop(3)}" else joinCode
}

@Keep
@IgnoreExtraProperties
data class ChildProfile(
    @DocumentId val id: String = "",
    val householdId: String = "",
    val memberUids: List<String> = emptyList(),
    val name: String = "",
    val avatarIconKey: String = "star",
    val colorKey: String = "mint",
    val sortOrder: Int = 0,
    val onTimeCompletions: Int = 0,
    val totalCompletions: Int = 0,
    val progressRevision: Long = 0L,
    val starAdjustmentHistory: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val DEFAULT_CHILD_ID = "child_primary"
        val AVATAR_OPTIONS = listOf(
            "star", "sparkle", "sun", "heart", "flower", "rainbow",
            "rocket", "paint", "book", "music", "cookie", "toys"
        )
        val COLOR_OPTIONS = listOf(
            "mint", "coral", "sky", "gold", "tangerine", "lavender", "berry", "periwinkle"
        )

        fun defaultChild(
            householdId: String = "",
            memberUids: List<String> = emptyList(),
            name: String = "Kiddo",
            onTimeCompletions: Int = 0,
            totalCompletions: Int = 0
        ): ChildProfile = ChildProfile(
            id = DEFAULT_CHILD_ID,
            householdId = householdId,
            memberUids = memberUids,
            name = name,
            avatarIconKey = "star",
            colorKey = "mint",
            sortOrder = 0,
            onTimeCompletions = onTimeCompletions.coerceAtLeast(0),
            totalCompletions = totalCompletions.coerceAtLeast(onTimeCompletions.coerceAtLeast(0))
        )
    }
}

@Keep
@IgnoreExtraProperties
data class LiveSavedStepProgress(
    val remainingMillis: Long = 0L,
    val overtimeMillis: Long = 0L,
    val totalMillis: Long = 60_000L
)

@Keep
@IgnoreExtraProperties
data class LiveRoutineSession(
    @DocumentId val id: String = "",
    val householdId: String = "",
    val memberUids: List<String> = emptyList(),
    val childId: String = "",
    val childName: String = "",
    val routine: Routine = Routine(),
    val status: String = STATUS_RUNNING,
    val currentSegmentIndex: Int = 0,
    val currentSegmentActiveItemCount: Int = 1,
    val totalMillisInSegment: Long = 60_000L,
    val segmentEndEpochMillis: Long = 0L,
    val pausedRemainingMillis: Long = 0L,
    val pausedOvertimeMillis: Long = 0L,
    val routineStartEpochMillis: Long = 0L,
    val totalPausedMillis: Long = 0L,
    val effectiveTargetEpochMillis: Long = 0L,
    val completedSegmentIds: List<String> = emptyList(),
    val skippedSegmentIds: List<String> = emptyList(),
    val savedProgressBySegmentId: Map<String, LiveSavedStepProgress> = emptyMap(),
    val segmentOvertimeMillisById: Map<String, Long> = emptyMap(),
    val finishedOnTime: Boolean = false,
    val hasLiveRoutineChanges: Boolean = false,
    val updatedByDeviceId: String = "",
    val updatedByName: String = "",
    val revision: Long = 1L,
    val runId: String = "",
    val watermarkEpochMillis: Long = 0L,
    val publishedAtClientEpochMillis: Long = 0L,
    val serverClockCalibrated: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @get:Exclude val isFromCache: Boolean = false,
    @get:Exclude val hasPendingWrites: Boolean = false,
    @get:Exclude val serverUpdatedAtMillis: Long = 0L
) {
    companion object {
        const val STATUS_RUNNING = "running"
        const val STATUS_PAUSED = "paused"
        const val STATUS_FINISHED = "finished"
    }
}

@Keep
@IgnoreExtraProperties
data class CustomSketchIcon(
    @DocumentId val id: String = "",
    val householdId: String = "",
    val memberUids: List<String> = emptyList(),
    val userId: String = "",
    val label: String = "",
    val strokesData: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val iconKey: String
        get() = "$ICON_KEY_PREFIX$id"

    companion object {
        const val ICON_KEY_PREFIX = "sketch_"

        fun isCustomIconKey(key: String): Boolean = key.startsWith(ICON_KEY_PREFIX)

        fun iconIdFromKey(key: String): String = key.removePrefix(ICON_KEY_PREFIX)
    }
}

@Keep
@IgnoreExtraProperties
data class CloudDeleteEntry(
    @DocumentId val id: String = "",
    val householdId: String = "",
    val memberUids: List<String> = emptyList(),
    val entityType: String = "",
    val entityId: String = "",
    val deletedByUid: String = "",
    val deletedAtEpochMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val TYPE_CHILD = "child"
        const val TYPE_ROUTINE = "routine"
        const val TYPE_ICON = "icon"

        fun entryId(entityType: String, entityId: String): String =
            "${entityType}_${entityId}".take(128)
    }
}

@Keep
@IgnoreExtraProperties
data class RoutineSegment(
    val segmentId: String = "",
    val title: String = "",
    val iconKey: String = "star",
    val durationSeconds: Int = 180,
    val colorKey: String = "mint",
    val flexible: Boolean = false,
    val soundCue: String = "chime",
    val flexUnitCount: Int = 1,
    val flexUnitSeconds: Int = 0
) {
    @get:Exclude
    val isCountedFlex: Boolean
        get() = flexible && flexUnitCount > 1 && flexUnitSeconds >= 30

    @get:Exclude
    val effectivePlannedSeconds: Int
        get() = if (isCountedFlex) {
            (flexUnitCount * flexUnitSeconds).coerceIn(30, 7200)
        } else {
            durationSeconds.coerceIn(30, 7200)
        }

    fun toFirestoreMap(): Map<String, Any> {
        val safeUnitCount = if (flexible) flexUnitCount.coerceIn(1, 12) else 1
        val safeUnitSeconds = if (safeUnitCount > 1) flexUnitSeconds.coerceIn(30, 3600) else 0
        val safeDuration = if (safeUnitCount > 1 && safeUnitSeconds >= 30) {
            (safeUnitCount * safeUnitSeconds).coerceIn(30, 7200)
        } else {
            durationSeconds.coerceIn(10, 7200)
        }
        return mapOf(
            "segmentId" to segmentId.trim().ifBlank { "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}" }.take(64),
            "title" to title.trim().ifBlank { "Step" }.take(40),
            "iconKey" to iconKey.trim().ifBlank { "star" }.take(40),
            "durationSeconds" to safeDuration,
            "colorKey" to colorKey.trim().ifBlank { "mint" }.take(30),
            "flexible" to flexible,
            "soundCue" to soundCue.trim().ifBlank { "chime" }.take(30),
            "flexUnitCount" to safeUnitCount,
            "flexUnitSeconds" to safeUnitSeconds
        )
    }
}

@Keep
@IgnoreExtraProperties
data class Routine(
    @DocumentId val id: String = "",
    val householdId: String = "",
    val memberUids: List<String> = emptyList(),
    val userId: String = "",
    val title: String = "",
    val iconKey: String = "",
    val themeKey: String = "meadow",
    val targetTimeEnabled: Boolean = false,
    val targetHour: Int = 8,
    val targetMinute: Int = 0,
    val targetDays: List<Int> = emptyList(),
    val startReminderEnabled: Boolean = false,
    val startReminderMinutesBefore: Int = USE_DEFAULT_REMINDER_MINUTES,
    val sortOrder: Int = 0,
    val oneTime: Boolean = false,
    val assignedChildIds: List<String> = emptyList(),
    val onTimeCompletions: Int = 0,
    val totalCompletions: Int = 0,
    val lastCompletedOnTime: Boolean = false,
    @ServerTimestamp val lastCompletedAt: Timestamp? = null,
    val childOnTimeCounts: Map<String, Int> = emptyMap(),
    val childTotalCounts: Map<String, Int> = emptyMap(),
    val segments: List<RoutineSegment> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedIconKey(): String {
        val explicit = iconKey.trim()
        if (explicit.isNotEmpty()) return explicit.take(40)
        val lastStepIcon = segments.lastOrNull()?.iconKey?.trim().orEmpty()
        return lastStepIcon.ifEmpty { "star" }.take(40)
    }

    @get:Exclude
    val totalDurationSeconds: Int
        get() = segments.sumOf { it.effectivePlannedSeconds }

    @get:Exclude
    val flexibleSegmentCount: Int
        get() = segments.count { it.flexible }

    /**
     * Empty `assignedChildIds` means shared with all children in the household.
     */
    fun isAssignedTo(childId: String?): Boolean {
        if (childId.isNullOrBlank()) return true
        return assignedChildIds.isEmpty() || childId in assignedChildIds
    }

    fun onTimeCountFor(childId: String?): Int {
        if (childId.isNullOrBlank()) return onTimeCompletions
        return childOnTimeCounts[childId] ?: if (childOnTimeCounts.isEmpty()) onTimeCompletions else 0
    }

    fun totalCountFor(childId: String?): Int {
        if (childId.isNullOrBlank()) return totalCompletions
        return childTotalCounts[childId] ?: if (childTotalCounts.isEmpty()) totalCompletions else 0
    }

    fun formattedTargetTime(): String {
        val hour12 = when {
            targetHour == 0 -> 12
            targetHour > 12 -> targetHour - 12
            else -> targetHour
        }
        val amPm = if (targetHour < 12) "AM" else "PM"
        return "%d:%02d %s".format(hour12, targetMinute, amPm)
    }

    fun isScheduledForDay(isoDay: Int): Boolean {
        val normalized = ScheduleDays.normalize(targetDays)
        return normalized.isEmpty() || isoDay in normalized
    }

    fun isScheduledToday(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val isoToday = ScheduleDays.fromCalendarDayOfWeek(cal.get(Calendar.DAY_OF_WEEK))
        return isScheduledForDay(isoToday)
    }

    fun formattedTargetDays(): String = ScheduleDays.formatSummary(targetDays)

    companion object {
        const val USE_DEFAULT_REMINDER_MINUTES = -1
        val REMINDER_LEAD_OPTIONS: List<Int> = listOf(0, 5, 10, 15, 30)
    }
}

object DefaultRoutines {

    fun morningPreschool(userId: String): Routine = Routine(
        userId = userId,
        title = "Morning Preschool",
        iconKey = "car",
        themeKey = "sunrise",
        targetTimeEnabled = true,
        targetHour = 8,
        targetMinute = 0,
        sortOrder = 0,
        oneTime = false,
        assignedChildIds = emptyList(),
        onTimeCompletions = 0,
        totalCompletions = 0,
        lastCompletedOnTime = false,
        segments = listOf(
            RoutineSegment(
                segmentId = "m_potty",
                title = "Potty",
                iconKey = "potty",
                durationSeconds = 180,
                colorKey = "sky",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = "m_brush_teeth",
                title = "Brush Teeth",
                iconKey = "brush_teeth",
                durationSeconds = 120,
                colorKey = "mint",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = "m_get_dressed",
                title = "Get Dressed",
                iconKey = "get_dressed",
                durationSeconds = 300,
                colorKey = "tangerine",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = "m_make_bed",
                title = "Make Bed",
                iconKey = "make_bed",
                durationSeconds = 120,
                colorKey = "lavender",
                flexible = false,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = "m_breakfast",
                title = "Eat Breakfast",
                iconKey = "breakfast",
                durationSeconds = 900,
                colorKey = "gold",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = "m_besitos",
                title = "Besitos",
                iconKey = "besitos",
                durationSeconds = 120,
                colorKey = "berry",
                flexible = false,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = "m_car",
                title = "Get in the Car",
                iconKey = "car",
                durationSeconds = 180,
                colorKey = "coral",
                flexible = false,
                soundCue = "fanfare"
            )
        )
    )

    fun bedtimeRoutine(userId: String): Routine = Routine(
        userId = userId,
        title = "Bedtime Routine",
        iconKey = "sleep",
        themeKey = "twilight",
        targetTimeEnabled = true,
        targetHour = 19,
        targetMinute = 30,
        sortOrder = 1,
        oneTime = false,
        assignedChildIds = emptyList(),
        onTimeCompletions = 0,
        totalCompletions = 0,
        lastCompletedOnTime = false,
        segments = listOf(
            RoutineSegment(
                segmentId = "b_potty",
                title = "Potty",
                iconKey = "potty",
                durationSeconds = 180,
                colorKey = "sky",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = "b_brush_teeth",
                title = "Brush Teeth",
                iconKey = "brush_teeth",
                durationSeconds = 180,
                colorKey = "mint",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = "b_bath",
                title = "Bath",
                iconKey = "bath",
                durationSeconds = 720,
                colorKey = "sky",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = "b_hairdryer",
                title = "Hairdryer",
                iconKey = "hairdryer",
                durationSeconds = 240,
                colorKey = "tangerine",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = "b_pyjamas",
                title = "Pyjamas",
                iconKey = "pyjamas",
                durationSeconds = 240,
                colorKey = "lavender",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = "b_books",
                title = "Books",
                iconKey = "book",
                durationSeconds = 1200,
                colorKey = "gold",
                flexible = true,
                soundCue = "twinkle",
                flexUnitCount = 4,
                flexUnitSeconds = 300
            ),
            RoutineSegment(
                segmentId = "b_lullaby",
                title = "Lullaby",
                iconKey = "lullaby",
                durationSeconds = 180,
                colorKey = "lavender",
                flexible = false,
                soundCue = "lullaby"
            ),
            RoutineSegment(
                segmentId = "b_besitos",
                title = "Besitos",
                iconKey = "besitos",
                durationSeconds = 120,
                colorKey = "berry",
                flexible = false,
                soundCue = "lullaby"
            ),
            RoutineSegment(
                segmentId = "b_sleep",
                title = "Sleep",
                iconKey = "sleep",
                durationSeconds = 120,
                colorKey = "periwinkle",
                flexible = false,
                soundCue = "lullaby"
            )
        )
    )
}

object OneTimeTemplates {

    fun bakingCookies(userId: String): Routine = Routine(
        userId = userId,
        title = "Baking Cookies",
        iconKey = "cookie",
        themeKey = "sunshine",
        targetTimeEnabled = false,
        oneTime = true,
        segments = listOf(
            RoutineSegment(
                segmentId = newId("bake_wash"),
                title = "Wash Hands",
                iconKey = "wash_hands",
                durationSeconds = 120,
                colorKey = "sky",
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = newId("bake_mix"),
                title = "Mix the Dough",
                iconKey = "mixing_bowl",
                durationSeconds = 600,
                colorKey = "tangerine",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("bake_shapes"),
                title = "Roll & Scoop",
                iconKey = "cookie",
                durationSeconds = 480,
                colorKey = "gold",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = newId("bake_oven"),
                title = "Bake in Oven",
                iconKey = "oven",
                durationSeconds = 720,
                colorKey = "coral",
                flexible = false,
                soundCue = "fanfare"
            ),
            RoutineSegment(
                segmentId = newId("bake_cool"),
                title = "Cool & Tidy",
                iconKey = "tidy_up",
                durationSeconds = 300,
                colorKey = "mint",
                flexible = true,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("bake_eat"),
                title = "Eat Cookies!",
                iconKey = "cookie",
                durationSeconds = 300,
                colorKey = "berry",
                flexible = false,
                soundCue = "fanfare"
            )
        )
    )

    fun artAndCrafts(userId: String): Routine = Routine(
        userId = userId,
        title = "Art & Crafts",
        iconKey = "wash_hands",
        themeKey = "berry",
        targetTimeEnabled = false,
        oneTime = true,
        segments = listOf(
            RoutineSegment(
                segmentId = newId("art_setup"),
                title = "Set Up Paper",
                iconKey = "craft_scissors",
                durationSeconds = 180,
                colorKey = "sky",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("art_paint"),
                title = "Draw & Paint",
                iconKey = "paint",
                durationSeconds = 900,
                colorKey = "berry",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = newId("art_show"),
                title = "Show & Tell",
                iconKey = "camera",
                durationSeconds = 180,
                colorKey = "gold",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = newId("art_clean"),
                title = "Wash & Put Away",
                iconKey = "wash_hands",
                durationSeconds = 240,
                colorKey = "mint",
                flexible = false,
                soundCue = "bubbles"
            )
        )
    )

    fun tidyUpBlitz(userId: String): Routine = Routine(
        userId = userId,
        title = "Tidy-Up Blitz",
        iconKey = "dance",
        themeKey = "meadow",
        targetTimeEnabled = false,
        oneTime = true,
        segments = listOf(
            RoutineSegment(
                segmentId = newId("tidy_toys"),
                title = "Pick Up Toys",
                iconKey = "toys",
                durationSeconds = 300,
                colorKey = "mint",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("tidy_books"),
                title = "Books on Shelf",
                iconKey = "book",
                durationSeconds = 180,
                colorKey = "gold",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("tidy_laundry"),
                title = "Clothes in Basket",
                iconKey = "laundry",
                durationSeconds = 180,
                colorKey = "sky",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("tidy_dance"),
                title = "Victory Dance",
                iconKey = "dance",
                durationSeconds = 120,
                colorKey = "berry",
                flexible = true,
                soundCue = "fanfare"
            )
        )
    )

    fun blankOneTime(userId: String): Routine = Routine(
        userId = userId,
        title = "",
        iconKey = "sparkle",
        themeKey = "ocean",
        targetTimeEnabled = false,
        oneTime = true,
        segments = listOf(
            RoutineSegment(
                segmentId = newId("ot_step1"),
                title = "Get Ready",
                iconKey = "star",
                durationSeconds = 300,
                colorKey = "sky",
                flexible = false,
                soundCue = "chime"
            ),
            RoutineSegment(
                segmentId = newId("ot_step2"),
                title = "Activity Time",
                iconKey = "sparkle",
                durationSeconds = 600,
                colorKey = "sky",
                flexible = true,
                soundCue = "twinkle"
            )
        )
    )

    private fun newId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(8)}"
}
