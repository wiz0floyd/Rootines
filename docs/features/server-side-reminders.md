# Server-Side Start-Time Reminders (Web Push)

**Server-Side Start-Time Reminders** deliver gentle, timely notifications to your phone, tablet, or computer—even when Rootines is closed—so families never miss when to start Morning Preschool, Bedtime, or any scheduled routine.

---

## Overview

When a routine has a **Target Finish Time** and **Remind When to Start** turned on, Rootines automatically calculates the exact time you need to begin (accounting for every step's duration, your weekly schedule, and your chosen lead time).

With **Time to Start** enabled on a signed-in device:
- Rootines delivers a push notification at the calculated reminder time, even if the browser or app is closed.
- Each family member controls reminders **per device**—turn them on for a parent's phone while keeping a child's tablet quiet.
- If a routine is already running or paused in your household when its reminder time arrives, Rootines **automatically skips** the alert so you never get redundant nudges.
- Tapping the notification (or its **Start Now** button on Android and Desktop) opens Rootines and launches that routine directly into the Active Timer.

---

## User Stories

- *As a parent, I want my phone to notify me when it is time to start a scheduled routine even when Rootines is closed, so we stay on track for school drop-off and bedtime without watching the clock.*
- *As a caregiver, I want per-device reminder controls in Notification & Chime Settings, so my phone receives start-time pushes while my child's tablet stays quiet.*
- *As a parent, I want to tap "Send Test Notification" right in Notification Settings, so I can confirm notifications work on my phone before relying on them tomorrow morning.*
- *As a parent who uses Rootines on iPhone or iPad, I want clear guidance if I haven't added Rootines to my Home Screen yet, so I know why iOS requires Home Screen installation for background alerts.*
- *As a parent who hasn't signed in to Family Sync yet, I want a calm explanation that background reminders use Family Sync—without blocking my offline routines or in-app chimes.*
- *As a parent, I want Rootines to skip sending a reminder if someone in our household already started that routine, so we aren't interrupted mid-routine.*

---

## Behavior Guide

### Turning On Background Reminders (Per Device)
1. Open **Notification & Chime Settings** (the bell button in the top bar) on any signed-in device.
2. Toggle **Time to Start** **On**.
3. Your browser asks for notification permission. Once allowed, Rootines registers this device's Web Push subscription and automatically syncs your device's **local timezone** (so Daylight Saving Time and family travel stay accurate) and your default reminder time.
4. **Remind me** (`At start`, or `5`, `10`, `15` or `30 min early`) and your scheduled reminders appear below the switch, with a **Send Test Notification** button so you can verify delivery immediately.
5. Toggle **Time to Start** **Off** at any time to stop start reminders on this device without affecting other family devices or [routine start alerts](routine-start-alerts.md).

### Calm Device & Permission States
Rootines handles every browser and platform state cleanly inside **Notification & Chime Settings**:
- **Local-Only (Not Signed In):** Shows a calm banner explaining that background reminders are delivered through Family Sync, with a 1-tap **Open Family Sync** button. In-app chimes and [Show Current Step](running-routine-notification.md) continue working offline.
- **iOS Safari Browser Tab (Not Installed):** Explains that iPhone and iPad require **Share → Add to Home Screen** before Safari can deliver background Web Push notifications.
- **Permission Blocked:** Shows a high-contrast alert (`role="alert"`) explaining how to re-enable notifications in browser or system settings.
- **Unsupported Browser:** Explains that background push is unavailable in this browser while gentle chimes continue working whenever Rootines is open.

### Scheduling, Suppression & Delivery
- Every minute, the server evaluates active device subscriptions against recurring routines (`target_time_enabled = true`, `start_reminder_enabled = true`, `one_time = false`) in each device's local IANA timezone.
- Midnight crossings (for example, a `12:15 AM` target minus a `30 min` routine and `10 min` lead = `11:35 PM` the previous evening) and Daylight Saving Time transitions are calculated accurately in the device's local timezone.
- **Suppression:** If a routine is already `running` or `paused` in the household's `active_sessions`, its reminder is skipped.
- **At-Most-Once Delivery:** Each `(device subscription, routine, local target date)` pair is recorded in a server-side delivery ledger so a reminder never fires twice, while a 5-minute grace window protects against brief scheduler delays.
- **Automatic Cleanup:** Stale push endpoints (`404` / `410 Gone`), departing household members (`leave_household`), and deleted accounts (`delete_my_account_data`) have their push subscriptions removed automatically.

### Launching From a Reminder Notification
- Tapping the notification (or **Start Now** on Android/Desktop) focuses an open Rootines window or opens `/?startRoutine=<routineId>`, cleans the URL parameter, and starts that routine on the Active Timer screen.

---

## Acceptance Criteria

- **AC-SSR1 (Per-Device Push Subscription & RLS Isolation)**: Given a signed-in household member enables **Time to Start**, Rootines subscribes via `PushManager` (VAPID), stores the device subscription (`endpoint`, `p256dh`, `auth`, IANA `timezone`, `default_reminder_lead_minutes`, `start_reminders_enabled`) in `public.push_subscriptions` scoped to `(user_id, device_id)`, and enforces strict RLS so users can only read, update, or delete their own device subscriptions within households they belong to.
- **AC-SSR2 (Account Deletion & Household Leave Cleanup)**: Given a user has active `push_subscriptions`, when they leave a household (`leave_household`) or delete their account (`delete_my_account_data`), their corresponding push subscriptions (and cascading delivery records) are automatically deleted.
- **AC-SSR3 (DST-Safe, Midnight-Safe & Counted-Flex Due Calculation)**: Given a routine with `target_time_enabled = true`, `start_reminder_enabled = true`, `one_time = false`, and counted-flex or fixed segments, `get_due_start_reminders` computes `total_minutes = ceil(sum(effective_planned_seconds) / 60)`, applies per-routine lead time or `subscription.default_reminder_lead_minutes`, evaluates `target_days` and midnight crossings in `subscription.timezone`, and matches within a 5-minute grace window.
- **AC-SSR4 (Active-Session Suppression & At-Most-Once Idempotency)**: Given a due routine is already `running` or `paused` in `public.active_sessions` for that household, `get_due_start_reminders` suppresses it; once delivered and recorded in `public.reminder_deliveries`, the same `(subscription_id, routine_id, scheduled_for_date)` is never returned again.
- **AC-SSR5 (Secured Edge Functions & Stale Endpoint Pruning)**: Given `dispatch-reminders` (authenticated via `auth: 'secret'` for `pg_cron`/`pg_net`) sends a Web Push payload and receives HTTP `404` or `410`, it deletes the stale `push_subscriptions` row; given a signed-in user invokes `send-test-reminder` (`auth: 'user'`), it sends a test notification only to the caller's own RLS-scoped subscription for that `deviceId`.
- **AC-SSR6 (Service Worker Push & Deep-Link Launch)**: Given the custom `injectManifest` Service Worker (`web/src/sw.ts`) receives a `push` event, it displays a notification with routine title, recommended start & target finish times, and a **Start Now** action; clicking the notification focuses or opens Rootines with `?startRoutine=<routineId>` (or `postMessage`) and launches that routine into the Active Timer.
- **AC-SSR7 (6 Device States & WCAG 2.1 AA Controls)**: Given any of the 6 device states (`enabled`, `ready-off`, `local-only`, `ios-browser`, `blocked`, `unsupported`), **Notification & Chime Settings** renders calm, high-contrast status cues (`>= 4.5:1` text, `>= 3.0:1` borders across all 4 themes), `>= 48×48px` touch targets, a **Remind me** dropdown (`At start / 5 / 10 / 15 / 30 min early`) while **Time to Start** is on, a **Send Test Notification** action when enabled, zero horizontal overflow at `360×800` and `200%` text scaling, and zero `axe-core` violations.
- **AC-SSR8 (Auto-Sync Timezone & Lead Time + Editor Copy)**: Given push reminders are enabled on a device, opening Rootines or changing `Default Reminder Lead Time` syncs the updated IANA timezone and lead minutes to `push_subscriptions`, and the Routine Editor displays `"Notifies at <time> (<lead>) on enabled family devices."`.
- **AC-SSR9 (No Lost Settings Taps)**: Given Rootines is still opening and saved settings have not loaded yet, when a parent changes a setting (for example, `Default Reminder Lead Time` to `At start`), then that change is kept once loading finishes and every other saved setting on the device stays as it was; given two different settings are changed in quick succession, both changes are kept.
