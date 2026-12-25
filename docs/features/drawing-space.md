# Drawing Space

The **Drawing Space** is a dedicated sketchbook gallery and editing studio for viewing, creating, editing, renaming, duplicating, importing/exporting, and organizing custom drawings and uploaded image icons across your household.

---

## User Stories

- *As a parent or child, I want a dedicated Drawing Space where I can browse all of our saved drawings and uploaded photos, so that I can admire, organize, and manage them outside of editing a specific routine.*
- *As a parent, I want **Upload Photo** clearly labeled and placed right beside **New Drawing** in both the main gallery and empty states, so that I can immediately spot how to add a photo icon without hunting through top-bar icons.*
- *As a parent or child, I want tapping an existing drawing to open it straight in the full-screen sketchbook canvas so I can view it large or edit its strokes and name in a single tap without starting over.*
- *As a parent, I want saving edits in place to automatically update everywhere that drawing is used—or saving as a separate copy—so fixing a drawing refreshes our routines and steps instantly.*

---

## User Guide & Behavior

1. **Opening Drawing Space**: Open **Drawing Space** in 1 tap from the Drawing Space card on the Home screen (or from **Sync & Backup → Custom Icons**). The top bar stays clean and uncluttered with **Back** on the left and **More (`⋮`)** on the right for importing or exporting `.json` icon packs.
2. **Creating a Drawing or Uploading a Photo**:
   - **Paired Bottom Creation Dock**: Whenever your gallery has at least one icon, a bottom sketchbook dock pairs **Upload Photo** (left, secondary button) right next to **New Drawing** (right, primary green button) in the thumb zone—never floating over gallery cards.
   - **First-Time Empty State**: When your Drawing Space is empty, the bottom dock hides (preventing duplicate buttons) and the welcome card presents both **Upload Photo** and **New Drawing** side-by-side.
   - **Empty Photos Filter**: If you have drawings but no uploaded photos yet and select the **Photos (0)** filter, Drawing Space shows *"No photos uploaded yet"* with an inline **Upload Photo** button.
   - **Large-Text Reflow**: At `150%`–`200%` system font scaling on compact `360dp` phones, the paired **Upload Photo** and **New Drawing** buttons automatically stack vertically so labels never clip or overlap.
3. **Browsing, Searching & Filtering**: View all custom icons in an adaptive grid displaying artwork preview, label, type badge (*Edit* for drawings vs. *Photo*), and usage count across routines/steps. Search by name or filter by *All*, *Drawings*, or *Photos*.
4. **1-Tap Viewing & Editing**:
   - Tapping a **vector drawing** opens the full-screen sketchbook canvas directly with its existing strokes and label pre-loaded.
   - **Matching circular warm-paper canvas across all 4 themes:** Both the drawing canvas and saved icon medallions share the exact same circular shape (`border-radius: 50%`) on fixed warm cream paper (`#FFFDF7`) with dark ink (`#2D2926`) and matching `#FFFDF7` eraser strokes (`1.45×` brush width) so every drawing is 1:1 WYSIWYG and stays legible in Daylight, Bedtime Dark, and Christmas themes.
   - **Smooth single-pointer sketching:** Only the active pointer draws (ignoring palm/second-finger touches), interrupted gestures (`pointercancel`) discard the incomplete stroke cleanly, Undo works even on pre-existing saved strokes, and saving warns clearly if an unusually complex drawing exceeds the `16,000`-character payload cap.
   - Tapping **Save** updates the drawing in place (preserving its `id` so every routine and step referencing `sketch_<id>` updates automatically).
   - Tapping **Save as Copy** saves a new drawing with a distinct `id` while leaving the original untouched.
   - Tapping **Close** without making edits exits immediately with no discard confirmation; making edits and tapping Close prompts to discard or keep drawing.
   - A spacious **Canvas Action Row** beneath the canvas provides **Undo**, **Redo**, **Clear** (undoable in 1 tap!), and **Copy** (when editing).
5. **Uploaded Photos & Card Actions**:
   - Tapping an **uploaded photo** opens a detail viewer with large preview, inline Rename, Export JSON, and Delete.
   - Every card has a `More (⋮)` overflow menu with **Rename**, **Duplicate**, **Export JSON**, and **Delete**.
   - Deleting an icon referenced by routines or steps displays a confirmation dialog showing how many places use it.
6. **Inline Edit from Icon Picker**: Inside *My Icons* in the Routine/Step Icon Picker, each vector drawing tile includes a `48dp` **Edit** button to jump straight into the full-screen canvas and update in place.

---

## Acceptance Criteria

- **AC-DS1 (Gallery & Navigation)**: Given saved custom drawings and/or uploaded image icons exist, when the user opens Drawing Space from Home, then all custom icons render in an adaptive grid showing artwork preview, label, type badge (Drawing vs. Photo), and usage count across routines/steps.
- **AC-DS2 (Filter & Search)**: Given both vector drawings and uploaded image icons exist, when the user filters by *Drawings* or *Photos* or enters a search query, then only matching items are shown.
- **AC-DS3 (1-Tap Edit Existing Vector Drawing In Place)**: Given an existing vector drawing with strokes `S1`, when the user taps its card in Drawing Space, the full-screen canvas opens directly pre-populated with `S1` and its existing label; when the user modifies strokes to `S2` and/or edits the label and taps **Save**, then the same `CustomSketchIcon.id` is updated in place (no duplicate created) and all routines/steps referencing `sketch_<id>` render `S2`.
- **AC-DS4 (Save Edited Drawing as Copy)**: Given the user is editing an existing vector drawing in the full-screen canvas, when the user taps **Save as Copy**, then a new `CustomSketchIcon` with a distinct `id` is created while the original drawing remains unchanged.
- **AC-DS5 (Undo, Redo, Recoverable Clear & Unsaved Guard)**: Given the user opens an existing drawing in edit mode:
  - Closing without changes exits immediately with no discard dialog; closing after changing strokes or label shows a discard confirmation dialog.
  - Tapping Undo removes the last stroke and enables Redo; tapping Redo restores that stroke.
  - Tapping Clear empties the canvas and pushes the previous strokes onto Undo so 1 tap on Undo restores the entire cleared drawing.
- **AC-DS6 (Photo Inspection & Quick Overflow Actions)**: Given any item in Drawing Space, tapping a Photo card opens a detail sheet with large preview, inline Rename, Export JSON, and Delete; tapping the card's `More (⋮)` menu on any Drawing or Photo exposes Rename, Duplicate, Export JSON, and Delete. Renaming persists across reloads while keeping the same `id` and `strokesData`.
- **AC-DS7 (Delete with Usage Warning)**: Given a custom icon referenced by at least one routine or step, when the user taps Delete, a confirmation dialog warns how many routines/steps use it; confirming deletes the icon from the store.
- **AC-DS8 (Inline Edit from Icon Picker)**: Given the user opens the Icon Picker's *My Icons* tab while editing a routine or step, when they tap the Edit button on a vector drawing tile, then the full-screen sketchpad opens pre-populated with that drawing and updates it in place on save.
- **AC-DS9 (Paired Creation Actions — Upload Photo & New Drawing)**:
  - Given saved custom icons exist in Drawing Space, **Upload Photo** (labeled secondary button) and **New Drawing** (labeled primary button) render side-by-side in an anchored bottom creation dock (not isolated as an unlabeled TopAppBar icon), both with `>= 48dp` touch height/width and WCAG 2.1 AA contrast across all 4 themes.
  - Given Drawing Space is empty, the bottom dock is hidden (no duplicate CTAs) and the empty-state card displays both labeled **Upload Photo** and **New Drawing** buttons.
  - Given saved drawings exist with zero uploaded photos and the user selects the **Photos** filter, a contextual *"No photos uploaded yet"* empty state renders with an inline **Upload Photo** action.
  - Given a `360dp`-wide viewport at `fontScale = 2.0f`, the paired **Upload Photo** and **New Drawing** buttons stack vertically and remain fully legible, clickable (`>= 48dp`), and unclipped.
