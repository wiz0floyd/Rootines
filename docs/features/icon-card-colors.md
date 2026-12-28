# Icons in Your Card Colors

**Icons in Your Card Colors** makes every storybook icon match the card it sits on. A green card has a green icon; a purple card has a purple icon.

---

## Overview

Children who can't read yet find their steps by picture and color. Rootines draws its built-in icons as simple one-color shapes, tinted with the color you chose for the routine, step, or child. The shapes are the same ones used in the Rootines Android app, so a child who learned them on one device recognizes them on another.

---

## User Stories

- *As a child, I want my step pictures to look the same on every device, so that I know what to do next.*
- *As a parent, I want icons to follow the card color I picked, so that each routine looks calm and consistent.*
- *As a parent, I want emoji, drawings, and photos I chose for their own colors to stay that way.*

---

## Behavior Guide

- **Storybook icons** are one-color shapes. Steps use the step color, routines use the routine theme color, and children use their profile color.
- **Choosing an icon:** the picker previews icons in the color of the step, routine, or child you are editing.
- **Emoji with a font color** (including emoji set to *Card Color* in an Android backup) appear as one-color shapes in that color.
- **Emoji set to Original** keep their full colors.
- **Drawings and photos** never change.
- Colors adjust in all 4 themes so icons stay easy to see. Every step also shows its name, so color is never the only cue.

---

## Acceptance Criteria

- **AC-ICC1 (Android shapes):** Given any built-in icon key or alias, when it is shown, then it renders as a one-color vector shape with its label as the accessible name, and no color emoji. Unknown keys show the star.
- **AC-ICC2 (Card color):** Given a built-in icon on a routine, step, or child, when shown on Home, the Active Timer, or the Routine Editor, then its color equals that card's accessible border color.
- **AC-ICC3 (Picker color):** Given the icon picker is opened for a step, routine, or child, then storybook icons preview in that item's color.
- **AC-ICC4 (Tinted emoji):** Given an emoji with a font color, when shown, then it renders as a one-color shape in that color; *Card Color* follows the card.
- **AC-ICC5 (Unchanged artwork):** Given an Original emoji, a drawing, or a photo, when shown, then its own colors are kept.
- **AC-ICC6 (Contrast):** Given each of the 4 themes, when active icons are shown on Home, the Active Timer, the Routine Editor, and the picker at `360x800`, then icon contrast is `>= 3.0:1` with zero `axe-core` violations, including at `200%` text.
