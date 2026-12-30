# App Version

**App Version** tells you which Rootines you are running, so you can check that every family phone is up to date.

---

## Overview

Rootines updates itself. The version at the bottom of Parents Corner always matches the newest [Rootines Web release](https://github.com/wiz0floyd/Rootines/releases). Improvements also reach your phones between releases. Those versions add a short build code, so two phones show the same text only when they run the same app.

---

## User Stories

- *As a parent, I want the version in the app to match the published release, so that I know which release notes apply to me.*
- *As a caregiver, I want to compare versions on two phones, so that I can tell when one of them still needs to update.*

---

## Behavior Guide

Open **Parents Corner** and scroll to the bottom.

| You see | It means |
|---|---|
| `Rootines version 1.2.0` | You have exactly release 1.2.0. |
| `Rootines version 1.2.0 (abc1234)` | You have release 1.2.0 plus later improvements. `abc1234` is the build code. |

- **When a release is published**, the app is rebuilt and the new number appears within a few minutes. Close and reopen the app to pick it up.
- **If newer improvements landed before the release was published**, the build code stays, because the app holds more than the release.
- **Test builds** made without release information show `dev` and a build code. They are never published.

---

## Acceptance Criteria

- **AC-VER1 (Release):** Given a build of the commit tagged `web-v1.2.0`, when Parents Corner is shown, then the version is `1.2.0`.
- **AC-VER2 (Between releases):** Given a build of a commit after `web-v1.2.0`, when Parents Corner is shown, then the version is `1.2.0 (<7-character commit>)`.
- **AC-VER3 (Web releases only):** Given an Android tag such as `v25.0` is newer than the last web tag, when the app is built, then the Android tag is ignored.
- **AC-VER4 (No release information):** Given a checkout without web release tags, when the app is built, then the version is `dev (<commit>)`; the deploy stops instead of publishing it.
- **AC-VER5 (Release refreshes the app):** Given a `web-v*` release is published, then the current `main` is verified and deployed again without a manual step.
