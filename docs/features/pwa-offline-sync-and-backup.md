# Phase 1: Offline Storage, Non-Destructive Cloud Sync & Android v3 Backup

## Overview

Families rely on Rootines during busy mornings and sleepy bedtimes—often on spotty hallway Wi-Fi, shared tablets, or airplane mode. **Offline-first storage** keeps every routine, child profile, star count, and custom drawing safely on your device first (`rootines_vault_v1`), so Rootines works right away even without an internet connection or a cloud account.

When you choose to connect a **Supabase** household account, **non-destructive cloud sync** keeps phones and tablets in lockstep in real time without ever letting a stale device wipe out newer routines, decrease earned stars by accident, or resurrect something a parent intentionally deleted. Families migrating from the Android POC can bring everything over—routines, flexible steps, child profiles, Growing Tree stars, adjustment history, vector drawings, and uploaded photo icons—in a single **Android v3 `.json` backup** import, and export portable v3 backups anytime.

---

## User Stories

- *As a parent on a phone or tablet with spotty Wi-Fi, I want every change I make to routines, stars, and drawings saved immediately on my device—even in private browsing or without configuring cloud sync—so Rootines never blocks or loses our morning.*
- *As a co-parent sharing a household across two phones, I want edits, deletions, and live timer runs to sync cleanly without stale snapshots erasing routines, reverting stars, or overriding a newer timer step.*
- *As a parent migrating from the Android app, I want to import my existing Android `RoutineBackupCodec` v3 `.json` file so all of our children's stars, adjustment notes, scheduled routines, flexible counted steps, drawings, and photo icons move straight into the PWA with every link intact.*
- *As a parent exporting a backup or sharing a drawing pack, I want a clean, portable v3 `.json` file that restores cleanly back into Rootines without corrupting existing data if a wrong or oversized file is picked.*
- *As a privacy-conscious parent, I want to manage my household join code, leave a shared household, or delete my cloud account data right inside the app.*

---

## Behavior Guide

### 1. Offline-First Scoped Local Vault (`rootines_vault_v1`)
- Every routine, segment, child profile, star count, adjustment note, custom drawing, photo icon, and pending deletion tombstone is written to your device's **IndexedDB Local Vault** (`rootines_vault_v1`) before any network request is attempted.
- **Account & household vault isolation:** Local on-device data lives in the `"local"` vault scope (migrating legacy single-key snapshots cleanly). Each signed-in `(userId, householdId)` pair uses its own isolated vault scope (`cloud:<userId>:<householdId>`), so signing out, switching accounts, or joining a different household **never** leaks another family's children, routines, custom icons, active timer state, or delete tombstones. When signing in to a non-empty cloud household for the first time, untouched seeded defaults (`child_primary`, `default_morning_preschool`, `default_bedtime_routine`) are skipped instead of duplicating into the shared household.
- On supported browsers, Rootines makes a best-effort request for persistent storage (`navigator.storage.persist()`) to reduce the chance of the browser evicting local data when device storage runs low.
- **Private-browsing & restricted-browser fallback:** If IndexedDB is unavailable or blocked (such as certain Safari private-mode configurations), Rootines gracefully falls back to `localStorage` and, if storage quota is disabled altogether, an in-memory store—keeping the app usable for the current session without crashing.
- **Offline edits queue safely:** When offline, changes and deletions remain marked locally and automatically reconcile with Supabase the next time the device connects.

### 2. Local-First Mode vs. Supabase Household Sync
- **Optional cloud configuration:** The PWA reads `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY` at build/runtime. When either value is unconfigured, Rootines runs seamlessly in **On-Device Only** mode—no sign-in walls, failed network banners, or broken buttons—and still supports local routines, timers, Drawing Space, and JSON backup/restore.
- **Household sharing (when configured):** Signed-in caregivers can:
  - **Create a household** with a family name and unique 6-character join code (`create_household` RPC).
  - **Join an existing household** by entering a valid 6-character join code (`join_household_by_code` RPC, supporting up to 10 caregivers per household; case-insensitive matching).
  - **Regenerate the join code** at any time to invalidate an old code and keep the household private. Join codes strictly enforce the unambiguous alphabet `^[A-HJ-NP-Z2-9]{6}$` (excluding `I`, `O`, `0`, and `1`) matching `households.join_code`, retrying automatically up to 3 times on unique collisions.
  - **Leave a household (with confirmation):** Leaving always prompts for explicit confirmation (`role="alertdialog"`). When other caregivers remain, the confirmation notes you will disconnect while preserving household data for them. When you are the **sole member**, the confirmation explicitly warns that leaving permanently deletes the cloud household and its synced records (while keeping offline data on your device).
  - **Realtime sync:** Updates to children, routines, custom icons, tombstones, and active live timer sessions propagate automatically across connected household devices via Supabase Realtime subscriptions.
  - **Cloud identity normalization:** All Supabase upserts normalize `householdId` to the active household and coerce non-UUID `createdByUserId` values (such as `"local_user"` or legacy Android Firebase UIDs) to the authenticated Supabase user UUID.
- **In-app account deletion:** Caregivers can permanently delete their cloud account data inside **Parents Corner → Family Sync & Backups** using the `delete_my_account_data` RPC. If you are the last member of a household, that household and its cloud rows are deleted; if other caregivers remain, only your membership and profile are removed. Local device data is clearly explained before confirmation.

### 3. Non-Destructive Sync Merging (`NonDestructiveSyncMerger`)
When local vault state merges with an incoming cloud snapshot, Rootines follows four calm safety rules so families never lose progress:

1. **Missing-item preservation & per-entity error isolation:** If a routine, child profile, or custom icon exists locally and is missing from a cloud snapshot (because of partial sync, offline creation, or a stale cache), Rootines **keeps the local item** instead of deleting it. Individual upsert or tombstone errors during sync are isolated per entity so one rejected row never blocks pulling remote updates or syncing healthy rows.
2. **Explicit delete tombstones (`delete_register`):** Deleting a child, routine, or custom icon records an explicit tombstone in `delete_register` (`entity_type`, `entity_id`, `deleted_by_uid`, `deleted_at_epoch_millis`) via the atomic `delete_entity_with_tombstone` RPC (or queues it locally while offline). Only an explicit tombstone removes an item on partner devices or prevents an offline device from resurrecting a deleted item when it reconnects.
3. **Monotonic star & routine progress with deliberate `progressRevision` overrides:**
   - During normal routine completions and edits (`updateRoutine`, `updateChild`), merging uses `max` semantics so a stale editor draft, pre-run celebration snapshot, or older cloud snapshot can never pull completion counts or earned stars backward.
   - When a parent deliberately adjusts stars or resets the Growing Tree in **Parents Corner** (or unchecks **"Award Golden Star anyway"** on completion), `progressRevision` strictly increments (`current + 1`). Partner devices and PostgreSQL triggers accept the lower count **only** when `progressRevision` strictly increases, ensuring manual fixes sync everywhere while accidental regressions remain blocked.
   - Routine completion counts (`onTimeCompletions`, `totalCompletions`, `childOnTimeCounts`, `childTotalCounts`) remain strictly monotonic.
4. **Live timer clock calibration & conflict-aware publishing (`LiveTimerSyncPolicy`):**
   - Devices calibrate their clock offset against Supabase server time using the read-only `server_now_epoch_millis` RPC on observer start and when calibration is stale on resume.
   - Every live routine run gets a unique `runId` and advances a strictly monotonic `watermarkEpochMillis` alongside `revision`.
   - Receiving devices convert server-anchored `segmentEndEpochMillis` and `effectiveTargetEpochMillis` back to their local clock so two phones with skewed clocks show the exact same countdown.
   - Publishing uses a conflict-aware check: if a write encounters a newer server session (higher `watermarkEpochMillis`, tie-broken by `revision`, device ID, and run state), the stale write is **dropped** rather than overwriting the partner's newer action, and the authoritative server session is adopted locally. A `finished` session cannot be reopened except by starting a brand-new `runId` with a higher `watermarkEpochMillis` (which cleanly allows starting at `revision = 1`, while same-run `revision` regressions remain rejected).

### 4. Android v3 JSON Backup Import & Export (Issue #6)
Parents moving from the Android POC—or keeping an offline family backup—can import and export **version 3 `.json` bundles** from **Parents Corner → Family Sync & Backups**:

- **What imports and exports:**
  - **Child profiles (`children`):** `id`, `name`, `avatarIconKey`, `colorKey`, `sortOrder`, `onTimeCompletions`, `totalCompletions`, `progressRevision`, and up to 10 `starAdjustmentHistory` entries.
  - **Routines & segments (`routines`):** title, icon, theme key (`sunrise`, `twilight`, `meadow`, `ocean`, `berry`, `sunshine`), `sortOrder`, `oneTime`, `assignedChildIds`, `onTimeCompletions`, `totalCompletions`, `lastCompletedOnTime`, `childOnTimeCounts`, `childTotalCounts`, weekly schedule (`targetTimeEnabled`, `targetHour`, `targetMinute`, `targetDays`), start-time reminders (`startReminderEnabled`, `startReminderMinutesBefore`), and every step segment (including `flexible`, counted-step `flexUnitCount` and `flexUnitSeconds`, `durationSeconds`, `colorKey`, and `soundCue`).
  - **Custom icons (`customIcons`):** up to 100 saved vector drawings (`strokesData` in normalized `0..1` coordinates) **and** uploaded photo icons encoded with the `img_webp:` prefix (`<= 15,500` characters).
- **Deterministic RFC 4122 UUIDv5 remapping & round-trip safety:**
  - Android POC backups may contain non-UUID identifiers such as `child_*`, `routine_*`, `drw_*`, or Firestore document IDs.
  - On import, Rootines preserves already-existing local non-untouched IDs (preventing PWA export/re-import duplicates for `child_primary` / `default_*`) and maps unknown legacy non-UUID IDs deterministically via **RFC 4122 UUIDv5** (so importing the same Android v3 backup twice yields identical UUIDs without duplicating entities). Legacy v1/v2 backups omitting `children` keep `"child_primary"` references intact.
  - Every cross-reference is rewritten consistently:
    - `routine.assignedChildIds`
    - `routine.childOnTimeCounts` keys
    - `routine.childTotalCounts` keys
    - `routine.iconKey` and every `segment.iconKey` (converting both `sketch_<id>` and legacy `custom:<id>` references into `sketch_<uuid>`)
    - `child.avatarIconKey` (converting `sketch_<id>` and `custom:<id>` into `sketch_<uuid>`)
- **Explicit restore semantics, tombstone revival & monotonic merge:**
  - Imported files save to the IndexedDB Local Vault first so offline imports work and queue cleanly for Supabase.
  - Explicitly importing a backup or custom icon pack **revives** matching local delete tombstones (and queues clearing cloud tombstones) instead of silently dropping restored routines or icons, and updates routine metadata/segments and custom icon payloads/labels while keeping completion counts strictly monotonic.
  - When importing real children replaces an untouched default `child_primary` placeholder, Rootines writes an explicit delete tombstone for `child_primary` so cloud sync does not resurrect it.
  - On an empty household, child and routine progress (including `progressRevision`, `onTimeCompletions`, and `totalCompletions`) seeds directly.
  - When importing into a household with existing data, progress merges non-destructively (retaining higher counts unless an imported record carries a strictly higher `progressRevision`) so Supabase monotonic triggers never reject valid imports.
- **Friendly validation with zero data corruption:**
  - Rootines validates the selected file before touching the Local Vault or Supabase. Empty files, invalid JSON, files missing a `routines` array (or containing zero valid routines/children/icons), and oversized files (**`> 5 MB`**) are rejected with an accessible, descriptive error announcement (`role="alert"`), leaving all existing local and cloud data completely untouched.
- **Portable round-trip export & custom icon packs:**
  - Exporting a full backup writes a clean v3-compatible `.json` bundle (`app: "Rootines"`, `version: 3`, `exportedAtMillis`, `children`, `routines`, `customIcons`) that imports cleanly back into the PWA.
  - **Custom Icon Packs:** From **Drawing Space** (or **Family Sync & Backups**), parents can export and import standalone icon packs (`type: "custom_icons"`, `version: 3`, `customIcons: [...]`). Import also accepts a raw JSON array of icon objects or a single icon object containing `strokesData` (up to 100 icons per pack).
- **Explicit non-goals for v1 backup import:** Household metadata (name, join code), device-local UI preferences (theme, sound mute, default reminder lead time, Parent Gate toggle), and in-progress `LiveRoutineSession` state are not included in v3 `.json` backups and are configured directly in the PWA.

### 5. Accessibility & Calm Error Recovery
- All sync status labels pair icons and text with color (never color alone), announce changes politely (`aria-live="polite"`), and expose critical validation/import errors via `role="alert"`.
- Backup import/export file controls, household buttons, and account deletion confirmation actions meet the `>= 48px × 48px` minimum touch target and WCAG 2.1 AA contrast across all four themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*), reflowing cleanly on `360px` viewports at `200%` text scaling.

---

## Acceptance Criteria

- **AC-P1SYNC1 (Offline-First Local Vault & Private-Mode Fallback):** Given the PWA runs in a browser, when routines, children, star adjustments, custom icons, or pending delete tombstones are saved, then data persists in IndexedDB `rootines_vault_v1` with best-effort `navigator.storage.persist()`; when IndexedDB is unavailable or throws (e.g., restricted Safari private browsing), the vault falls back cleanly to `localStorage` or in-memory storage without crashing or losing in-session functionality.
- **AC-P1SYNC2 (Local-First Mode When Supabase Is Unconfigured):** Given `VITE_SUPABASE_URL` or `VITE_SUPABASE_ANON_KEY` is absent, when the app loads, then all core workflows (Home, Growing Tree, Active Timer, Drawing Space, Parents Corner, and JSON backup import/export) operate fully on-device in *On-Device Only* mode with zero blocking auth errors or broken network prompts.
- **AC-P1SYNC3 (Missing-Item Preservation & Explicit Delete Tombstones):** Given a local entity (child, routine, or custom icon) exists in `rootines_vault_v1`, when a cloud snapshot arrives omitting that entity without a matching `delete_register` tombstone, then `NonDestructiveSyncMerger` preserves the local entity; when a matching explicit tombstone exists in `delete_register` (created locally offline or received from Supabase), then the entity is removed and cannot be resurrected by an older offline copy.
- **AC-P1SYNC4 (Monotonic Progress & `progressRevision` Adjustments):** Given a child with `onTimeCompletions = 5, totalCompletions = 6, progressRevision = 0`, when a stale snapshot with `onTimeCompletions = 3, progressRevision = 0` merges, then local progress remains `5 / 6`; when an explicit parent adjustment or reset arrives with `progressRevision = 1` and `onTimeCompletions = 4, totalCompletions = 6` (or `0 / 0`), then `NonDestructiveSyncMerger` and Supabase triggers adopt the new count and `starAdjustmentHistory`.
- **AC-P1SYNC5 (`LiveTimerSyncPolicy` Clock Calibration, Watermark & Conflict-Safe Publish):** Given two devices with skewed local clocks calibrated via `server_now_epoch_millis`, when Device A publishes a running live session, then Device B resolves the same remaining milliseconds using server-anchored epochs; when Device A attempts a stale publish whose `watermarkEpochMillis` is behind the server row, then conflict recovery drops the stale write without clobbering newer partner state and adopts the authoritative server session. Starting a new `run_id` at `revision = 1` with a strictly higher `watermark_epoch_millis` after a prior `finished` run succeeds in PostgreSQL while same-run `revision` regressions remain rejected.
- **AC-P1SYNC6 (Household Management, Realtime Sync & Account Deletion):** Given Supabase is configured and a user signs in, when they create a household, join by a 6-character code, regenerate the join code (enforcing `^[A-HJ-NP-Z2-9]{6}$` with up to 3 collision retries), leave a household, or trigger in-app account deletion, then the corresponding RPCs (`create_household`, `join_household_by_code`, `regenerate_household_join_code`, `leave_household`, `delete_my_account_data`) execute cleanly under RLS, Realtime updates reflect across household members, and deleting the sole member's account removes their household while leaving multi-member households intact for remaining caregivers.
- **AC-P1BK1 (Android v3 JSON Backup Import & Monotonic Seeding/Merge):** Given a valid Android `RoutineBackupCodec` v3 `.json` file containing child profiles (with stars, `progressRevision`, and `starAdjustmentHistory`), routines and segments (including flexible counted steps, `targetDays`, `startReminderEnabled`, and `startReminderMinutesBefore`), vector drawings, and `img_webp:` photo drawings, when imported in the PWA, then all entities persist first to `rootines_vault_v1`, render accurately in the UI, normalize `householdId` and non-UUID `createdByUserId` to the active Supabase user UUID during cloud sync, and seed/merge cleanly into Supabase without triggering monotonic rejection errors.
- **AC-P1BK2 (RFC 4122 UUID Remapping & Cross-Reference Integrity):** Given a v3 backup containing legacy non-UUID IDs (`child_*`, `routine_*`, `drw_*`, or Firestore IDs) and icon references using either `sketch_<id>` or `custom:<id>`, when imported, then every legacy entity ID is mapped to an RFC 4122 UUID and every cross-reference—`routine.assignedChildIds`, keys in `routine.childOnTimeCounts` and `routine.childTotalCounts`, `routine.iconKey`, `segment.iconKey`, and `child.avatarIconKey`—is rewritten consistently to match (`sketch_<uuid>` for custom icons) with zero broken links.
- **AC-P1BK3 (Accessible Validation & Non-Corrupting Rejection):** Given an empty file, malformed JSON, a JSON object missing `routines` (or with zero valid entities), or a file larger than `5 MB`, when the user attempts to import it, then the PWA rejects the file with a clear, screen-reader-announced error (`role="alert"`) and leaves all existing local and cloud data untouched.
- **AC-P1BK4 (v3 Round-Trip Export & Custom Icon Pack Import/Export):** Given families have children, routines, vector drawings, and `img_webp:` photo icons in the PWA, when they export a full backup, then the downloaded file is a valid v3 `.json` bundle (`version: 3`) that round-trips cleanly back into the PWA; when they export or import a custom icon pack `.json` (supporting `custom_icons` v3 envelope, JSON array, or single icon object up to 100 icons), then all valid drawings and photos transfer intact.
