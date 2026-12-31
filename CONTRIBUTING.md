# Contributing & Development Workflow

All feature development in **Rootines** follows two rules: **clear, testable acceptance criteria** before starting, and **test-driven development** for functional changes, with a failing test before any implementation.

## 1. Definition of ready

A task cannot begin until each acceptance criterion describes observable behavior with an unambiguous pass/fail condition, including the key edge cases. Write them in the feature's spec in `docs/features/`:

```markdown
- **AC-X1**: Given <initial state>, when <action>, then <verifiable result>.
```

## 2. Red, green, refactor

This applies to functional changes: anything that changes behavior. Minor edits (copy tweaks, comments, renames, formatting, small refactors or style cleanups) need no new or failing tests unless they break an existing one.

1. **Red**: write tests for each criterion, run them, and confirm they fail for the expected reason. Commit them (`test(<scope>): ...`).
2. **Green**: write the smallest implementation that passes (`feat(<scope>): ...`).
3. **Refactor**: clean up with the suite still passing.

## 3. Setup and tests

You need Node.js 22+ and the pnpm version in `package.json`.

```powershell
pnpm install
pnpm typecheck
pnpm test
pnpm build
pnpm test:e2e
pnpm test:db
```

`pnpm test:e2e` needs a build first; locally it is required only for UI changes. CI runs it on every code pull request: functional tests must pass to merge, and accessibility audits report separately without blocking. `pnpm test:db` needs Docker or a `DATABASE_URL`, and is required for changes under `supabase/`. Test levels and coverage rules are in [`AGENTS.md`](AGENTS.md) section 3; environment problems are in [`docs/reference/local-dev.md`](docs/reference/local-dev.md).

## 4. Pull requests

Branch from `main` and fill in the pull request template. Merging to `main` deploys the web app; database migrations and Edge Functions are applied by hand ([`AGENTS.md`](AGENTS.md) section 6).

## 5. Android app

`app/` is frozen and kept as a behavioral reference. Its build, emulator, and release instructions are in [`docs/archive/android-development.md`](docs/archive/android-development.md).
