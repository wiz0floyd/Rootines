package com.example.timer

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores an active routine timer's live notification and reschedules persisted start-time
 * reminders after a phone reboot, app update, time/timezone change, or exact-alarm grant.
 * Uses direct NotificationManagerCompat.notify() instead of starting a foreground service
 * from BOOT_COMPLETED to comply cleanly with Android 15+ background FGS restrictions.
 */
class RoutineBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val isSupported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        if (!isSupported) return

        val appCtx = context.applicationContext
        // Clear cached server clock offset whenever the phone reboots or system time/timezone changes
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            LiveTimerSyncBridge.clearCachedClockOffset(appCtx)
        }
        // Always reschedule start-time reminders synchronously from persisted local mirror
        RoutineReminderScheduler.rescheduleFromPersisted(appCtx)

        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val controller = ActiveTimerController.getInstance(appCtx)
                val restored = controller.ensureRestoredFromDiskAsync(allowStartForegroundService = false)
                if (restored) {
                    val state = controller.uiState.value
                    if (state.routine != null && !state.isFinished) {
                        RoutineNotificationHelper.postOrUpdateDirect(
                            context = appCtx,
                            state = state,
                            segmentEndEpochMillis = controller.segmentEndEpochMillis,
                            otherActiveCount = controller.otherActiveSessionsCount
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
