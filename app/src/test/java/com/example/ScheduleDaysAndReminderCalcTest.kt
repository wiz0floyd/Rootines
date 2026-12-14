package com.example

import com.example.data.DefaultRoutines
import com.example.data.NonDestructiveSyncMerger
import com.example.data.Routine
import com.example.data.RoutineBackupCodec
import com.example.data.RoutineSegment
import com.example.data.ScheduleDays
import com.example.domain.RoutineReminderCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

/**
 * Unit tests for Scheduled Days of the Week (AC-DW1, AC-DW3), Start-Time Reminder calculations
 * (AC-SR1, AC-SR2), JSON backup backwards compatibility, and non-destructive sync merge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScheduleDaysAndReminderCalcTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun epochUtc(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun sampleRoutine(
        targetHour: Int = 8,
        targetMinute: Int = 0,
        durationSeconds: Int = 1800,
        targetDays: List<Int> = emptyList(),
        targetTimeEnabled: Boolean = true,
        startReminderEnabled: Boolean = true,
        startReminderMinutesBefore: Int = Routine.USE_DEFAULT_REMINDER_MINUTES,
        oneTime: Boolean = false
    ): Routine = Routine(
        id = "r_test",
        userId = "u1",
        title = "Morning Preschool",
        targetTimeEnabled = targetTimeEnabled,
        targetHour = targetHour,
        targetMinute = targetMinute,
        targetDays = targetDays,
        startReminderEnabled = startReminderEnabled,
        startReminderMinutesBefore = startReminderMinutesBefore,
        oneTime = oneTime,
        segments = listOf(
            RoutineSegment(
                segmentId = "s1",
                title = "Get Ready",
                durationSeconds = durationSeconds
            )
        )
    )

    @Test
    fun acDw1_emptyTargetDaysMeansEveryDayAndAllSevenNormalizeToEmpty() {
        val daily = sampleRoutine(targetDays = emptyList())
        for (day in 1..7) {
            assertTrue("Empty targetDays should match day $day", daily.isScheduledForDay(day))
        }
        assertEquals("Daily", daily.formattedTargetDays())

        val allSevenNormalized = ScheduleDays.normalize(listOf(7, 6, 5, 4, 3, 2, 1))
        assertEquals(emptyList<Int>(), allSevenNormalized)

        val weekdays = sampleRoutine(targetDays = ScheduleDays.WEEKDAYS)
        assertEquals("Weekdays", weekdays.formattedTargetDays())
        assertTrue(weekdays.isScheduledForDay(ScheduleDays.MONDAY))
        assertFalse(weekdays.isScheduledForDay(ScheduleDays.SATURDAY))
        assertFalse(weekdays.isScheduledForDay(ScheduleDays.SUNDAY))

        val weekends = sampleRoutine(targetDays = ScheduleDays.WEEKENDS)
        assertEquals("Weekends", weekends.formattedTargetDays())

        val mwf = sampleRoutine(targetDays = listOf(ScheduleDays.MONDAY, ScheduleDays.WEDNESDAY, ScheduleDays.FRIDAY))
        assertEquals("Mon, Wed, Fri", mwf.formattedTargetDays())
    }

    @Test
    fun acSr1_computesRecommendedStartAndReminderTriggerIncludingMidnightRollover() {
        // 2026-12-14 is a Monday
        val nowMon6Am = epochUtc(2026, Calendar.DECEMBER, 14, 6, 0)
        val routine = sampleRoutine(
            targetHour = 8,
            targetMinute = 0,
            durationSeconds = 1800, // 30 min -> start by 7:30 AM
            startReminderMinutesBefore = 5 // remind at 7:25 AM
        )

        val occ = RoutineReminderCalculator.computeNextOccurrence(
            routine = routine,
            defaultLeadMinutes = 10,
            nowMillis = nowMon6Am,
            timeZone = utc
        )
        assertNotNull(occ)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 14, 8, 0), occ!!.targetFinishEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 14, 7, 30), occ.recommendedStartEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 14, 7, 25), occ.triggerEpochMillis)
        assertEquals(5, occ.leadMinutes)

        // Midnight rollover: target 12:15 AM, 30 min duration -> start 11:45 PM previous day, 10 min lead -> 11:35 PM
        val (startH, startM) = RoutineReminderCalculator.computeRecommendedStartClock(0, 15, 1800)
        assertEquals(23 to 45, startH to startM)
        val (remH, remM) = RoutineReminderCalculator.computeReminderClock(0, 15, 1800, 10)
        assertEquals(23 to 35, remH to remM)

        // Check midnight rollover epoch on Tuesday 12:15 AM triggered Monday 11:35 PM
        val lateNight = sampleRoutine(
            targetHour = 0,
            targetMinute = 15,
            durationSeconds = 1800,
            targetDays = listOf(ScheduleDays.TUESDAY),
            startReminderMinutesBefore = 10
        )
        val nowMon2300 = epochUtc(2026, Calendar.DECEMBER, 14, 23, 0)
        val lateOcc = RoutineReminderCalculator.computeNextOccurrence(lateNight, 5, nowMon2300, utc)
        assertNotNull(lateOcc)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 15, 0, 15), lateOcc!!.targetFinishEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 14, 23, 45), lateOcc.recommendedStartEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 14, 23, 35), lateOcc.triggerEpochMillis)
    }

    @Test
    fun acSr2_resolvesAppDefaultVersusPerRoutineLeadMinutes() {
        val usingDefault = sampleRoutine(startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES)
        assertEquals(10, RoutineReminderCalculator.resolveLeadMinutes(usingDefault, defaultLeadMinutes = 10))
        assertEquals(0, RoutineReminderCalculator.resolveLeadMinutes(usingDefault, defaultLeadMinutes = 0))

        val override15 = sampleRoutine(startReminderMinutesBefore = 15)
        assertEquals(15, RoutineReminderCalculator.resolveLeadMinutes(override15, defaultLeadMinutes = 10))

        val disabled = sampleRoutine(startReminderEnabled = false)
        assertNull(
            RoutineReminderCalculator.computeNextOccurrence(
                routine = disabled,
                defaultLeadMinutes = 5,
                nowMillis = epochUtc(2026, Calendar.DECEMBER, 14, 6, 0),
                timeZone = utc
            )
        )
    }

    @Test
    fun acDw3_nextReminderSkipsWeekendForWeekdayRoutine() {
        // 2026-12-18 is Friday
        val fri8Am = epochUtc(2026, Calendar.DECEMBER, 18, 8, 0)
        val weekdayRoutine = sampleRoutine(
            targetHour = 8,
            targetMinute = 0,
            durationSeconds = 1800,
            targetDays = ScheduleDays.WEEKDAYS,
            startReminderMinutesBefore = 5
        )

        val next = RoutineReminderCalculator.computeNextOccurrence(
            routine = weekdayRoutine,
            defaultLeadMinutes = 5,
            nowMillis = fri8Am,
            timeZone = utc
        )
        assertNotNull(next)
        // Next weekday is Monday, Dec 21, 2026 -> trigger 7:25 AM UTC
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 21, 7, 25), next!!.triggerEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 21, 7, 30), next.recommendedStartEpochMillis)
        assertEquals(epochUtc(2026, Calendar.DECEMBER, 21, 8, 0), next.targetFinishEpochMillis)
    }

    @Test
    fun backupCodecAndSyncMergerPreserveScheduleDaysAndReminderFields() {
        val original = DefaultRoutines.morningPreschool("u1").copy(
            id = "r_morning",
            targetDays = listOf(ScheduleDays.MONDAY, ScheduleDays.WEDNESDAY, ScheduleDays.FRIDAY),
            startReminderEnabled = true,
            startReminderMinutesBefore = 15
        )
        val json = RoutineBackupCodec.encode(listOf(original))
        val decoded = RoutineBackupCodec.decode(json, "u1").single()
        assertEquals(listOf(1, 3, 5), decoded.targetDays)
        assertTrue(decoded.startReminderEnabled)
        assertEquals(15, decoded.startReminderMinutesBefore)

        // Legacy backup without new fields decodes safely with backwards-compatible defaults
        val legacyJson = """
            {
              "app": "Rootines",
              "version": 3,
              "routines": [{
                "id": "r_old",
                "title": "Legacy Routine",
                "themeKey": "meadow",
                "targetTimeEnabled": true,
                "targetHour": 7,
                "targetMinute": 45,
                "segments": [{"segmentId": "s1", "title": "Brush", "iconKey": "brush_teeth", "durationSeconds": 120, "colorKey": "mint", "flexible": false, "soundCue": "chime"}]
              }]
            }
        """.trimIndent()
        val legacyDecoded = RoutineBackupCodec.decode(legacyJson, "u1").single()
        assertEquals(emptyList<Int>(), legacyDecoded.targetDays)
        assertFalse(legacyDecoded.startReminderEnabled)
        assertEquals(Routine.USE_DEFAULT_REMINDER_MINUTES, legacyDecoded.startReminderMinutesBefore)

        // NonDestructiveSyncMerger preserves local schedule & reminder fields when useLocalMetadata = true
        val cloudCopy = original.copy(
            targetDays = emptyList(),
            startReminderEnabled = false,
            startReminderMinutesBefore = -1
        )
        val (merged, _) = NonDestructiveSyncMerger.mergeRoutineProgressMonotonically(
            local = original,
            cloud = cloudCopy,
            useLocalMetadata = true
        )
        assertEquals(listOf(1, 3, 5), merged.targetDays)
        assertTrue(merged.startReminderEnabled)
        assertEquals(15, merged.startReminderMinutesBefore)
    }
}
