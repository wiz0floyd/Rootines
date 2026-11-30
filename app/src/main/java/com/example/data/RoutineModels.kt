package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.UUID

@Keep
@IgnoreExtraProperties
data class RoutineSegment(
    val segmentId: String = "",
    val title: String = "",
    val iconKey: String = "star",
    val durationSeconds: Int = 180,
    val colorKey: String = "mint",
    val flexible: Boolean = false,
    val soundCue: String = "chime"
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "segmentId" to segmentId.ifBlank { UUID.randomUUID().toString() },
        "title" to title.trim().take(40),
        "iconKey" to iconKey.ifBlank { "star" }.take(40),
        "durationSeconds" to durationSeconds.coerceIn(30, 3600),
        "colorKey" to colorKey.ifBlank { "mint" }.take(30),
        "flexible" to flexible,
        "soundCue" to soundCue.ifBlank { "chime" }.take(30)
    )
}

@Keep
@IgnoreExtraProperties
data class Routine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val themeKey: String = "meadow",
    val targetTimeEnabled: Boolean = false,
    val targetHour: Int = 8,
    val targetMinute: Int = 0,
    val sortOrder: Int = 0,
    val onTimeCompletions: Int = 0,
    val totalCompletions: Int = 0,
    val lastCompletedOnTime: Boolean = false,
    @ServerTimestamp val lastCompletedAt: Timestamp? = null,
    val segments: List<RoutineSegment> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val totalDurationSeconds: Int
        get() = segments.sumOf { it.durationSeconds }

    val flexibleSegmentCount: Int
        get() = segments.count { it.flexible }

    fun formattedTargetTime(): String {
        val hour12 = when {
            targetHour == 0 -> 12
            targetHour > 12 -> targetHour - 12
            else -> targetHour
        }
        val amPm = if (targetHour < 12) "AM" else "PM"
        return "%d:%02d %s".format(hour12, targetMinute, amPm)
    }
}

object DefaultRoutines {

    fun morningPreschool(userId: String): Routine = Routine(
        userId = userId,
        title = "Morning Preschool",
        themeKey = "sunrise",
        targetTimeEnabled = true,
        targetHour = 8,
        targetMinute = 0,
        sortOrder = 0,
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
        themeKey = "twilight",
        targetTimeEnabled = true,
        targetHour = 19,
        targetMinute = 30,
        sortOrder = 1,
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
                segmentId = "b_book_1",
                title = "Book 1",
                iconKey = "book",
                durationSeconds = 240,
                colorKey = "gold",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = "b_book_2",
                title = "Book 2",
                iconKey = "book",
                durationSeconds = 240,
                colorKey = "coral",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = "b_book_3",
                title = "Book 3",
                iconKey = "book",
                durationSeconds = 240,
                colorKey = "mint",
                flexible = true,
                soundCue = "twinkle"
            ),
            RoutineSegment(
                segmentId = "b_book_4",
                title = "Book 4",
                iconKey = "book",
                durationSeconds = 240,
                colorKey = "periwinkle",
                flexible = true,
                soundCue = "twinkle"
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
