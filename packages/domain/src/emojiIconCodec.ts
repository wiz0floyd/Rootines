export interface ParsedEmojiIcon {
  readonly emoji: string;
  readonly fontColorKey: string | null;
}

export interface EmojiStarterOption {
  readonly emoji: string;
  readonly label: string;
}

const PREFIX_NATIVE = "emoji_";
const PREFIX_COLORED = "emojic_";
const COLOR_KEY_ORIGINAL = "original";
const COLOR_KEY_CARD = "card";
const COLOR_KEY_INK = "ink";
const MAX_ICON_KEY_LENGTH = 40;

const ALLOWED_COLOR_KEYS = new Set<string>([
  COLOR_KEY_CARD,
  COLOR_KEY_INK,
  "coral",
  "tangerine",
  "gold",
  "mint",
  "sky",
  "periwinkle",
  "berry",
  "lavender"
]);

const STARTER_EMOJIS: readonly EmojiStarterOption[] = [
  { emoji: "🦕", label: "Dino" },
  { emoji: "🦖", label: "T-Rex" },
  { emoji: "🦄", label: "Unicorn" },
  { emoji: "🐶", label: "Puppy" },
  { emoji: "🐱", label: "Kitty" },
  { emoji: "🐻", label: "Bear" },
  { emoji: "🦋", label: "Butterfly" },
  { emoji: "🐸", label: "Frog" },
  { emoji: "🚀", label: "Rocket" },
  { emoji: "🚂", label: "Train" },
  { emoji: "🚗", label: "Car" },
  { emoji: "🚲", label: "Bike" },
  { emoji: "🛁", label: "Bath" },
  { emoji: "🪥", label: "Brush Teeth" },
  { emoji: "🚽", label: "Potty" },
  { emoji: "🧼", label: "Wash Hands" },
  { emoji: "👕", label: "Clothes" },
  { emoji: "👟", label: "Shoes" },
  { emoji: "🎒", label: "Backpack" },
  { emoji: "🛏️", label: "Bed" },
  { emoji: "📚", label: "Books" },
  { emoji: "🌙", label: "Moon" },
  { emoji: "⭐", label: "Star" },
  { emoji: "🌈", label: "Rainbow" },
  { emoji: "☀️", label: "Sun" },
  { emoji: "🎵", label: "Music" },
  { emoji: "🎨", label: "Art" },
  { emoji: "🧩", label: "Puzzle" },
  { emoji: "⚽", label: "Soccer" },
  { emoji: "🍪", label: "Cookie" },
  { emoji: "🥞", label: "Breakfast" },
  { emoji: "🍎", label: "Apple" },
  { emoji: "🥛", label: "Milk" },
  { emoji: "❤️", label: "Love" },
  { emoji: "✨", label: "Sparkle" },
  { emoji: "🎉", label: "Party" },
  { emoji: "★", label: "Star Symbol" },
  { emoji: "♥", label: "Heart Symbol" },
  { emoji: "♪", label: "Music Note" },
  { emoji: "✿", label: "Flower Symbol" }
];

function extractFirstGrapheme(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  if (typeof Intl !== "undefined" && typeof Intl.Segmenter === "function") {
    const segmenter = new Intl.Segmenter(undefined, { granularity: "grapheme" });
    for (const seg of segmenter.segment(trimmed)) {
      if (seg.segment.trim().length > 0) {
        return seg.segment;
      }
    }
  }
  return Array.from(trimmed)[0] ?? "";
}

/**
 * Encodes and decodes Unicode emoji icon keys matching Android POC `EmojiIconCodec.kt`:
 * - Native full-color emoji: `emoji_<grapheme>`
 * - Tinted emoji/symbol:     `emojic_<colorKey>:<grapheme>`
 */
export const EmojiIconCodec = {
  PREFIX_NATIVE,
  PREFIX_COLORED,
  COLOR_KEY_ORIGINAL,
  COLOR_KEY_CARD,
  COLOR_KEY_INK,
  MAX_ICON_KEY_LENGTH,
  starterEmojis: STARTER_EMOJIS,

  isEmojiIconKey(iconKey: string): boolean {
    const trimmed = iconKey.trim();
    return trimmed.startsWith(PREFIX_NATIVE) || trimmed.startsWith(PREFIX_COLORED);
  },

  parse(iconKey: string): ParsedEmojiIcon | null {
    const trimmed = iconKey.trim();
    if (trimmed.startsWith(PREFIX_COLORED)) {
      const payload = trimmed.slice(PREFIX_COLORED.length);
      const sepIdx = payload.indexOf(":");
      if (sepIdx <= 0 || sepIdx >= payload.length - 1) return null;
      const colorKey = payload.slice(0, sepIdx);
      const glyph = payload.slice(sepIdx + 1).trim();
      if (!glyph) return null;
      const safeColor = ALLOWED_COLOR_KEYS.has(colorKey) ? colorKey : COLOR_KEY_CARD;
      return { emoji: glyph, fontColorKey: safeColor };
    }
    if (trimmed.startsWith(PREFIX_NATIVE)) {
      const glyph = trimmed.slice(PREFIX_NATIVE.length).trim();
      if (!glyph) return null;
      return { emoji: glyph, fontColorKey: null };
    }
    return null;
  },

  encode(rawEmojiInput: string, fontColorKey?: string | null): string | null {
    const grapheme = extractFirstGrapheme(rawEmojiInput);
    if (!grapheme) return null;

    const normalizedColor =
      fontColorKey &&
      fontColorKey.trim().length > 0 &&
      fontColorKey !== COLOR_KEY_ORIGINAL &&
      ALLOWED_COLOR_KEYS.has(fontColorKey)
        ? fontColorKey
        : null;

    const candidate = normalizedColor
      ? `${PREFIX_COLORED}${normalizedColor}:${grapheme}`
      : `${PREFIX_NATIVE}${grapheme}`;

    if (candidate.length <= MAX_ICON_KEY_LENGTH) {
      return candidate;
    }

    const fallbackNative = `${PREFIX_NATIVE}${grapheme}`;
    if (fallbackNative.length <= MAX_ICON_KEY_LENGTH) {
      return fallbackNative;
    }

    const firstCp = grapheme.codePointAt(0);
    const single = firstCp !== undefined ? String.fromCodePoint(firstCp) : "";
    if (!single) return null;
    return normalizedColor
      ? `${PREFIX_COLORED}${normalizedColor}:${single}`
      : `${PREFIX_NATIVE}${single}`;
  },

  labelFor(iconKey: string): string {
    const parsed = this.parse(iconKey);
    if (!parsed) return "Step";
    return STARTER_EMOJIS.find((item) => item.emoji === parsed.emoji)?.label ?? parsed.emoji;
  }
} as const;
