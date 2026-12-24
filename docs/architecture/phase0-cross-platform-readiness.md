# Phase 0: Cross-Platform Architecture Readiness (PWA + Supabase)

## Locked Phase 0 Decisions

| ID | Decision | Locked Direction |
| :--- | :--- | :--- |
| **D1** | **Client Stack** | **Installable PWA (TypeScript + React/Vite)** — 100% single codebase across iPhone, iPad, Android, and Desktop, with **Capacitor** preserved as an optional future native graduation path. |
| **D2** | **Backend & Sync** | **Supabase** (Managed Cloud to start, local `supabase start` for dev/CI, Docker self-hostable later) — PostgreSQL + RLS + SQL monotonic triggers + atomic RPCs + Realtime + Storage. |
| **D3** | **MVP Notification Scope** | **Foreground-Only MVP** (Screen Wake Lock + Web Audio API marimba chimes while open; defer server-sent Web Push start reminders to v1.1). |
| **D8** | **Production Identity & Domain** | **`do.wiz0floyd.rootines`** reverse-DNS scope & **`wiz0floyd.do`** domain — dedicated PWA origin (`https://rootines.wiz0floyd.do`) for isolated Service Worker / `IndexedDB` scope, product docs & privacy policy on `wiz0floyd.do`, and matching future Capacitor Bundle ID / `applicationId` (`do.wiz0floyd.rootines`). |

## Phase 0 Validation Spikes (Branch: `spike/phase0-pwa-supabase`)

| Spike | Location / Issue | Purpose & Status |
| :--- | :--- | :--- |
| **S1 — iOS Safari PWA Harness** | `spikes/phase0-safari-pwa/` · **#4** · https://wiz0floyd.github.io/Rootines/ | Real-device verification of standalone Home-Screen install, Screen Wake Lock re-acquisition, Web Audio marimba synthesis, offline Service Worker + `IndexedDB` durability, and edge-safe touch canvas / drag-reorder. **Android Firefox & Chrome v2 PASS; iOS Safari pending.** |
| **S2 — Supabase Postgres Sync Proof** | `spikes/phase0-supabase-schema/` · **#3 (Closed)** | Executable PostgreSQL schema, RLS isolation, monotonic `progress_revision` & `watermark_epoch_millis` triggers, explicit delete tombstone guard, atomic household join/delete RPCs, and automated invariant suite. **11/11 PASS on PostgreSQL 16.** |

## Key Operational Risks & Engineering Lessons Tracked Into Phase 1

1. **Chrome Standalone PWA Initial-Layout Canvas Sizing (Caught in S1):** Always drive Drawing Space from normalized (`0..1`) vector stroke state + `ResizeObserver` + lazy sizing on `pointerdown` — never rely on a one-time imperative bitmap buffer.
2. **Supabase Free-Tier 7-Day Pause:** Mitigated offline by the `IndexedDB` Local Vault; plan for scheduled keep-alive or Pro tier when moving beyond personal beta.
3. **Safari 7-Day ITP Eviction (Uninstalled Tabs):** Mitigated by an in-app iOS **"Share → Add to Home Screen"** prompt, `navigator.storage.persist()`, and cloud account sync.
4. **iOS Safari Wake Lock Release & Web Audio Autoplay:** Mitigated by automatic `visibilitychange` Wake Lock re-acquisition and unlocking `AudioContext` on the first user tap.
5. **WCAG 2.1 Level AA Parity:** Enforced in Phase 1 via semantic HTML (`role="switch"`, headings), `>= 48px` touch targets, 4 verified high-contrast themes, and Playwright + `axe-core` CI audits at `360px`/`375px` viewports and `200%` text scaling.
