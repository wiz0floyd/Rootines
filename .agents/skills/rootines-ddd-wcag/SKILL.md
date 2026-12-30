---
name: rootines-ddd-wcag
description: >-
  Use when designing, planning, or implementing any user-facing feature or UI
  change in Rootines. Runs the Documentation-Driven Development, interactive
  UI/UX mock-up & expert audit, WCAG 2.1 Level AA verification, Red-First TDD,
  and Cloud Sync regression workflow for the Phase 1 PWA + Supabase stack.
---

# Rootines Feature Workflow (DDD + Mock-Up & UI/UX Audit + WCAG 2.1 AA + TDD)

Follow this exact sequence for every new feature or UI modification in Rootines (Phase 1 PWA + Supabase on `phase1/integration`; Android on `main` is a frozen POC — do not modify Android unless explicitly requested).

## 1. Interactive Mock-Up & UI/UX Expert Review (Before Editing UI Code)
For any visual layout, component, or interaction change:
1. Locate the relevant code (`graphify query` if `graphify-out/` exists), then inspect the live PWA source files, and check the frozen Android POC (`app/src/main/java/`) only as a behavioral/visual reference when matching parity.
2. Build an interactive `360px`-wide HTML mock-up artifact (via `generative_ui`) with live theme toggles (all 4 themes) and state toggles (e.g., opt-in `showReorderButtons`, flexible steps, `200%` text scale).
3. Run a critical **UI/UX & WCAG 2.1 AA Expert Review** (use a dedicated `research` subagent for non-trivial redesigns) checking:
   - **Remove extra taps & clutter**: Direct actions over hidden accordions/mode toggles; gate secondary accessibility controls behind opt-in settings (`ParentSettings.showReorderButtons`, default `false`).
   - **Compact `360px` fit & vertical density**: Never cram `>4` `48px` controls into one row or bloat repeatable list cards; verify zero horizontal overflow at `360×800` and `200%` text scaling.
   - **WCAG 2.1 AA Contrast**: Use CSS tokens from `web/src/styles/tokens.css` (`>= 4.5:1` normal text, `>= 3.0:1` icons/borders across *Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*).
   - **Touch targets & semantics**: Every interactive target `>= 48px × 48px` with zero overlap; use `role="switch"` + `aria-checked`, non-color state cues (`✓`, border weight, labels), and `.visually-hidden` spans instead of mismatched `aria-label` overrides on text-bearing buttons (SC 2.5.3).
4. Present the mock-up and recommendation to the user and **wait for explicit approval** before modifying production UI code.

## 2. Documentation-Driven Development (Docs First)
1. Create or update the living user-facing spec in `docs/features/<feature>.md` with:
   - **Plain-language Overview**
   - **User Stories** (*As a parent/caregiver/child, I want ..., so that ...*)
   - **Behavior Guide**
   - **Testable Acceptance Criteria** (`AC-<PREFIX><N>: Given ..., when ..., then ...`)
2. Update `README.md` if user-facing capabilities changed.
3. Commit the living docs cleanly (`docs: ...`) before writing failing tests or production code.

## 3. Red-First TDD & Cloud Sync Regressions
1. Write failing automated tests first and confirm they fail for the expected missing behavior:
   - Domain/unit & component tests (Vitest + Testing Library) in `packages/domain/` and `web/src/`.
   - Real-browser E2E & WCAG 2.1 AA (`@axe-core/playwright`) tests in `web/e2e/` covering `360×800`, `200%` text scale, `>= 48px` targets, and zero violations.
2. Whenever touching synced models (`Routine`, `RoutineSegment`, `ChildProfile`, `CustomSketchIcon`, `LiveRoutineSession`), update ALL layers:
   - `@rootines/domain` models & codecs (with backwards-compatible defaults)
   - `web/src/data/indexedDbVault.ts` & `NonDestructiveSyncMerger`
   - Forward-compatible SQL migration in `supabase/migrations/` + `supabase/tests/verify_sync_invariants.sql`

## 4. Green Implementation, Verification & Status Checkpoint
1. Implement minimal clean code to pass all ACs.
2. Build `web/dist` **before** running Playwright E2E (Playwright serves `web/dist` via `vite preview`):
   ```bash
   pnpm typecheck && pnpm test && pnpm build && pnpm test:e2e
   ```
   (And `pnpm test:db` whenever `supabase/` changes. On this Windows workstation, see `rootines-local-deploy` if `pnpm` or Node 25 `localStorage` hits sandbox issues.)
3. Update `docs/STATUS.md` (keep `<= 100` lines) in the same commit with the verified checkpoint counts.
