/** Maximum number of loose paper sheets drawn under a card (keeps long routines tidy). */
export const PAPER_STACK_MAX = 3;

/**
 * Maps a routine's step count to how many paper sheets peek out from under its
 * Home card (AC-DS6): 0–3 steps → 1 sheet, 4–7 → 2 sheets, 8+ → 3 sheets.
 */
export function paperStackDepth(stepCount: number): number {
  if (!Number.isFinite(stepCount) || stepCount < 4) return 1;
  if (stepCount < 8) return 2;
  return PAPER_STACK_MAX;
}
