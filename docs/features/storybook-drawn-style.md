# Storybook Drawn Style: Crayon Buttons & Paper-Stack Cards

## Overview

Rootines looks like a child's sketchbook: the trees are watercolour and coloured pencil, and every page sits on cold-press paper. Buttons and cards are part of that picture too. They look **drawn**, not raised or glossy:

- **Buttons are flat crayon shapes.** Each one has a solid fill and a thick, lopsided, hand-drawn outline. There are no drop shadows, glossy highlights, or shine.
- **Every tap gets a big, playful wiggle.** When a child (or a grown-up) taps a button, it squishes, wiggles, and settles back. This makes it obvious that the tap worked.
- **Cards are sheets of paper.** Each card has a wobbly pencil outline, traced once more faintly, with loose sheets of paper peeking out from underneath. There are no technical drop shadows.
- **The number of sheets shows how big a routine is.** A short routine sits on one sheet. A longer one sits on a small stack, and very long routines get a full (but tidy) stack. You can see at a glance which routines are quick and which take a while, and long routines never look cluttered.

## User Stories

- *As a child*, I want buttons to wiggle when I tap them, so that I know my tap worked and it feels fun.
- *As a child*, I want the buttons and cards to look like they were drawn in my sketchbook, so that the app feels like my storybook rather than a grown-up computer program.
- *As a parent*, I want each routine card to show at a glance whether it is short or long, so that I can pick the right routine without opening it.
- *As a child*, I want the dark themes to feel like dark paper too, so that bedtime still looks like my sketchbook and not like a lit screen.
- *As a parent with a small phone*, I want Home to use its space well, so that I see more of my routines without scrolling.
- *As a parent who has turned on Reduce Motion*, I want tap feedback that doesn't move, so that the app stays comfortable to use.

## Behavior Guide

### Buttons and tappable controls

Every button and tappable control in Rootines is drawn flat on the page. This includes the main action buttons (*Start*, *Save*), outline buttons (*Edit*, *Remove*), round icon buttons in the top bar, choice chips, switch rows, colour swatches, and the Parent Gate answer buttons.

- There is **no drop shadow, glossy strip, or round shine**, and nothing sinks or shrinks when pressed.
- Outlines are thick (3px) and clearly lopsided, like a crayon line. Neighbouring buttons in a row are drawn with different wobbles, so they don't look stamped out.
- Selected chips and switches still show a checkmark, a heavier outline, and a coloured-in fill. Colour alone never carries meaning.

### Tap feedback: the crayon wiggle

- When you tap a button, it **squishes, wiggles left and right, and settles** in about half a second. The animation always plays to the end, even on a very quick tap, so children see it.
- Big controls that span the screen (the tree card, the Drawing Space card, switch rows) give a gentler wiggle, so the page doesn't swing around.
- **Reduce Motion:** when the device asks for less motion, buttons don't move at all. Instead, a soft pencil-coloured halo flashes briefly around the tapped button.
- Disabled buttons never wiggle.

### Cards as sheets of paper

- Every card (routine cards, the tree card, the Drawing Space card, step cards, sheets, drawings, the timer panels, and Parents Corner cards) has a **wobbly pencil outline** plus a fainter re-traced line just inside it.
- Instead of a drop shadow, every card has **at least one loose sheet of paper** peeking out from underneath, slightly offset. The sheets are drawn in a paper colour with a pencil edge that matches the current theme (*Daylight*, *Bedtime Dark*, *Christmas Daylight*, *Christmas Dark*).

### Routine card stacks

How many sheets peek out from under a routine card on Home depends on how many steps the routine has. The stack stops at three sheets, so long routines stay tidy:

| Steps in the routine | Sheets underneath |
| :--- | :--- |
| 0–3 steps | 1 sheet |
| 4–7 steps | 2 sheets |
| 8 or more steps | 3 sheets (maximum) |

The stack is decoration only. Screen readers already announce the step count in the card's "N steps · M min" line, so the sheets are hidden from assistive technology.

### Paper in the dark themes

*Bedtime Dark* and *Christmas Dark* are sheets of dark paper with one even tone and a fine cold-press tooth. There are no glowing corners, no bright band across the middle of the page, and no spotlight on a card, so small grey text stays easy to read wherever it sits. The paper texture is saved with the app, so it is there offline. Buttons stay flat and smooth, and the wobbly outlines, pencil hatching, paper stacks, doodles, and Christmas snowfall are unchanged. *Daylight* and *Christmas Daylight* backgrounds look as they did before.

### Compact Home layout

In every theme, a routine card shows its star count on the same line as its step count, under the routine name. On phones narrower than `375px`, the top bar draws its buttons a little closer together so the name and buttons stay on one line.

## Acceptance Criteria

- **AC-DS1:** Given any theme, when Home, Routine Editor, Active Timer, Drawing Space, or Parents Corner is shown, then every visible `.primary-button`, `.secondary-button`, `.danger-button`, `.icon-button`, `.sketch-icon-button`, `.choice-pill`, and `.switch-row` has `box-shadow: none` and no gloss or shine gradient on its background.
- **AC-DS2:** Given any button or tappable control, when it is pressed (`:active`), then it does not translate or scale down to look pushed in.
- **AC-DS3:** Given an enabled button, when the pointer goes down on it (or Enter/Space is pressed on it), then it gets `data-crayon-tap` and plays the `crayon-wiggle` animation (`crayon-wiggle-soft` for controls wider than `200px`), and the attribute is removed once the animation ends.
- **AC-DS4:** Given a disabled button, when the pointer goes down on it, then no wiggle feedback is applied.
- **AC-DS5:** Given `prefers-reduced-motion: reduce`, when a button is tapped, then no wiggle animation runs (`animation-name: none`) and a non-moving halo is shown instead.
- **AC-DS6:** Given a routine with `N` steps, when its Home card renders, then the card exposes `data-paper-stack` equal to `1` for `0–3` steps, `2` for `4–7` steps, and `3` for `>= 8` steps, and its computed `box-shadow` draws exactly that many paper sheets.
- **AC-DS7:** Given any card surface (`.story-card`, `.home-tree-hero`, `.home-drawing-card`, `.home-routine-card`, `.modal-sheet`), when it renders, then its shadow is built only from paper-sheet layers (zero blur) and the pencil re-trace line. No translucent technical drop shadow remains.
- **AC-DS8:** Given all 4 themes at `360×800`, `375×812`, and `360×800` with `200%` text, when every surface is audited, then there are zero `axe-core` WCAG 2.1 AA violations, every interactive target is still `>= 48×48px` with no overlap, and there is no horizontal overflow.
- **AC-DS9:** Given a dark theme, when any screen is shown, then the backdrop is one flat paper colour plus texture, with no large gradient or corner wash.
- **AC-DS10:** Given a dark theme, when Home is shown, then no card has a radial gradient, and tone drift (difference in CIE L\* between the lightest and darkest patch, contents hidden) is at most `2` on the page and on each Home card.
- **AC-DS11:** Given a dark theme, when muted text sits anywhere on a Home card, then its contrast is at least `4.5:1` against the painted pixels.
- **AC-DS12:** Given either light theme, when Home is shown, then backdrop and card backgrounds are unchanged.
- **AC-DS13:** Given a `360px` screen at `100%` text, when Home is shown, then the header is one line, and the star pill shares a line with the step count on the default routines.
