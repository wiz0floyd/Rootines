# Phase 1: Cross-Platform PWA & Supabase Monorepo Scaffold

Rootines Phase 1 transitions the validated Android POC into a single cross-platform **installable Progressive Web App (PWA)** backed by **Supabase (PostgreSQL + RLS + SQL monotonic triggers + Realtime + Storage)** under the production identity `do.wiz0floyd.rootines` (`https://rootines.wiz0floyd.do`).

This document specifies the **Phase 1 Scaffolding** foundation — workspace architecture, shared pure-TypeScript domain package, installable PWA shell with all four WCAG 2.1 Level AA themes, promoted Supabase migrations & invariant tests, and automated CI quality gates.

> **Relationship to Spike S1 (#4):** Physical iPhone/iPad Safari validation remains tracked in Issue #4 as a parallel verification gate. Phase 1 scaffolding proceeds immediately using the Android Firefox/Chrome v2 lessons (normalized vector state + `ResizeObserver`, `visibilitychange` Wake Lock re-acquisition, user-gesture `AudioContext` unlock, and iOS Add-to-Home-Screen guidance) so no Safari findings require structural rework.

---

## User Stories

- *As a parent or caregiver on iPhone, iPad, Android, or Desktop, I want to install Rootines directly from `https://rootines.wiz0floyd.do` and open it offline with full storybook theming, so that our family's routines work identically across every device.*
- *As a parent or child using Rootines in bright daylight, dim bedtime lighting, large system font sizes (`200%`), or with a screen reader, I want every theme and control in the web app to meet WCAG 2.1 Level AA standards from day one.*
- *As an engineer maintaining Rootines, I want a clean monorepo separating pure domain logic (`@rootines/domain`), the installable PWA (`@rootines/web`), and versioned Supabase SQL migrations (`supabase/`), protected by automated Vitest, Playwright + `axe-core`, and PostgreSQL 16 invariant tests in CI.*

---

## Behavior Guide

### 1. Monorepo Workspace Layout
- `packages/domain` (`@rootines/domain`): Zero-dependency TypeScript package holding canonical models (`Routine`, `RoutineSegment`, `ChildProfile`, `CustomSketchIcon`, `LiveRoutineSession`, `Household`), `ScheduleDays`, `SketchStrokeCodec`, `TreeGrowthEngine`, and WCAG 2.1 AA 4-theme color/contrast tokens (`Daylight`, `Bedtime Dark`, `Christmas Daylight`, `Christmas Dark`).
- `web` (`@rootines/web`): React 19 + TypeScript + Vite installable PWA configured with `vite-plugin-pwa` (Workbox precaching for offline-first launch), Web App Manifest (`id: "do.wiz0floyd.rootines"`, `display: "standalone"`, `start_url: "/"`), and semantic accessible shell components.
- `supabase`: Official Supabase CLI project layout containing `config.toml`, initial migration (`migrations/20261224000001_rootines_initial_schema.sql`), and executable SQL invariant tests (`tests/verify_sync_invariants.sql`).
- `app`: Frozen Android POC retained untouched on `main` as a behavioral reference.

### 2. Installable PWA Shell & Theme System
- Ships all four verified storybook themes (**Daylight**, **Bedtime Dark**, **Christmas Daylight**, **Christmas Dark**) mapped directly from the Android POC `AccessibleContrast` tokens to CSS custom properties.
- Persists the user's selected theme mode (Light/Dark) and seasonal Christmas mode locally via `localStorage` with instant non-flashing theme application.
- Provides semantic landmark structure (`header`, `main`, `nav`), skip-to-content link, accessible headings, full-row toggle switches (`role="switch"` + `aria-checked`), non-color state indicators (checkmarks + border contrast + explicit labels), and `>= 48px × 48px` minimum hit targets with zero sibling overlap on `360px`-wide phones.
- Reflows cleanly at `200%` font scale (`font-size: 200%`) on a `360px`-wide viewport with zero horizontal overflow (`scrollWidth <= clientWidth`).
- Surfaces an unobtrusive, dismissible **Install on Home Screen** guidance card when opened in a non-standalone mobile browser (mitigating Safari 7-day ITP eviction).

### 3. Automated Quality Gates (Local & CI)
- **Domain & Component Unit Tests (Vitest):** Strict WCAG contrast ratio verification across all 4 themes, `ScheduleDays`, `SketchStrokeCodec`, `TreeGrowthEngine`, and accessible PWA shell interaction tests.
- **Browser Accessibility & Layout E2E (Playwright + `@axe-core/playwright`):** Automated audits on `360×800` (compact phone), `375×812` (iPhone), and `360×800` at `200%` text scaling across all 4 themes verifying zero WCAG 2.1 AA violations, `>= 48px` interactive targets, and zero horizontal overflow.
- **Database Sync & RLS Invariants (PostgreSQL 16):** Executes `supabase/migrations/*.sql` + `supabase/tests/verify_sync_invariants.sql` verifying all 11 RLS, monotonic star/watermark, explicit tombstone, and account-deletion guarantees.

---

## Acceptance Criteria

- **AC-P1S1 (Monorepo & Identity Alignment):** Given the repository root, pnpm workspace resolves `@rootines/domain` and `@rootines/web`, TypeScript compiles cleanly with strict mode, and the PWA manifest declares `id: "do.wiz0floyd.rootines"`, `display: "standalone"`, and valid `192×192` + `512×512` icons.
- **AC-P1S2 (4-Theme WCAG 2.1 AA Contrast Parity):** Given all four themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*) in `@rootines/domain`, every normal text token pair achieves `>= 4.5:1` contrast and every interactive border/icon token pair achieves `>= 3.0:1` contrast, verified automatically by unit tests.
- **AC-P1S3 (Core Domain Parity):** Given `@rootines/domain`, `ScheduleDays` (ISO-8601 `1..7` normalization & formatting), `SketchStrokeCodec` (normalized `0..1` vector encode/decode with 16KB / 60-stroke / 64-point bounds), and `TreeGrowthEngine` (6 tree stages, shrink-before-drop flexible scheduling, and on-time grace window evaluation) match the Android POC behavior and pass unit tests.
- **AC-P1S4 (Accessible PWA Shell & Theme Switching):** Given the `@rootines/web` shell rendered on desktop and compact `360px` viewports, users can switch between all 4 themes using accessible controls with non-color cues (checkmark/label/border), full-row `role="switch"` toggles announce state properly, and every interactive element measures at least `48px × 48px` with zero sibling overlap.
- **AC-P1S5 (200% Font Scaling & Zero `axe-core` Violations):** Given Playwright rendering `@rootines/web` across all 4 themes at `360×800`, `375×812`, and `360×800` with `200%` root font scaling, `@axe-core/playwright` (`wcag2a`, `wcag2aa`, `wcag21a`, `wcag21aa`) reports zero violations and `document.documentElement.scrollWidth <= window.innerWidth`.
- **AC-P1S6 (Offline-Capable Production Build):** Given `pnpm build`, Vite produces a production bundle in `web/dist/` containing `manifest.webmanifest` and a Workbox Service Worker (`sw.js`) precaching app shell assets.
- **AC-P1S7 (Supabase Migration & 11/11 SQL Invariants):** Given a clean PostgreSQL 16 database, applying `supabase/migrations/20261224000001_rootines_initial_schema.sql` and executing `supabase/tests/verify_sync_invariants.sql` passes all 11 RLS, monotonic progress/watermark, explicit delete tombstone, and account deletion invariants.
