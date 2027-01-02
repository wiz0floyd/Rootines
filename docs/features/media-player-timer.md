# Media Player for the Running Step

## Overview

Rootines can show the running routine as a media player tile, the same tile a music or radio app uses. It sits on the lock screen and in the notification shade, so a child's current step and time are visible without opening the app, **Play/Pause** and **Next** work from there, and the chimes are heard when the screen is off.

It is off until you choose it. It takes over the phone's audio, so music or a podcast on the same phone pauses.

## User Stories

- *As a parent*, I want to see the current step on my lock screen, so that I can check on the routine without unlocking the phone.
- *As a parent*, I want to hear the overtime chime with the screen locked, so that a step that runs long gets noticed.
- *As a child*, I want to press Next on the tile, so that I can finish a step without opening the app.
- *As a parent*, I want one way of being told about the running step, so that I am not alerted twice.

## Behavior Guide

### Choosing it

Open **Notification & Chime Settings**. Under **Show Current Step**, choose one:

| Choice | What happens |
| --- | --- |
| **Off** (default) | Nothing when you leave Rootines. |
| **Notification** | A notification shows the step when you leave Rootines. See [Running Routine Notification](running-routine-notification.md). |
| **Media Player** | A media tile shows the step. Pauses other audio. |

The choice is saved on this device only. It works signed out, and **Media Player** does not need notification permission. If this browser cannot show notifications, **Notification** is not offered.

**Media Player** is not offered in a browser without media controls.

### While it is chosen

- No current-step notification is shown.
- **Step Overtime** is hidden and its alert is off on this device. Your Step Overtime setting comes back when you choose something else.
- **Gentle Chimes** still decides whether there is any chime. With it off, the player plays only the tick.
- Each chime is heard once: the player plays it, and the app does not play it again.
- **Follow Other Devices** works as before.

### Tick Volume

While the routine's tile is playing, a short soft tick sounds once a second. Phones can stop audio that is completely silent, and with it the overtime chime and the title change.

**Tick Volume** appears under **Show Current Step** while **Media Player** is chosen. The middle is the default. **Quietest** is very hard to hear, and some phones may treat it as silence: if the overtime chime goes missing, turn the tick up. The choice is saved on this device only.

### During a routine

- The tile appears when you start a routine, or at your next tap on a running one (Done, resume, and so on). Browsers only let audio start from a tap.
- It shows the child and step ("Ava · Brush Teeth"), the step number and routine ("Step 3 of 6 · Bedtime"), and the step's progress.
- Each step starts with its chime, then only ticks until time is up, when the overtime chime plays once. The tile's title then ends in "is taking extra time".
- **Pause** pauses the routine, and **Play** resumes it. The paused title ends in "paused".
- **Next** is the same as **Done**.
- After the last step the finish sound plays and the tile goes away. It also goes away when you end the routine.
- Going back to Home keeps the tile while the routine runs.
- If another app takes over the audio, the routine keeps running. Press Play on the tile to bring the sound back.
- The tile shows the routine you last had on the timer screen.

### Limits

- A routine started on another device does not show a tile until you open it and tap. Because Step Overtime is off in this mode, this device gets no overtime alert for it.
- If the phone closes Rootines to save battery, the tile goes with it.

## Acceptance Criteria

- **AC-MPT1**: Given a device that has never chosen, when the settings sheet opens, then **Off** is selected in a radio group named "Show Current Step" with the options Off, Notification, and Media Player.
- **AC-MPT2**: Given a device that had the Show Current Step switch on, when the settings sheet opens, then **Notification** is selected.
- **AC-MPT3**: Given any choice, when another is selected, then only the new one is selected, and it is still selected after reloading.
- **AC-MPT4**: Given notifications are blocked or unsupported, when the sheet opens, then Notification is not offered and Media Player still is.
- **AC-MPT5**: Given a browser without media controls, when the sheet opens, then Media Player is not offered.
- **AC-MPT6**: Given Media Player is selected, when the app is left during a routine, then no current-step notification is shown.
- **AC-MPT7**: Given Step Overtime is on, when Media Player is selected, then the Step Overtime switch is hidden and the saved subscription has it off; when another choice is selected, then it is on again.
- **AC-MPT8**: Given Media Player is selected, when a routine is started, then the player plays that step's chime followed by silence, with the title, step number, routine name, and progress on the tile.
- **AC-MPT9**: Given a playing step, when its time runs out, then the overtime chime is heard once and the title ends in "is taking extra time".
- **AC-MPT10**: Given a playing tile, when Pause then Play is pressed, then the routine pauses and resumes.
- **AC-MPT11**: Given a playing tile, when Next is pressed, then the current step is completed and the tile shows the next one.
- **AC-MPT12**: Given the last step, when it is completed, then the finish sound plays once and the tile is removed; ending the routine removes the tile at once.
- **AC-MPT13**: Given Media Player is playing, when the app would play a step chime, then it stays silent; with Gentle Chimes off, the player plays only the tick.
- **AC-MPT14**: Given Media Player is selected, when the sheet is shown on a 360px phone at 200% text in any of the 4 themes, then the choices fit without sideways scrolling, each is at least 48px tall, and the selected one is marked by shape as well as color.
- **AC-MPT15**: Given Media Player is selected, when the sheet is shown, then a "Tick Volume" slider is set to the middle; with any other choice there is no slider.
- **AC-MPT16**: Given the slider is moved, when the app is reloaded, then it keeps its position.
- **AC-MPT17**: Given a playing step, then a tick sounds each second, before and after the overtime chime and after the step's audio runs out; the finish sound has no tick.
- **AC-MPT18**: Given the slider, then its middle plays the tick 20 dB below the loudest setting and its lowest plays it 60 dB below.
- **AC-MPT19**: Given a 360px phone at 200% text in any of the 4 themes, then the slider fits without sideways scrolling, is at least 48px tall, and its track has at least 3:1 contrast.
