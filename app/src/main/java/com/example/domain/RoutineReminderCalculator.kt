package com.example.domain

import com.example.data.Routine
import com.example.data.ScheduleDays
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class NextReminderOccurrence(
    val routineId: String,
    val triggerEpochMillis: Long,
    val recommendedStartEpochMillis: Long,
    val targetFinishEpochMillis: Long,
    val leadMinutes: Int
)

/**
 * Pure domain calculator for start-time reminders on routines with a scheduled Target Finish Time.
 *
 * Formula:
 * - recommendedStart = targetFinishTime - totalDurationSeconds
 * - reminderTrigger  = recommendedStart - effectiveLeadMinutes
 *
 * Handles midnight rollover cleanly and skips unscheduled days of the week.
 */
object RoutineReminderCalculator {

    private const val MIN_FUTURE_MARGIN_MILLIS = 1_000L

    fun resolveLeadMinutes(routine: Routine, defaultLeadMinutes: Int): Int {
        val raw = if (routine.startReminderMinutesBefore == Routine.USE_DEFAULT_REMINDER_MINUTES) {
            defaultLeadMinutes
        } else {
            routine.startReminderMinutesBefore
        }
        return raw.coerceIn(0, 120)
    }

    /**
     * Computes wall-clock (hour24, minute) when a routine should start to finish on time,
     * wrapping cleanly across midnight.
     */
    fun computeRecommendedStartClock(
        targetHour: Int,
        targetMinute: Int,
        totalDurationSeconds: Int
    ): Pair<Int, Int> {
        val targetTotalMinutes = targetHour.coerceIn(0, 23) * 60 + targetMinute.coerceIn(0, 59)
        val durationMinutes = (totalDurationSeconds.coerceAtLeast(0) + 59) / 60
        val startMinutes = Math.floorMod(targetTotalMinutes - durationMinutes, 24 * 60)
        return (startMinutes / 60) to (startMinutes % 60)
    }

    /**
     * Computes wall-clock (hour24, minute) when the start-time reminder will fire,
     * wrapping cleanly across midnight.
     */
    fun computeReminderClock(
        targetHour: Int,
        targetMinute: Int,
        totalDurationSeconds: Int,
        leadMinutes: Int
    ): Pair<Int, Int> {
        val targetTotalMinutes = targetHour.coerceIn(0, 23) * 60 + targetMinute.coerceIn(0, 59)
        val durationMinutes = (totalDurationSeconds.coerceAtLeast(0) + 59) / 60
        val reminderMinutes = Math.floorMod(
            targetTotalMinutes - durationMinutes - leadMinutes.coerceIn(0, 120),
            24 * 60
        )
        return (reminderMinutes / 60) to (reminderMinutes % 60)
    }

    fun formatClock12Hour(hour24: Int, minute: Int): String {
        val safeHour = hour24.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val hour12 = when {
            safeHour == 0 -> 12
            safeHour > 12 -> safeHour - 12
            else -> safeHour
        }
        val amPm = if (safeHour < 12) "AM" else "PM"
        return String.format(Locale.US, "%d:%02d %s", hour12, safeMinute, amPm)
    }

    /**
     * Computes the earliest strictly future reminder trigger for [routine], honoring its
     * [Routine.targetDays] weekly schedule (on the target finish date) and midnight crossings.
     */
    fun computeNextOccurrence(
        routine: Routine,
        defaultLeadMinutes: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): NextReminderOccurrence? {
        if (!routine.targetTimeEnabled || !routine.startReminderEnabled || routine.segments.isEmpty()) {
            return null
        }

        val leadMinutes = resolveLeadMinutes(routine, defaultLeadMinutes)
        val durationMillis = routine.totalDurationSeconds.coerceAtLeast(0) * 1_000L
        val leadMillis = leadMinutes * 60_000L
        val maxDayOffset = if (routine.oneTime) 1 else 8

        val baseCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, routine.targetHour.coerceIn(0, 23))
            set(Calendar.MINUTE, routine.targetMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        for (dayOffset in 0..maxDayOffset) {
            val candidateFinish = (baseCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            if (!routine.oneTime) {
                val isoDay = ScheduleDays.fromCalendarDayOfWeek(candidateFinish.get(Calendar.DAY_OF_WEEK))
                if (!routine.isScheduledForDay(isoDay)) continue
            }

            val finishMillis = candidateFinish.timeInMillis
            val recommendedStartMillis = finishMillis - durationMillis
            val triggerMillis = recommendedStartMillis - leadMillis

            if (triggerMillis > nowMillis + MIN_FUTURE_MARGIN_MILLIS) {
                return NextReminderOccurrence(
                    routineId = routine.id,
                    triggerEpochMillis = triggerMillis,
                    recommendedStartEpochMillis = recommendedStartMillis,
                    targetFinishEpochMillis = finishMillis,
                    leadMinutes = leadMinutes
                )
            }
        }
        return null
    }
}
