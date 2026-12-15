# Live Routine Timer Sync & Epoch Watermark

## User Stories

- **As a parent running a routine in the foreground**, I want my countdown, step transitions, pauses, and `+1 Min` adjustments to stay synchronized within a second across my secondary devices and other household caregivers' phones, so everyone sees the same step and remaining time.
- **As a household caregiver whose phone is in the background**, I want my live notification and timer screen to reflect the real remaining time without freezing 30 seconds behind or showing a stale countdown when Android throttles background execution.
- **As a caregiver whose phone clock differs from another family member's device**, I want live timer sync to anchor countdowns to Firestore server time rather than raw local device clocks, so clock skew never causes permanent countdown drift or breaks new-run detection.
- **As a caregiver tapping controls quickly or recovering from spotty connectivity**, I want stale or out-of-order writes to be dropped rather than overwriting newer household timer state.

---

## Behavior Guide

### 1. Server-Anchored Clock Calibration
- Each signed-in cloud device measures its local-to-server clock offset (`serverClockOffsetMillis = T_server - T_local`) via a lightweight NTP-style midpoint measurement on its own `/users/{uid}` profile document (`updatedAt = FieldValue.serverTimestamp()` followed by a `Source.SERVER` read).
- Calibration runs on live-sync observer startup, on foreground resume when stale (> 5 minutes), and after system time/timezone changes (`ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED`, `ACTION_BOOT_COMPLETED`).
- When a calibrated device publishes a running live session, `segmentEndEpochMillis` and `effectiveTargetEpochMillis` are normalized to authoritative server epoch time (`serverClockCalibrated = true`).
- Receiving devices convert server epoch timestamps to their own local clock (`localEnd = serverEnd - localClockOffsetMillis`) so UI countdowns and Android notification chronometers agree across devices even under large clock skew.
- If a device receives a live session before its initial clock calibration finishes, it stores the server-anchored end epoch and immediately re-anchors the running slot as soon as calibration completes.
- If an uncalibrated device publishes (`serverClockCalibrated = false`, `publishedAtClientEpochMillis > 0`), receivers eliminate writer skew using `serverUpdatedAtMillis + (segmentEndEpochMillis - publishedAtClientEpochMillis)`. Older app versions lacking these optional fields continue working seamlessly via fallback.

### 2. Monotonic Epoch Watermark & Conflict-Safe Publishing
- Every routine start mints a unique `runId` (`run_<hex>`) and every published transition advances both `revision` and a strictly monotonic server-calibrated `watermarkEpochMillis = max(serverNowMillis, previousWatermark + 1)`.
- Outgoing publishes and clears for a given child are serialized through a per-child latest-wins queue so rapid taps never race out of order.
- Firestore security rules enforce `incoming().revision >= existing().revision` and (when present on both documents) `incoming().watermarkEpochMillis >= existing().watermarkEpochMillis`.
- If a publish hits `PERMISSION_DENIED` due to a conflict, the repository fetches the authoritative `Source.SERVER` document and compares watermarks:
  - If the server session is newer, the stale local write is **dropped** (never bumping revision to clobber newer state) and the authoritative server session is applied locally.
  - Only genuinely newer actions (e.g., newer `watermarkEpochMillis` after background lag, `memberUids` repair, or a new `runId` after `finished`) retry cleanly.

### 3. Cache-Safe Snapshots & Background Notification Fidelity
- Live session observation uses `MetadataChanges.INCLUDE` and tags each decoded session with `isFromCache`, `hasPendingWrites`, and non-estimated `serverUpdatedAtMillis`.
- Local live-synced timer slots are never removed by a cached (`isFromCache = true`) empty snapshot; removal only happens on server-confirmed snapshots.
- Own server-confirmed echoes update local high-water marks without triggering redundant UI banners.
- `RoutineNotificationHelper.buildActiveNotification()` computes live remaining/overtime and progress directly from `segmentEndEpochMillis - now` at build time rather than trusting potentially delayed UI ticker state.
- When a remote caregiver pauses a timer, background devices immediately refresh the notification to show **Paused**.
- When Android 12–16 blocks starting `RoutineTimerService` from the background, the notification relies on Android's native ticking Chronometer (`setUsesChronometer(true)`, `setChronometerCountDown(true)`, `setWhen(localSegmentEndEpochMillis)`) and omits a frozen static `MM:SS` suffix from `contentTitle`/`shortChipText`.
- Returning to foreground (`ON_RESUME`) or reconnecting network immediately recalculates timing, promotes `RoutineTimerService` to foreground when active, refreshes stale clock calibration, and pulls authoritative `Source.SERVER` live sessions.

---

## Acceptance Criteria

- **AC-LTS1 (Server-Calibrated Clock Skew Elimination)**: Given Device A (+3s clock skew), Device B (-1s clock skew), and Device C (-30s clock skew) with calibrated server clock offsets, when Device A starts or updates a running routine, then Device B and Device C resolve the exact same remaining milliseconds (within ±1ms in deterministic tests) and re-anchor immediately if calibration arrives after snapshot delivery.
- **AC-LTS2 (Uncalibrated Writer & Legacy Backwards Compatibility)**: Given a writer with `serverClockCalibrated = false` and +20s local skew that sets `publishedAtClientEpochMillis` and receives a server-stamped `serverUpdatedAtMillis`, when a calibrated receiver decodes the session, then the writer's clock skew cancels out accurately; given a legacy session lacking all new optional fields, decoding falls back cleanly without error.
- **AC-LTS3 (Monotonic Watermark & Run Identity Precedence)**: Given two updates in the same run or across different runs (even when the newer run starts on a device whose raw local clock is 30s behind the prior run), when comparing sessions via `LiveTimerSyncPolicy`, then the higher `watermarkEpochMillis` deterministically wins (tie-breaking on `revision`, `updatedAtMillis`, and `updatedByDeviceId`).
- **AC-LTS4 (Non-Clobbering Conflict Recovery & Serialized Publishes)**: Given a stale local publish whose watermark is behind the server session, when conflict recovery runs, then the stale write is dropped rather than bumping revision to overwrite the server, and the authoritative server session is returned for adoption; rapid local mutations serialize strictly in order per child.
- **AC-LTS5 (Cache-Safe Snapshot Handling & Own-Echo Watermark Tracking)**: Given an active live-synced local timer slot, when an empty `isFromCache = true` snapshot arrives, then the local slot is preserved; when a server-confirmed (`isFromCache = false`, `hasPendingWrites = false`) empty snapshot arrives, then the slot is closed cleanly; own server-confirmed echoes advance high-water marks without showing a partner update banner.
- **AC-LTS6 (Live Epoch-Derived Notifications & Remote Pause Refresh)**: Given a running `ActiveTimerUiState` whose cached `remainingMillisInSegment` is 30 seconds stale while `segmentEndEpochMillis` is current, when `RoutineNotificationHelper.buildActiveNotification()` runs, then the notification computes exact live remaining/overtime and progress from `segmentEndEpochMillis - now`; when `isLiveTickingActive` is false (background FGS restricted), the notification keeps the live Chronometer active without a frozen static `MM:SS` countdown; when a remote session transitions to `paused`, background notifications immediately update to Paused.
- **AC-LTS7 (Foreground Resume & Persistence Round-Trip)**: Given a persisted timer session, `ActiveTimerSessionStore` round-trips `runId`, `watermarkEpochMillis`, `serverSegmentEndEpochMillis`, `serverEffectiveTargetEpochMillis`, `isServerClockAnchored`, `lastUpdatedByDeviceId`, and `lastRemoteUpdatedAtMillis`; when `onAppResumed()` runs, active slots immediately recalculate timing and trigger server catch-up.
- **AC-LTS8 (Firestore Rules Optionality & Strict Key-Allowlist Parity)**: Given `FirestorePayloadCodec.buildLiveSessionMap` (create and update), every emitted key exists in `firestore.rules` allowlists, all 4 new watermark fields are optional in `firestore.rules` for older APKs, and server-side updates reject regressing `watermarkEpochMillis`.
