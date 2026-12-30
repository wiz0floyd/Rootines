# Local development notes

Known local-environment traps. Commands for the test suite are in [`AGENTS.md`](../../AGENTS.md) section 3; the steps are in the `rootines-local-verify` skill.

## Node 25 and Vitest

On Node 25, web Vitest fails with `localStorage.clear is not a function`. Set this first:

```powershell
$env:NODE_OPTIONS = "--no-experimental-webstorage"
```

CI runs Node 22 and is not affected.

## pnpm

- The lockfile needs the pnpm version in `package.json` (`packageManager`). pnpm 10 cannot read it.
- If `pnpm` fails with "is not recognized", use `npx --offline -y pnpm@12.21.0` in its place (drop `--offline` on a first download).
- A new git worktree has no `node_modules`: run `pnpm install --frozen-lockfile` in it.
- Playwright's web server calls `pnpm`. If `pnpm` is broken, start the preview yourself from `web/` (`npx vite preview --host 127.0.0.1 --port 4173`) and Playwright reuses it.

## Preview port

If another checkout already previews on port 4173, Playwright tests **that** build without saying so. Use a free port:

```powershell
$env:E2E_PORT = "4199"
```

## Database tests (Docker)

- `bash scripts/run-db-tests.sh` with no `DATABASE_URL` starts a throwaway Postgres container. No local `psql` is needed.
- Docker Desktop must be running. `docker version` can hang while the engine is still starting.
- With a per-user install, `docker` may not be on `PATH`: add `%LOCALAPPDATA%\Programs\DockerDesktop\resources\bin`.

## Local Supabase (two-phone tests in `web/e2e-cloud`)

- `supabase/config.toml` sets `major_version = 16`, which local Supabase images do not offer. Start from a temporary copy set to `17`.
- Read `SUPABASE_URL` and `SUPABASE_ANON_KEY` from `npx supabase status -o env`, then run `pnpm --filter @rootines/web test:e2e:cloud`.
- Never point these tests at the Cloud project.
- On Windows, image pulls from a background session can fail with a "logon session does not exist" credential error. Point `DOCKER_CONFIG` at a folder whose `config.json` is `{"auths":{"https://index.docker.io/v1/":{}}}` and set `DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`.
