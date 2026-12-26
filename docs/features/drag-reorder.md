# Drag-to-Reorder Stability (Home, Live Edit & Routine Editor)

Smooth, predictable drag-and-drop reordering for Daily Routines on the Home screen, steps inside the Live Routine Edit sheet (mid-run), and steps in the Routine Editor.

---

## User Stories

- **As a parent**, I want to drag a Daily Routine card on the Home screen—even after scrolling past the hero tree or with One-Time Adventures below—so that the card stays pinned under my finger without jumping, disappearing, or getting stuck.
- **As a parent editing an active routine**, I want to drag steps up or down inside the Live Routine Edit bottom sheet—even when completed, current, and upcoming steps have different heights or when dragging the top step—so that the step moves smoothly without pulling down the bottom sheet or jumping off-screen.
- **As a parent using accessibility or large text**, I want drag handles to meet WCAG 2.1 AA touch target (`>= 48dp × 48dp`) and non-text contrast (`>= 3.0:1`) guidelines across all four themes without breaking normal scrolling or buttons.

---

## Behavior Guide

1. **Viewport-Locked Visual Tracking**: While held, the dragged card tracks the pointer in `LazyColumn` viewport coordinates (`translationY = draggedVisualTop - currentItem.offset`). Swapping with shorter or taller neighbors and scrolling the list never cause a coordinate jump.
2. **Container-Owned Gesture Lifecycle**: The drag gesture is owned by the `LazyColumn` container (`PointerEventPass.Initial` hit-tested against registered drag handles) rather than inside recyclable item composables. This prevents `LazyColumn` scroll, `ModalBottomSheet` swipe-to-dismiss, card scaling, or item recycling from hijacking or cancelling the drag mid-flight, and guarantees cleanup via `finally` so a card can never get stuck in a dragging state.
3. **First-Item Anchor Preservation**: When a swap involves `LazyListState.firstVisibleItemIndex`, the list preserves its current `(firstVisibleItemIndex, firstVisibleItemScrollOffset)` via `requestScrollToItem` so `LazyColumn` does not scroll the viewport to chase the moved item.
4. **Swap-In-Flight Lock & Hysteresis**: Only one swap can be in flight until both the item key list and `LazyColumn` layout reflect the new slot (with a short safety timeout), and directional midpoint hysteresis (`0.48` upward / `0.52` downward) prevents oscillation between unequal-height cards.
5. **Bounded, Keep-Alive Auto-Scroll**: Holding a card near the top or bottom viewport edge auto-scrolls smoothly (frame-delta scaled) **only** when more draggable items remain in that direction—never scrolling past the draggable section into fixed headers or One-Time Routines—and clamps each scroll step so the dragged item's layout slot stays mounted in `LazyColumn`.
6. **Consistent Optimistic Reorder Persistence**: Rapid consecutive routine swaps on Home apply on top of the latest pending order rather than a stale `StateFlow` snapshot, and committing the final order persists the latest sequence without clobbering a subsequent drag.
7. **Direct Top-Right Drag Grip on Home (No Mode Toggle Clutter)**: In the PWA, Daily Routine cards render a compact, borderless `48px × 48px` 6-dot drag grip in the top-right corner whenever 2+ Daily Routines exist—ready for immediate drag-and-drop without an extra `"Reorder"` mode button in the section header.
8. **Zero-Clutter Keyboard Reordering & Optional Accessibility Move Buttons**: Focusing any drag grip and pressing `ArrowUp` or `ArrowDown` immediately reorders the item and announces the new position via a polite live region, with zero visual button clutter. For parents or caregivers who prefer explicit single-tap `↑` / `↓` buttons (WCAG 2.5.7 single-pointer alternative), **Parents Corner → Parent Controls** provides an opt-in **Show Move Up / Down Buttons** switch (`showReorderButtons`, default `false`) that reveals `48px × 48px` `↑` / `↓` buttons alongside drag grips across Home, Live Routine Edit, and Routine Editor.

---

## Acceptance Criteria

- **AC-DR1 (Viewport-Locked Position Across Unequal Heights)**: Given a list of variable-height cards (such as Daily Routines or Live Routine Edit rows where completed rows are shorter than upcoming rows), when the user drags a card past a neighbor of different height, then the card's visual top (`currentItem.offset + itemOffsetY`) remains pinned to the pointer with zero jump.
- **AC-DR2 (No First-Visible-Item Anchor Jump)**: Given a list where the user drags the item at `firstVisibleItemIndex` downward past the next item (or drags a lower item into `firstVisibleItemIndex`), when the swap occurs, then `firstVisibleItemIndex` remains anchored and the swapped-in item stays visible at the top instead of scrolling off-screen.
- **AC-DR3 (Swap-In-Flight Lock & No Oscillation)**: Given rapid pointer movement before Compose relayout completes, when `dragBy` is invoked repeatedly after a swap, then no duplicate or reverse-oscillation swap fires until the list keys and layout reflect the in-flight swap.
- **AC-DR4 (Bounded Auto-Scroll & No Disappearing Card)**: Given a `LazyColumn` with fixed headers above and/or non-draggable items below the draggable section, when the user holds the first draggable card at the top edge or the last draggable card at the bottom edge, then auto-scroll velocity is `0f`, the list does not scroll into non-draggable sections, and the dragged card remains mounted and visible.
- **AC-DR5 (Never Stuck on Release or Cancellation)**: Given an active drag on Home, Live Routine Edit, or Routine Editor, when the user releases the pointer or the gesture is cancelled, then `draggingKey` resets to `null`, `autoScrollVelocityPxPerSec` resets to `0f`, and `onDragEnd` commits the order exactly once.
- **AC-DR6 (Live Routine Edit Bottom Sheet & Home Drag-to-Reorder)**: Given `LiveRoutineEditSheetContent` (including inside a `ModalBottomSheet`) or `RoutineHomeScreen` after scrolling, when the user drags a card's drag handle downward or upward past an adjacent item, then the items reorder cleanly without dismissing the sheet or leaving the card stuck or invisible.
- **AC-DR7 (Optimistic Routine Order Consistency)**: Given back-to-back `moveRoutineLocally` calls before async `routinesState` re-emission followed by `commitRoutineOrder`, when the order commits, then the persisted order reflects every swap in sequence.
- **AC-DR8 (WCAG 2.1 AA Drag Handles)**: Given all 4 themes and compact `360dp` screens, when drag handles render on Home, Live Routine Edit, and Routine Editor, then every drag handle is at least `48dp × 48dp` with descriptive `contentDescription` and `>= 3.0:1` icon contrast.
- **AC-DR9 (Home Direct Top-Right Grip & Keyboard Reordering)**: Given 2+ Daily Routines on the PWA Home screen with default settings, when the Home screen renders, then no `"Reorder"` mode toggle button is shown, each Daily Routine card displays a `48px × 48px` top-right drag grip ready for immediate pointer drag or `ArrowUp`/`ArrowDown` keyboard reordering (with polite live-region announcement), and One-Time Adventures remain non-draggable after Daily Routines.
- **AC-DR10 (Opt-In Accessible Move Up/Down Flag)**: Given `ParentSettings.showReorderButtons` defaults to `false`, when viewing Home, Live Routine Edit, or Routine Editor, then explicit `↑` / `↓` buttons are hidden by default (zero button clutter); when toggled `ON` in **Parents Corner → Parent Controls**, `48px × 48px` `Move <item> up` / `Move <item> down` buttons appear alongside drag grips and persist across reloads.
