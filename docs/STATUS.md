# Rootines Project Status

> **Session entrypoint:** Read this file first at the start of every session. Keep it compact (`<= 100` lines); detailed backlog, bug reports, and feature drafts live in [GitHub Issues](https://github.com/wiz0floyd/Rootines/issues), [Milestones](https://github.com/wiz0floyd/Rootines/milestones), and [Discussions](https://github.com/wiz0floyd/Rootines/discussions).

- **Current Phase:** `Phase 1: PWA + Supabase MVP` ([Milestone #2](https://github.com/wiz0floyd/Rootines/milestone/2)) — *parallel non-blocking iOS Spike S1 (#4) still open*
- **Android App on `main`:** Treated as a **validated POC** proving a 4-year-old uses Rootines to stay on task (frozen as behavioral reference; do not invest in dual-codebase Android-only rewrites).
- **Active Branches:**
  - `main` — Frozen Android POC + living specs (`docs/features/`) + project tracker (`docs/STATUS.md`) *(untouched until Phase 1 migration cutover)*
  - `phase1/integration` — **Default branch & active Phase 1 migration integration branch** (pnpm monorepo `packages/domain`, `web/`, `supabase/`, WCAG 2.1 AA 4-theme PWA shell, Playwright + `axe-core` E2E, PostgreSQL 16 invariants, and `pwa-ci.yml`)
  - `spike/phase0-pwa-supabase` — Phase 0 spikes (`spikes/phase0-safari-pwa/`, `spikes/phase0-supabase-schema/`)
  - `gh-pages` — Live HTTPS deployment of Phase 1 PWA dev site (https://wiz0floyd.github.io/Rootines/, auto-deployed from `phase1/integration` via `pwa-ci.yml`); Spike S1 preserved at https://wiz0floyd.github.io/Rootines/spike-s1/

---

## Locked Architecture Decisions (Phase 0)

Full details: [`docs/architecture/phase0-cross-platform-readiness.md`](architecture/phase0-cross-platform-readiness.md)

| ID | Decision | Locked Direction |
| :--- | :--- | :--- |
| **D1** | Client Stack | **Installable PWA** (TypeScript + React + Vite); **Capacitor** preserved as optional future native graduation path |
| **D2** | Backend & Sync | **Supabase** (Postgres + RLS + SQL monotonic triggers + Realtime + Storage + local `supabase start`; Docker self-hostable later) |
| **D3** | MVP Notifications | **Foreground-Only MVP** (Screen Wake Lock + Web Audio marimba chimes while open; server-sent Web Push reminders deferred to `v1.1`) |
| **D8** | Identity & Domain | **`do.wiz0floyd.rootines`** reverse-DNS scope · PWA origin `https://rootines.wiz0floyd.do` · product docs/privacy on `wiz0floyd.do` |

---

## Active Work & Waiting Items

### Waiting on Human (Parallel / Non-Blocking)
- [ ] **#4** — Run Spike S1 (https://wiz0floyd.github.io/Rootines/spike-s1/) on physical **iPhone / iPad Safari** (after **Share → Add to Home Screen**) and comment with the Card 6 JSON report.

### Active Phase 1 Work (#5, #6 / Milestone #2 → `phase1/integration`)
- [x] Scaffold clean PWA + Supabase monorepo (`packages/domain`, `web/`, `supabase/`), living spec (`docs/features/pwa-phase1-scaffold.md`), and CI (`pwa-ci.yml`) on `phase1/integration`
- [x] Port offline-first `IndexedDB` Local Vault + `NonDestructiveSyncMerger` + Supabase client adapter + Phase 1 SQL migration (`20261224000002`)
- [x] Build Home + Growing Tree + Routine Editor, Active Foreground Timer, Drawing Space (vector-state + `ResizeObserver`), and Parents Corner
- [x] Implement Android `RoutineBackupCodec` v3 JSON import/export with RFC 4122 UUID remapping (**#6** ready for review)
- [x] Complete `main` vs. PWA parity audit & P0–P2 remediation (`20261224000004`, 101-icon interop, WCAG artwork contrast, sync/backup/timer/canvas hardening, and Android parity polish)

---

## Recent Checkpoints

- **2026-12-25** — Completed full UI/UX & WCAG 2.1 AA audit remediation (**#7–#21**) via 4 parallel subagents on `phase1/integration`: defined `.action-row`/`.form-stack`/`.stack-md`, fixed `GrowingTreeIllustration` dark-mode halo & overlay contrast (`>= 3.0:1`), added theme-aware `--emoji-tint-*` tokens (`>= 4.5:1`), added `env(safe-area-inset-*)` padding, moved `SketchCanvasModal` discard confirm to pinned footer with `#fffdf7` eraser dot & compact 2-row circular swatches, moved Active Timer `End Early` into `ModalSheet`, compacted Home hero & Active Timer headers so primary controls sit above the fold on `360×800`, restored top-of-Home `ActiveRoutineResumeBanner` for `activeChild`, pinned `TreeGardenProgressSheet` Parents entry in modal footer, added Routine Editor per-step `More options` disclosure & `maxLength={40}`, added Daily Routines `Reorder` mode toggle, decluttered `ParentsCornerScreen` (collapsed `Recent Adjustments`, deduplicated theme/avatar pickers, `alertdialog` confirmations), polished `.drawing-dock` at `200%` zoom & `LiveRoutineEditSheet` completed steps, and finished P2 CSS/a11y polish. Verified `255/255` Vitest (`57/57` domain + `198/198` web), `69/69` Playwright + `axe-core` WCAG 2.1 AA E2E, and production PWA build.
- **2026-12-25** — Fixed dark-mode custom icon square-in-circle regression, upgraded the Drawing Space sketchpad to a matching circular canvas (`AC-P1UX2`), pinned `ModalSheet` headers & Save footers across Routine Editor, New/Edit Drawing, Photo Detail, and Live Routine Edit (`AC-P1UX3`), and ran a fine-tooth-comb UI/UX + WCAG 2.1 AA audit across `web/src/`. Verified `243/243` Vitest (`57/57` domain + `186/186` web), `68/68` Playwright + `axe-core` WCAG 2.1 AA E2E, and production PWA build.
- **2026-12-25** — Restored the authentic **colored-pencil sketchbook aesthetic**, **high-resolution POC tree illustrations**, and **automatic Service Worker update refresh** in the Phase 1 PWA on `phase1/integration`: converted all 6 Android POC watercolor/colored-pencil tree artworks (Sprout, Sapling, Blooming × regular & Christmas) to optimized WebP assets (`12–154 KB` each) and bundled offline **Fredoka** + **Nunito** fonts (`workbox.globPatterns` updated to precache `webp` and `ttf`). Upgraded `GrowingTreeIllustration` with a double-pass hand-sketched pencil frame, twinkling canopy stars, and stage-specific flair; added `SketchbookBackdrop` (cold-press paper grain, pastel corner washes, margin doodles, and reduced-motion-safe Christmas snowfall); applied diagonal wax-pencil shading, organic cardstock borders/shadows, routine-theme top accent stripes, and chunky colored-pencil countdown bars across all 4 WCAG themes; and added `swUpdater` (startup/`visibilitychange`/`online` update checks + one-shot `controllerchange` reload deferred while Active Timer is open). Verified `239/239` Vitest (`57/57` domain + `182/182` web), `66/66` Playwright + `axe-core` WCAG 2.1 AA E2E, and `/` + `/Rootines/` subpath PWA builds.
- **2026-12-25** — Completed `main` vs. PWA parity audit & Waves 1–3 (P0–P2) remediation on `phase1/integration`: closed all P0 security/sync/backup/drag-reorder/multi-child defects (`00406a9`, `6d9275b`), P1 WCAG artwork contrast/101-icon + emoji interop/timer & canvas bugs/SQL RPC & trigger hardening (`20261224000004`, `e4e0d8a`, `9d38929`), and P2 UX/a11y/audio/store defects + Android parity features (`f570552`, `12724d0`: header 1-tap dark toggle, modal Tab focus trap, wake-lock retry, `lullaby`/`warning30s`/`celebrationLate`/`sleighBellPreview` cues + overlap stop, timer minimize/mute/Previous Step/remote-update badge/overtime summary, routine duplication, 8 pencil colors, 9999 star cap, Tree Garden per-routine breakdown). Verified `57/57` `@rootines/domain` + `176/176` `@rootines/web` Vitest (`233/233`), `65/65` Playwright + `axe-core` WCAG 2.1 AA E2E, `23/23` PostgreSQL 16 invariants, and `/Rootines/` subpath PWA build.
- **2026-12-24** — Hardened Phase 1 MVP PWA candidate on `phase1/integration` (`a70ff8e` + follow-up commits): fixed live-session `run_id` watermark resets & ambiguous join codes (`20261224000003`), UUID/household sync normalization, `23505` join-code retries, equal-`sortOrder` child reordering, `deleteChild` assignment cleanup, `oneTime` promotion guard, `LiveRoutineEditSheet` Flex/Skip/Remove, celebration level-up + `Save changes to routine`, Home `Resume`/assigned badges/`beforeinstallprompt` + persisted dismiss, clean duration drafts + `Preview Chime`, in-place `SketchCanvasModal`, split `any`/`maskable` icons, SC 2.5.3 `−1m`/`+1m` labels, and `popstate` `replaceState` rate-limit guard. Verified `51/51` `@rootines/domain` Vitest, `152/152` `@rootines/web` Vitest, `65/65` Playwright + `axe-core` WCAG 2.1 AA E2E (including `LiveRoutineEditSheet`, `RoutineCompleteCelebration`, custom avatar picker, persistent install dismiss), `17/17` PostgreSQL 16 invariants, and `/Rootines/` subpath PWA build.
- **2026-12-24** — Added subpath-aware PWA base path (`VITE_BASE_PATH`) and automated `gh-pages` deployment in `pwa-ci.yml` (dev site at `/Rootines/`, Spike S1 preserved at `/Rootines/spike-s1/`).
- **2026-12-24** — Switched GitHub default branch to `phase1/integration` and completed Phase 1 MVP (`#5`, `#6` ready for review; `main` untouched): `51/51` `@rootines/domain` Vitest, `106/106` `@rootines/web` Vitest, `65/65` Playwright + `axe-core` WCAG 2.1 AA E2E (all 5 screens × 4 themes × `360×800`, `375×812`, `360×800@200%` + 4 end-to-end flows), `15/15` PostgreSQL 16 invariants, and production PWA build (`manifest.webmanifest` + `sw.js`). Fixed 2 SC 2.5.3 label mismatches and `ParentGateModal` open-transition stale-question race.
- **2026-12-24** — Established `phase1/integration` as the Phase 1 migration integration branch, landed verified Phase 1 PWA + Supabase scaffold (17/17 Vitest, 13/13 Playwright + `axe-core` WCAG 2.1 AA, 11/11 PostgreSQL 16 invariants), and codified DDD product-doc format + mandatory unit/regression tests in `AGENTS.md`.
- **2026-12-24** — Configured project tracker (`docs/STATUS.md`, `AGENTS.md` Rule 0, GitHub Milestones `#1–#3`, Issues `#3–#5`, Discussions, mobile Issue Templates).
- **2026-12-24** — Locked `D8` (`do.wiz0floyd.rootines` / `wiz0floyd.do`) on `spike/phase0-pwa-supabase` (`f798917`).
- **2026-12-24** — Verified Spike S1 on **Android Firefox** and **Android Chrome Standalone PWA (`v2`)** (`1c18b2f`, republished `gh-pages` `6bc3bec`).
- **2026-12-24** — Verified **Spike S2 (#3 closed)** — 11/11 Supabase Postgres RLS, monotonic star/watermark trigger, explicit tombstone, and account-deletion invariants passed against live PostgreSQL 16 (`885f057`).
