package com.example.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives scheduled start-time reminder alarms, suppresses alerts if the routine is already
 * running, posts the reminder notification with a "Start Now" quick action, and reschedules
 * the next occurrence for recurring routines.
 */
class RoutineReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_START_REMINDER) return
        val appCtx = context.applicationContext
        val routineId = intent.getStringExtra(EXTRA_ROUTINE_ID)?.trim().orEmpty()
        if (routineId.isEmpty()) return

        val routineTitle = intent.getStringExtra(EXTRA_ROUTINE_TITLE)?.trim().orEmpty()
            .ifBlank { "Routine" }
        val recommendedStartMillis = intent.getLongExtra(EXTRA_RECOMMENDED_START_MILLIS, 0L)
        val targetFinishMillis = intent.getLongExtra(EXTRA_TARGET_FINISH_MILLIS, 0L)
        val leadMinutes = intent.getIntExtra(EXTRA_LEAD_MINUTES, 0).coerceAtLeast(0)

        val settings = NotificationSettingsStore.current(appCtx)
        val controller = ActiveTimerController.getInstance(appCtx)
        val alreadyRunning = controller.isRoutineCurrentlyRunning(routineId)

        if (settings.canShowStartReminders && !alreadyRunning) {
            RoutineNotificationHelper.postStartReminderNotification(
                context = appCtx,
                routineId = routineId,
                routineTitle = routineTitle,
                recommendedStartMillis = recommendedStartMillis,
                targetFinishMillis = targetFinishMillis,
                leadMinutes = leadMinutes
            )
        }

        RoutineReminderScheduler.rescheduleSingle(appCtx, routineId)
    }

    companion object {
        const val ACTION_START_REMINDER = "com.example.action.START_ROUTINE_REMINDER"
        const val EXTRA_ROUTINE_ID = "com.example.extra.REMINDER_ROUTINE_ID"
        const val EXTRA_ROUTINE_TITLE = "com.example.extra.REMINDER_ROUTINE_TITLE"
        const val EXTRA_RECOMMENDED_START_MILLIS = "com.example.extra.REMINDER_START_MILLIS"
        const val EXTRA_TARGET_FINISH_MILLIS = "com.example.extra.REMINDER_FINISH_MILLIS"
        const val EXTRA_LEAD_MINUTES = "com.example.extra.REMINDER_LEAD_MINUTES"
    }
}
