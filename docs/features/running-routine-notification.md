# Running Routine Notifications

**Running routine notifications** keep the current step in view after you leave Rootines, so you can answer a message or check the weather without losing your place.

---

## Overview

Start a routine, then leave the app. Your phone shows the child's name, the current step, and when that step ends. Come back and the notification clears itself.

You can also follow a routine that is being run on another device, and get one gentle alert when a step runs past its time.

Each choice is a separate switch on each device. All of them are off until you turn them on.

---

## User Stories

- *As a parent running Bedtime on my phone, I want to see the current step after I leave the app, so that I don't lose track of it.*
- *As a caregiver in another room, I want to follow the steps as they happen, so that I know when to come and help.*
- *As a parent, I want one alert when a step runs over while the app is in the background, so that I can check in calmly.*
- *As a parent who hasn't signed in, I want the current step shown on my own phone anyway.*

---

## Behavior Guide

### Where to find the switches

Open **Notification & Chime Settings** (the bell). Under **While a Routine Runs**:

| Switch | What it does | Needs Family Sync |
| :--- | :--- | :--- |
| **Show Running Routine** | Shows the current step when you leave Rootines during a routine | No |
| **Follow Running Routines** | Shows steps as they change on your family's other devices | Yes |
| **Step Overtime Alerts** | Sends one alert when a step runs past its time in the background | Yes |

### What the notification says

- **Running:** "Ava · Brush Teeth until 7:42 PM", with "Step 3 of 6 · Bedtime" below.
- **Paused:** "Ava · Brush Teeth paused".
- **Past its time:** "Ava · Brush Teeth is taking extra time".
- **Finished or ended early** (when following): "Ava finished Bedtime" or "Ava's Bedtime ended".

It shows the time the step ends, not a ticking countdown. There are no Done or Pause buttons.

### How it behaves

- **One per child:** a new step replaces the previous one, without sound. Two children running routines get one notification each.
- **Tapping it** opens that child's live timer. It never starts a routine.
- **Coming back to Rootines** clears the notification for the routine on screen.
- **Works offline:** **Show Running Routine** needs no connection or account. If another device changes the step, turn on **Follow Running Routines** too, so the notification keeps up.
- **The device that made a change** gets no follow update about it.
- **With start alerts on:** when someone starts a routine, you get the normal [start alert](routine-start-alerts.md) only. Later steps update without sound.
- **Overtime alerts** come once per step and can be up to about a minute late. Steps that ended more than 5 minutes ago stay quiet.
- **On iPhone and iPad:** Rootines must be added to the Home Screen. When following another device, you see the start and finish but not every step.
- **Privacy:** the child's name, step, and routine may be visible on a lock screen.

---

## Acceptance Criteria

- **AC-RRN1 (Off by default, per device):** Given a device where this feature is new, then all three switches are off, and changing one never changes another device or another switch.
- **AC-RRN2 (Shown on leaving):** Given **Show Running Routine** is on and a routine is running or paused, when Rootines is hidden, then one silent notification shows the child, step, step end time or paused state, step number, and routine.
- **AC-RRN3 (Cleared on return):** Given that notification is showing, when Rootines becomes visible, then it is removed.
- **AC-RRN4 (Nothing to show):** Given no routine is active, the run is finished, the switch is off, or permission is not granted, when Rootines is hidden, then nothing is shown.
- **AC-RRN5 (No account needed):** Given a signed-out device that allows notifications, then **Show Running Routine** can be turned on and works offline.
- **AC-RRN6 (Open, not start):** Given a running routine notification is tapped, then that child's live timer opens and no routine starts.
- **AC-RRN7 (Follow recipients):** Given a run changes, then only devices in that household with **Follow Running Routines** on are updated, including the same person's other devices, and never the device that made the change.
- **AC-RRN8 (Meaningful changes only):** Given a run is saved again with the same step, status, and end time, then no update is sent.
- **AC-RRN9 (Newest state wins):** Given several quick changes, or an update that arrives late, then the device ends on the newest step and never returns to an older one.
- **AC-RRN10 (One start message):** Given a device has start alerts and following on, when someone else starts a routine, then it gets the start alert and no second message for the start.
- **AC-RRN11 (End state):** Given a followed run finishes or is ended early, then the notification says so.
- **AC-RRN12 (Overtime once):** Given **Step Overtime Alerts** is on and a running step passes its end time, then each device is alerted at most once for that step, and never when it ended more than 5 minutes ago.
- **AC-RRN13 (iPhone and iPad):** Given a followed run on an iPhone or iPad, then only its start and end are sent.
- **AC-RRN14 (Never blocks a routine):** Given queueing or delivery fails, then the routine still saves and syncs normally.
- **AC-RRN15 (Server-only queue):** Given any signed-in user, then they cannot read or claim the update or overtime queues.
