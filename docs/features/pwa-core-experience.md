# Phase 1: Core Family Experience (PWA)

## Overview

The **Rootines Phase 1 PWA** brings the calm, storybook-inspired routine experience proven in the Android POC into one installable cross-platform web app (`do.wiz0floyd.rootines` / `https://rootines.wiz0floyd.do`) for phones, tablets, and desktops.

Families get four core workspaces designed for sleepy toddlers and busy caregivers alike:
1. **Home & Growing Tree** — a living six-stage tree hero, uncluttered Daily and One-Time routine cards, drag-or-button reordering, and a calm Routine Editor.
2. **Active Foreground Timer** — a gentle countdown and overtime timer with Wake Lock, synthesized marimba chimes (plus cheerful sleigh bells in Christmas Mode), flexible step adjustments, live mid-run editing, multi-device sync, and real-time celebration star awards.
3. **Drawing Space** — a kid-friendly vector sketchbook and photo icon studio with instant in-place editing, Undo/Redo/recoverable Clear, search/filters, and icon-pack sharing.
4. **Parents Corner** — a toddler-gated caregiver hub inside the Growing Tree Progress sheet for adjusting stars, managing child profiles, switching themes, configuring chimes and reminder defaults, managing Family Cloud Sync, and importing/exporting Android v3 backups.

Every screen across all four themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*) meets **WCAG 2.1 Level AA** on compact `360×800` and `375×812` viewports, including at `200%` text scaling.

---

## User Stories

- *As a child, I want to see my Growing Tree thrive as I earn golden stars, draw my own routine icons, follow a calm countdown timer with gentle marimba chimes, and see my tree level up right away when a grown-up celebrates my flexibility.*
- *As a parent, I want an uncluttered Home screen with no extra admin buttons, quick drag-or-button reordering for routines, a Routine Editor that shows exactly when to start so we finish on time, and a weekday schedule so weekend mornings stay relaxed.*
- *As a parent running a morning routine, I want the screen to stay awake, flexible steps to shrink gracefully before being dropped when we run behind, and the ability to edit steps live mid-run while keeping another caregiver's phone in sync.*
- *As a parent using a shared tablet, I want Parents Corner tucked behind a randomized arithmetic Parent Gate inside the Growing Tree Progress sheet (with a per-device toggle to turn it off on my own phone), where I can fix stars, manage children, pick a theme, and back up or restore our data.*
- *As a parent or child using large text (`200%`), keyboard navigation, or a screen reader, I want every control to be clearly labeled, at least `48px × 48px`, high contrast across all four themes, and free of clipped text or horizontal scrolling.*

---

## Behavior Guide

### 1. Home, Growing Tree & Routine Editor
- **Themed 6-stage Growing Tree SVG:** The Home hero renders a crisp, theme-aware inline SVG illustrating the active child's current stage—**Tiny Sprout** (`0 ★`), **Little Sprout** (`1 ★`), **Happy Sapling** (`3 ★`), **Leafy Tree** (`6 ★`), **Blooming Tree** (`11 ★`), and **Mighty Starlight Tree** (`20+ ★`). Switching themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*), switching child profiles, or earning/adjusting stars redraws the tree immediately.
- **Uncluttered Home & exclusive Parents entry:** There is **no** top-level Parents card or Parents header button on Home. Tapping the Growing Tree hero opens the **Tree Progress Sheet**, showing earned stars, progress toward the next milestone, and the exclusive **`Parents: Adjust Stars & Tools`** entry row (`>= 48px` tall).
- **Daily & One-Time routine cards:**
  - All routines remain visible on Home every day, grouped into **Daily Routines** and **One-Time Adventures**.
  - Scheduled routines display a clear summary pill (e.g., `By 8:00 AM · Weekdays` or `By 8:00 AM · Mon, Wed, Fri`). Starting a recurring routine on an off-day skips enforcing the clock deadline.
  - **Accessible reordering:** Daily routine cards support both **drag-to-reorder** (via a `>= 48px × 48px` drag handle with smooth viewport tracking) **and** dedicated **Move Up** / **Move Down** buttons so keyboard, switch, and screen-reader users can reorder effortlessly.
  - A calm **Drawing Space** entry card opens the sketchbook studio in one tap.
- **Routine Editor:**
  - Configure title, icon, theme color (`sunrise`, `twilight`, `meadow`, `ocean`, `berry`, `sunshine`), Daily vs. One-Time mode, assigned children, and up to 25 ordered steps.
  - **Target Finish Time & Weekly Days:** Enabling Target Finish Time reveals:
    - Wrapping `FlowRow` day chips (`Sun`–`Sat`, each `>= 48px × 48px` with full-day accessible names `"Sunday"` through `"Saturday"`) plus **Every Day**, **Weekdays**, and **Weekends** quick presets (selecting all 7 days normalizes to `[]` = Daily). Hidden for One-Time routines.
    - A live **`"Start by X to finish by Y"`** preview calculated as `targetFinishTime − totalDurationSeconds` (handling midnight crossings cleanly).
    - A **Remind When to Start** full-row `role="switch"` toggle that reveals lead-time chips (`Default`, `At start`, `5m`, `10m`, `15m`, `30m`). *Note: In Phase 1 PWA MVP, reminder preferences persist and sync cleanly; background push reminders arrive in `v1.1`.*
  - **Flexible & counted steps:** Each step can be marked **Flexible**—either continuous time (minimum 60s when shrinking) or counted items (`flexUnitCount` × `flexUnitSeconds`, e.g., 3 books × 2 min each).
  - **Icon Picker with inline Edit:** Inside *My Icons*, every saved vector drawing tile includes a `>= 48px` **Edit** button that jumps directly into the full-screen canvas and updates that drawing in place.

### 2. Active Foreground Timer
- **Calm countdown & overtime:** Displays the active step icon, title, remaining `MM:SS` countdown, progress bar, Pause/Resume, Done/Next, Skip, and `+1 Min` controls. Past `00:00`, the timer counts gently upward in **`+MM:SS` overtime** without harsh alarms.
- **Screen Wake Lock:** Requests `navigator.wakeLock.request("screen")` while a routine runs in the foreground, automatically re-acquires the lock on `visibilitychange` when returning to the tab, and degrades quietly when a browser does not support Wake Lock.
- **Web Audio chimes (unlocked on first tap):** Pure Web Audio PCM synthesis plays gentle, toddler-friendly marimba/bell cues (`chime`, `twinkle`, `bubbles`, `lullaby`, `fanfare`) without external MP3 assets. When **Christmas Mode** is active, cheerful shimmering sleigh-bell harmonics layer onto non-lullaby chimes. The `AudioContext` initializes/resumes on the user's first interactive tap so mobile Safari and Chrome allow playback reliably.
- **Shrink-before-drop flexible adjustments:** Using `TreeGrowthEngine.computeFlexSchedule`, when a scheduled routine falls behind its target finish deadline, upcoming flexible steps shrink proportionally first (or drop whole counted items down to 1) and are trimmed only when shrinking cannot reclaim enough time—while keeping non-flexible steps intact.
- **Live Routine Edit mid-run:** Tapping **Edit Steps** during an active run opens a bottom sheet where caregivers can adjust durations, toggle flexibility, add/remove steps, or reorder steps (via drag handle or **Move Up** / **Move Down**) without losing the running clock.
- **Live Session multi-device sync:** When signed in to a Supabase household, timer transitions publish conflict-aware updates anchored to server time (see [`pwa-offline-sync-and-backup.md`](pwa-offline-sync-and-backup.md)) so partner devices reflect pauses, skips, step changes, and remaining time accurately.
- **Celebration & real-time "Award Golden Star anyway":**
  - Finishing a routine plays a calm celebration view with the updated Growing Tree.
  - Whenever a **daily** routine finishes past its target deadline / planned duration, a full-row **`role="checkbox"`** card appears: **"Award Golden Star anyway"** — *"Outside delay or late start? Celebrate staying flexible!"*
  - Checking it immediately plays the star-pop/fanfare chime, updates the headline to *"Flexible & Focused! Golden Star!"*, updates the child's star count, tree SVG, and level-up badge in real time, and persists the excused star via `progressRevision + 1` with reason `"Late start / outside factor"`. Unchecking reverts cleanly.
  - Hidden on on-time completions and one-time routines.

### 3. Drawing Space
- **Normalized vector sketchbook canvas:** Drawings store resolution-independent `0..1` vector coordinates encoded by `SketchStrokeCodec` (max 60 strokes, 64 points/stroke, `16,000` chars). The `<canvas>` observes layout size with `ResizeObserver`, performs lazy sizing on `pointerdown` so coordinates never drift after rotation or resizing, and sets `touch-action: none` so fingers never scroll the page mid-stroke.
- **Palette & brush controls:** Offers a **10-color palette** (9 storybook ink colors—`coral`, `tangerine`, `gold`, `mint`, `sky`, `periwinkle`, `berry`, `lavender`, `ink`—plus the `eraser` tool swatch, matching `SketchStrokeCodec`) and three brush widths (`s`, `m`, `l`). Every swatch and width button is `>= 48px × 48px` with non-color selected cues (checkmark, ring/border weight, label).
- **Undo, Redo & recoverable Clear:** Beneath the canvas, **Undo** removes the last stroke, **Redo** restores it, and **Clear** empties the canvas while pushing the previous strokes onto the Undo stack so a single tap on **Undo** restores the entire drawing.
- **1-tap Edit in place vs. Save as Copy & unsaved guard:**
  - Tapping a vector drawing opens the full-screen canvas directly with its strokes and label pre-loaded.
  - **Save** updates the drawing in place (preserving its `id` so every routine and step using `sketch_<id>` updates instantly).
  - **Save as Copy** saves a new drawing with a distinct `id` while leaving the original untouched.
  - Closing without edits exits immediately; closing after changing strokes or the label shows a discard confirmation dialog.
- **Gallery layout, paired creation dock & empty states:**
  - Search by label or filter by **All**, **Drawings**, or **Photos**.
  - When the gallery has at least one item, an anchored bottom creation dock pairs **Upload Photo** (secondary) beside **New Drawing** (primary).
  - When the gallery is completely empty, the bottom dock **hides** (avoiding duplicate buttons) and the welcome card presents **Upload Photo** and **New Drawing** together.
  - At `200%` text scaling on compact `360px` phones, the paired buttons automatically stack vertically so labels never clip or overflow.
  - Selecting **Photos (0)** when drawings exist without photos displays *"No photos uploaded yet"* with an inline **Upload Photo** button.
- **Photo icons (`img_webp:`):** Selected images are center-cropped to a square and compressed to WebP Base64 payloads prefixed with `img_webp:` guaranteed `<= 15,500` characters, syncing cleanly via Supabase and v3 JSON packs. Tapping a photo opens a detail viewer with large preview, Rename, Export JSON, and Delete.
- **Overflow actions, delete warning & icon packs:** Every card offers Rename, Duplicate, Export JSON, and Delete. Deleting an icon referenced by routines or steps displays a confirmation warning showing the exact number of places using it. The gallery menu supports importing and exporting `.json` icon packs.

### 4. Parents Corner
- **Parent Gate & per-device toggle:** Entered exclusively from **Tree Progress Sheet → `Parents: Adjust Stars & Tools`**. When **Require Parent Gate** is ON (default, stored per device), an accessible arithmetic prompt appears with four distinct `>= 48px` answer choices; a wrong answer shows gentle feedback and generates a fresh prompt. Toggling **Require Parent Gate** (`role="switch"`) OFF inside Parents Corner bypasses the gate on that device going forward.
- **Manual star adjustments:**
  - Child switcher `FlowRow` chips when multiple children exist (displaying each child's star total with checkmark cue).
  - Live Growing Tree preview thumbnail, stage title, `"X ★ earned · Y runs"`, and progress bar.
  - **`−1 ★`** and **`+1 ★`** steppers, optional reason chips (*Late start / outside factor*, *Bonus effort*, *Fix mistake*), and a **Save** button enabled only when the preview differs from the saved count.
  - Progressive-disclosure **More options** expander containing an **exact count** numeric input (`0..999`) + Apply button and a confirmation-guarded **Reset Tree to 0 ★** button.
  - Star math invariants: `+1 ★` when `onTime < total` excuses a missed run (`5/6 → 6/6`); `+1 ★` when `onTime == total` increments both (`6/6 → 7/7`); `−1 ★` lowers `onTime` clamped at `0` while keeping `total`; **Reset Tree** sets `0/0`.
  - **Recent Adjustments** card showing up to the 10 newest entries (delta, child, reason, timestamp, caregiver name) synced across household devices.
- **Child Profiles CRUD:** Create, edit (name, avatar icon including custom drawings/photos, color), reorder, and delete child profiles—with a **minimum-1 guard** preventing deletion of the last remaining child.
- **App Settings & Themes:** Theme picker for all four themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*), full-row `role="switch"` for **Sound Chimes**, and **default reminder lead time** chips (`At start`, `5m`, `10m`, `15m`, `30m`).
- **Family Cloud Sync, Diagnostics & Backups:** Create/join household (6-character code), regenerate join code, leave household, run on-demand **Sync Diagnostics**, trigger **in-app account deletion** (`delete_my_account_data`), and **Import/Export Android v3 `.json` backups** (see [`pwa-offline-sync-and-backup.md`](pwa-offline-sync-and-backup.md)).

### 5. WCAG 2.1 Level AA Across All 4 Themes
Every Home, Timer, Drawing Space, and Parents Corner view uses centralized theme tokens (`@rootines/domain` / `tokens.css`) and is verified via automated Vitest and Playwright + `@axe-core/playwright` suites across *Daylight*, *Bedtime Dark*, *Christmas Daylight*, and *Christmas Dark* on **`360×800`**, **`375×812`**, and **`360×800` at `200%` text scaling**:
- Normal text `>= 4.5:1` contrast; large text, icons, and interactive borders `>= 3.0:1`.
- All interactive controls `>= 48px × 48px` with zero sibling overlap.
- Full-row merged `role="switch"` and `role="checkbox"` semantics, descriptive `aria-label` values on icon-only controls and abbreviated day labels, and `h1`–`h3` headings.
- Non-color cues (checkmarks, border weight, shape, text labels) for every selected, active, or muted state.
- Fluid `min-height` layouts with zero horizontal overflow (`scrollWidth <= clientWidth`) at `200%` text scale.

---

## Acceptance Criteria

### Home, Growing Tree & Routine Editor
- **AC-P1HOME1 (6-Stage Growing Tree & Exclusive Parents Entry):** Given the Home screen, when rendered for any child and theme, then the inline Growing Tree SVG displays the exact stage for the child's stars (`Tiny Sprout` through `Mighty Starlight Tree`) and redraws immediately on theme, child, or star changes; no top-level Parents card or header button appears on Home, and tapping the Growing Tree opens the Tree Progress Sheet containing the **`Parents: Adjust Stars & Tools`** entry (`>= 48px`).
- **AC-P1HOME2 (Daily/One-Time Cards & Schedule Display):** Given daily and one-time routines exist, when Home renders, then all routines remain visible grouped clearly, recurring scheduled cards display their summary (e.g., `By 8:00 AM · Weekdays`), and starting a weekday-only routine on an off-day skips enforcing the clock deadline.
- **AC-P1HOME3 (Drag & Accessible Reorder Controls):** Given multiple daily routines on Home (or steps in Routine Editor), when a user drags a card via its `>= 48px × 48px` handle **or** activates its **Move Up** / **Move Down** buttons, then the new sequence applies optimistically and persists across reloads in `rootines_vault_v1` (and Supabase when connected).
- **AC-P1HOME4 (Routine Editor Schedule, Preview & Reminder Controls):** Given a recurring routine with Target Finish Time enabled in the Routine Editor, then `FlowRow` day chips (`Sun`..`Sat`, `>= 48px × 48px` with full-day accessible names) and `Every Day` / `Weekdays` / `Weekends` presets update `targetDays`, the live `"Start by X to finish by Y"` preview updates accurately (including midnight crossings), and the start-time reminder `role="switch"` toggle reveals lead-time chips (`Default`, `At start`, `5m`, `10m`, `15m`, `30m`).
- **AC-P1HOME5 (Flexible Counted Steps & Icon Picker Inline Edit):** Given a user edits a routine step as a counted flexible step (`flexUnitCount > 1`, `flexUnitSeconds >= 30`), when saved, then planned duration and metadata persist accurately; when opening the Icon Picker's *My Icons* tab, every vector drawing shows an accessible `>= 48px` **Edit** button that opens the drawing directly in the canvas and updates it in place on save.

### Active Foreground Timer
- **AC-P1TIM1 (Countdown & `+MM:SS` Overtime):** Given a routine runs in the Active Foreground Timer, when remaining time reaches `00:00`, then the timer transitions calmly to `+MM:SS` overtime counting upward with clear non-color status labels and controls for Pause/Resume, Done, Skip, and `+1 Min`.
- **AC-P1TIM2 (Wake Lock with `visibilitychange` Re-Acquire):** Given a browser supports Screen Wake Lock, when a routine starts running, then a screen wake lock is requested, re-acquired on `visibilitychange` when returning to the visible tab while running, and released when paused or finished; unsupported browsers degrade gracefully without errors.
- **AC-P1TIM3 (User-Gesture Web Audio Chimes & Christmas Sleigh Bells):** Given Sound Chimes are enabled, when the user performs their first tap to start a routine, then the `AudioContext` unlocks/resumes and plays synthesized marimba cues (`chime`, `twinkle`, `bubbles`, `lullaby`, `fanfare`); when Christmas Mode is active, non-lullaby cues layer sleigh-bell harmonics; muting silences all cues.
- **AC-P1TIM4 (Shrink-Before-Drop Flexible Adjustments):** Given a scheduled routine falls behind its target finish deadline with upcoming flexible steps, when `TreeGrowthEngine.computeFlexSchedule` evaluates remaining time, then flexible steps shrink proportionally (or drop whole counted items down to 1) before any flexible step is trimmed completely.
- **AC-P1TIM5 (Mid-Run Live Routine Edit & Multi-Device Sync):** Given an active timer run, when a caregiver opens Live Routine Edit, then they can modify steps or reorder them via drag or Move Up/Down buttons without resetting the active clock; when signed in to a Supabase household, timer transitions sync conflict-safely with server-anchored epochs so skewed devices match.
- **AC-P1TIM6 (Celebration & Real-Time "Award Golden Star anyway" Checkbox):** Given a **daily** routine finishes past its target deadline / planned duration, then the celebration screen displays a full-row `role="checkbox"` (**"Award Golden Star anyway"**); checking it immediately updates the child's stars, Growing Tree SVG, headline (*"Flexible & Focused! Golden Star!"*), and persists via `progressRevision + 1`, while unchecking reverts cleanly. The checkbox is hidden for on-time and one-time completions.

### Drawing Space
- **AC-P1DRW1 (Responsive Vector Canvas & Touch Isolation):** Given the full-screen sketchbook opens, then the `<canvas>` uses normalized `0..1` coordinates, updates cleanly via `ResizeObserver` and lazy sizing on `pointerdown`, sets `touch-action: none`, and enforces `SketchStrokeCodec` bounds (60 strokes, 64 points/stroke, 16,000 chars).
- **AC-P1DRW2 (Palette, Brush Widths & Recoverable Undo/Redo/Clear):** Given the user draws with any color in the 10-color palette (or eraser) and `s`/`m`/`l` width, then Undo removes the last stroke, Redo restores it, and Clear empties the canvas while pushing previous strokes onto Undo so 1 tap on Undo restores the entire drawing.
- **AC-P1DRW3 (1-Tap Edit In Place, Save as Copy & Unsaved Guard):** Given an existing vector drawing, tapping it opens the canvas directly with its strokes and label; **Save** updates the same `id` in place across all routines/steps, **Save as Copy** creates a distinct `id` leaving the original untouched, closing untouched exits immediately, and closing with unsaved edits prompts for discard confirmation.
- **AC-P1DRW4 (Paired Creation Dock, Empty States & 200% Reflow):** Given icons exist, **Upload Photo** and **New Drawing** appear side-by-side in a bottom dock; given the gallery is empty, the dock hides and both buttons appear in the welcome card; given drawings exist with zero photos, selecting **Photos (0)** shows *"No photos uploaded yet"* with an inline **Upload Photo** button; at `200%` text scaling on `360px`, the paired buttons stack vertically with zero clipping or overflow.
- **AC-P1DRW5 (Photo Center-Crop WebP Encoding & Detail Viewer):** Given a user uploads a photo, then it center-crops to a square and encodes with the `img_webp:` prefix staying `<= 15,500` characters, renders in the gallery/routines, and opens a detail viewer with Rename, Export JSON, and Delete.
- **AC-P1DRW6 (Search, Filter, Usage Warning & Icon Pack Transfer):** Given mixed drawings and photos exist, search and *All*/*Drawings*/*Photos* filters show only matching items; deleting an icon referenced by routines or steps warns with the exact usage count; importing/exporting `.json` icon packs transfers valid icons cleanly.

### Parents Corner
- **AC-P1PC1 (Randomized Parent Gate & Per-Device Toggle):** Given **Require Parent Gate** is ON (default), tapping `Parents: Adjust Stars & Tools` opens an accessible arithmetic gate with 4 distinct `>= 48px` buttons (wrong answers give gentle feedback and generate a new question); toggling the full-row `role="switch"` OFF in Parents Corner persists per device and bypasses the gate on subsequent opens.
- **AC-P1PC2 (Manual Star Adjustments, Live Preview & Recent Log):** Given a child with `onTime = 5, total = 6`, adjusting `+1 ★` previews `6 ★` and saves `6 / 6`; `+1 ★` from `6 / 6` saves `7 / 7`; `−1 ★` lowers `onTime` clamped at `0` keeping `total`; exact count (`0..999`) updates cleanly; confirmation-guarded **Reset Tree** sets `0 / 0`; and saved adjustments prepend to the 10-entry **Recent Adjustments** log with reason, delta, timestamp, and caregiver name.
- **AC-P1PC3 (Child Profiles CRUD & Min-1 Guard):** Given Parents Corner → Child Profiles, parents can create, edit, and reorder children, and attempting to delete the final remaining child profile is cleanly blocked with an accessible explanation.
- **AC-P1PC4 (Themes, Sound Chimes & Default Reminder Lead Time):** Given Parents Corner settings, switching among all 4 themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*), toggling **Sound Chimes** (`role="switch"`), and picking a default reminder lead time (`At start`, `5m`, `10m`, `15m`, `30m`) take effect immediately and persist across reloads.
- **AC-P1PC5 (Cloud Sync, Household, Diagnostics, Account Delete & v3 Backups):** Given Parents Corner → Family Sync & Backups, parents can view sync status, run Sync Diagnostics, manage household membership (create/join/regenerate/leave when Supabase is configured), delete their account via `delete_my_account_data`, and import/export Android v3 `.json` backups.
- **AC-P1PC6 (WCAG 2.1 AA Compliance Across 4 Themes & Viewports):** Given automated Vitest and Playwright + `@axe-core/playwright` verification on `360×800`, `375×812`, and `360×800` at `200%` text scaling across *Daylight*, *Bedtime Dark*, *Christmas Daylight*, and *Christmas Dark*, then Home, Active Timer, Drawing Space, and Parents Corner produce zero `axe-core` violations, `>= 48px × 48px` interactive targets, non-color cues, and `scrollWidth <= innerWidth`.
