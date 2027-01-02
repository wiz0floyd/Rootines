---
name: rootines-release
description: >-
  Use when cutting a Rootines web release: writing release notes, tagging
  web-v<semver> on main, and publishing the GitHub release. Not for the frozen
  Android app (AGENTS.md section 5).
---

# Release Rootines web

1. Find the last release and what has merged since:
   ```powershell
   gh release list --limit 5
   git fetch origin main --tags
   git log --oneline "<last-web-tag>..origin/main"
   ```
2. Confirm the newest `pwa-ci.yml` run on `main` passed and the live site serves it (version at the bottom of Parents Corner).
3. Confirm Cloud has every migration the release needs (`rootines-ship-cloud`).
4. Draft notes for families: **Fixed** / **New**, **Good to know** (behavior and limits families need; no test notes, because the user's OK means it was tested on real devices), and **For developers** (PRs, migrations).
5. Show the version number and notes to the user and wait for approval.
6. Publish (this creates the tag):
   ```powershell
   gh release create web-v<semver> --target <main-commit-sha> --title "Rootines Web v<semver>" --notes-file <notes-file-outside-repo>
   ```
7. Open the returned URL and check the tag and title.
8. Wait for the `web-release.yml` run and the `pwa-ci.yml` run it starts on `main`, then check that Parents Corner on the live site shows the new version (`docs/features/app-version.md`).
