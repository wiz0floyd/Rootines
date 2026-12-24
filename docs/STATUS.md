# Rootines Project Status

> **Session entrypoint:** Read this file first at the start of every session. Keep it compact (`<= 100` lines); detailed backlog, bug reports, and feature drafts live in [GitHub Issues](https://github.com/wiz0floyd/Rootines/issues), [Milestones](https://github.com/wiz0floyd/Rootines/milestones), and [Discussions](https://github.com/wiz0floyd/Rootines/discussions).

- **Current Phase:** `Phase 0: Cross-Platform Readiness` ([Milestone #1](https://github.com/wiz0floyd/Rootines/milestone/1))
- **Android App on `main`:** Treated as a **validated POC** proving a 4-year-old uses Rootines to stay on task (frozen as behavioral reference; do not invest in dual-codebase Android-only rewrites).
- **Active Branches:**
  - `main` — Android POC + living specs (`docs/features/`) + project tracker (`docs/STATUS.md`)
  - `spike/phase0-pwa-supabase` — Phase 0 spikes (`spikes/phase0-safari-pwa/`, `spikes/phase0-supabase-schema/`)
  - `gh-pages` — Live HTTPS deployment of Spike S1: https://wiz0floyd.github.io/Rootines/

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

### Waiting on Human
- [ ] **#4** — Run Spike S1 (https://wiz0floyd.github.io/Rootines/) on physical **iPhone / iPad Safari** (after **Share → Add to Home Screen**) and comment with the Card 6 JSON report. *(Final gate to close Phase 0.)*

### Up Next (Queued)
- [ ] **#5** — Phase 1 Kickoff (`Milestone #2`): Spec & scaffold clean PWA + Supabase monorepo (`do.wiz0floyd.rootines`) once `#4` passes.

---

## Recent Checkpoints

- **2026-12-24** — Configured project tracker (`docs/STATUS.md`, `AGENTS.md` Rule 0, GitHub Milestones `#1–#3`, Issues `#3–#5`, Discussions, mobile Issue Templates).
- **2026-12-24** — Locked `D8` (`do.wiz0floyd.rootines` / `wiz0floyd.do`) on `spike/phase0-pwa-supabase` (`f798917`).
- **2026-12-24** — Verified Spike S1 on **Android Firefox** and **Android Chrome Standalone PWA (`v2`)** after catching & fixing initial-layout Canvas backing-size bug via `ResizeObserver` + normalized vector redraw (`1c18b2f`, republished `gh-pages` `6bc3bec`).
- **2026-12-24** — Verified **Spike S2 (#3 closed)** — 11/11 Supabase Postgres RLS, monotonic star/watermark trigger, explicit tombstone, and account-deletion invariants passed against live PostgreSQL 16 (`885f057`).
