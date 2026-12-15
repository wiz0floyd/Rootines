# Parents Corner & Flexible Star Awards

**Parents Corner** gives caregivers a calm, toddler-gated space to manually adjust a child's Growing Tree stars, review recent adjustments across household devices, and access parent administration tools — paired with a real-time **"Award Golden Star anyway"** checkbox on late routine completions so children can see adaptability celebrated in the moment.

---

## User Stories

- *As a parent, when a Target Finish Time routine runs late because of outside factors (oversleeping, sibling delay, traffic, or a late start), I want to check a box right on the completion celebration screen so my child immediately sees their golden star and Growing Tree update in real time and learns that staying flexible is celebrated.*
- *As a parent, I want a dedicated Parents backend page entered from inside the Growing Tree Progress sheet so the Home screen stays uncluttered and kid-focused while giving me quick `+1 ★`, `−1 ★`, exact count, and tree-reset controls.*
- *As a parent sharing a tablet with a toddler, I want a lightweight, accessible Parent Gate in front of the Parents page (with a per-device toggle to turn it off on parent-only phones) so little hands cannot accidentally edit stars.*
- *As a co-parent in a synced household, I want manual star increases, decreases, tree resets, and recent adjustment notes to sync reliably across devices without being reverted by stale snapshots or monotonic sync protection.*
- *As a parent or child switching themes or child profiles on Home, I want the Growing Tree illustration to redraw immediately to match the selected theme and child's tree stage.*

---

## Behavior Guide

### 1. Real-Time Flexible Star Checkbox on Completion
- Appears on the Celebration screen (`RoutineCompleteCelebration`) whenever a **daily** routine finishes past its target deadline / planned duration (`!finishedOnTime && !routine.oneTime`).
- Displays a WCAG-accessible full-row `Role.Checkbox` card: **"Award Golden Star anyway"** — *"Outside delay or late start? Celebrate staying flexible!"*
- Checking the box immediately:
  - Triggers the golden star burst animation and celebration fanfare chime.
  - Updates the child's Growing Tree illustration, canopy stars, progress, and stage level-up badge in real time.
  - Updates the celebration headline to *"Flexible & Focused! Golden Star!"* and encourages adaptability.
  - Persists the excused star via `adjustChildStars` (incrementing `progressRevision`, recording a `"Late start / outside factor"` adjustment log entry, and excusing the missed star without inflating `totalCompletions`).
- Unchecking the box before leaving immediately reverts the preview and persists the correction cleanly.

### 2. Entry Point & Parent Gate
- Entered exclusively from inside the **Growing Tree Progress** sheet (`TreeGardenProgressSheet` → **"Parents: Adjust Stars & Tools"** row), keeping the Home screen and its 4-action `TopAppBar` completely uncluttered.
- When `requireParentGate` is `true` (default per-device setting in `ParentSettingsStore`), tapping the entry opens a WCAG-accessible **Parent Gate** modal sheet with a simple arithmetic prompt (e.g., `"What is 8 + 5?"`) and 4 large `>= 48dp` answer buttons.
- Tapping the correct answer navigates immediately to `ROUTE_PARENTS`. Tapping a wrong answer shows gentle feedback and generates a fresh prompt so toddlers cannot brute-force it.

### 3. Parents Corner Screen (`ROUTE_PARENTS`)
- **Child Switcher**: When a household has multiple children, selectable `FlowRow` chips (`>= 48dp`, with checkmark indicator) switch between children and display each child's star total.
- **Manual Star Adjustments Card**:
  - Live Growing Tree preview thumbnail with canopy stars, stage title, `"X ★ earned · Y runs"`, and progress bar toward the next milestone.
  - `− 1 ★` and `+ 1 ★` stepper buttons flanking the live preview count and delta/level-up badge (clamped to `0..100000`).
  - Optional reason chips (*Late start / outside factor*, *Bonus effort*, *Fix mistake*).
  - Primary **"Save"** button enabled whenever the preview differs from the saved star count.
  - Progressive-disclosure **"More options: set exact count or reset tree"** expander containing an exact numeric input (`0..999`) + Apply button and a confirmation-guarded **"Reset Tree to 0 ★"** action.
- **Star Math Invariants**:
  - Granting `+1 ★` when `onTimeCompletions < totalCompletions` (e.g., `5 / 6` after a late morning) raises `onTimeCompletions` to `6` and keeps `totalCompletions` at `6` (excusing the missed run without inflating runs).
  - Granting `+1 ★` when `onTimeCompletions == totalCompletions` raises both (`6 / 6 → 7 / 7`) to maintain `0 <= onTimeCompletions <= totalCompletions`.
  - Removing `−1 ★` lowers `onTimeCompletions` (clamped at `0`) while preserving `totalCompletions`.
  - Resetting the tree sets both `onTimeCompletions = 0` and `totalCompletions = 0`.
- **Recent Adjustments**: Compact card displaying up to the 10 most recent adjustments (`delta`, child name, reason label, timestamp, and caregiver name), synced across household devices.
- **Parent Controls & Tools**: Unified card containing the full-row merged `Role.Switch` toggle for **Require Parent Gate** plus 1-tap shortcuts to **Child Profiles**, **Notifications & Reminders**, **Family Sync & Backups**, and **Sync Diagnostics**.

### 4. Non-Destructive Cloud Sync with `progressRevision`
- `ChildProfile` carries two optional, backwards-compatible fields: `progressRevision: Long = 0L` and `starAdjustmentHistory: List<String> = emptyList()`.
- Normal routine completions leave `progressRevision` unchanged and continue using strictly monotonic `maxOf(...)` merging.
- Explicit parent star adjustments (from Parents Corner or the completion checkbox) increment `progressRevision = current + 1`, authorizing arbitrary valid counts (`0 <= onTimeCompletions <= totalCompletions <= 100000`) in `firestore.rules` (Action 2b) and ensuring partner devices adopt manual decreases and resets deterministically without weakening protection against stale/empty cloud snapshots.

---

## Acceptance Criteria

- **AC-PC1 (Tree Progress Entry Point Only)**: Given the Home screen, no new top-level Parents card or TopAppBar button is added; tapping the Growing Tree hero opens `TreeGardenProgressSheet`, which displays the accessible **"Parents: Adjust Stars & Tools"** entry row (`>= 48dp` touch target).
- **AC-PC2 (Accessible Parent Gate & Per-Device Toggle)**: Given `requireParentGate = true` (default), tapping **Parents: Adjust Stars & Tools** opens `ParentGateSheet` with a randomized arithmetic question and 4 distinct `>= 48dp` choices; answering correctly opens `ParentsCornerScreen`, while answering incorrectly keeps the gate closed and generates a fresh question. When `requireParentGate` is toggled `false` in Parents Corner, the setting persists across `ParentSettingsStore` restarts and subsequent taps bypass the gate directly into Parents Corner.
- **AC-PC3 (Manual Star Math & Live Tree Preview)**: Given a child with `onTime = 5, total = 6`, tapping `+1 ★` previews `6 ★` (with level-up cue to *Leafy Tree*) and saving updates the child to `onTime = 6, total = 6` (excusing the late run without inflating `totalCompletions`); tapping `+1 ★` from `6 / 6` saves `7 / 7`; tapping `−1 ★` lowers `onTime` clamped at `0`; setting an exact count or confirming **Reset Tree** sets `0 / 0`.
- **AC-PC4 (Recent Adjustment History)**: Given a parent saves a star adjustment with a selected reason (e.g., *Late start / outside factor*), a compact entry recording timestamp, delta, resulting stars, reason, and caregiver name is prepended to `ChildProfile.starAdjustmentHistory` (bounded to the 10 newest entries) and rendered in **Recent Adjustments**.
- **AC-PC5 (Real-Time Flexible Star Checkbox on Late Completion)**: Given a daily routine completes past its target deadline (`finishedOnTime = false`), `RoutineCompleteCelebration` renders a merged `Role.Checkbox` card (**"Award Golden Star anyway"**). Checking it immediately updates the displayed tree stars, stage/level-up badge, celebration headline, and star burst in real time and persists via `adjustChildStars`; unchecking reverts cleanly. The checkbox is hidden when the routine finished on time or is a one-time routine.
- **AC-PC6 (Parent Controls & Tools Shortcuts)**: Given `ParentsCornerScreen`, the **Parent Controls & Tools** section provides a merged `Role.Switch` row for **Require Parent Gate** and working `>= 48dp` shortcuts to Child Profiles, Notifications & Reminders, Family Sync & Backups, and Sync Diagnostics.
- **AC-PC7 (Non-Destructive Cloud Sync & Firestore Rules Parity)**: Given a manual star decrease or tree reset that increments `progressRevision`, `NonDestructiveSyncMerger` propagates the lower count to partner devices with lower `progressRevision`, while stale cloud snapshots with `progressRevision == local.progressRevision` still NEVER decrease local progress. `CloudLocalVault`, `RoutineBackupCodec`, `FirestorePayloadCodec`, and `firestore.rules` maintain strict round-trip and key-allowlist parity, and `firestore.rules` denies star decreases unless `progressRevision` strictly increases.
- **AC-PC8 (WCAG 2.1 AA Compliance Across All 4 Themes)**: Given `360dp` width and `fontScale = 2.0f` across *Daylight*, *Bedtime Dark*, *Christmas Daylight*, and *Christmas Dark*, all interactive controls in `TreeGardenProgressSheet` Parents entry, `ParentGateSheet`, `ParentsCornerScreen`, and the late-completion checkbox maintain `>= 48dp × 48dp` touch targets, `>= 4.5:1` text / `>= 3.0:1` icon & border contrast, non-color state cues, `heading()` semantics on section titles, and merged `Role.Switch`/`Role.Checkbox` rows with zero clipping.
- **AC-PC9 (Tree Redraw on Theme / Child / Stage Change)**: Given `AsyncDrawableImage` renders a tree illustration for `resId A`, when `resId` changes to `resId B` (e.g., toggling Christmas Mode, switching children across tree stages, or leveling up a tree), `AsyncDrawableImage` immediately decodes and renders the bitmap for `resId B` rather than remaining stuck on `resId A`.
