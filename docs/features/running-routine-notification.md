# Running Routine Notifications

**Running routine notifications** keep the current step in view after you leave Rootines, so you can answer a message or check the weather without losing your place.

---

## Overview

Start a routine, then leave the app. Your phone shows the child's name, the current step, and when that step ends. Come back and the notification clears itself.

You can also follow a routine that is being run on another device, and get one gentle alert when a step runs past its time.

Each choice is separate on each device. Instead of the notification you can show the step as a [media player tile](media-player-timer.md).

---

## User Stories

- *As a parent running Bedtime on my phone, I want to see the current step after I leave the app, so that I don't lose track of it.*
- *As a caregiver in another room, I want to follow the steps as they happen, so that I know when to come and help.*
- *As a parent with a phone and a tablet on one account, I want to run a routine on one and follow it on the other.*
- *As a parent, I want one alert when a step runs over while the app is in the background, so that I can check in calmly.*
- *As a parent who hasn't signed in, I want the current step shown on my own phone anyway.*

---

## Behavior Guide

### Where to find the switches

Open **Notification & Chime Settings** (the bell). Everything is on one screen, in two groups.

**During a Routine**

**Show Current Step** is a choice of one: **Off**, **Notification** (shows the current step when you leave Rootines during a routine), or [**Media Player**](media-player-timer.md). It needs no Family Sync.

| Switch | What it does | Needs Family Sync |
| :--- | :--- | :--- |
| **Gentle Chimes** | Plays chimes while Rootines is open | No |
| **Follow Other Devices** | Tells you when a routine starts on another device, then shows its steps without sound | Yes |
| **Step Overtime** | Sends one alert when a step runs past its time in the background | Yes |

**Starting a Routine**

| Switch | What it does | Needs Family Sync |
| :--- | :--- | :--- |
| **Time to Start** | Sends [start-time reminders](server-side-reminders.md) for scheduled routines. While it is on, the default reminder time and the upcoming reminders appear below it | Yes |

**Show Current Step** is **Off**, and **Follow Other Devices**, **Step Overtime**, and **Time to Start** are off, until you turn them on. With **Media Player** chosen, **Step Overtime** is hidden and off. **Follow Other Devices** replaces **When Someone Starts a Routine**: a device that had that on keeps it on.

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
- **Works offline:** **Show Current Step** needs no connection or account. When you are signed in and someone changes the same run on another device, the notification keeps up.
- **Your own devices count as other devices:** start on your phone, and your tablet can follow. The start is silent there, because you already know about it. When another family member starts, you get the normal [start alert](routine-start-alerts.md) with sound.
- **The device that made a change** gets no update about it.
- **Overtime alerts** reach devices that are running or following the routine. They come once each time a step runs out of time, normally within 5 seconds. If you add time or go back to a step and it runs over again, you get another alert. Pausing during overtime does not repeat it. Steps that ended more than 5 minutes ago stay quiet.
- **On iPhone and iPad:** Rootines must be added to the Home Screen. When following another device, you see the start and finish but not every step. **Show Current Step** there shows the step as you left it, even if another device moves on.
- **Privacy:** the child's name, step, and routine may be visible on a lock screen.

---

## Acceptance Criteria

- **AC-RRN1 (Per device):** Given a device where this feature is new, then **Show Current Step** and **Step Overtime** are off, **Follow Other Devices** keeps the device's earlier start alert choice, and changing one switch never changes another switch or device.
- **AC-RRN2 (Shown on leaving):** Given **Show Current Step** is on and a routine is running or paused, when Rootines is hidden, then one silent notification shows the child, step, step end time or paused state, step number, and routine.
- **AC-RRN3 (Cleared on return):** Given that notification is showing, when Rootines becomes visible, then it is removed.
- **AC-RRN4 (Nothing to show):** Given no routine is active, the run is finished, the switch is off, or permission is not granted, when Rootines is hidden, then nothing is shown.
- **AC-RRN5 (No account needed):** Given a signed-out device that allows notifications, then **Show Current Step** can be turned on and works offline.
- **AC-RRN6 (Open, not start):** Given a running routine notification is tapped, then that child's live timer opens and no routine starts.
- **AC-RRN7 (Who is updated):** Given a run changes, then only that household's devices are updated: those with **Follow Other Devices** on, including the same person's other devices, and those with **Show Current Step** on that have already changed this run. The device that made the change is never updated.
- **AC-RRN8 (Meaningful changes only):** Given a run is saved again with the same step, status, and end time, then no update is sent.
- **AC-RRN9 (Newest state wins):** Given several quick changes, or an update that arrives late, then the device ends on the newest step and never returns to an older one.
- **AC-RRN10 (One start message):** Given **Follow Other Devices** is on, when a routine starts on another device, then exactly one start message arrives: with sound if another family member started it, silent if the same account did.
- **AC-RRN11 (End state):** Given a followed run finishes or is ended early, then the notification says so.
- **AC-RRN12 (Overtime once):** Given **Step Overtime** is on and a running step passes its end time, then each device that has changed or follows this run is alerted once, within 5 seconds of the end time; it is alerted again only after the step has had time left again, and never when it ended more than 5 minutes ago.
- **AC-RRN13 (iPhone and iPad):** Given a followed run on an iPhone or iPad, then only its start and end are sent.
- **AC-RRN14 (Never blocks a routine):** Given queueing or delivery fails, then the routine still saves and syncs normally.
- **AC-RRN15 (Server-only queue):** Given any signed-in user, then they cannot read or claim the update or overtime queues.
- **AC-RRN16 (One screen):** Given the settings are open, then every switch is on that screen, and the reminder time and upcoming reminders appear only while **Time to Start** is on.
