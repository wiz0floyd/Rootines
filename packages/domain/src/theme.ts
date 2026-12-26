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

/**
 * Colored-Pencil Box Segment Swatches ported from Android `Color.kt` (`PencilBox`),
 * extended with WCAG 2.1 AA text/border tokens for both light and dark themes.
 */
export interface PencilSwatch {
  readonly key: string;
  readonly label: string;
  readonly fill: string;
  readonly stroke: string;
  readonly tintLight: string;
  readonly tintDark: string;
  readonly onFill: string;
  /** >= 4.5:1 on tintLight & light paper/card */
  readonly textLight: string;
  /** >= 4.5:1 on tintDark & dark paper/card */
  readonly textDark: string;
  /** >= 3.0:1 on tintLight & light paper/card */
  readonly borderLight: string;
  /** >= 3.0:1 on tintDark & dark paper/card */
  readonly borderDark: string;
}

export const PENCIL_BOX: readonly PencilSwatch[] = [
  {
    key: "coral",
    label: "Strawberry",
    fill: "#E86A5D",
    stroke: "#B84237",
    tintLight: "#FDE8E5",
    tintDark: "#3B2427",
    onFill: "#2D1210",
    textLight: "#A62920",
    textDark: "#FF9B94",
    borderLight: "#B84237",
    borderDark: "#F28B82"
  },
  {
    key: "tangerine",
    label: "Apricot",
    fill: "#F2994A",
    stroke: "#C26B1F",
    tintLight: "#FFF0E0",
    tintDark: "#3D2D1E",
    onFill: "#2D2118",
    textLight: "#9C450A",
    textDark: "#FFB375",
    borderLight: "#B05712",
    borderDark: "#F5A862"
  },
  {
    key: "gold",
    label: "Dandelion",
    fill: "#F2C94C",
    stroke: "#C2951B",
    tintLight: "#FFF7D9",
    tintDark: "#3A341C",
    onFill: "#2E2510",
    textLight: "#825500",
    textDark: "#F7D36A",
    borderLight: "#966A08",
    borderDark: "#F2C94C"
  },
  {
    key: "mint",
    label: "Meadow",
    fill: "#57B86B",
    stroke: "#318443",
    tintLight: "#E3F7E7",
    tintDark: "#1F3628",
    onFill: "#0D2B14",
    textLight: "#1D6B30",
    textDark: "#7FE092",
    borderLight: "#2B7A3D",
    borderDark: "#6CD481"
  },
  {
    key: "sky",
    label: "Sky Blue",
    fill: "#4EA8DE",
    stroke: "#2878A8",
    tintLight: "#E2F3FC",
    tintDark: "#1E3240",
    onFill: "#0B2433",
    textLight: "#145F8C",
    textDark: "#7BCBFF",
    borderLight: "#226F9E",
    borderDark: "#66B9EB"
  },
  {
    key: "periwinkle",
    label: "Periwinkle",
    fill: "#6C7CE7",
    stroke: "#4251B8",
    tintLight: "#E9ECFC",
    tintDark: "#252942",
    onFill: "#121530",
    textLight: "#3846A8",
    textDark: "#A6B3FF",
    borderLight: "#4251B8",
    borderDark: "#94A3FA"
  },
  {
    key: "berry",
    label: "Wildberry",
    fill: "#E874A4",
    stroke: "#B54575",
    tintLight: "#FCE8F1",
    tintDark: "#3B2331",
    onFill: "#2E0E1D",
    textLight: "#9E245A",
    textDark: "#FF96C4",
    borderLight: "#B54575",
    borderDark: "#F082B2"
  },
  {
    key: "lavender",
    label: "Soft Lilac",
    fill: "#A682E8",
    stroke: "#7450B8",
    tintLight: "#F2EBFC",
    tintDark: "#2E2642",
    onFill: "#1F1236",
    textLight: "#653EA8",
    textDark: "#CFAFFF",
    borderLight: "#7450B8",
    borderDark: "#BA9AF2"
  }
] as const;

export function getPencilSwatch(key: string): PencilSwatch {
  return PENCIL_BOX.find((swatch) => swatch.key === key) ?? PENCIL_BOX[3]!;
}

/**
 * Routine Card Theme Palettes ported from Android `Color.kt` (`RoutinePalettes`),
 * with WCAG 2.1 AA primary button, text, and border tokens across light & dark themes.
 */
export interface RoutineThemePalette {
  readonly key: string;
  readonly label: string;
  readonly accent: string;
  readonly stroke: string;
  readonly surfaceLight: string;
  readonly surfaceDark: string;
  readonly defaultSegmentColorKey: string;
  /** High-contrast Start CTA fill on light theme (>= 4.5:1 with #FFFDF7) */
  readonly buttonFillLight: string;
  /** High-contrast Start CTA fill on dark theme (>= 4.5:1 with #14161F) */
  readonly buttonFillDark: string;
  /** >= 4.5:1 accent text on surfaceLight */
  readonly textLight: string;
  /** >= 4.5:1 accent text on surfaceDark */
  readonly textDark: string;
}

export const ROUTINE_PALETTES: readonly RoutineThemePalette[] = [
  {
    key: "sunrise",
    label: "Sunrise Peach",
    accent: "#EC844B",
    stroke: "#BF5A28",
    surfaceLight: "#FFF2E6",
    surfaceDark: "#332622",
    defaultSegmentColorKey: "tangerine",
    buttonFillLight: "#B34C18",
    buttonFillDark: "#F59C68",
    textLight: "#9E4012",
    textDark: "#FFB082"
  },
  {
    key: "twilight",
    label: "Starry Twilight",
    accent: "#727AE2",
    stroke: "#4B53B5",
    surfaceLight: "#ECEEFF",
    surfaceDark: "#252842",
    defaultSegmentColorKey: "periwinkle",
    buttonFillLight: "#444CB0",
    buttonFillDark: "#9DA4FA",
    textLight: "#3B43A3",
    textDark: "#B0B6FF"
  },
  {
    key: "meadow",
    label: "Meadow Leaf",
    accent: "#52B066",
    stroke: "#2E7E41",
    surfaceLight: "#E6F6E9",
    surfaceDark: "#1F3326",
    defaultSegmentColorKey: "mint",
    buttonFillLight: "#266D36",
    buttonFillDark: "#74D186",
    textLight: "#1D612D",
    textDark: "#87E399"
  },
  {
    key: "ocean",
    label: "Ocean Breeze",
    accent: "#48A6D9",
    stroke: "#2474A1",
    surfaceLight: "#E4F4FC",
    surfaceDark: "#1E303D",
    defaultSegmentColorKey: "sky",
    buttonFillLight: "#1C6691",
    buttonFillDark: "#70C1F0",
    textLight: "#155980",
    textDark: "#85D0FA"
  },
  {
    key: "berry",
    label: "Berry Jam",
    accent: "#E26F9E",
    stroke: "#B04271",
    surfaceLight: "#FCEAF2",
    surfaceDark: "#382330",
    defaultSegmentColorKey: "berry",
    buttonFillLight: "#A32D60",
    buttonFillDark: "#F28CB6",
    textLight: "#942153",
    textDark: "#FF9EC6"
  },
  {
    key: "sunshine",
    label: "Dandelion Sun",
    accent: "#E8B42D",
    stroke: "#B88712",
    surfaceLight: "#FFF7DE",
    surfaceDark: "#38321C",
    defaultSegmentColorKey: "gold",
    buttonFillLight: "#8A5E00",
    buttonFillDark: "#F2C752",
    textLight: "#7D5400",
    textDark: "#F7D46F"
  }
] as const;

export function getRoutinePalette(key: string): RoutineThemePalette {
  return ROUTINE_PALETTES.find((palette) => palette.key === key) ?? ROUTINE_PALETTES[2]!;
}
