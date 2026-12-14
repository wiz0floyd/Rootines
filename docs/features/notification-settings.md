# Notification Settings

**Notification Settings** give parents and caregivers per-device control over every notification Rootines sends, making it easy to enable reminders on a parent's phone while keeping a child's tablet quiet.

---

## User Stories

- *As a parent, I want an in-app Notification Settings panel where I can turn notifications on or off by category, so that each family device (e.g., parent's phone vs. kid's tablet) only receives the alerts we want.*
- *As a parent, I want to be alerted when a running step hits overtime while the app is in the background, and be able to toggle that alert on or off.*
- *As a parent, I want to see whether Android notification and exact-alarm permissions are granted, and jump directly to system settings if needed.*

---

## Notification Categories & Defaults

| Setting | Channel ID | Default | Purpose |
| :--- | :--- | :--- | :--- |
| **Allow Notifications (Master)** | All | `ON` | Master switch; when OFF, hides category controls, suppresses all notifications, and cancels scheduled reminder alarms |
| **Live Routine Timer** | `rootines_active_timer` | `ON` | Ongoing progress bar with Done & Pause quick actions while a routine runs |
| **Routine Celebrations** | `rootines_routine_complete` | `ON` | Celebration alert when a routine completes from the live notification |
| **Step Overtime Alerts** | `rootines_step_overtime` | `OFF` | Heads-up alert when a running step transitions past `00:00` into overtime |
| **Start-Time Reminders** | `rootines_start_reminders` | `ON` | Scheduled alert reminding when a routine with a Target Finish Time needs to start |
| **Default Reminder Lead Time** | — | `5 min` | App-wide default offset (`At start`, `5m`, `10m`, `15m`, `30m`) for routines set to *App Default* |

Preferences are stored per-device in SharedPreferences (`rootines_notification_prefs`) and take effect immediately on active foreground services and scheduled `AlarmManager` alarms.

---

## Acceptance Criteria

- **AC-NS1 (Persistent Per-Device Preferences)**: Given default settings (`allNotificationsEnabled = true`, `activeTimerNotificationEnabled = true`, `completionNotificationsEnabled = true`, `startTimeRemindersEnabled = true`, `stepOvertimeAlertsEnabled = false`, `defaultReminderLeadMinutes = 5`), when the user changes any switch or default lead time, then the new state persists across restarts of `NotificationSettingsStore`.
- **AC-NS2 (Master Switch Override & Clean Collapse)**: Given `allNotificationsEnabled = false`, the Notification Settings sheet collapses category controls cleanly to reduce clutter, no notification helper (`postOrUpdateDirect`, `postCompletionNotification`, `postStepOvertimeNotification`, `postStartReminderNotification`) posts a notification, and all scheduled start-time reminder alarms are cancelled.
- **AC-NS3 (Active Routine Live Timer Toggle)**: Given a routine is actively running and `activeTimerNotificationEnabled` is toggled to `false`, the ongoing foreground timer service stops and the active timer notification is cancelled while the in-app timer keeps running; toggling it back to `true` immediately restores the live notification.
- **AC-NS4 (Completion Celebration Toggle)**: Given `completionNotificationsEnabled = false`, when a routine finishes from the notification quick action, `postCompletionNotification` does not post a completion notification.
- **AC-NS5 (Step Overtime Alert Toggle)**: Given `stepOvertimeAlertsEnabled = true` and `allNotificationsEnabled = true`, when a running step transitions past `00:00` into overtime, a step-overtime notification is posted on `CHANNEL_STEP_OVERTIME` (once per segment); when `stepOvertimeAlertsEnabled = false`, no overtime notification is posted.
- **AC-NS6 (Start-Time Reminders Toggle & Lead Time)**: Given routines with start reminders enabled, when `startTimeRemindersEnabled` is toggled off, all pending reminder alarms are cancelled; when toggled on or when `defaultReminderLeadMinutes` changes, reminders using the app default are rescheduled immediately with the new lead time.
