package com.example.timer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service keeping the active routine card's live progress bar notification
 * updated every second while the app is backgrounded or screen is off.
 */
class RoutineTimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updateJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP ||
            !NotificationSettingsStore.current(applicationContext).canShowActiveTimer
        ) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val controller = ActiveTimerController.getInstance(applicationContext)
        val restored = controller.ensureRestoredFromDisk(allowStartForegroundService = false)
        val state = controller.uiState.value
        if (!restored || state.routine == null || state.isFinished) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val notification = RoutineNotificationHelper.buildActiveNotification(
            context = applicationContext,
            state = state,
            segmentEndEpochMillis = controller.segmentEndEpochMillis,
            otherActiveCount = controller.otherActiveSessionsCount,
            isLiveTickingActive = true
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID, notification)
            }
            isForegroundRunning = true
        } catch (e: Exception) {
            isForegroundRunning = false
            Log.w(TAG, "Unable to enter foreground; posting direct notification instead", e)
            RoutineNotificationHelper.postOrUpdateDirect(
                context = applicationContext,
                state = state,
                segmentEndEpochMillis = controller.segmentEndEpochMillis,
                otherActiveCount = controller.otherActiveSessionsCount,
                isLiveTickingActive = false
            )
            stopSelf()
            return START_NOT_STICKY
        }

        startNotificationUpdater(controller)
        return START_STICKY
    }

    private fun startNotificationUpdater(controller: ActiveTimerController) {
        updateJob?.cancel()
        updateJob = serviceScope.launch {
            while (isActive) {
                controller.recomputeTimingNow()
                val current = controller.uiState.value
                if (current.routine == null || current.isFinished) {
                    stopSelfCleanly()
                    break
                }
                RoutineNotificationHelper.postOrUpdateDirect(
                    context = applicationContext,
                    state = current,
                    segmentEndEpochMillis = controller.segmentEndEpochMillis,
                    otherActiveCount = controller.otherActiveSessionsCount,
                    isLiveTickingActive = true
                )
                delay(1000L)
            }
        }
    }

    private fun stopSelfCleanly() {
        isForegroundRunning = false
        updateJob?.cancel()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
            // Ignore if not currently in foreground
        }
        RoutineNotificationHelper.cancelActiveNotification(applicationContext)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        isForegroundRunning = false
        updateJob?.cancel()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "RoutineTimerService"
        private const val ACTION_START_OR_UPDATE = "com.example.timer.START_OR_UPDATE"
        private const val ACTION_STOP = "com.example.timer.STOP"

        @Volatile
        var isForegroundRunning: Boolean = false
            private set

        fun startOrUpdate(context: Context) {
            val appCtx = context.applicationContext
            if (!NotificationSettingsStore.current(appCtx).canShowActiveTimer) {
                stop(appCtx)
                RoutineNotificationHelper.cancelActiveNotification(appCtx)
                return
            }
            val controller = ActiveTimerController.getInstance(appCtx)
            val state = controller.uiState.value
            if (state.routine == null || state.isFinished) {
                stop(appCtx)
                return
            }

            // Always update notification immediately if permitted, then attempt FGS for live 1s updates.
            RoutineNotificationHelper.postOrUpdateDirect(
                context = appCtx,
                state = state,
                segmentEndEpochMillis = controller.segmentEndEpochMillis,
                otherActiveCount = controller.otherActiveSessionsCount
            )
            if (!RoutineNotificationHelper.canPostNotifications(appCtx)) return

            try {
                val intent = Intent(appCtx, RoutineTimerService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                }
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Foreground service start restricted; direct notification remains active", e)
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            try {
                appCtx.stopService(Intent(appCtx, RoutineTimerService::class.java))
            } catch (_: Exception) {
                // Ignore if service was not running
            }
        }
    }
}
