package com.example.timer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.TreeGrowthEngine
import com.example.ui.theme.PencilBox
import com.example.viewmodel.ActiveTimerUiState

/**
 * Builds and manages the live ongoing notification for the active routine step card,
 * including child name attribution, simultaneous-child indicator, Android 16 (API 36)
 * Live Update ProgressStyle promotion, and clean API 24-35 fallback.
 */
object RoutineNotificationHelper {

    const val CHANNEL_ACTIVE_TIMER = "rootines_active_timer"
    const val CHANNEL_ROUTINE_COMPLETE = "rootines_routine_complete"
    const val CHANNEL_START_REMINDERS = "rootines_start_reminders"
    const val CHANNEL_STEP_OVERTIME = "rootines_step_overtime"

    const val ACTIVE_NOTIFICATION_ID = 4101
    const val COMPLETE_NOTIFICATION_ID = 4102
    const val STEP_OVERTIME_NOTIFICATION_ID = 4103
    private const val START_REMINDER_NOTIFICATION_BASE_ID = 5000

    const val EXTRA_OPEN_ACTIVE_TIMER = "com.example.extra.OPEN_ACTIVE_TIMER"
    const val EXTRA_START_ROUTINE_ID = "com.example.extra.START_ROUTINE_ID"
    const val ACTION_MARK_DONE = "com.example.action.MARK_DONE"
    const val ACTION_TOGGLE_PAUSE = "com.example.action.TOGGLE_PAUSE"

    fun reminderNotificationIdFor(routineId: String): Int =
        START_REMINDER_NOTIFICATION_BASE_ID + (routineId.hashCode() and 0x0FFF)

    private const val PROGRESS_MAX = 1000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (nm.getNotificationChannel(CHANNEL_ACTIVE_TIMER) == null) {
            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE_TIMER,
                context.getString(R.string.notif_channel_active_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_active_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(activeChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_ROUTINE_COMPLETE) == null) {
            val completeChannel = NotificationChannel(
                CHANNEL_ROUTINE_COMPLETE,
                context.getString(R.string.notif_channel_complete_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_complete_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(completeChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_START_REMINDERS) == null) {
            val remindersChannel = NotificationChannel(
                CHANNEL_START_REMINDERS,
                context.getString(R.string.notif_channel_reminders_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_reminders_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(remindersChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_STEP_OVERTIME) == null) {
            val overtimeChannel = NotificationChannel(
                CHANNEL_STEP_OVERTIME,
                context.getString(R.string.notif_channel_overtime_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_overtime_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(overtimeChannel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun buildActiveNotification(
        context: Context,
        state: ActiveTimerUiState,
        segmentEndEpochMillis: Long,
        otherActiveCount: Int = 0,
        nowEpochMillis: Long = System.currentTimeMillis(),
        isLiveTickingActive: Boolean = RoutineTimerService.isForegroundRunning
    ): Notification {
        ensureChannels(context)

        // Derive live remaining/overtime directly from segmentEndEpochMillis when running
        // so background Doze/App Standby ticker pauses can never freeze the notification display.
        val effectiveRemainingMs: Long
        val effectiveOvertimeMs: Long
        if (state.isRunning && !state.isFinished && segmentEndEpochMillis > 0L) {
            val signed = segmentEndEpochMillis - nowEpochMillis
            if (signed > 0L) {
                effectiveRemainingMs = signed
                effectiveOvertimeMs = 0L
            } else {
                effectiveRemainingMs = 0L
                effectiveOvertimeMs = (-signed).coerceAtLeast(1L)
            }
        } else {
            effectiveRemainingMs = state.remainingMillisInSegment.coerceAtLeast(0L)
            effectiveOvertimeMs = state.overtimeMillisInSegment.coerceAtLeast(0L)
        }
        val effectiveIsOvertime = !state.isFinished && effectiveOvertimeMs > 0L
        val effectiveRemainingSec = if (effectiveRemainingMs > 0L) {
            ((effectiveRemainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
        } else 0
        val effectiveOvertimeSec = (effectiveOvertimeMs / 1000L).toInt().coerceAtLeast(0)

        val routine = state.routine
        val segment = state.currentSegment
        val stepTitle = segment?.title ?: routine?.title ?: context.getString(R.string.app_name)
        val routineTitle = routine?.title ?: context.getString(R.string.app_name)
        val childPrefix = state.childName.trim().takeIf { it.isNotEmpty() && it != "Kiddo" }?.let { "$it · " } ?: ""
        val swatch = if (effectiveIsOvertime) {
            PencilBox.Coral
        } else {
            PencilBox.fromKey(segment?.colorKey ?: "mint")
        }
        val accentColorInt = swatch.fill.toArgb()

        val progress = computeProgress0To1000(
            isOvertime = effectiveIsOvertime,
            totalMillisInSegment = state.totalMillisInSegment,
            remainingMillisInSegment = effectiveRemainingMs
        )
        val timeText = when {
            effectiveIsOvertime -> TreeGrowthEngine.formatOvertimeMinutesSeconds(effectiveOvertimeSec)
            else -> TreeGrowthEngine.formatDurationMinutesSeconds(effectiveRemainingSec)
        }
        val contentTitle = when {
            effectiveIsOvertime && state.isRunning && !isLiveTickingActive -> "$childPrefix$stepTitle · Overtime"
            effectiveIsOvertime && state.isRunning -> "$childPrefix$stepTitle · $timeText over"
            effectiveIsOvertime && !state.isRunning -> "$childPrefix$stepTitle · Paused ($timeText over)"
            !state.isRunning -> "$childPrefix$stepTitle · Paused ($timeText)"
            !isLiveTickingActive -> "$childPrefix$stepTitle"
            else -> "$childPrefix$stepTitle · $timeText"
        }
        val stepNumber = (state.completedStepsCount + 1).coerceAtMost(state.activeTotalStepsCount)
        val extraSuffix = if (otherActiveCount > 0) " · +$otherActiveCount other" else ""
        val contentText = "Step $stepNumber of ${state.activeTotalStepsCount} · $routineTitle$extraSuffix"
        val shortChipText = when {
            !state.isRunning -> "Paused"
            !isLiveTickingActive -> if (effectiveIsOvertime) "Over" else "Live"
            else -> timeText.take(7)
        }

        val openAppPendingIntent = createOpenTimerPendingIntent(context)
        val donePendingIntent = createActionPendingIntent(context, ACTION_MARK_DONE, requestCode = 101)
        val togglePausePendingIntent = createActionPendingIntent(context, ACTION_TOGGLE_PAUSE, requestCode = 102)

        val doneLabel = context.getString(R.string.notif_action_done)
        val pauseResumeLabel = if (state.isRunning) {
            context.getString(R.string.notif_action_pause)
        } else {
            context.getString(R.string.notif_action_resume)
        }
        val pauseResumeIconRes = if (state.isRunning) R.drawable.ic_notif_pause else R.drawable.ic_notif_play

        val chronometerBase = if (state.isRunning) {
            segmentEndEpochMillis
        } else {
            nowEpochMillis
        }

        if (Build.VERSION.SDK_INT >= 36) {
            try {
                return buildApi36LiveUpdateNotification(
                    context = context,
                    contentTitle = contentTitle,
                    contentText = contentText,
                    shortChipText = shortChipText,
                    progress = progress,
                    accentColorInt = accentColorInt,
                    isRunning = state.isRunning,
                    isOvertime = effectiveIsOvertime,
                    chronometerBase = chronometerBase,
                    openAppPendingIntent = openAppPendingIntent,
                    doneLabel = doneLabel,
                    donePendingIntent = donePendingIntent,
                    pauseResumeLabel = pauseResumeLabel,
                    pauseResumeIconRes = pauseResumeIconRes,
                    togglePausePendingIntent = togglePausePendingIntent
                )
            } catch (_: Throwable) {
                // Fall back cleanly to standard NotificationCompat.Builder when API 36 promoted-ongoing
                // APIs are unavailable on an early/OEM build or Robolectric shadow.
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE_TIMER)
            .setSmallIcon(R.drawable.ic_notif_rootines)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setColor(accentColorInt)
            .setColorized(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPendingIntent)
            .setProgress(PROGRESS_MAX, progress, false)
            .setShowWhen(state.isRunning)
            .setWhen(chronometerBase)
            .setUsesChronometer(state.isRunning)
            .setChronometerCountDown(state.isRunning && !effectiveIsOvertime)
            .addAction(R.drawable.ic_notif_done, doneLabel, donePendingIntent)
            .addAction(pauseResumeIconRes, pauseResumeLabel, togglePausePendingIntent)

        return builder.build()
    }

    @SuppressLint("NewApi")
    private fun buildApi36LiveUpdateNotification(
        context: Context,
        contentTitle: String,
        contentText: String,
        shortChipText: String,
        progress: Int,
        accentColorInt: Int,
        isRunning: Boolean,
        isOvertime: Boolean,
        chronometerBase: Long,
        openAppPendingIntent: PendingIntent,
        doneLabel: String,
        donePendingIntent: PendingIntent,
        pauseResumeLabel: String,
        pauseResumeIconRes: Int,
        togglePausePendingIntent: PendingIntent
    ): Notification {
        val progressStyle = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(progress)
            .setProgressSegments(
                listOf(
                    Notification.ProgressStyle.Segment(PROGRESS_MAX)
                        .setColor(accentColorInt)
                )
            )

        val doneAction = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_notif_done),
            doneLabel,
            donePendingIntent
        ).build()

        val pauseResumeAction = Notification.Action.Builder(
            Icon.createWithResource(context, pauseResumeIconRes),
            pauseResumeLabel,
            togglePausePendingIntent
        ).build()

        return Notification.Builder(context, CHANNEL_ACTIVE_TIMER)
            .setSmallIcon(R.drawable.ic_notif_rootines)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setColor(accentColorInt)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPendingIntent)
            .setStyle(progressStyle)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(shortChipText)
            .setShowWhen(isRunning)
            .setWhen(chronometerBase)
            .setUsesChronometer(isRunning)
            .setChronometerCountDown(isRunning && !isOvertime)
            .addAction(doneAction)
            .addAction(pauseResumeAction)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun postOrUpdateDirect(
        context: Context,
        state: ActiveTimerUiState,
        segmentEndEpochMillis: Long,
        otherActiveCount: Int = 0,
        isLiveTickingActive: Boolean = RoutineTimerService.isForegroundRunning
    ) {
        if (!NotificationSettingsStore.current(context).canShowActiveTimer) {
            cancelActiveNotification(context)
            return
        }
        if (!canPostNotifications(context)) return
        if (state.routine == null || state.isFinished) {
            cancelActiveNotification(context)
            return
        }
        val notification = buildActiveNotification(
            context = context,
            state = state,
            segmentEndEpochMillis = segmentEndEpochMillis,
            otherActiveCount = otherActiveCount,
            isLiveTickingActive = isLiveTickingActive
        )
        NotificationManagerCompat.from(context).notify(ACTIVE_NOTIFICATION_ID, notification)
    }

    fun cancelActiveNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(ACTIVE_NOTIFICATION_ID)
    }

    @SuppressLint("MissingPermission")
    fun postCompletionNotification(
        context: Context,
        routineTitle: String,
        finishedOnTime: Boolean,
        childName: String? = null
    ) {
        if (!NotificationSettingsStore.current(context).canShowCompletion) return
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            201,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val subject = childName?.trim()?.takeIf { it.isNotEmpty() && it != "Kiddo" }?.let { "$it's tree" }
            ?: "Your tree"
        val body = if (finishedOnTime) {
            "All steps finished right on time — $subject earned a star!"
        } else {
            "All steps complete — great job finishing together!"
        }
        val titlePrefix = childName?.trim()?.takeIf { it.isNotEmpty() && it != "Kiddo" }?.let { "$it · " } ?: ""
        val notification = NotificationCompat.Builder(context, CHANNEL_ROUTINE_COMPLETE)
            .setSmallIcon(R.drawable.ic_notif_rootines)
            .setContentTitle("$titlePrefix$routineTitle Complete!")
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(COMPLETE_NOTIFICATION_ID, notification)
    }

    @SuppressLint("MissingPermission")
    fun postStepOvertimeNotification(
        context: Context,
        stepTitle: String,
        routineTitle: String,
        childName: String? = null
    ) {
        if (!NotificationSettingsStore.current(context).canShowStepOvertime) return
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val openTimerIntent = createOpenTimerPendingIntent(context)
        val childPrefix = childName?.trim()?.takeIf { it.isNotEmpty() && it != "Kiddo" }?.let { "$it · " } ?: ""
        val notification = NotificationCompat.Builder(context, CHANNEL_STEP_OVERTIME)
            .setSmallIcon(R.drawable.ic_notif_rootines)
            .setContentTitle("$childPrefix$stepTitle is in overtime")
            .setContentText("$routineTitle · Tap All Done when ready to move on.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openTimerIntent)
            .build()
        NotificationManagerCompat.from(context).notify(STEP_OVERTIME_NOTIFICATION_ID, notification)
    }

    @SuppressLint("MissingPermission")
    fun postStartReminderNotification(
        context: Context,
        routineId: String,
        routineTitle: String,
        recommendedStartMillis: Long,
        targetFinishMillis: Long,
        leadMinutes: Int
    ) {
        if (!NotificationSettingsStore.current(context).canShowStartReminders) return
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val timeFmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        val startStr = if (recommendedStartMillis > 0L) timeFmt.format(java.util.Date(recommendedStartMillis)) else ""
        val finishStr = if (targetFinishMillis > 0L) timeFmt.format(java.util.Date(targetFinishMillis)) else ""

        val title = if (leadMinutes > 0) {
            "$routineTitle starts in $leadMinutes min"
        } else {
            "Time to start $routineTitle"
        }
        val body = when {
            startStr.isNotEmpty() && finishStr.isNotEmpty() ->
                "Start by $startStr to finish on time by $finishStr."
            finishStr.isNotEmpty() ->
                "Start soon to finish on time by $finishStr."
            else ->
                "Tap Start Now to begin your routine on schedule."
        }

        val notifId = reminderNotificationIdFor(routineId)
        val openHomeIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startNowPendingIntent = PendingIntent.getActivity(
            context,
            notifId + 10_000,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_ROUTINE_ID, routineId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_START_REMINDERS)
            .setSmallIcon(R.drawable.ic_notif_rootines)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openHomeIntent)
            .addAction(
                R.drawable.ic_notif_play,
                context.getString(R.string.notif_action_start_now),
                startNowPendingIntent
            )
            .build()
        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    private fun computeProgress0To1000(
        isOvertime: Boolean,
        totalMillisInSegment: Long,
        remainingMillisInSegment: Long
    ): Int {
        if (isOvertime) return PROGRESS_MAX
        val total = totalMillisInSegment.coerceAtLeast(1L)
        val elapsed = (total - remainingMillisInSegment).coerceIn(0L, total)
        return ((elapsed * PROGRESS_MAX) / total).toInt().coerceIn(0, PROGRESS_MAX)
    }

    private fun createOpenTimerPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ACTIVE_TIMER, true)
        }
        return PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, RoutineNotificationActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
