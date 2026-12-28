# Tree Incentive Goals & Grove Restart

**Tree Incentive Goals & Grove** lets parents pair a child's Growing Tree with a real-world family reward (like *"Ice cream trip"* or *"New storybook"*) and a customizable star goal. When the child reaches their star target, they can celebrate, claim their reward (protected by the Parent Gate), archive their completed tree in their personal **Grove**, and plant a brand-new sprout at `0 ★` to grow again.

---

## User Stories

- *As a parent, I want to set a fun incentive and star target (defaulting to `20 ★` / Mighty Starlight Tree, or any custom goal) for each child so they have a motivating milestone to work toward.*
- *As a child, I want to see my current incentive goal right on my Growing Tree and celebrate when it is ready to claim, without losing credit for the trees I have already grown.*
- *As a parent sharing a tablet with a toddler, I want claiming a reward and planting a new tree from the child's tree sheet to pass through the accessible Parent Gate and a clear confirmation sheet so little hands cannot accidentally reset their tree.*
- *As a co-parent in a synced household, I want incentive goals, Grove trophy entries, and fresh-tree resets to sync non-destructively across devices and round-trip in v3 JSON backups.*
- *As a child running a routine on a phone, I want the circular step icon on the active routine card to fill its medallion prominently so my custom drawings and photos are easy to recognize at a glance.*

---

## Behavior Guide

### 1. Home Growing Tree Hero (Zero Default Clutter)
- When a child has **no active incentive** (`treeIncentiveTitle` is empty) and **no grown trees** in their Grove (`treeGroveHistory` is empty), the Home Growing Tree Hero renders identically to before — zero extra height or visual clutter.
- When a child has grown trees in their Grove, a compact Grove badge (`🌳 N` with `.visually-hidden` `"N tree(s) grown in Grove"`) appears beside the star pill.
- When an active incentive is set:
  - **Working toward goal** (`onTimeCompletions < targetStars`): the subtitle shows `🎁 <Incentive> · <remaining> more ★` and the progress bar reflects progress toward the incentive star goal.
  - **Goal reached!** (`onTimeCompletions >= targetStars`): a high-contrast gold pill `🎁 Ready! <Incentive>` appears inside the hero body (using `--color-ink` on `--color-star-gold-fill`), inviting the child to tap their tree.
- The hero keeps `flex-wrap: wrap` and `overflow-wrap: anywhere` so long reward names reflow cleanly at `360px` width and `200%` text scaling.

### 2. Tree Progress Sheet, Claim Flow & Grove Trophy Log
- Inside `TreeGardenProgressSheet`, directly below the Tree Hero:
  - **Tree Incentive Goal** section (`<h3>`) shows the reward title, `earned / target ★` badge (with `var(--color-card)` surface when inside a gold highlight card for crisp contrast), an accessible `role="progressbar"` (`aria-valuemin`, `aria-valuemax`, `aria-valuenow` clamped to target, and `aria-valuetext`), and remaining stars.
  - When `onTimeCompletions >= targetStars`, the card highlights in warm gold and shows a `>= 48px` primary button: **Claim Reward & Plant New Tree**.
- Tapping **Claim Reward & Plant New Tree**:
  - If `ParentSettings.requireParentGate` is `true`, opens `ParentGateModal` with kid-friendly copy (*"Ask a grown-up to solve this quick check to celebrate and plant your new tree!"*).
  - Once unlocked (or immediately if the Parent Gate is disabled), opens the **Plant a New Tree?** confirmation modal (`ModalSheet`) summarizing the reward, stars earned, and tree stage, plus an `<AccessibleSwitchRow>` (`role="switch"`, default Off) to *"Keep '<reward>' as the next tree goal"*.
  - Confirming plays the celebration chime, prepends a new `TreeGroveEntry` (unique `id`, `completedAtEpochMillis`, `starsEarned`, `targetStars`, `stageId`, `rewardTitle`) to `ChildProfile.treeGroveHistory`, resets the child's active tree to `onTimeCompletions = 0` and `totalCompletions = 0` (leaving routine lifetime counts untouched), increments `progressRevision`, logs a `tree_reset` entry in `starAdjustmentHistory`, and clears (or keeps, if toggled on) `treeIncentiveTitle`.
- **Child's Grove** section (`<h3>`): shown whenever `treeGroveHistory.length > 0`, displaying the **3 most recent** grown trees (reward title, tree stage, date, stars earned) with a `"Show all N grown trees"` toggle when more than 3 exist.

### 3. Parents Corner — Tree Incentive & Grove Goal
- Parents Corner includes a **Tree Incentive & Grove Goal** card (`<h2>`) for the selected child:
  - **Incentive / Reward** text input (max 60 characters; e.g., `"Ice cream trip"`).
  - **Star Goal** quick-pick presets (`6 ★`, `11 ★`, `20 ★` default, `>= 48×48px` pills with `aria-pressed` and checkmark cue) plus a validated **Custom star goal** numeric input (`1..999`, `inputMode="numeric"`).
  - **Save Incentive** (requires a non-empty reward title; shows inline `role="alert"` validation if blank or invalid star goal) and **Clear Goal** buttons.
  - **Award & Plant New Tree Now** button so parents can celebrate and plant a new tree from Parents Corner without passing through a second Parent Gate. Disabled when the child has `0 ★` with a clear hint (*"Earn at least 1 ★ before planting a new tree."*).
  - The existing *More options* destructive reset button is clarified as **"Reset Tree to 0 ★ (without saving to Grove)"**.

### 4. Non-Destructive Cloud Sync & Backup Parity
- `ChildProfile` adds three backwards-compatible fields with safe defaults:
  - `treeIncentiveTitle: string` (default `""`)
  - `treeIncentiveTargetStars: number` (default `20`, clamped `1..999`)
  - `treeGroveHistory: string[]` (compact pipe-delimited `id|completedAtEpochMillis|starsEarned|targetStars|stageId|rewardTitle`, default `[]`, bounded to 50 entries)
- `NonDestructiveSyncMerger` merges `treeGroveHistory` via **ID-deduplicated set-union** sorted newest-first so concurrent offline devices never lose a grown tree, updates `childChanged()` to detect incentive/Grove edits, and propagates the `0 ★` fresh-tree reset deterministically via incremented `progressRevision`.
- Forward-compatible Supabase SQL migration adds `tree_incentive_title`, `tree_incentive_target_stars`, and `tree_grove_history` to `public.children` with strict `CHECK` constraints, preserving existing RLS and monotonic triggers.
- `RoutineBackupCodec` v3 JSON export/import preserves all three fields cleanly while remaining 100% backwards-compatible with older backups that omit them.

### 5. Active Routine Hero Medallion Size
- On `ActiveTimerScreen`, the giant circular hero medallion (`.timer-hero-medallion`) renders custom drawings and photos `frameless` at full edge-to-edge medallion diameter (`width: 100%; height: 100%`) and enlarges built-in/emoji icons (`104px`) so the step icon is bold, clear, and fills its circular frame without an oversized empty ring.

---

## Acceptance Criteria

- **AC-TG1 (Zero Default Clutter & Home Hero Goal Display)**: Given a child with no active incentive and an empty Grove, the Home Growing Tree Hero shows no incentive badge or Grove chip. When an incentive is set, Home displays `🎁 <Incentive> · <N> more ★` while in progress and a high-contrast `🎁 Ready! <Incentive>` pill once `onTimeCompletions >= targetStars`, alongside a `🌳 N` Grove chip (with `.visually-hidden` context) when `treeGroveHistory.length > 0`.
- **AC-TG2 (Parents Corner Incentive Configuration & Validation)**: Given Parents Corner, a parent can set an incentive title (1–60 chars) and star goal via quick-pick presets (`6 ★`, `11 ★`, `20 ★`) or custom numeric input (`1–999`), save it, or clear it. Submitting an empty title or out-of-range star goal shows an inline `role="alert"` error without overwriting saved data.
- **AC-TG3 (Toddler-Safe Claim & Plant Flow)**: Given a child whose stars meet or exceed `treeIncentiveTargetStars`, `TreeGardenProgressSheet` shows a **Claim Reward & Plant New Tree** button. When `requireParentGate` is `true`, tapping it opens `ParentGateModal` with tailored reward copy before opening the **Plant a New Tree?** confirmation `ModalSheet`. Confirming archives a `TreeGroveEntry` into `treeGroveHistory`, resets `onTimeCompletions = 0` and `totalCompletions = 0`, increments `progressRevision`, preserves routine star counts, and respects the `<AccessibleSwitchRow>` *"Keep as next tree goal"* toggle.
- **AC-TG4 (Parents Corner Early Award & 0-Star Guard)**: Given Parents Corner, **Award & Plant New Tree Now** is disabled when `onTimeCompletions === 0` (with an explanatory hint) and enabled when `onTimeCompletions >= 1`, opening the **Plant a New Tree?** confirmation modal directly without a second Parent Gate.
- **AC-TG5 (Grove Trophy Log & Density Cap)**: Given a child with grown trees in `treeGroveHistory`, `TreeGardenProgressSheet` displays the 3 newest entries under `<Name>'s Grove` and reveals remaining entries via a `"Show all N grown trees"` toggle.
- **AC-TG6 (Cloud Sync, Backup & PostgreSQL Invariants)**: Given two devices syncing `ChildProfile`, `NonDestructiveSyncMerger` merges `treeGroveHistory` by set-union of entry IDs (newest-first, bounded to 50) without losing entries, propagates the `0 ★` tree restart via incremented `progressRevision`, and `RoutineBackupCodec` v3 round-trips all incentive and Grove fields with backwards-compatible defaults. Supabase migration constraints reject invalid `tree_incentive_target_stars` or oversized `tree_grove_history`.
- **AC-TG7 (WCAG 2.1 AA Across All 4 Themes & 200% Text Scale)**: Across *Daylight*, *Bedtime Dark*, *Christmas Daylight*, and *Christmas Dark* at `360×800` and `200%` text scaling, all new controls maintain `>= 48×48px` touch targets, `>= 4.5:1` text / `>= 3.0:1` border contrast, `role="progressbar"` with `aria-valuetext`, `<AccessibleSwitchRow>`, and zero `axe-core` violations or horizontal clipping.
- **AC-TIM-MED1 (Active Timer Hero Medallion Icon Fill)**: Given an active routine step on `ActiveTimerScreen` using a custom drawing or photo icon, the icon renders `frameless` and fills the `.timer-hero-medallion` circle edge-to-edge without an inner ring gap; built-in/emoji icons render prominently (`>= 96px`) inside the medallion.
