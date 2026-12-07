# Rootines

**Grow your daily tree, one happy step at a time.**

Rootines is a colored-pencil, storybook-inspired visual routine timer for Android built with Kotlin and Jetpack Compose. Designed for toddlers and parents, it turns morning and bedtime routines into calm, predictable visual steps with gentle musical chimes and a growing tree that blossoms with every on-time completion.

---

## Features

- **Visual Routine Timer**: Large, toddler-friendly countdown display with clear step icons, warm colored-pencil sketchbook styling, pause/resume, `+1 Min` grace time, and back-step controls.
- **Growing Tree Progression**: Completing routines on time grows your family's tree across six illustrated stages—from *Tiny Sprout* and *Happy Sapling* up to *Mighty Starlight Tree*.
- **Smart Flexible Steps (Target Finish Time)**: Optionally enable a target finish deadline (for example, `7:30 PM` bedtime). If a routine runs behind, upcoming flexible steps (such as extra bedtime books) are gently trimmed from the end backward to stay on schedule—and automatically restored if your toddler speeds up and reclaims time.
- **Customizable Routines & Segments**: Comes with starter *Morning Preschool* and *Bedtime Routine* templates. Create, reorder, duplicate, or edit steps with custom durations, colors, Material icons, flexible flags, and per-step sound cues.
- **Gentle On-Device Audio Chimes**: Pure PCM-synthesized marimba and bell cues (*Marimba Chime*, *Star Twinkle*, *Happy Bubbles*, *Sleepy Bell*, *Sunny Fanfare*) with no harsh alarm sounds and instant mute toggle.
- **Daylight & Bedtime Themes**: Switch between warm *Daylight Paper* and *Bedtime Dark Sketchbook* themes at any time.
- **Cloud Sync or On-Device Mode**:
  - **Cloud Sync**: Sign in with Google (via Android Credential Manager + Firebase Auth) to sync routines and tree progress across parents' devices using Cloud Firestore.
  - **On-Device Only**: Skip sign-in to keep everything locally on the device, with manual `.json` backup export and restore.

---

## Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose, Material 3, Edge-to-Edge, custom Fredoka & Nunito typography
- **Architecture**: MVVM with `ViewModel`, Kotlin Coroutines, `StateFlow`, and Navigation Compose
- **Audio**: On-device PCM audio synthesis via Android `AudioTrack` (`ChimeAudioEngine`)
- **Auth & Persistence**:
  - Firebase Authentication + Android Jetpack Credential Manager (Google Sign-In)
  - Cloud Firestore with user-scoped security rules (`firestore.rules`)
  - Local file-backed repository (`LocalRoutineRepository`) & JSON backup codec (`RoutineBackupCodec`)
- **Testing**: JUnit 4, Kotlin Coroutines Test, Robolectric, and Firestore security rules tests (`firestore.test.js`)

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt               # App entry point, auth/local session routing, NavHost
├── audio/
│   └── ChimeAudioEngine.kt       # On-device marimba & bell PCM synthesizer
├── auth/
│   ├── AuthScreen.kt             # Sign-in / On-device onboarding screen
│   └── GoogleAuthHelper.kt       # Credential Manager & Firebase Auth integration
├── data/
│   ├── RoutineModels.kt          # Routine, RoutineSegment, and starter templates
│   ├── RoutineRepository.kt      # Cloud Firestore RoutineStore implementation
│   ├── LocalRoutineRepository.kt # On-device RoutineStore implementation
│   ├── RoutineBackupCodec.kt     # JSON export/import serializer
│   └── FirestoreErrorHandler.kt  # User-friendly Firestore error mapping
├── domain/
│   ├── TreeGrowthEngine.kt       # Tree stage progression & flexible-step trimming logic
│   └── MaterialIconCatalog.kt    # Curated icon catalog for routine steps
├── ui/
│   ├── RoutineHomeScreen.kt      # Routine list, tree progress header, theme & sync actions
│   ├── ActiveTimerScreen.kt      # Active visual routine timer & completion celebration
│   ├── RoutineEditorScreen.kt    # Create/edit routine details and step ordering
│   ├── SegmentEditorSheet.kt     # Step duration, icon, color, flexible & chime editor
│   ├── SyncAndBackupSheet.kt     # Account, cloud sync, and JSON backup/restore sheet
│   └── theme/                    # Color palettes, sketchbook effects, typography, theme
└── viewmodel/
    ├── RoutineListViewModel.kt   # Routine list, tree state, and backup/restore state
    ├── RoutineEditorViewModel.kt # Routine editor state and validation
    └── TimerViewModel.kt         # Live countdown, deadline math, and audio cues
```

---

## Getting Started

### Prerequisites

- Android Studio (latest stable release) with JDK 11+
- Android SDK 36 (`minSdk = 24`, `targetSdk = 36`)
- *(Optional, for Cloud Sync)* A Firebase project with Authentication (Google provider) and Cloud Firestore enabled

### Build & Run

1. Clone this repository and open it in Android Studio.
2. *(Optional for Cloud Sync)* Place your Firebase `google-services.json` in `app/` and configure your Firestore database ID in `app/src/main/res/values/firebase_applet_config.xml`.
3. Build and run the debug variant:
   ```bash
   gradle :app:assembleDebug
   ```
   *(You can use **Continue On-Device Only** on the welcome screen to run without configuring Firebase.)*

### Running Tests

Run unit and Robolectric tests:

```bash
gradle :app:testDebugUnitTest
```

### Development Workflow (TDD)

All feature development follows strict Test-Driven Development:
1. **Clear & Testable AC Gate**: No task may begin until its acceptance criteria are clear, unambiguous, and testable.
2. **Red-First Commit**: A failing test for the acceptance criteria must be written, verified failing, and committed before any feature implementation begins.
3. **Green & Refactor**: Implement the feature until all tests pass, then refactor while keeping the suite green.

See [CONTRIBUTING.md](CONTRIBUTING.md) for full guidelines and templates.

---

## License

This project is licensed under the MIT License. See the [LICENSE](LICENSE) file for details.
