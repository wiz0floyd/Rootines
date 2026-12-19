# Rootines

**Grow your daily tree, one happy step at a time.**

Rootines is a storybook-inspired visual routine timer for Android (Kotlin + Jetpack Compose) with optional Google/Firebase household sync and multi-device live timers.

---

## Quick Start

### Prerequisites
- Android Studio (latest stable) with JDK 11+
- Android SDK 36 (`minSdk = 24`, `targetSdk = 36`)
- *(Optional, for Cloud Sync)* A Firebase project with Google Auth + Cloud Firestore, `app/google-services.json`, and your database ID in `app/src/main/res/values/firebase_applet_config.xml`

### Build & Test
```bash
# Build debug APK (works offline via "Continue On-Device Only" without Firebase config)
./gradlew :app:assembleDebug

# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest
```

---

## Documentation

Full feature guides and specifications live under `docs/` (and will be published to the project docs site):

- [Parents Corner & Flexible Star Awards](docs/features/parents-corner.md)
- [Live Routine Timer Sync & Epoch Watermark](docs/features/live-timer-sync.md)
- [Drag-to-Reorder Stability](docs/features/drag-reorder.md)
- [Scheduled Days & Start-Time Reminders](docs/features/scheduled-reminders-and-days.md)
- [Notification Settings](docs/features/notification-settings.md)
- [Drawing Space & Custom Icons](docs/features/drawing-space.md)
- [Accessibility Standards (WCAG 2.1 AA)](docs/features/accessibility-wcag-aa.md)
- [Contributing & TDD Workflow](CONTRIBUTING.md)

---

## License

MIT — see [LICENSE](LICENSE).
