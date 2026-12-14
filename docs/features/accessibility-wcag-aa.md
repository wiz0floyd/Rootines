# Accessibility Standards (WCAG 2.1 AA)

Rootines is designed to be calm, legible, and effortlessly operable for parents and children in bright daylight, dim bedtime lighting, large system font sizes, and with Android TalkBack screen readers. All new and updated UI surfaces adhere to **WCAG 2.1 Level AA**.

---

## User Story

- *As a parent or child using Rootines in bright daylight, dim bedtime lighting, large system font sizes, or with TalkBack screen reader, I want every new and updated screen, control, and label to meet WCAG 2.1 AA standards so the app is effortlessly readable and operable by everyone.*

---

## Design & Engineering Standards

### 1. Contrast Ratios (WCAG 1.4.3 & 1.4.11)
- **Normal text** (`< 18sp`, or `< 14sp` bold): minimum contrast ratio **4.5:1** against its background across all four themes (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*).
- **Large text, meaningful icons, and interactive UI boundaries** (chips, buttons, toggle switches, input outlines): minimum contrast ratio **3.0:1**.
- Theme-aware accessible tokens are centralized in `AccessibleContrast.kt` (`AccessibleUiColors.of(colorScheme, sketch)`) and verified automatically by `WcagContrastAuditTest`:
  - Avoid raw dark `PencilBox.*.stroke` colors for dark-mode text (`2.76:1`–`3.10:1` on `SketchCardDark`).
  - Avoid raw pastel `PencilBox.*.fill` with light text or `PencilOutlineLight` (`1.63:1`) for interactive control boundaries.

### 2. Touch Targets (WCAG 2.5.8 & Android Accessibility)
- Every interactive control (TopAppBar actions, Drawing Space cards and overflow menus, Sketchpad controls, Day-of-Week chips, Preset chips, Lead-Time chips, Notification toggle rows, and Icon Picker actions) maintains a minimum hit target of **48dp × 48dp** with no overlap even on compact `360dp`-wide screens.
- Day-of-week chips use `FlowRow` with 3-letter labels (`Sun`–`Sat`) rather than squeezing 7 single-letter circles into a narrow row.

### 3. Screen Reader Semantics (WCAG 1.3.1 & 4.1.2)
- Toggle rows (Notification Settings and Start-Time Reminder) use merged `Modifier.toggleable(..., role = Role.Switch)` on the full row so tapping anywhere toggles the switch and TalkBack announces label, description, and state as one focusable item.
- All icon-only buttons and abbreviated day chips (`Sun`–`Sat`) declare full descriptive `contentDescription` values (e.g., `"Monday"`).
- Section headers declare `Modifier.semantics { heading() }`.

### 4. Non-Color State Indicators (WCAG 1.4.1)
- Selected/enabled states are never communicated by color alone; they pair color with a visible checkmark icon, filled vs. outlined border contrast, bold weight, or explicit status label.

### 5. Text Scaling & Reflow (WCAG 1.4.4 & 1.4.10)
- Text-bearing buttons, chips, and rows use `defaultMinSize(minHeight = ...)` instead of fixed `height(...)` so text scales smoothly up to `200%` (`fontScale = 2.0f`) on `360dp` screens without clipping or overlapping.

---

## Acceptance Criteria

- **AC-A11Y1 (Text & Icon Contrast)**: Given any of the four app themes (Daylight, Bedtime Dark, Christmas Daylight, Christmas Dark), all normal text in new/modified UI components achieves a contrast ratio `>= 4.5:1`, and all large text, meaningful icons, and interactive control boundaries achieve `>= 3.0:1`.
- **AC-A11Y2 (Minimum Touch Targets)**: Given any interactive control added or modified, its clickable bounds are at least `48dp × 48dp` even on compact `360dp`-wide viewports without overlapping siblings.
- **AC-A11Y3 (Screen Reader Semantics & Merged Toggle Rows)**: Given any new/modified toggle row, the full row acts as a single merged `Role.Switch` semantics node announcing title, description, and checked state. Every icon-only button and abbreviated day chip (`Sun`–`Sat`) provides a full descriptive `contentDescription`, and section headers declare `heading()` semantics.
- **AC-A11Y4 (Use of Color)**: Given selectable states (day-of-week chips, lead-time chips, notification toggles, active/muted bell indicator), selection/status is communicated by a non-color visual cue (checkmark icon, shape/border weight, or explicit label) in addition to color.
- **AC-A11Y5 (Text Scaling & Reflow)**: Given a `360dp`-wide viewport with `fontScale = 2.0f`, Drawing Space, Notification Settings, Routine Editor schedule section, and Home screen cards render without horizontal clipping, overlapping text, or off-screen controls.
