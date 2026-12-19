---
name: rootines-ddd-wcag
description: >-
  Use when designing, planning, or implementing any user-facing feature or UI
  change in Rootines. Runs the Documentation-Driven Development, UI/UX Architect
  audit, WCAG 2.1 Level AA verification, Red-First TDD, and Cloud Sync
  regression workflow.
---

# Rootines Feature Workflow (DDD + UI/UX Audit + WCAG 2.1 AA + TDD)

Follow this exact sequence for every new feature or UI modification in Rootines.

## 1. Documentation-Driven Development (Docs First)
1. Inspect live source files directly (skip `graphify-out/`).
2. Create or update `docs/features/<feature>.md` with:
   - **User Stories** (*As a parent/caregiver/child, I want ..., so that ...*)
   - **Behavior Guide**
   - **Testable Acceptance Criteria** (`AC-<PREFIX><N>: Given ..., when ..., then ...`)
3. Update `README.md` feature list and links.
4. Commit the living docs cleanly (`docs: ...`) before writing production code.

## 2. UI/UX Architect & WCAG 2.1 AA Audit (Before Coding UI)
Audit every planned screen/sheet against a compact `360dp`-wide phone:
- **Remove extra taps**: Eliminate intermediate sheets where direct action works (e.g., 1-tap open into editor), pre-select smart defaults, and make entire toggle rows clickable (`Modifier.toggleable(..., role = Role.Switch)`).
- **Eliminate crowding**: Never force >4 `48dp` actions into a TopAppBar or 7 day buttons into one row on `360dp`; use `FlowRow` with `>= 48dp × 48dp` targets and progressive disclosure (`AnimatedVisibility`) for secondary options.
- **WCAG 2.1 AA Contrast**: Use `AccessibleContrast.rememberUiColors()` (`AccessibleContrast.kt`) and verify `>= 4.5:1` normal text and `>= 3.0:1` icons/borders across all 4 themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*) in `WcagContrastAuditTest`.
- **Non-color cues & 200% font scale**: Pair color with checkmarks/border weight/labels (`AccessibleChoicePill`) and use `defaultMinSize(minHeight = 48.dp)` instead of fixed `height(...)`.

## 3. Red-First TDD & Cloud Sync Regressions
1. Write failing unit, Robolectric, Compose UI, WCAG (`assertWidthIsAtLeast(48.dp)`, `Role.Switch`, `fontScale = 2.0f`), **emulator instrumented UI tests (`app/src/androidTest/`)**, and Cloud Sync regression tests first. **TDD always includes automated UI testing (both Robolectric and real Android Emulator E2E tests) for UI changes.**
2. In Compose Robolectric tests, always reset `AppTapDebouncer.reset()` in `@Before`/`@After` and provide an instant `TapDebouncer` via `LocalTapDebouncer`. In emulator instrumented tests, use `RootinesTestStateRule` and `performTestClick()`.
3. Whenever touching synced models (`Routine`, `RoutineSegment`, `ChildProfile`, `CustomSketchIcon`, `LiveRoutineSession`), update ALL layers and assert strict key-allowlist parity between `FirestorePayloadCodec` and `firestore.rules` in `CloudSyncNewFeaturesRegressionTest`.
4. Confirm tests fail for the expected missing behavior before implementing feature code.

## 4. Green Implementation & Verification
1. Implement minimal clean code to pass all ACs.
2. Run full verification (including emulator UI tests across Pixel 6 and compact 360dp Small Phone profiles for any UI change):
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
   .\gradlew.bat :app:phoneSuiteDebugAndroidTest
   ```
3. Confirm 100% pass with zero regressions before committing.
