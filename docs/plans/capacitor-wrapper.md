# Plan: Capacitor wrapper for a native live notification

Status: **Not started.** Decide on C1 after about a week of using [Running Routine Notifications](../features/running-routine-notification.md) on real phones.

## Goal

A ticking countdown with progress and Done and Pause buttons outside the app, which a web notification cannot do. Locked decision D1 already allows this path, so [the architecture decisions](../architecture/phase0-cross-platform-readiness.md) stay as they are. The PWA stays the main app; the wrapper ships the same `web/dist`.

## What the web version cannot do

- No ticking countdown, progress bar, or status bar chip.
- It can be swiped away and does not come back until the next change.
- No Done or Pause without opening the app.
- On iPhone and iPad, no step-by-step updates when following.

## Phases

Each phase is usable on its own.

| Phase | Outcome | Main risk |
| :--- | :--- | :--- |
| **C1. Android shell** | Installed app `do.wiz0floyd.rootines`, signed in and syncing | Google blocks sign-in inside web views, so it needs native sign-in and `signInWithIdToken`. Data stored only in the PWA must move by backup and restore |
| **C2. Live notification** | Ticking countdown, progress, and Android 16 status bar chip on the phone running the routine | Port `RoutineNotificationHelper.kt` from the frozen Android app, or use a plugin |
| **C3. Updates from other devices** | Firebase Cloud Messaging beside Web Push | Must work with the app closed, so native code has to build the notification from the message |
| **C4. Done and Pause** | Buttons work with the app closed | Hardest part: native code must save the change without breaking the sync rules (`revision`, `watermark_epoch_millis`) |
| **C5. iPhone** | Lock Screen Live Activity | Needs a Mac build and a paid Apple developer account. Separate decision |

## Notes for whoever starts

- **Countdown:** Android's chronometer counts down by itself from the step's end time. Check on a phone whether that removes the need for a foreground service.
- **Promotion rules:** a [Live Update](https://developer.android.com/develop/ui/views/notifications/live-update) needs the `POST_PROMOTED_NOTIFICATIONS` permission, an ongoing notification with a title, and no custom layout. People can turn it off.
- **Plugin candidate:** `@ciabosoftwaresolutions/capacitor-live-activities` covers Android Live Updates and iOS Live Activities, but lists one maintainer (checked 2026-12-30). Compare open-source options before choosing.
- **Server:** `running_routine_updates` already holds the newest step per device, so C3 needs a delivery type on `push_subscriptions` and a Firebase sender, not a new queue.
- **Service worker:** Web Push does not work inside the wrapper. Turn the service worker off there and update the app through its own releases.

## What the owner provides

Firebase project, signing key, installs and phone tests, and any Apple account.
