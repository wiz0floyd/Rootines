---
name: rootines-local-verify
description: >-
  Use when building or testing Rootines locally: before finishing a change, in a
  fresh worktree, or when pnpm, Vitest, Playwright, or the database tests fail
  for environment reasons.
---

# Verify Rootines locally

Read `docs/reference/local-dev.md` first; it covers the pnpm, port, and Docker traps.

1. In a new worktree: `pnpm install --frozen-lockfile`.
2. `pnpm typecheck`
3. `pnpm test`
4. `pnpm build` (Playwright serves `web/dist`, so build first). Then save the local copy of the build: `node .agents/skills/rootines-ddd-wcag/capture-mockup.mjs`.
5. UI changes only: set `E2E_PORT` to a free port, then `pnpm test:e2e`.
6. Changes under `supabase/`: start Docker Desktop, then `pnpm test:db`.

Report each command's result and test counts. Say which steps you skipped and why.
