import { describe, expect, it } from "vitest";
import {
  ALL_THEME_KEYS,
  THEME_TOKENS,
  contrastRatio,
  resolveThemeKey
} from "../theme.js";

describe("AC-P1S2: 4-Theme WCAG 2.1 AA Contrast Parity", () => {
  it("computes standard WCAG relative luminance contrast ratios", () => {
    expect(contrastRatio("#000000", "#FFFFFF")).toBeCloseTo(21, 1);
    expect(contrastRatio("#FFFFFF", "#FFFFFF")).toBeCloseTo(1, 2);
  });

  it("maps dark and christmas flags to all four canonical themes", () => {
    expect(resolveThemeKey({ isDark: false, isChristmas: false })).toBe("daylight");
    expect(resolveThemeKey({ isDark: true, isChristmas: false })).toBe("bedtime-dark");
    expect(resolveThemeKey({ isDark: false, isChristmas: true })).toBe("christmas-daylight");
    expect(resolveThemeKey({ isDark: true, isChristmas: true })).toBe("christmas-dark");
    expect(ALL_THEME_KEYS).toEqual([
      "daylight",
      "bedtime-dark",
      "christmas-daylight",
      "christmas-dark"
    ]);
  });

  for (const themeKey of [
    "daylight",
    "bedtime-dark",
    "christmas-daylight",
    "christmas-dark"
  ] as const) {
    it(`meets >= 4.5:1 normal text and >= 3.0:1 UI/icon contrast in ${themeKey}`, () => {
      const t = THEME_TOKENS[themeKey];

      // Normal text (>= 4.5:1)
      expect(contrastRatio(t.ink, t.paper)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.ink, t.card)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.inkMuted, t.paper)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.inkMuted, t.card)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.onPrimaryAction, t.primaryActionFill)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.onSelectedChip, t.selectedChipFill)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.accentText, t.paper)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.accentText, t.card)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(t.destructiveText, t.card)).toBeGreaterThanOrEqual(4.5);

      // Interactive control borders & meaningful icons (>= 3.0:1)
      expect(contrastRatio(t.selectedChipBorder, t.card)).toBeGreaterThanOrEqual(3.0);
      expect(contrastRatio(t.unselectedChipBorder, t.card)).toBeGreaterThanOrEqual(3.0);
      expect(contrastRatio(t.accentIcon, t.card)).toBeGreaterThanOrEqual(3.0);
      expect(contrastRatio(t.cardBorder, t.paper)).toBeGreaterThanOrEqual(3.0);

      // Dedicated Growing Tree bark and golden star artwork tokens (>= 3.0:1 on medallion & card)
      expect(contrastRatio(t.treeBark, t.paperWarm)).toBeGreaterThanOrEqual(3.0);
      expect(contrastRatio(t.treeStar, t.paperWarm)).toBeGreaterThanOrEqual(3.0);
      expect(contrastRatio(t.treeStar, t.card)).toBeGreaterThanOrEqual(3.0);
    });
  }
});
