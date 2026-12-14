package com.example.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.ScheduleDays
import com.example.domain.RoutineReminderCalculator
import org.json.JSONArray
import org.json.JSONObject

data class PersistedReminderSchedule(
    val routineId: String,
    val title: String,
    val targetHour: Int,
    val targetMinute: Int,
    val targetDays: List<Int>,
    val totalDurationSeconds: Int,
    val startReminderMinutesBefore: Int,
    val oneTime: Boolean
) {
    fun toStubRoutine(): Routine = Routine(
        id = routineId,
        title = title,
        targetTimeEnabled = true,
        targetHour = targetHour,
        targetMinute = targetMinute,
        targetDays = targetDays,
        startReminderEnabled = true,
        startReminderMinutesBefore = startReminderMinutesBefore,
        oneTime = oneTime,
        segments = listOf(
            RoutineSegment(
                segmentId = "stub_$routineId",
                title = title,
                durationSeconds = totalDurationSeconds.coerceAtLeast(30)
            )
        )
    )
}

/**
 * Schedules and cancels Android [AlarmManager] start-time reminders for routines with
 * Target Finish Time enabled, mirroring eligible schedules locally so reboots and timezone
 * changes reschedule seamlessly offline.
 */
object RoutineReminderScheduler {

    private const val TAG = "RoutineReminderSched"
    private const val PREFS_NAME = "rootines_reminder_schedules"
    private const val KEY_SCHEDULES_JSON = "schedules_json"
    private const val KEY_SCHEDULED_IDS = "scheduled_ids"

    fun requestCodeForRoutine(routineId: String): Int =
        30_000 + (routineId.hashCode() and 0x7FFF)

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
    }

    fun syncAll(
        context: Context,
        routines: List<Routine>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val eligible = routines
            .filter { it.id.isNotBlank() && it.targetTimeEnabled && it.startReminderEnabled && it.segments.isNotEmpty() }
            .map { r ->
                PersistedReminderSchedule(
                    routineId = r.id,
                    title = r.title.trim().ifBlank { "Routine" },
                    targetHour = r.targetHour.coerceIn(0, 23),
                    targetMinute = r.targetMinute.coerceIn(0, 59),
                    targetDays = ScheduleDays.normalize(r.targetDays),
                    totalDurationSeconds = r.totalDurationSeconds.coerceAtLeast(30),
                    startReminderMinutesBefore = r.startReminderMinutesBefore.coerceIn(
                        Routine.USE_DEFAULT_REMINDER_MINUTES,
                        120
                    ),
                    oneTime = r.oneTime
                )
            }

        val previousIds = getPreviouslyScheduledIds(appCtx)
        savePersistedSchedules(appCtx, eligible)
        val currentIds = eligible.map { it.routineId }.toSet()

        // Cancel alarms for routines removed or disabled
        (previousIds - currentIds).forEach { staleId ->
            cancelAlarmForRoutine(appCtx, staleId)
        }

        val settings = NotificationSettingsStore.current(appCtx)
        if (!settings.canShowStartReminders) {
            currentIds.forEach { cancelAlarmForRoutine(appCtx, it) }
            saveScheduledIds(appCtx, emptySet())
            return
        }

        val activeScheduledIds = mutableSetOf<String>()
        for (schedule in eligible) {
            if (scheduleOne(appCtx, schedule, settings.defaultReminderLeadMinutes, nowMillis)) {
                activeScheduledIds.add(schedule.routineId)
            } else {
                cancelAlarmForRoutine(appCtx, schedule.routineId)
            }
        }
        saveScheduledIds(appCtx, activeScheduledIds)
    }

    fun rescheduleFromPersisted(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val schedules = getPersistedSchedules(appCtx)
        val previousIds = getPreviouslyScheduledIds(appCtx)
        val settings = NotificationSettingsStore.current(appCtx)

        if (!settings.canShowStartReminders) {
            (previousIds + schedules.map { it.routineId }).forEach { cancelAlarmForRoutine(appCtx, it) }
            saveScheduledIds(appCtx, emptySet())
            return
        }

        val activeScheduledIds = mutableSetOf<String>()
        for (schedule in schedules) {
            if (scheduleOne(appCtx, schedule, settings.defaultReminderLeadMinutes, nowMillis)) {
                activeScheduledIds.add(schedule.routineId)
            } else {
                cancelAlarmForRoutine(appCtx, schedule.routineId)
            }
        }
        (previousIds - activeScheduledIds).forEach { cancelAlarmForRoutine(appCtx, it) }
        saveScheduledIds(appCtx, activeScheduledIds)
    }

    fun rescheduleSingle(
        context: Context,
        routineId: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext
        val settings = NotificationSettingsStore.current(appCtx)
        if (!settings.canShowStartReminders) {
            cancelAlarmForRoutine(appCtx, routineId)
            return
        }
        val schedule = getPersistedSchedules(appCtx).firstOrNull { it.routineId == routineId } ?: return
        if (schedule.oneTime) {
            cancelAlarmForRoutine(appCtx, routineId)
            return
        }
        // Advance baseline slightly past trigger so we reliably pick the NEXT occurrence
        scheduleOne(appCtx, schedule, settings.defaultReminderLeadMinutes, nowMillis + 60_000L)
    }

    fun cancelAll(context: Context) {
        val appCtx = context.applicationContext
        val allIds = getPreviouslyScheduledIds(appCtx) + getPersistedSchedules(appCtx).map { it.routineId }
        allIds.forEach { cancelAlarmForRoutine(appCtx, it) }
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun getPersistedSchedules(context: Context): List<PersistedReminderSchedule> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SCHEDULES_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("routineId", "").trim()
                    if (id.isEmpty()) continue
                    val daysArr = obj.optJSONArray("targetDays")
                    val days = mutableListOf<Int>()
                    if (daysArr != null) {
                        for (j in 0 until daysArr.length()) {
                            days.add(daysArr.optInt(j, -1))
                        }
                    }
                    add(
                        PersistedReminderSchedule(
                            routineId = id,
                            title = obj.optString("title", "Routine"),
                            targetHour = obj.optInt("targetHour", 8).coerceIn(0, 23),
                            targetMinute = obj.optInt("targetMinute", 0).coerceIn(0, 59),
                            targetDays = ScheduleDays.normalize(days),
                            totalDurationSeconds = obj.optInt("totalDurationSeconds", 300).coerceAtLeast(30),
                            startReminderMinutesBefore = obj.optInt(
                                "startReminderMinutesBefore",
                                Routine.USE_DEFAULT_REMINDER_MINUTES
                            ).coerceIn(Routine.USE_DEFAULT_REMINDER_MINUTES, 120),
                            oneTime = obj.optBoolean("oneTime", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun scheduleOne(
        context: Context,
        schedule: PersistedReminderSchedule,
        defaultLeadMinutes: Int,
        nowMillis: Long
    ): Boolean {
        val occurrence = RoutineReminderCalculator.computeNextOccurrence(
            routine = schedule.toStubRoutine(),
            defaultLeadMinutes = defaultLeadMinutes,
            nowMillis = nowMillis
        ) ?: return false

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pendingIntent = buildPendingIntent(
            context = context,
            routineId = schedule.routineId,
            routineTitle = schedule.title,
            recommendedStartMillis = occurrence.recommendedStartEpochMillis,
            targetFinishMillis = occurrence.targetFinishEpochMillis,
            leadMinutes = occurrence.leadMinutes
        )

        return try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    occurrence.triggerEpochMillis,
                    pendingIntent
                )
            } else {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    occurrence.triggerEpochMillis,
                    pendingIntent
                )
            }
            true
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm permission revoked; falling back to inexact allow-while-idle", se)
            runCatching {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    occurrence.triggerEpochMillis,
                    pendingIntent
                )
                true
            }.getOrDefault(false)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule start reminder for ${schedule.routineId}", e)
            false
        }
    }

    private fun cancelAlarmForRoutine(context: Context, routineId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, RoutineReminderReceiver::class.java).apply {
            action = RoutineReminderReceiver.ACTION_START_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCodeForRoutine(routineId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildPendingIntent(
        context: Context,
        routineId: String,
        routineTitle: String,
        recommendedStartMillis: Long,
        targetFinishMillis: Long,
        leadMinutes: Int
    ): PendingIntent {
        val intent = Intent(context, RoutineReminderReceiver::class.java).apply {
            action = RoutineReminderReceiver.ACTION_START_REMINDER
            putExtra(RoutineReminderReceiver.EXTRA_ROUTINE_ID, routineId)
            putExtra(RoutineReminderReceiver.EXTRA_ROUTINE_TITLE, routineTitle)
            putExtra(RoutineReminderReceiver.EXTRA_RECOMMENDED_START_MILLIS, recommendedStartMillis)
            putExtra(RoutineReminderReceiver.EXTRA_TARGET_FINISH_MILLIS, targetFinishMillis)
            putExtra(RoutineReminderReceiver.EXTRA_LEAD_MINUTES, leadMinutes)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeForRoutine(routineId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun savePersistedSchedules(context: Context, schedules: List<PersistedReminderSchedule>) {
        val arr = JSONArray()
        schedules.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("routineId", s.routineId)
                    put("title", s.title)
                    put("targetHour", s.targetHour)
                    put("targetMinute", s.targetMinute)
                    put("targetDays", JSONArray().apply { s.targetDays.forEach { put(it) } })
                    put("totalDurationSeconds", s.totalDurationSeconds)
                    put("startReminderMinutesBefore", s.startReminderMinutesBefore)
                    put("oneTime", s.oneTime)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SCHEDULES_JSON, arr.toString())
            .apply()
    }

    private fun getPreviouslyScheduledIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_SCHEDULED_IDS, emptySet())
            ?.toSet()
            ?: emptySet()

    private fun saveScheduledIds(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_SCHEDULED_IDS, ids)
            .apply()
    }
}
