# Rootines

**Grow your daily tree, one happy step at a time.**

Rootines is a storybook-inspired visual routine timer for families — growing from a validated Android POC (`app/`) into a cross-platform installable **PWA + Supabase** app (`do.wiz0floyd.rootines` / `https://rootines.wiz0floyd.do`) with offline-first storage and non-destructive multi-device sync.

---

## Quick Start

### Cross-Platform PWA + Supabase (`packages/domain`, `web/`, `supabase/`)
- Active default branch: **`main`** (Phase 1 MVP cut over to `main`, deployed to `https://rootines.wiz0floyd.do`).
- Node.js 22+ & `pnpm` 12 (exact version in `packageManager`)
- Docker (for PostgreSQL 17 SQL invariant tests and local `supabase start`)

```bash
pnpm install
pnpm dev            # Start local Vite PWA dev server
pnpm typecheck      # Strict TypeScript check across workspace
pnpm test           # Vitest unit & component tests (including 4-theme WCAG contrast)
pnpm build          # Production PWA bundle + Workbox offline Service Worker
pnpm test:e2e       # Playwright + axe-core WCAG 2.1 AA audits (360px/375px + 200% font scale)
pnpm --filter @rootines/web test:e2e:cloud  # Two browsers against a local Supabase stack (see web/playwright.cloud.config.ts)
pnpm test:db        # PostgreSQL 17 RLS, monotonic trigger, and tombstone invariant suite
```

### Android POC Reference (`app/`, frozen on `main`)
- Android Studio with JDK 21 and Android SDK 36 (`minSdk = 24`, `targetSdk = 36`)

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

---

## Documentation

Living feature specifications are written in user-facing product-documentation format under `docs/`:

- [Phase 1 Core Family Experience (PWA)](docs/features/pwa-core-experience.md) — Home & 6-stage Growing Tree, Active Foreground Timer, Drawing Space studio, Parents Corner, and 4-theme WCAG 2.1 AA standards.
- [Phase 1 Offline Storage, Cloud Sync & Android v3 Backup](docs/features/pwa-offline-sync-and-backup.md) — IndexedDB Local Vault, non-destructive Supabase sync, social sign-in (Google, Apple, Facebook) & email auth, live timer clock calibration, household tools, and Android v3 JSON backup import/export (Issue #6).
- [Phase 1 PWA & Supabase Scaffold](docs/features/pwa-phase1-scaffold.md)
- [Phase 0 Cross-Platform Architecture](docs/architecture/phase0-cross-platform-readiness.md)
- [Parents Corner & Flexible Star Awards](docs/features/parents-corner.md)
- [Tree Incentive Goals & Grove Restart](docs/features/tree-incentive-and-grove.md) — parent-configurable tree rewards & star targets, toddler-safe Claim & Plant New Tree flow, synced Grove trophy log, and prominent Active Timer step medallions.
- [Stars That Always Agree (Run Log & Star Ledger)](docs/features/run-log.md) — every star counts once on every family phone, even after offline use; clashes are shown to a parent instead of being silently merged.
- [Routine Preview](docs/features/routine-preview.md) — queue up a routine and let a child press Start.
- [Live Routine Timer Sync & Epoch Watermark](docs/features/live-timer-sync.md)
- [Drag-to-Reorder Stability](docs/features/drag-reorder.md)
- [Scheduled Days & Start-Time Reminders](docs/features/scheduled-reminders-and-days.md)
- [Server-Side Start-Time Reminders (Web Push)](docs/features/server-side-reminders.md) — background Web Push start-time alerts via Supabase `pg_cron` + Edge Functions, per-device opt-in, active-session suppression, and 1-tap launch.
- [Alerts When a Family Member Starts a Routine](docs/features/routine-start-alerts.md) — opt-in, per-device notification when another household member starts a routine; tapping opens the live timer.
- [Running Routine Notifications](docs/features/running-routine-notification.md) — opt-in, per-device current-step notification after leaving the app, following a routine from another device, and one overtime alert per step.
- [Media Player for the Running Step](docs/features/media-player-timer.md) — opt-in lock screen media tile for the running step, with Play/Pause, Next, and chimes while the screen is off.
- [Notification Settings](docs/features/notification-settings.md)
- [Drawing Space & Custom Icons](docs/features/drawing-space.md)
- [Accessibility Standards (WCAG 2.1 AA)](docs/features/accessibility-wcag-aa.md)
- [Storybook Drawn Style: Crayon Buttons & Paper-Stack Cards](docs/features/storybook-drawn-style.md) — flat hand-drawn crayon buttons with a playful tap wiggle (Reduce Motion safe) and paper-stack cards whose stack depth reflects routine length.
- [Icons in Your Card Colors](docs/features/icon-card-colors.md) — built-in icons use the same one-color shapes as Android, tinted with the step, routine, or child color.
- [App Version](docs/features/app-version.md) — the version in Parents Corner matches the published web release, with a build code between releases.
- [Contributing & TDD Workflow](CONTRIBUTING.md)

---

## License

MIT — see [LICENSE](LICENSE).
