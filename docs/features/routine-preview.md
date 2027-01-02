# Routine Preview

## Overview

Get a routine ready, then hand the phone over. The preview shows what is coming up and one big **Start** button, so a child can begin when they are ready. Nothing is timed until Start is pressed.

## User Stories

- *As a parent, I want to queue up a routine without starting the clock, so that my kids can press Start themselves.*
- *As a child, I want to see my steps and press one big button, so that I know what is coming.*

## Behavior Guide

- **Opening it:** On Home, tap a routine's picture or name. The card's **Start** button still starts in one tap. A routine that is already running has no preview; use **View**.
- **What it shows:** The child's name, the routine's picture and name, each step with its picture and length, and the total time. The only controls are **Back**, **Start**, and the finish-time choice when one is needed.
- **Finish time:** If the routine's finish time is between 1 minute and 3 hours away, the preview shows it and Start uses it. Otherwise a grown-up picks **Finish by** (on time from the moment Start is pressed), **Running 5m late** (only with flexible steps), or **No clock goal**. Finish by is preselected. Changing the choice moves nothing on screen. Start never opens a pop-up.
- **Waiting:** The screen stays awake while the preview is open (on browsers that support it). Reloading or closing the app returns to Home.
- **Back:** The on-screen **Back** button and the phone's Back gesture return to Home without starting anything.
- **Same device only:** The preview is not sent to other phones or tablets.

## Acceptance Criteria

- **AC-RP1:** Given Home, when a routine's picture or name is tapped, then the preview lists its steps and total time, and no timer starts.
- **AC-RP2:** Given the preview, when **Start** is pressed, then the timer starts that routine for the shown child.
- **AC-RP3:** Given the preview, when Back is used (on screen or on the device), then Home shows and nothing was started.
- **AC-RP4:** Given a running routine, when its card is shown, then it offers no preview.
- **AC-RP5:** Given a finish time outside the 1 minute to 3 hour window, when the preview is open, then the finish-time choice shows, and Start applies the chosen goal computed at the moment of the press. Changing the choice does not move the buttons or steps.
- **AC-RP6:** Given the preview is open, then a screen wake lock is requested.
- **AC-RP7:** Given all four themes at `360px` and `200%` text, then the preview has no `axe-core` violations, no horizontal overflow, and controls of at least `48px × 48px`.
