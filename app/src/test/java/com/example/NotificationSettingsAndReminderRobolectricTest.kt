package com.example

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.DefaultRoutines
import com.example.data.LocalRoutineRepository
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.ScheduleDays
import com.example.timer.ActiveTimerController
import com.example.timer.NotificationSettingsStore
import com.example.timer.RoutineBootReceiver
import com.example.timer.RoutineNotificationHelper
import com.example.timer.RoutineReminderReceiver
import com.example.timer.RoutineReminderScheduler
import com.example.viewmodel.ActiveTimerUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * Robolectric tests for Notification Settings (AC-NS1..AC-NS6) and
 * Start-Time Reminder scheduling, firing, suppression, Start Now action, and reboot recovery (AC-SR4..AC-SR6).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationSettingsAndReminderRobolectricTest {

    private lateinit var context: Context
    private lateinit var nm: NotificationManager
    private lateinit var alarmManager: AlarmManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        NotificationSettingsStore.resetForTests(context)
        RoutineReminderScheduler.cancelAll(context)
        ActiveTimerController.getInstance(context).stopAllRoutines(clearRemoteLiveSession = false)
        nm.cancelAll()
        shadowOf(context as android.app.Application).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS
        )
    }

    @After
    fun tearDown() {
        ActiveTimerController.getInstance(context).stopAllRoutines(clearRemoteLiveSession = false)
        RoutineReminderScheduler.cancelAll(context)
        NotificationSettingsStore.resetForTests(context)
    }

    private fun futureReminderRoutine(id: String = "r_sched"): Routine {
        val futureCal = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 2) }
        return Routine(
            id = id,
            userId = "u1",
            title = "Morning Preschool",
            targetTimeEnabled = true,
            targetHour = futureCal.get(Calendar.HOUR_OF_DAY),
            targetMinute = futureCal.get(Calendar.MINUTE),
            targetDays = emptyList(),
            startReminderEnabled = true,
            startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES,
            segments = listOf(
                RoutineSegment(segmentId = "s1", title = "Brush Teeth", durationSeconds = 300)
            )
        )
    }

    @Test
    fun acNs1_notificationSettingsPersistAcrossStoreReloads() {
        val defaults = NotificationSettingsStore.current(context)
        assertTrue(defaults.allNotificationsEnabled)
        assertTrue(defaults.activeTimerNotificationEnabled)
        assertTrue(defaults.completionNotificationsEnabled)
        assertTrue(defaults.startTimeRemindersEnabled)
        assertFalse(defaults.stepOvertimeAlertsEnabled)
        assertEquals(5, defaults.defaultReminderLeadMinutes)

        NotificationSettingsStore.update(context) {
            it.copy(
                completionNotificationsEnabled = false,
                stepOvertimeAlertsEnabled = true,
                defaultReminderLeadMinutes = 15
            )
        }

        // Reload straight from SharedPreferences
        val reloaded = NotificationSettingsStore.reloadFromPrefs(context)
        assertFalse(reloaded.completionNotificationsEnabled)
        assertTrue(reloaded.stepOvertimeAlertsEnabled)
        assertEquals(15, reloaded.defaultReminderLeadMinutes)
    }

    @Test
    fun acNs2_masterSwitchBlocksAllNotificationsAndCancelsReminders() {
        val routine = futureReminderRoutine()
        RoutineReminderScheduler.syncAll(context, listOf(routine))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isNotEmpty())

        NotificationSettingsStore.update(context) { it.copy(allNotificationsEnabled = false) }
        RoutineReminderScheduler.rescheduleFromPersisted(context)
        assertTrue("Master switch OFF should cancel scheduled alarms", shadowOf(alarmManager).scheduledAlarms.isEmpty())

        val state = ActiveTimerUiState(
            routine = routine,
            currentSegmentIndex = 0,
            remainingMillisInSegment = 60_000L,
            totalMillisInSegment = 300_000L,
            isRunning = true
        )
        RoutineNotificationHelper.postOrUpdateDirect(context, state, System.currentTimeMillis() + 60_000L)
        RoutineNotificationHelper.postCompletionNotification(context, routine.title, true)
        RoutineNotificationHelper.postStepOvertimeNotification(context, "Brush Teeth", routine.title, "Maya")
        RoutineNotificationHelper.postStartReminderNotification(
            context = context,
            routineId = routine.id,
            routineTitle = routine.title,
            recommendedStartMillis = System.currentTimeMillis() + 300_000L,
            targetFinishMillis = System.currentTimeMillis() + 600_000L,
            leadMinutes = 5
        )

        assertEquals(0, shadowOf(nm).allNotifications.size)
    }

    @Test
    fun acNs3_activeTimerNotificationToggleCancelsAndRestoresNotification() {
        val routine = futureReminderRoutine()
        val state = ActiveTimerUiState(
            routine = routine,
            currentSegmentIndex = 0,
            remainingMillisInSegment = 120_000L,
            totalMillisInSegment = 300_000L,
            isRunning = true
        )
        RoutineNotificationHelper.postOrUpdateDirect(context, state, System.currentTimeMillis() + 120_000L)
        assertNotNull(shadowOf(nm).getNotification(RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID))

        NotificationSettingsStore.update(context) { it.copy(activeTimerNotificationEnabled = false) }
        RoutineNotificationHelper.postOrUpdateDirect(context, state, System.currentTimeMillis() + 120_000L)
        assertEquals(null, shadowOf(nm).getNotification(RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID))

        NotificationSettingsStore.update(context) { it.copy(activeTimerNotificationEnabled = true) }
        RoutineNotificationHelper.postOrUpdateDirect(context, state, System.currentTimeMillis() + 120_000L)
        assertNotNull(shadowOf(nm).getNotification(RoutineNotificationHelper.ACTIVE_NOTIFICATION_ID))
    }

    @Test
    fun acNs4_and_acNs5_completionAndStepOvertimeTogglesGateNotifications() {
        // AC-NS4: completion disabled -> not posted
        NotificationSettingsStore.update(context) { it.copy(completionNotificationsEnabled = false) }
        RoutineNotificationHelper.postCompletionNotification(context, "Bedtime", true, "Maya")
        assertEquals(null, shadowOf(nm).getNotification(RoutineNotificationHelper.COMPLETE_NOTIFICATION_ID))

        NotificationSettingsStore.update(context) { it.copy(completionNotificationsEnabled = true) }
        RoutineNotificationHelper.postCompletionNotification(context, "Bedtime", true, "Maya")
        assertNotNull(shadowOf(nm).getNotification(RoutineNotificationHelper.COMPLETE_NOTIFICATION_ID))

        // AC-NS5: step overtime default OFF -> not posted; when ON -> posted
        RoutineNotificationHelper.postStepOvertimeNotification(context, "Potty", "Morning", "Maya")
        assertEquals(null, shadowOf(nm).getNotification(RoutineNotificationHelper.STEP_OVERTIME_NOTIFICATION_ID))

        NotificationSettingsStore.update(context) { it.copy(stepOvertimeAlertsEnabled = true) }
        RoutineNotificationHelper.postStepOvertimeNotification(context, "Potty", "Morning", "Maya")
        assertNotNull(shadowOf(nm).getNotification(RoutineNotificationHelper.STEP_OVERTIME_NOTIFICATION_ID))
    }

    @Test
    fun acNs6_and_acSr6_startRemindersToggleLeadTimeAndBootReschedule() {
        val routine = futureReminderRoutine(id = "r_boot")
        RoutineReminderScheduler.syncAll(context, listOf(routine))
        val firstAlarm = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull("Expected scheduled reminder alarm", firstAlarm)
        val triggerAt5Min = firstAlarm!!.triggerAtTime

        // Change default lead time from 5m -> 15m => trigger shifts 10 minutes earlier
        NotificationSettingsStore.update(context) { it.copy(defaultReminderLeadMinutes = 15) }
        RoutineReminderScheduler.rescheduleFromPersisted(context)
        val shiftedAlarm = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(shiftedAlarm)
        assertEquals(triggerAt5Min - 10 * 60_000L, shiftedAlarm!!.triggerAtTime)

        // Toggle start reminders OFF -> alarms cancelled
        NotificationSettingsStore.update(context) { it.copy(startTimeRemindersEnabled = false) }
        RoutineReminderScheduler.rescheduleFromPersisted(context)
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())

        // Re-enable and simulate BOOT_COMPLETED -> RoutineBootReceiver reschedules from persisted registry
        NotificationSettingsStore.update(context) { it.copy(startTimeRemindersEnabled = true) }
        RoutineBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(
            "RoutineBootReceiver must reschedule persisted reminders on BOOT_COMPLETED",
            shadowOf(alarmManager).scheduledAlarms.isNotEmpty()
        )
    }

    @Test
    fun acSr4_and_acSr5_receiverPostsReminderWithStartNowActionAndSuppressesIfRunning() {
        val routine = futureReminderRoutine(id = "r_fire")
        RoutineReminderScheduler.syncAll(context, listOf(routine))
        val now = System.currentTimeMillis()
        val intent = Intent(context, RoutineReminderReceiver::class.java).apply {
            action = RoutineReminderReceiver.ACTION_START_REMINDER
            putExtra(RoutineReminderReceiver.EXTRA_ROUTINE_ID, routine.id)
            putExtra(RoutineReminderReceiver.EXTRA_ROUTINE_TITLE, routine.title)
            putExtra(RoutineReminderReceiver.EXTRA_RECOMMENDED_START_MILLIS, now + 300_000L)
            putExtra(RoutineReminderReceiver.EXTRA_TARGET_FINISH_MILLIS, now + 600_000L)
            putExtra(RoutineReminderReceiver.EXTRA_LEAD_MINUTES, 5)
        }

        // Fire while routine is NOT running -> posts notification with "Start Now" action
        RoutineReminderReceiver().onReceive(context, intent)
        val notifId = RoutineNotificationHelper.reminderNotificationIdFor(routine.id)
        val posted = shadowOf(nm).getNotification(notifId)
        assertNotNull("Expected start reminder notification to be posted", posted)
        val actions = posted!!.actions?.toList().orEmpty()
        assertTrue(
            "Reminder notification must include a Start Now quick action",
            actions.any { it.title.toString().contains("Start", ignoreCase = true) }
        )

        // Verify Start Now action intent carries EXTRA_START_ROUTINE_ID
        val startAction = actions.first { it.title.toString().contains("Start", ignoreCase = true) }
        val savedIntent = shadowOf(startAction.actionIntent).savedIntent
        assertEquals(routine.id, savedIntent.getStringExtra(RoutineNotificationHelper.EXTRA_START_ROUTINE_ID))

        // Now start that routine in ActiveTimerController and fire receiver again -> must suppress notification
        nm.cancelAll()
        val controller = ActiveTimerController.getInstance(context)
        val localRepo = LocalRoutineRepository(context)
        controller.startRoutine(
            routine = routine,
            effectiveTargetEpochMillis = null,
            currentTotalOnTime = 0,
            currentTotalCompletions = 0,
            ownerId = LocalRoutineRepository.LOCAL_USER_ID,
            isCloudMode = false,
            store = localRepo
        )
        RoutineReminderReceiver().onReceive(context, intent)
        assertEquals(
            "Reminder must be suppressed when routine is already running",
            null,
            shadowOf(nm).getNotification(notifId)
        )
    }
}
