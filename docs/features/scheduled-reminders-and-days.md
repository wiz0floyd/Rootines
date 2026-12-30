# Scheduled Days & Start-Time Reminders

Routines with a **Target Finish Time** (scheduled stop time) support choosing which **days of the week** the schedule applies and configuring an automatic **Start-Time Reminder** that calculates exactly when to begin so you finish on time.

---

## User Stories

### Configurable Start-Time Reminders
- *As a parent, I want Rootines to calculate when we need to start a routine so we finish by its scheduled stop time, and notify me ahead of time, so we don't accidentally start bedtime or school prep too late.*
- *As a parent, I want to choose how early the reminder fires—either using my app-wide default (1 tap to enable) or customizing a specific routine (0, 5, 10, 15, or 30 minutes early).*
- *As a parent, I want a "Start Now" button right on the reminder notification, so I can launch the routine with one tap from my lock screen or notification shade.*

### Days of the Week for Scheduled Timers
- *As a parent, I want to choose which days of the week a routine's Target Finish Time applies (such as Weekdays for Morning Preschool), so weekday deadlines and reminders don't trigger on weekends.*
- *As a parent, I want to still see all my routines on Home with a clear summary of their scheduled days, and if I manually run a weekday routine on a Saturday, I don't want it forcing the weekday deadline.*

---

## Calculation & Scheduling Behavior

1. **Start-Time Formula**:
   - `recommendedStart = targetFinishTime − routine.totalDurationSeconds`
   - `reminderTrigger = recommendedStart − effectiveLeadMinutes`
   - `effectiveLeadMinutes` uses `routine.startReminderMinutesBefore` when `>= 0`, or falls back to `NotificationSettings.defaultReminderLeadMinutes` when `routine.startReminderMinutesBefore == -1` (*App Default*).
   - Midnight crossings (e.g., `12:15 AM` target minus `30 min` duration = `11:45 PM` previous evening) are calculated using wall-clock epoch subtraction in the local timezone.
2. **Weekly Schedule Representation**:
   - `targetDays` stores ISO-8601 day integers (`1 = Mon .. 7 = Sun`).
   - An empty list (`[]`) means **Every Day** (100% backwards-compatible with existing routines, backups, and Firestore documents). Selecting all 7 days normalizes to `[]`.
   - Quick presets in the editor: **Every Day**, **Weekdays** (`Mon–Fri`), and **Weekends** (`Sat–Sun`).
3. **Home Screen & Off-Day Behavior**:
   - The selected child's routines (and All Kids ones) remain visible on Home every day, including off-days.
   - Routine cards display the schedule clearly on the time pill (e.g., `By 8:00 AM · Weekdays` or `By 8:00 AM · Mon, Wed, Fri`).
   - Starting a recurring routine on an **off-day** (today is not in `targetDays`) skips enforcing the clock deadline (`effectiveTargetEpochMillis = null`).
4. **Alarm Reliability & Suppression**:
   - Reminders are scheduled with `AlarmManager` (`setExactAndAllowWhileIdle` when permitted on API 31+, gracefully falling back to `setAndAllowWhileIdle` otherwise) and mirrored locally so `RoutineBootReceiver` reschedules them on device reboot, app update, time change, timezone change, or exact-alarm permission grant.
   - If the routine is already running in `ActiveTimerController` when its alarm fires, the reminder notification is suppressed, and recurring routines still schedule their next occurrence.

---

## Acceptance Criteria

### Start-Time Reminders
- **AC-SR1 (Recommended Start & Trigger Time Calculation)**: Given a routine with `targetTimeEnabled = true`, `targetHour = 8`, `targetMinute = 0`, `totalDurationSeconds = 1800` (30 min), and effective lead time `5` min, `RoutineReminderCalculator` computes recommended start time as `7:30 AM` and reminder trigger time as `7:25 AM` (including correct rollover across midnight when `targetFinish - duration - lead` crosses `00:00`).
- **AC-SR2 (App Default vs. Per-Routine Lead Time)**: Given `routine.startReminderMinutesBefore == -1` and app default `defaultReminderLeadMinutes = 10`, the effective lead time is `10` min; given `routine.startReminderMinutesBefore == 15`, the effective lead time is `15` min regardless of app default.
- **AC-SR3 (Editor Live Preview & Progressive Disclosure)**: Given the user enables **Target Finish Time** in the Routine Editor, the card displays the live `"Start by [time] to finish by [target]"` summary and the **Remind When to Start** toggle (defaulting to App Default lead time so 1 tap arms it); toggling it ON reveals the lead-time `FlowRow` chips (`Default`, `At start`, `5m`, `10m`, `15m`, `30m`), and saving persists `startReminderEnabled` and `startReminderMinutesBefore` across local storage, Cloud Firestore, and JSON backups.
- **AC-SR4 (Reminder Firing, Suppression & Auto-Reschedule)**: Given a start-time reminder alarm fires for routine `R`:
  - If `R` is already actively running in `ActiveTimerController`, the notification is suppressed.
  - Otherwise, if notifications and start reminders are enabled, a notification is posted on `CHANNEL_START_REMINDERS` with routine title, recommended start time, target finish time, and a **"Start Now"** action.
  - For recurring routines, the next scheduled occurrence is automatically rescheduled after firing.
- **AC-SR5 (Quick Action "Start Now")**: Given a start-time reminder notification is posted for routine `R`, when the user taps **"Start Now"**, `MainActivity` launches with `EXTRA_START_ROUTINE_ID = R.id` and immediately starts `R` on the Active Timer screen with its scheduled target finish deadline.
- **AC-SR6 (Reboot & Time Change Resilience)**: Given routines with active start reminders exist, when the device reboots (`BOOT_COMPLETED`), updates (`MY_PACKAGE_REPLACED`), or changes time/timezone (`TIME_SET` / `TIMEZONE_CHANGED`), `RoutineBootReceiver` reschedules all eligible reminders from the persisted reminder registry without requiring network access.

### Days of the Week
- **AC-DW1 (Data Model & Backwards Compatibility)**: Given an existing routine without `targetDays` (or with `targetDays = emptyList()`), `isScheduledForDay(day)` returns `true` for all 7 days (ISO `1 = Mon .. 7 = Sun`) and `formattedTargetDays()` returns `"Daily"`. Normalizing all 7 days selected collapses to `emptyList()`.
- **AC-DW2 (Day Selection & Presets in Editor)**: Given a recurring routine with `targetTimeEnabled = true` in the Routine Editor, when the user taps 3-letter `FlowRow` day chips (`Sun`..`Sat`, each `>= 48dp × 48dp` with full-day TalkBack labels) or quick presets (`Every Day`, `Weekdays`, `Weekends`), `state.targetDays` updates accordingly and persists across local storage, Cloud Firestore, and JSON backups. (Hidden for one-time routines.)
- **AC-DW3 (Next Reminder Skips Unscheduled Days)**: Given a routine with `targetDays = [1..5]` (Mon–Fri) and `targetHour = 8, targetMinute = 0`, when `RoutineReminderCalculator.computeNextOccurrence` is called on Friday at `8:00 AM`, the next occurrence resolves to **Monday** (skipping Saturday and Sunday).
- **AC-DW4 (Home Card Display)**: Given a recurring routine with `targetTimeEnabled = true` and `targetDays = [1, 2, 3, 4, 5]`, its Home card `InfoPill` displays `"By 8:00 AM · Weekdays"` (and for custom subsets e.g. `[1, 3, 5]`, `"By 8:00 AM · Mon, Wed, Fri"`). All routines remain visible on Home every day.
- **AC-DW5 (Off-Day Start Behavior)**: Given a recurring routine with `targetTimeEnabled = true` and `targetDays` NOT containing today's day of week, when the user taps **Start** on Home, the routine starts immediately with `effectiveTargetEpochMillis = null` (skipping the clock deadline and deadline prompt). On a scheduled day, existing start behavior is preserved.
