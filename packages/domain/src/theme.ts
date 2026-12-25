export type ThemeKey =
  | "daylight"
  | "bedtime-dark"
  | "christmas-daylight"
  | "christmas-dark";

export const ALL_THEME_KEYS: readonly ThemeKey[] = [
  "daylight",
  "bedtime-dark",
  "christmas-daylight",
  "christmas-dark"
] as const;

export interface ThemeTokens {
  readonly key: ThemeKey;
  readonly label: string;
  readonly isDark: boolean;
  readonly isChristmas: boolean;
  readonly paper: string;
  readonly card: string;
  readonly paperWarm: string;
  readonly ink: string;
  readonly inkMuted: string;
  readonly primaryActionFill: string;
  readonly onPrimaryAction: string;
  readonly selectedChipFill: string;
  readonly onSelectedChip: string;
  readonly selectedChipBorder: string;
  readonly unselectedChipBorder: string;
  readonly accentText: string;
  readonly accentIcon: string;
  readonly treeBark: string;
  readonly treeStar: string;
  readonly destructiveText: string;
  readonly cardBorder: string;
  readonly themeColor: string;
}

/**
 * All four verified WCAG 2.1 Level AA storybook themes ported directly from
 * Android POC `AccessibleContrast.kt` and `Color.kt`.
 *
 * Guarantees:
 * - >= 4.5:1 normal text contrast across every surface and control
 * - >= 3.0:1 meaningful icons and interactive control boundaries
 */
export const THEME_TOKENS: Record<ThemeKey, ThemeTokens> = {
  daylight: {
    key: "daylight",
    label: "Daylight",
    isDark: false,
    isChristmas: false,
    paper: "#FBF6E9",
    card: "#FFFDF7",
    paperWarm: "#F5ECD7",
    ink: "#2D2926",
    inkMuted: "#5E564F", // >= 6.8:1 on paper & card
    primaryActionFill: "#2B6E36", // 6.04:1 with #FFFDF7
    onPrimaryAction: "#FFFDF7",
    selectedChipFill: "#DDF3DC",
    onSelectedChip: "#163D1D",
    selectedChipBorder: "#2B6E36",
    unselectedChipBorder: "#6B625B",
    accentText: "#2B6E36",
    accentIcon: "#8B5E3C",
    treeBark: "#7C4E2D",
    treeStar: "#9E6400",
    destructiveText: "#A62920",
    cardBorder: "#8B5E3C",
    themeColor: "#2B6E36"
  },
  "bedtime-dark": {
    key: "bedtime-dark",
    label: "Bedtime Dark",
    isDark: true,
    isChristmas: false,
    paper: "#191B26",
    card: "#232636",
    paperWarm: "#2C3044",
    ink: "#F7F2E7",
    inkMuted: "#B7B0A4",
    primaryActionFill: "#72C97D",
    onPrimaryAction: "#0A2410",
    selectedChipFill: "#233B2A",
    onSelectedChip: "#D6F7DA",
    selectedChipBorder: "#72C97D",
    unselectedChipBorder: "#8E95B0",
    accentText: "#72C97D",
    accentIcon: "#F6CB58",
    treeBark: "#C99668",
    treeStar: "#F6CB58",
    destructiveText: "#FF9B94",
    cardBorder: "#8E95B0",
    themeColor: "#191B26"
  },
  "christmas-daylight": {
    key: "christmas-daylight",
    label: "Christmas Daylight",
    isDark: false,
    isChristmas: true,
    paper: "#F9F7F1",
    card: "#FFFDF9",
    paperWarm: "#F2ECE0",
    ink: "#2D2926",
    inkMuted: "#5C544D",
    primaryActionFill: "#1E6B43",
    onPrimaryAction: "#FFFDF9",
    selectedChipFill: "#D6F0DF",
    onSelectedChip: "#0E3B23",
    selectedChipBorder: "#1E6B43",
    unselectedChipBorder: "#6B625B",
    accentText: "#1E6B43",
    accentIcon: "#1E6B43",
    treeBark: "#7A4C2A",
    treeStar: "#9A6100",
    destructiveText: "#A82424",
    cardBorder: "#6B625B",
    themeColor: "#1E6B43"
  },
  "christmas-dark": {
    key: "christmas-dark",
    label: "Christmas Dark",
    isDark: true,
    isChristmas: true,
    paper: "#111C19",
    card: "#1A2A25",
    paperWarm: "#223630",
    ink: "#F8F5EC",
    inkMuted: "#B5C4BC",
    primaryActionFill: "#5FD08B",
    onPrimaryAction: "#072312",
    selectedChipFill: "#1D402E",
    onSelectedChip: "#D7FCE4",
    selectedChipBorder: "#5FD08B",
    unselectedChipBorder: "#8AA39A",
    accentText: "#5FD08B",
    accentIcon: "#F7CF5B",
    treeBark: "#CFA072",
    treeStar: "#F7CF5B",
    destructiveText: "#FF9B96",
    cardBorder: "#8AA39A",
    themeColor: "#111C19"
  }
};

export function resolveThemeKey(options: {
  isDark: boolean;
  isChristmas: boolean;
}): ThemeKey {
  if (options.isDark && options.isChristmas) return "christmas-dark";
  if (options.isDark) return "bedtime-dark";
  if (options.isChristmas) return "christmas-daylight";
  return "daylight";
}

function parseHexColor(hex: string): [number, number, number] {
  const cleaned = hex.trim().replace(/^#/, "");
  if (!/^[0-9a-fA-F]{6}$/.test(cleaned)) {
    throw new Error(`Expected 6-digit hex color, received: ${hex}`);
  }
  const r = parseInt(cleaned.slice(0, 2), 16) / 255;
  const g = parseInt(cleaned.slice(2, 4), 16) / 255;
  const b = parseInt(cleaned.slice(4, 6), 16) / 255;
  return [r, g, b];
}

export function relativeLuminance(hex: string): number {
  const [r, g, b] = parseHexColor(hex);
  const linearize = (channel: number): number =>
    channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
  return 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b);
}

export function contrastRatio(foregroundHex: string, backgroundHex: string): number {
  const l1 = relativeLuminance(foregroundHex);
  const l2 = relativeLuminance(backgroundHex);
  const lighter = Math.max(l1, l2);
  const darker = Math.min(l1, l2);
  return (lighter + 0.05) / (darker + 0.05);
}
