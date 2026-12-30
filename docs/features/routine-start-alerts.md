# Alerts When a Family Member Starts a Routine

**Routine start alerts** let you know when someone else in your family starts a routine, such as when a grandparent begins Bedtime while you're out.

---

## Overview

Turn on **Follow Other Devices** on any signed-in device. When another family member starts a routine, that device gets one notification with the child's name, the routine, who started it, and about when it will finish. Tapping it opens the live timer.

The setting is off until you turn it on, and each device has its own switch. After the start, the same switch keeps the notification on the current step without sound: see [Running Routine Notifications](running-routine-notification.md).

---

## User Stories

- *As a parent away from home, I want to know when a caregiver starts Bedtime, so that I can follow along.*
- *As a caregiver, I want to choose which of my devices get these alerts, so that a child's tablet stays quiet.*
- *As the person who started the routine, I don't want an alert about my own action.*

---

## Behavior Guide

- **Where to find it:** open **Notification & Chime Settings** (the bell). The switch is under **During a Routine**. Each switch works on its own.
- **Who gets an alert:** other members of your household who joined with the family code and turned the switch on. Your own other devices show the start without sound. The device that started the routine shows nothing.
- **One alert per start:** pausing, resuming, adding time, or finishing a step only updates the notification silently.
- **Late or finished runs stay quiet:** if the starting device was offline and connects more than 5 minutes after the start, or the routine has already finished, no alert is sent.
- **Tapping the alert** opens that child's live timer. It never starts a second routine. If the routine is over, Rootines opens on Home.
- **Privacy:** the alert shows the child's name and routine title, which may be visible on a lock screen.

---

## Acceptance Criteria

- **AC-RSA1 (Opt-in, per device):** Given a device that already has reminders on, when this feature ships, then routine start alerts are off until switched on there.
- **AC-RSA2 (Independent switches):** Given either switch is toggled, then the others keep their values; the device stays subscribed while any server-sent switch is on and is unsubscribed when all are off.
- **AC-RSA3 (Recipients):** Given a member starts a routine, then opted-in devices of other members of that household are alerted, the starter's other opted-in devices show it silently, and the starting device gets nothing.
- **AC-RSA4 (Once per run):** Given one run, when it is updated many times, then each device is alerted at most once; a new run alerts again.
- **AC-RSA5 (No stale alerts):** Given a run synced more than 5 minutes after it began, or already finished, then no alert is sent.
- **AC-RSA6 (Never blocks a start):** Given alert delivery fails, then the routine still starts and syncs normally.
- **AC-RSA7 (Open, not start):** Given an alert is tapped, then Rootines opens that child's live timer without starting a routine, and stays on Home if no live run exists.
- **AC-RSA8 (Server-only queue):** Given any signed-in user, then they cannot read or claim the alert queue.
- **AC-RSA9 (Test button):** Given either switch is on, then **Send Test Notification** delivers to this device.
