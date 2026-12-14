# Drawing Space

The **Drawing Space** is a dedicated sketchbook gallery and editing studio for viewing, creating, editing, renaming, duplicating, importing/exporting, and organizing custom drawings and uploaded image icons across your household.

---

## User Stories

- *As a parent or child, I want a dedicated Drawing Space where I can browse all of our saved drawings and uploaded photos, so that I can admire, organize, and manage them outside of editing a specific routine.*
- *As a parent or child, I want tapping an existing drawing to open it straight in the full-screen sketchbook canvas so I can view it large or edit its strokes and name in a single tap without starting over.*
- *As a parent, I want saving edits in place to automatically update everywhere that drawing is used—or saving as a separate copy—so fixing a drawing refreshes our routines and steps instantly.*

---

## Behavior Guide

1. **Access**: Open **Drawing Space** in 1 tap from the Drawing Space bar on the Home screen (or from Sync & Backup → Custom Icons).
2. **Browsing & Filtering**: View all custom icons in an adaptive grid displaying artwork preview, label, type badge (*Drawing* vs. *Photo*), and usage count across routines/steps. Search by name or filter by *All*, *Drawings*, or *Photos*.
3. **1-Tap Viewing & Editing**:
   - Tapping a **vector drawing** opens the full-screen sketchbook canvas directly with its existing strokes and label pre-loaded.
   - Tapping **Save** updates the drawing in place (preserving its `id` so every routine and step referencing `sketch_<id>` updates automatically).
   - Tapping **Save as Copy** saves a new drawing with a distinct `id` while leaving the original untouched.
   - Tapping **Close** without making edits exits immediately with no discard confirmation; making edits and tapping Close prompts to discard or keep drawing.
   - A spacious **Canvas Action Row** beneath the canvas provides **Undo**, **Redo**, **Clear** (undoable in 1 tap!), and **Copy** (when editing).
4. **Uploaded Photos & Card Actions**:
   - Tapping an **uploaded photo** opens a detail viewer with large preview, inline Rename, Export JSON, and Delete.
   - Every card has a `More (⋮)` overflow menu with **Rename**, **Duplicate**, **Export JSON**, and **Delete**.
   - Deleting an icon referenced by routines or steps displays a confirmation dialog showing how many places use it.
5. **Inline Edit from Icon Picker**: Inside *My Icons* in the Routine/Step Icon Picker, each vector drawing tile includes a `48dp` **Edit** button to jump straight into the full-screen canvas and update in place.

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
