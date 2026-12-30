# Plan: flat paper surfaces in the dark themes

Status: **Approved 2026-12-30: Part A and Part B.** Mock-up reviewed by the user at 360px.

## Problem

In *Bedtime Dark* and *Christmas Dark*, Home looks like a lit screen instead of dark paper. Paper has one even tone plus fine texture. Home has large smooth light-to-dark ramps and almost no visible texture.

## How it was measured

Production build of `3e1c301`, Chromium, `360×800`, default data. "Tone drift" is the difference in perceived lightness (CIE L\*) between the lightest and darkest patch of a surface that should be one sheet, with its contents hidden. Patches average out fine texture (50px on the page, 24px on cards). The prototype is an override stylesheet on a snapshot of the real Home page.

| Surface | Bedtime now | Bedtime proposed | Christmas now | Christmas proposed |
| :--- | ---: | ---: | ---: | ---: |
| Page backdrop | 9.95 | 0.40 | 11.25 | 0.40 |
| Routine card | 20.19 | 1.31 | 20.19 | 1.32 |
| Drawing Space card | 5.77 | 1.39 | 7.26 | 1.39 |
| Tree card | 5.19 | 1.50 | 3.06 | 1.51 |

The first pass, at `375×812` with slightly different patch sizes, measured the routine card at 1.2 in both light themes. The same CSS is therefore about 17 times more visible in the dark themes.

## Findings: paper look

1. **Routine cards have a hard-coded white spotlight (worst offender).** `.home-routine-card` in `web/src/features/home/home.css` paints `radial-gradient(circle at 92% 14%, rgb(255 255 255 / 0.22) ...)`. It is not a theme token, so it nearly vanishes on cream and shines on dark.
2. **The page backdrop is a vertical gradient.** `.sketchbook-backdrop` in `web/src/components/shared.css` runs `--color-paper` → `--color-paper-warm` → `--color-paper`. The two colours are about 3 L\* apart in the light themes and 10 to 11 apart in the dark ones. The backdrop is fixed, so the bright band stays still while cards scroll over it. This affects every screen, not only Home.
3. **The corner washes read as glows.** On their own, `--sketch-wash-top` and `--sketch-wash-bottom` add 6.3 (Bedtime) and 8.2 (Christmas) L\* of drift. The same tokens tint the tree card and the Drawing Space card. The Christmas tree card uses `--color-holly-wash` instead, which makes a red glow in its corner.
4. **The paper texture is nearly invisible and too regular.** `.sketchbook-paper-grain` is evenly spaced dots and two sets of ruled lines. In the dark themes it looks like a faint net.

## Findings: accessibility

5. **The spotlight can push text below WCAG AA.** Muted text over the brightest part of a routine card is 3.06:1 in Bedtime Dark and 3.63:1 in Christmas Dark (4.5:1 is required). Inside the text column it falls to 3.56:1, and 14% of that column is below 4.5:1. The default routines' short text does not reach that area; longer text can. The prototype's worst case on that card is 5.41:1.
6. **No test catches any of this.** The gloss check (AC-DS1) covers buttons only, and AC-DS7 checks card shadows but not card backgrounds.

## Findings: layout

7. **The star pill always takes its own line on routine cards.** `Morning Preschool` is 167px wide in a 168px row, so the pill wraps. Even the shorter `Bedtime Routine` wraps. Putting the pill beside the step count saves 16px per card.
8. **The header breaks onto two lines at 360px.** It is 100px tall there and 56px at 375px. Tighter gaps below 375px bring it back to one line.

Together 7 and 8 shorten Home by 78px at 360px. There was no horizontal overflow at 100% or 200% text, before or after.

## Proposed change

Both dark themes only, except where noted. Light themes keep their current backdrop and cards.

**Part A: paper**

- Add theme tokens in `tokens.css` for the backdrop's middle colour, the card sheen, the Christmas tree-card wash and the paper texture. Light themes keep today's values. Dark themes use flat paper, no sheen, no washes, and the texture.
- Replace the hard-coded white in `.home-routine-card` with the sheen token.
- Add one seamless 256px cold-press texture tile (WebP, 79 KB, cached offline). Use it on the backdrop, `.home-routine-card`, `.home-tree-hero`, `.home-drawing-card`, `.story-card` and `.install-card`.
- Keep the wobbly borders, diagonal pencil hatching, paper stacks, doodles and snowfall. Buttons stay flat and untextured.
- Do not change any palette colour.

**Part B: layout, all four themes**

- Put the star pill on the same line as the step count, using CSS only.
- Tighten header gaps below 375px. Buttons stay `48×48px`.

This changes `AC-P1UX1`, which asks for "subtle corner washes" in all four themes, and departs from the Android reference, which has the same gradient and washes.

## Acceptance criteria

- **AC-DS9:** Given a dark theme, when any screen is shown, then the backdrop is one flat paper colour plus texture, with no large gradient or corner wash.
- **AC-DS10:** Given a dark theme, when Home is shown, then no card has a radial gradient, and tone drift is at most 2 L\* on the page and on each Home card.
- **AC-DS11:** Given a dark theme, when muted text sits anywhere on a Home card, then its contrast is at least 4.5:1 against the painted pixels.
- **AC-DS12:** Given either light theme, when Home is shown, then backdrop and card backgrounds are unchanged.
- **AC-DS13:** Given a `360px` screen at 100% text, when Home is shown, then the header is one line, and the star pill shares a line with the step count on the default routines.

## Delivery

One Sonnet subagent, one branch, one pull request:

1. Update the specs (`storybook-drawn-style.md`, and `AC-P1UX1` in `pwa-core-experience.md`) and commit them.
2. Write failing Vitest and Playwright tests for AC-DS9 to AC-DS13, and confirm they fail for the right reason.
3. Implement Part A, then Part B.
4. Update `docs/STATUS.md` in the same pull request.

## Verification

1. `tsc --noEmit`, all Vitest suites, the production build, and all Playwright and `axe-core` tests pass. No database change, so the SQL suite is not needed locally.
2. The main session, not the subagent, repeats the tone-drift and contrast measurements on the built app and reviews the diff.
3. The main session compares screenshots of all four themes with the approved mock-up.
4. The user checks a real phone. Automated checks cannot confirm that it feels like paper.
