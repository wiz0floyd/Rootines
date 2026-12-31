# Rootines Agent & Engineering Rules

This repository follows **Documentation-Driven Development**, **WCAG 2.1 Level AA Accessibility**, **Red-First TDD**, and **Non-Destructive Cloud Sync** guardrails. Follow every rule below for all future work in Rootines.

---

## 0. Session Bootstrap & Project State (Read First)

There is no status file. Feature specs, git history, and GitHub hold the project state:
1. **At the start of every session**, before exploring source files, run `git log --oneline -15 origin/main` and, when `gh` is available, `gh pr list --state merged --limit 10`, `gh issue list --state open`, and `gh release list --limit 5`. Then read the spec in `docs/features/` for the area you will change.
2. **Where things live**: feature behavior in `docs/features/`, locked decisions in [`docs/architecture/`](docs/architecture/phase0-cross-platform-readiness.md), implementation plans in `docs/plans/`, and backlog, bug reports, and ideas in **GitHub Issues**, **Milestones**, and **Discussions**.
3. **Record work in the pull request**: put what changed, test results, deploy steps, and open checks in the PR description, and close related issues with `Closes #N`. Do not create a separate status or checkpoint file. `docs/archive/STATUS.md` is the retired Phase 1 log: do not update it.
4. **Default Branch (`main`)**: Phase 1 PWA + Supabase MVP has cut over to **`main`** (deployed to `https://rootines.wiz0floyd.do` via `pwa-ci.yml`). Branch every new feature or fix slice from `main` and merge back into `main`.
5. **Android POC (`app/`) is frozen**: use it only as a behavioral and visual reference. Do not modify it unless explicitly requested.
6. **Skills hold steps, not context**: files in `.agents/skills/` contain only repeatable steps to do the work. `.claude/skills` is a symlink to that folder, so every agent reads the same files. On Windows, enable Developer Mode and set `git config core.symlinks true` before checkout, or the link is a plain text file. Project facts, state, and rules belong in this file or in `docs/reference/`.
7. **Reference notes, read when relevant**: [`docs/reference/local-dev.md`](docs/reference/local-dev.md) before building or testing; [`docs/reference/sync-and-ui-gotchas.md`](docs/reference/sync-and-ui-gotchas.md) before changing sync, stars, or theme surfaces.

---

## 1. Documentation-Driven Design (Docs First)

Every feature starts from the **end-user experience**, never from implementation details. Draft every specification in the **same format and voice that user-facing product documentation (published on `wiz0floyd.do`) will use**, so the living spec directly anchors design and engineering on how parents, caregivers, and children actually experience Rootines.

Before writing tests or production code for any feature:
1. Write or update the living product specification in `docs/features/<feature>.md` using the user-facing product-docs structure:
   - **Plain-language Overview**: What the feature does for families and why it matters
   - **User Stories** (*As a parent/caregiver/child, I want ..., so that ...*)
   - **Behavior Guide**: Clear, end-user walkthrough describing screens, flows, edge cases, and calm/accessible behavior in product-doc prose
   - **Clear, Testable Acceptance Criteria** (`AC-...: Given ..., when ..., then ...`) that map 1-to-1 to automated tests
2. Update `README.md` feature summaries and documentation links when user-facing capabilities change.
3. Commit the living product spec (`docs: ...`) before writing failing tests or production code.
4. If `graphify-out/graph.json` exists, use it to find your way around (`graphify query "<question>"`, `graphify path "<A>" "<B>"`, `graphify explain "<concept>"`). It is a local, untracked snapshot that can lag the code, so confirm anything you act on against the live source files. Refresh it after code changes with `graphify update .`.

---

## 2. UI/UX Architecture & Mandatory WCAG 2.1 AA Gate

Before modifying any visual layout, component structure, or interaction flow in Rootines:
- **Mock-Up & UI/UX Expert Review First (Mandatory Gate)**: Always create an interactive HTML visual mock-up artifact (with theme and state toggles) that fills the screen on phones and shows a `360px` frame on desktop and run a critical UI/UX & WCAG 2.1 AA expert review (checking `360px` fit, vertical density, touch targets, and `200%` text scaling) — then wait for explicit user approval **before** editing production UI code.
- **Zero Default Clutter (Opt-In Accessibility Controls)**: Keep default surfaces calm and uncluttered (e.g., direct drag grips with built-in keyboard `ArrowUp`/`ArrowDown` reordering rather than always-on `↑`/`↓` button rows; gate explicit single-tap move buttons behind `ParentSettings.showReorderButtons`, default `false`).

Every new or modified UI surface MUST satisfy WCAG 2.1 Level AA (`docs/features/accessibility-wcag-aa.md`):
- **Minimize taps & crowding**: Avoid unnecessary intermediate sheets/modals, avoid redundant controls for the same action, and verify horizontal fit on compact `360px`/`360dp`-wide phones (prefer wrapping grids / `FlowRow` over cramming narrow buttons into one row, and never put more than four `48px` controls in one row; use progressive disclosure for secondary options).
- **Contrast (WCAG 1.4.3 & 1.4.11)**: Use centralized accessible theme tokens (`@rootines/domain` themes/CSS custom properties in the PWA; `AccessibleContrast.rememberUiColors()` in the Android POC). Normal text must achieve `>= 4.5:1` and large text / icons / interactive borders must achieve `>= 3.0:1` across **all 4 themes** (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*). Never use dark-mode `PencilBox.*.stroke` for text or low-contrast outlines for interactive control boundaries.
- **Touch targets (WCAG 2.5.8)**: All interactive controls must be `>= 48px × 48px` (`48dp × 48dp`) with zero sibling overlap.
- **Screen reader semantics (WCAG 1.3.1, 2.5.3 & 4.1.2)**: Use full-row toggle switches (`role="switch"` + `aria-checked`), full descriptive accessible names (`aria-label`) on icon-only buttons and abbreviated labels (e.g., `"Monday"` for `"Mon"`), and semantic headings (`h1`–`h3`). Never override visible text on a text-bearing button with a mismatched `aria-label` (SC 2.5.3 `label-content-name-mismatch`) — append a `.visually-hidden` span inside the button for extra screen-reader context instead.
- **Non-color state cues (WCAG 1.4.1)**: Pair color with checkmarks, border weight, shape, or explicit text labels.
- **200% font scaling (WCAG 1.4.4 & 1.4.10)**: Use `min-height` / `defaultMinSize(minHeight = ...)` instead of fixed heights on text-bearing controls and verify zero horizontal overflow/clipping at `200%` text scale on `360px`/`360dp` width.

---

## 3. Red-First Test-Driven Development (TDD) & Testing Conventions

Follow `CONTRIBUTING.md` and strict **Red → Green → Refactor** discipline for every **functional change** (new feature, bug fix, edge-case hardening, or anything else that changes behavior):
1. **Unit & Regression Tests With Every Functional Change**: Every functional change MUST ship with automated **unit tests and regression tests** written **Red First** (confirming they fail for the expected reason before implementing or fixing production code) so fixed bugs and existing contracts can never regress. **Minor edits** that don't change behavior (copy tweaks, comments, renames, formatting, small refactors or style cleanups) need no new or failing tests; touch tests only if the edit breaks an existing one.
2. **TDD Includes Automated UI & Accessibility Testing for Every Functional UI Change**:
   - **Phase 1 PWA + Supabase (`packages/domain`, `web/`, `supabase/`)**:
     - **Unit, Component & Regression tests (Vitest + Testing Library)** in `packages/domain/` and `web/` covering domain logic, edge cases, bug-fix regressions, 4-theme WCAG contrast ratios, and accessible interactions.
     - **Real Browser E2E & WCAG 2.1 AA audits (Playwright + `@axe-core/playwright`)** in `web/e2e/` verifying real rendering, `>= 48px` touch targets, keyboard/screen-reader semantics, `360×800` & `375×812` layouts, and `200%` text scaling across all 4 themes with zero `axe-core` violations.
     - **Database Sync & RLS Invariants (PostgreSQL 17)** in `supabase/tests/verify_sync_invariants.sql` whenever schema, RLS, triggers, or RPCs change.
     - Run the full PWA verification suite before finishing:
       ```bash
       pnpm typecheck && pnpm test && pnpm build && pnpm test:e2e && pnpm test:db
       ```
       Playwright tests the built `web/dist` through `vite preview`, so build before every `pnpm test:e2e` run. Locally, `pnpm test:e2e` is needed only when the change modifies the UI. CI (`.github/workflows/pwa-ci.yml`) runs it on every pull request that changes code, in two jobs: functional tests (required to merge) and accessibility audits (not required; read the result before merging). Tag a test that runs audits `@a11y`, or `@a11y-only` if it does nothing else.
   - **Frozen Android POC (`app/`, behavioral reference only)**:
     - JVM Compose / Robolectric UI & WCAG tests (`app/src/test/`) + real Android Emulator instrumented UI tests (`app/src/androidTest/` on `Pixel 6` and compact `360dp` `Small Phone`).
     - Reset `AppTapDebouncer.reset()` in Robolectric tests and use `RootinesTestStateRule` + `performTestClick()` in instrumented tests; wrap API 36 minor-release calls in `try { ... } catch (_: Throwable)`.
     - Verify via `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`.

---

## 4. Cloud Sync Regression Checklist (High-Risk Area)

Whenever adding or modifying fields on `Routine`, `RoutineSegment`, `ChildProfile`, `CustomSketchIcon`, or `LiveRoutineSession`:
1. **Phase 1 PWA + Supabase Stack**:
   - Update canonical TypeScript models & codecs in `packages/domain` (backwards-compatible defaults!).
   - Update `IndexedDB` Local Vault serialization & `NonDestructiveSyncMerger` (preserve local pending edits AND monotonic progress).
   - Add a forward-compatible SQL migration in `supabase/migrations/` and keep RLS policies, monotonic triggers (`progress_revision`, `watermark_epoch_millis`), and explicit delete tombstone guards intact.
   - Add/update invariant assertions in `supabase/tests/verify_sync_invariants.sql` and Vitest sync regression tests.
2. **Legacy Android POC Reference (only if modified)**:
   - Update `RoutineModels.kt`, `RoutineBackupCodec.kt`, `LocalRoutineRepository.kt`, `LiveSessionFirestoreCodec.kt`, `NonDestructiveSyncMerger.kt`, `RoutineRepository.kt`, `firestore.rules`, `firebase-blueprint.json`, `firestore.test.js`, and `CloudSyncNewFeaturesRegressionTest.kt`.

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
- Never commit local folders or secrets (`app/google-services.json`, `graphify-out/`, or anything under `.claude/` other than the `.claude/skills` link).

---

## 6. PWA Deployment & Web Releases

- **Merging to `main` deploys only the web app** to GitHub Pages. Pushes that change only `docs/` or `*.md` files skip CI and the deploy.
- **Database migrations and Edge Functions are not deployed by CI.** Apply them to Cloud by hand, and do it before merging whenever the new client writes new columns or calls new functions. Steps: the `rootines-ship-cloud` skill.
- **Cloud project**: Supabase ref `mcsxeoslouxcrhlksogt`, PostgreSQL 17. Cloud migration versions are apply timestamps, so match them to repo files by name.
- **Web releases** are tagged `web-v<semver>`, with no APK. The tag is the only source of the version shown in Parents Corner (`package.json` versions are not used), and publishing the release redeploys `main` through `web-release.yml`. Steps: the `rootines-release` skill. Section 5 covers the frozen Android releases only.
