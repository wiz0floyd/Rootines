package com.example.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles "Done" and "Pause / Resume" quick action taps directly from the active routine
 * live notification without forcing the user to open the app.
 */
class RoutineNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != RoutineNotificationHelper.ACTION_MARK_DONE &&
            action != RoutineNotificationHelper.ACTION_TOGGLE_PAUSE
        ) {
            return
        }

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val controller = ActiveTimerController.getInstance(appCtx)
                val restored = controller.ensureRestoredFromDiskAsync(allowStartForegroundService = false)
                if (!restored) {
                    RoutineNotificationHelper.cancelActiveNotification(appCtx)
                    return@launch
                }
                when (action) {
                    RoutineNotificationHelper.ACTION_MARK_DONE -> {
                        controller.markStepDone(fromNotification = true)
                    }
                    RoutineNotificationHelper.ACTION_TOGGLE_PAUSE -> {
                        controller.togglePause(fromNotification = true)
                    }
                }
                withTimeoutOrNull(8_000L) {
                    controller.awaitPendingPersistence()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
