# Rootines Agent & Engineering Rules

This repository follows **Documentation-Driven Development**, **WCAG 2.1 Level AA Accessibility**, **Red-First TDD**, and **Non-Destructive Cloud Sync** guardrails. Follow every rule below for all future work in Rootines.

---

## 0. Session Bootstrap & Project Tracker (Read First, Update Last)

To prevent sessions from re-discovering project state from scratch:
1. **At the start of every session**, read [`docs/STATUS.md`](docs/STATUS.md) first (and when `gh` is available, check open GitHub Issues / active Milestone / recent Discussions via `gh issue list --state open`) before exploring source files.
2. **Keep `docs/STATUS.md` compact (`<= 100` lines)**: it is the live executive snapshot (active phase, branches, locked decisions, open issue pointers, and recent checkpoints). Deeper backlog, bug reports, and feature ideas live in **GitHub Issues**, **Milestones**, and **Discussions**.
3. **At the end of every milestone, spike, or PR**, update `docs/STATUS.md` in the same commit (and reference/close related GitHub issues with `Closes #N`) so repo state and tracker state stay in lockstep.

---

## 1. Documentation-Driven Development (Docs First)

Before writing tests or production code for any feature:
1. Write or update the living feature specification in `docs/features/<feature>.md` containing:
   - **User Stories** (*As a parent/caregiver/child, I want ..., so that ...*)
   - **Behavior Guide** describing the intended user-facing experience
   - **Clear, Testable Acceptance Criteria** (`AC-...: Given ..., when ..., then ...`)
2. Update `README.md` feature summaries and documentation links when user-facing capabilities change.
3. Do **not** rely on `graphify-out/` if present — always inspect live source files directly.

---

## 2. UI/UX Architecture & Mandatory WCAG 2.1 AA Gate

Every new or modified UI surface MUST satisfy WCAG 2.1 Level AA (`docs/features/accessibility-wcag-aa.md`):
- **Minimize taps & crowding**: Avoid unnecessary intermediate sheets/modals, avoid redundant controls for the same action, and verify horizontal fit on compact `360dp`-wide phones (prefer `FlowRow` over cramming narrow buttons into one row; use progressive disclosure for secondary options).
- **Contrast (WCAG 1.4.3 & 1.4.11)**: Use `AccessibleContrast.rememberUiColors()` (`AccessibleContrast.kt`). Normal text must achieve `>= 4.5:1` and large text / icons / interactive borders must achieve `>= 3.0:1` across **all 4 themes** (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*). Never use dark-mode `PencilBox.*.stroke` for text or `PencilOutlineLight/Dark` for interactive control boundaries.
- **Touch targets (WCAG 2.5.8)**: All interactive controls must be `>= 48dp × 48dp` with zero sibling overlap (`assertWidthIsAtLeast(48.dp)` / `assertHeightIsAtLeast(48.dp)` in Compose tests).
- **Screen reader semantics (WCAG 1.3.1 & 4.1.2)**: Use merged full-row `Modifier.toggleable(..., role = Role.Switch)` (with `Switch(onCheckedChange = null)` inside) for toggle rows, full descriptive `contentDescription` on icon-only buttons and abbreviated labels (e.g., `"Monday"` for `"Mon"`), and `heading()` semantics on section headers.
- **Non-color state cues (WCAG 1.4.1)**: Pair color with checkmarks, border weight, shape, or text labels.
- **200% font scaling (WCAG 1.4.4 & 1.4.10)**: Use `defaultMinSize(minHeight = ...)` instead of fixed `height(...)` on text-bearing controls and verify reflow at `fontScale = 2.0f` on `360dp` width.

---

## 3. Red-First TDD & Testing Conventions

Follow `CONTRIBUTING.md`:
1. Write failing automated tests for every Acceptance Criterion first and confirm they fail for the expected reason before implementing feature code.
2. **TDD Includes Automated UI Testing for UI Changes**: Every new or modified UI surface MUST include failing-first automated UI tests covering both:
   - **JVM Compose / Robolectric UI & WCAG tests** in `app/src/test/` (touch targets, semantics, 200% `fontScale` on `360dp`, contrast), AND
   - **Real Android Emulator instrumented UI tests** in `app/src/androidTest/` verifying real rendering, navigation, and end-to-end flows on both standard (`Pixel 6`) and compact `360dp` (`Small Phone`) API 36 emulators (`RootinesTestStateRule` + `performTestClick()`).
3. **Compose Debouncer Gotcha**: UI controls use `LocalTapDebouncer` / `AppTapDebouncer` (500ms toddler cooldown). In Compose Robolectric tests, reset `AppTapDebouncer.reset()` in `@Before` and `@After` and provide an instant test `TapDebouncer` via `LocalTapDebouncer`; in emulator instrumented tests, use `RootinesTestStateRule` and `performTestClick()` so consecutive clicks are not swallowed.
4. **Android 16 (API 36) Robolectric Compatibility**: Wrap API 36 minor-release framework calls (such as `Notification.Builder.setRequestPromotedOngoing`) in `try { ... } catch (_: Throwable)` with a `NotificationCompat` fallback so Robolectric SDK 36 tests and early/OEM builds never fail with `NoSuchMethodError`.
5. Run the full verification suite before finishing (including emulator UI tests whenever UI changes are made):
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
   .\gradlew.bat :app:phoneSuiteDebugAndroidTest
   ```

---

## 4. Cloud Sync Regression Checklist (High-Risk Area)

Whenever adding or modifying fields on `Routine`, `RoutineSegment`, `ChildProfile`, `CustomSketchIcon`, or `LiveRoutineSession`:
1. Update **every** persistence and sync layer:
   - `RoutineModels.kt` (backwards-compatible defaults!)
   - `RoutineBackupCodec.kt` (also powers `CloudLocalVault`)
   - `LocalRoutineRepository.kt`
   - `LiveSessionFirestoreCodec.kt` (`FirestorePayloadCodec` create, update, and live-session codecs)
   - `NonDestructiveSyncMerger.kt` (preserve local pending edits AND monotonic progress)
   - `RoutineRepository.kt` (offline/vault resilience & `onNotFoundFallback`)
   - `firestore.rules` (add new fields as **optional** in `hasOnly` and `affectedKeys().hasOnly`, never `hasAll`, so older app versions keep working)
   - `firebase-blueprint.json` and `firestore.test.js`
2. Add/update regression tests in `CloudSyncNewFeaturesRegressionTest.kt` verifying:
   - Pending local edits survive stale/empty/partial cloud snapshots and stale delete tombstones
   - Partner cloud updates apply cleanly without decreasing local monotonic progress
   - `CloudLocalVault` round-trip persistence
   - Strict key-allowlist parity between `FirestorePayloadCodec` and `firestore.rules`

---

## 5. Firebase Rules Deployment & Tagged Releases

- **Firestore Rules Deploy** (required whenever `firestore.rules` changes):
  - Database ID is configured in `firebase.json` and `app/src/main/res/values/firebase_applet_config.xml`.
  - Deploy with a Firebase service account via `GOOGLE_APPLICATION_CREDENTIALS` (never commit credential JSON files or print secret contents):
    ```powershell
    $env:GOOGLE_APPLICATION_CREDENTIALS = "<path-to-firebase-adminsdk.json>"
    firebase deploy --only firestore:rules --project <project-id>
    ```
- **Tagged Dev Releases**:
  1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` (e.g., `20 -> 21`, `"20.0" -> "21.0"`).
  2. Run `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug` and ensure 100% pass.
  3. Commit the version bump on the target branch (keep `main` untouched when working on an `rc/*` branch unless explicitly asked to merge), push branch, create annotated tag `v<versionName>` (`git tag -a v21.0 -m "Rootines v21.0"`), and push the tag.
  4. Publish the GitHub Release named `Rootines v<versionName> (dev build)` with `rootines-v<versionName>-debug.apk` (copied from `app/build/outputs/apk/debug/app-debug.apk`) attached via `gh release create`.
- Never commit untracked local folders/secrets (`.claude/`, `app/google-services.json`, `graphify-out/`).
