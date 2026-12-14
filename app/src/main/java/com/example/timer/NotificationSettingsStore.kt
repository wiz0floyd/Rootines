package com.example.timer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationSettings(
    val allNotificationsEnabled: Boolean = true,
    val activeTimerNotificationEnabled: Boolean = true,
    val completionNotificationsEnabled: Boolean = true,
    val startTimeRemindersEnabled: Boolean = true,
    val stepOvertimeAlertsEnabled: Boolean = false,
    val defaultReminderLeadMinutes: Int = 5
) {
    val canShowActiveTimer: Boolean
        get() = allNotificationsEnabled && activeTimerNotificationEnabled

    val canShowCompletion: Boolean
        get() = allNotificationsEnabled && completionNotificationsEnabled

    val canShowStartReminders: Boolean
        get() = allNotificationsEnabled && startTimeRemindersEnabled

    val canShowStepOvertime: Boolean
        get() = allNotificationsEnabled && stepOvertimeAlertsEnabled
}

/**
 * Per-device SharedPreferences store for Rootines notification preferences, exposed as a
 * reactive [StateFlow] shared across UI, foreground timer service, and alarm receivers.
 */
object NotificationSettingsStore {

    private const val PREFS_NAME = "rootines_notification_prefs"
    private const val KEY_ALL = "all_notifications_enabled"
    private const val KEY_ACTIVE_TIMER = "active_timer_notification_enabled"
    private const val KEY_COMPLETION = "completion_notifications_enabled"
    private const val KEY_START_REMINDERS = "start_time_reminders_enabled"
    private const val KEY_STEP_OVERTIME = "step_overtime_alerts_enabled"
    private const val KEY_DEFAULT_LEAD_MIN = "default_reminder_lead_minutes"

    @Volatile
    private var loaded: Boolean = false

    private val _state = MutableStateFlow(NotificationSettings())

    fun observe(context: Context): StateFlow<NotificationSettings> {
        ensureLoaded(context)
        return _state.asStateFlow()
    }

    fun current(context: Context): NotificationSettings {
        ensureLoaded(context)
        return _state.value
    }

    fun reloadFromPrefs(context: Context): NotificationSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fresh = NotificationSettings(
            allNotificationsEnabled = prefs.getBoolean(KEY_ALL, true),
            activeTimerNotificationEnabled = prefs.getBoolean(KEY_ACTIVE_TIMER, true),
            completionNotificationsEnabled = prefs.getBoolean(KEY_COMPLETION, true),
            startTimeRemindersEnabled = prefs.getBoolean(KEY_START_REMINDERS, true),
            stepOvertimeAlertsEnabled = prefs.getBoolean(KEY_STEP_OVERTIME, false),
            defaultReminderLeadMinutes = prefs.getInt(KEY_DEFAULT_LEAD_MIN, 5).coerceIn(0, 120)
        )
        _state.value = fresh
        loaded = true
        return fresh
    }

    fun update(context: Context, transform: (NotificationSettings) -> NotificationSettings): NotificationSettings {
        ensureLoaded(context)
        val raw = transform(_state.value)
        val sanitized = raw.copy(
            defaultReminderLeadMinutes = raw.defaultReminderLeadMinutes.coerceIn(0, 120)
        )
        _state.value = sanitized
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ALL, sanitized.allNotificationsEnabled)
            .putBoolean(KEY_ACTIVE_TIMER, sanitized.activeTimerNotificationEnabled)
            .putBoolean(KEY_COMPLETION, sanitized.completionNotificationsEnabled)
            .putBoolean(KEY_START_REMINDERS, sanitized.startTimeRemindersEnabled)
            .putBoolean(KEY_STEP_OVERTIME, sanitized.stepOvertimeAlertsEnabled)
            .putInt(KEY_DEFAULT_LEAD_MIN, sanitized.defaultReminderLeadMinutes)
            .apply()
        return sanitized
    }

    fun resetForTests(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        _state.value = NotificationSettings()
        loaded = false
    }

    private fun ensureLoaded(context: Context) {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    reloadFromPrefs(context)
                }
            }
        }
    }
}
