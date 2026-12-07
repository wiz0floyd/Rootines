package com.example.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores an active routine timer's live notification after a phone reboot or app update.
 * Uses direct NotificationManagerCompat.notify() instead of starting a foreground service
 * from BOOT_COMPLETED to comply cleanly with Android 15+ background FGS restrictions.
 */
class RoutineBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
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
