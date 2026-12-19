# Contributing & Development Workflow

All feature development in **Rootines** follows two strict rules: **Clear & Testable Acceptance Criteria** before starting, and **Test-Driven Development (TDD)** with a committed failing test before any feature implementation begins.

---

## 1. Acceptance Criteria Gate (Definition of Ready)

**A task cannot begin if its acceptance criteria (AC) are not clear and testable.**

Before writing any test or production code, confirm that every criterion:
- Describes concrete, observable behavior (inputs, user actions, and expected outputs or UI state).
- Has an unambiguous pass/fail condition that can be asserted in an automated test.
- Covers key edge cases where applicable.

If any requirement is vague or untestable, pause and clarify the AC before starting work.

### Recommended AC Format

```markdown
### Acceptance Criteria
- **AC1**: Given <initial state>, when <action>, then <verifiable result>.
- **AC2**: Given <edge case>, when <action>, then <verifiable result>.
```

---

## 2. Test-Driven Development (Red → Green → Refactor)

Every feature or behavioral bug fix must follow this exact sequence:

1. **Red — Write & Commit/Snapshot Failing AC Tests First**
   - Write automated test(s) in `app/src/test/` that directly verify each Acceptance Criterion.
   - **For any UI change**, TDD **must** also include automated UI tests: Compose Robolectric UI/WCAG tests in `app/src/test/` AND real Android Emulator instrumented UI tests in `app/src/androidTest/` covering the new/changed user journey on standard (`Pixel 6`) and compact `360dp` (`Small Phone`) profiles.
   - Run the test suite to confirm the new test(s) **fail for the expected reason** (missing behavior, not a syntax or unrelated setup error).
   - **Commit locally or finish the turn to create a workspace snapshot** (no remote push required) with the failing test(s) before writing any feature implementation code.
     ```text
     test(<scope>): add failing AC tests for <feature>
     ```

2. **Green — Implement the Feature**
   - Write the minimal production code required to satisfy the Acceptance Criteria.
   - Run the full test suite and verify all new and existing tests pass.
     ```text
     feat(<scope>): implement <feature>
     ```

3. **Refactor — Clean Up While Staying Green**
   - Improve readability, structure, and modularity without changing behavior.
   - Re-run the full test suite to guarantee everything remains green.

---

## 3. Testing Stack & Commands

- **Domain, ViewModel & Codec Unit Tests**: JUnit 4 + `kotlinx-coroutines-test` under `app/src/test/java/com/example/`.
- **Android & Compose UI Tests (CUJs — JVM)**: Robolectric (`@RunWith(RobolectricTestRunner::class)`, `@Config(sdk = [36])`) with Compose UI testing (`waitForIdle()` and `Modifier.testTag(...)`).
- **Emulator Instrumented E2E UI Tests (Android 16 / API 36)**: Compose UI tests under `app/src/androidTest/java/com/example/` running on Gradle Managed Devices (`google-atd` API 36) or persistent local AVDs (`google_apis` API 36).
- **Firestore Security Rules**: `firestore.test.js` whenever `firestore.rules` changes.

### Local JVM Unit & Robolectric Tests

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

### Automated Emulator UI Tests (Gradle Managed Devices)

Run headless Automated Test Device (`google-atd`, API 36) instrumented tests via Gradle with zero manual emulator lifecycle management:

```powershell
# Standard phone (Pixel 6, API 36 ATD)
.\gradlew.bat :app:pixel6Api36AtdDebugAndroidTest

# Compact 360dp phone (Small Phone, API 36 ATD — WCAG compact layout check)
.\gradlew.bat :app:smallPhoneApi36AtdDebugAndroidTest

# Both phone profiles together
.\gradlew.bat :app:phoneSuiteDebugAndroidTest
```

### Persistent Local AVD Workflow (`connectedDebugAndroidTest`)

For warm repeat runs or interactive visual debugging against persistent AVDs (`Rootines_Pixel6_API36`, `Rootines_SmallPhone_API36`), use the helper script:

```powershell
# Headless automated run (boots AVD, disables animations, runs tests, shuts down)
.\scripts\run-emulator-ui-tests.ps1 -AvdName Rootines_Pixel6_API36 -Headless

# Compact 360dp phone headless run
.\scripts\run-emulator-ui-tests.ps1 -AvdName Rootines_SmallPhone_API36 -Headless

# Windowed interactive run, keeping emulator open for rapid re-runs
.\scripts\run-emulator-ui-tests.ps1 -AvdName Rootines_Pixel6_API36 -TestClass com.example.RootinesEmulatorSmokeTest -KeepAlive
```

> **Windows 11 Hyper-V Prerequisite:** When Hyper-V / Virtual Machine Platform is enabled on Windows 11, hardware-accelerated Android Emulation requires **Windows Hypervisor Platform (`HypervisorPlatform` / WHPX)** enabled (`Enable-WindowsOptionalFeature -Online -FeatureName HypervisorPlatform -All`, followed by a reboot). Verify with `emulator -accel-check`.

---

## 4. Feature Checklist

- [ ] User stories, behavioral docs, and testable Acceptance Criteria are documented in `docs/features/` before coding (Documentation-Driven Development).
- [ ] All new/modified UI meets **WCAG 2.1 Level AA** (`docs/features/accessibility-wcag-aa.md`: contrast >= 4.5:1 text / 3.0:1 borders & icons across all 4 themes, >= 48dp touch targets, merged `Role.Switch` rows, non-color cues, 200% font-scale reflow).
- [ ] Failing test(s) covering the AC (including Robolectric & emulator instrumented UI tests for any UI change) were written, verified failing, and committed before feature code.
- [ ] Any data model or sync change updates `RoutineModels`, `RoutineBackupCodec`, `LocalRoutineRepository`, `LiveSessionFirestoreCodec`, `NonDestructiveSyncMerger`, `firestore.rules`, `firebase-blueprint.json`, `firestore.test.js`, and cloud sync regression tests.
- [ ] Feature implementation passes all new AC tests.
- [ ] Full test suite (`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`, plus `.\gradlew.bat :app:phoneSuiteDebugAndroidTest` for UI changes) passes with zero regressions.

---

## 5. Deploying Firestore Rules & Publishing Releases

### Deploy Updated Firestore Rules
Whenever `firestore.rules` changes, deploy rules before releasing to Cloud Sync users:

```powershell
$env:GOOGLE_APPLICATION_CREDENTIALS = "<path-to-firebase-adminsdk.json>"
firebase deploy --only firestore:rules --project <firebase-project-id>
```

### Publish a Tagged Dev Release
1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Run `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.
3. Commit and push the branch, then create and push an annotated tag:
   ```powershell
   git tag -a v<versionName> -m "Rootines v<versionName>"
   git push origin v<versionName>
   ```
4. Copy `app/build/outputs/apk/debug/app-debug.apk` to `rootines-v<versionName>-debug.apk` (outside tracked paths) and publish via GitHub CLI:
   ```powershell
   gh release create v<versionName> rootines-v<versionName>-debug.apk --title "Rootines v<versionName> (dev build)" --notes "<release notes>"
   ```
