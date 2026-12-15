---
name: rootines-release
description: >-
  Use when cutting a Rootines release candidate branch, bumping app version,
  creating an annotated v<N>.0 tag, or publishing a GitHub dev build release
  with an attached debug APK.
---

# Rootines Release & Tagging Runbook

## 1. Pre-Flight & Version Bump
1. Check latest tag and current version:
   ```powershell
   git tag --sort=-v:refname | Select-Object -First 5
   ```
2. Bump `versionCode` (+1) and `versionName` (e.g., `"21.0"`) in `app/build.gradle.kts`.
3. Verify `firestore.rules` changes (if any) are deployed to Firebase before shipping to Cloud Sync users.

## 2. Full Verification & APK Build
```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```
Confirm 100% of unit & Robolectric tests pass and `app/build/outputs/apk/debug/app-debug.apk` is freshly built.

## 3. Branch Hygiene, Commit & Tag
- For RC builds, work on `rc/<slug>` and keep `main` untouched at `origin/main` unless explicitly asked to merge.
- Never stage untracked local folders/secrets (`.claude/`, `app/google-services.json`, `graphify-out/`).
```powershell
git add app/build.gradle.kts
git commit -m "chore: bump version to <versionName>"
git push -u origin <current-branch>
git tag -a v<versionName> -m "Rootines v<versionName>"
git push origin v<versionName>
```

## 4. Publish GitHub Release with APK Asset
Copy the built APK into a temporary/scratch folder (outside the repo) named `rootines-v<versionName>-debug.apk` and publish via `gh`:
```powershell
gh release create v<versionName> "<scratch>\rootines-v<versionName>-debug.apk" --title "Rootines v<versionName> (dev build)" --notes "<release notes>"
```
Verify the returned GitHub release URL shows the tag and attached APK asset.
