import {
  BUILTIN_ICONS,
  EmojiIconCodec,
  SketchStrokeCodec,
  extractCustomIconId,
  isPhotoIconData,
  resolveBuiltinIcon,
  type CustomSketchIcon,
  type SketchStrokeWidthCode
} from "@rootines/domain";
import { BUILTIN_ICON_PATHS } from "./builtinIconPaths";
import "./shared.css";

export const SKETCH_PAPER_HEX = "#FFFDF7";
export const SKETCH_INK_HEX = "#2D2926";
export const ERASER_WIDTH_MULTIPLIER = 1.45;

/**
 * Shared 10-entry storybook drawing palette (9 ink colors + eraser)
 * exported for SketchCanvasModal so vector rendering and canvas drawing
 * always share identical colors on warm #FFFDF7 sketchbook paper.
 */
export const SKETCH_COLOR_HEX: Record<string, string> = {
  coral: "#D94B43",
  tangerine: "#D96B27",
  gold: "#B57C00",
  mint: "#1E8458",
  sky: "#1C75A8",
  periwinkle: "#4A5BC4",
  berry: "#B02E6B",
  lavender: "#7A49A5",
  ink: SKETCH_INK_HEX,
  eraser: SKETCH_PAPER_HEX
};

const EMOJI_TINT_KEYS = new Set<string>([
  "coral",
  "tangerine",
  "gold",
  "mint",
  "sky",
  "periwinkle",
  "berry",
  "lavender"
]);

const STROKE_WIDTH_MAP: Record<SketchStrokeWidthCode, number> = {
  s: 4,
  m: 7,
  l: 11
};

export interface IconPreviewProps {
  iconKey: string;
  customIcons?: readonly CustomSketchIcon[];
  size?: number;
  label?: string;
  decorative?: boolean;
  /**
   * Presentation shape for custom icons (vector drawings & uploaded photos):
   * - "circle" (default): circular warm-paper (#FFFDF7) medallion matching Android POC badges
   * - "rounded": rounded-square warm-paper (#FFFDF7) sketchbook preview for Drawing Space cards
   */
  shape?: "circle" | "rounded";
  /**
   * Omits the outer border on custom icons when hosted inside an already-bordered medallion frame.
   */
  frameless?: boolean;
  /**
   * Pencil color for built-in and Card Color emoji icons shown outside a
   * `data-pencil-color` / `data-routine-theme` card. Inside one, the card color is used.
   */
  colorKey?: string;
}

export function hasResolvedCustomIcon(
  iconKey: string,
  customIcons: readonly CustomSketchIcon[] = []
): boolean {
  const customId = extractCustomIconId(iconKey);
  if (!customId) return false;
  return customIcons.some((item) => item.id === customId);
}

export function getPhotoIconDataUri(raw?: string | null): string | null {
  if (!raw || !isPhotoIconData(raw)) return null;
  const trimmed = raw.trim();
  if (trimmed.startsWith("img_webp:")) {
    return `data:image/webp;base64,${trimmed.slice("img_webp:".length)}`;
  }
  if (trimmed.startsWith("img_png:")) {
    return `data:image/png;base64,${trimmed.slice("img_png:".length)}`;
  }
  if (trimmed.startsWith("img_jpeg:")) {
    return `data:image/jpeg;base64,${trimmed.slice("img_jpeg:".length)}`;
  }
  return null;
}

function resolveSvgStrokeColor(colorKey: string): string {
  if (colorKey === "eraser") return SKETCH_PAPER_HEX;
  if (colorKey === "ink") return SKETCH_INK_HEX;
  return SKETCH_COLOR_HEX[colorKey] ?? SKETCH_INK_HEX;
}

/**
 * Renders built-in storybook icons (one-color shapes in the card color), Unicode emoji icons (`emoji_` / `emojic_`),
 * vector custom sketches (`sketch_<id>` / `custom:<id>`), and encoded photo icons
 * (`img_webp:`, `img_png:`, `img_jpeg:`).
 */
export function IconPreview({
  iconKey,
  customIcons = [],
  size = 40,
  label,
  decorative = false,
  shape = "circle",
  frameless = false,
  colorKey
}: IconPreviewProps) {
  const customId = extractCustomIconId(iconKey);
  const customIcon = customId
    ? customIcons.find((item) => item.id === customId)
    : undefined;

  if (customIcon) {
    const resolvedLabel = label ?? customIcon.label;
    const photoUri = getPhotoIconDataUri(customIcon.strokesData);
    const shapeClass = shape === "rounded" ? "icon-preview--rounded" : "icon-preview--circle";
    const framelessClass = frameless ? " icon-preview--frameless" : "";

    if (photoUri) {
      return (
        <img
          src={photoUri}
          width={size}
          height={size}
          className={`icon-preview icon-preview-img ${shapeClass}${framelessClass}`}
          alt={decorative ? "" : resolvedLabel}
          aria-hidden={decorative ? "true" : undefined}
        />
      );
    }

    const strokes = SketchStrokeCodec.decode(customIcon.strokesData ?? "");
    const renderedStrokes = strokes.map((stroke, idx) => {
      const color = resolveSvgStrokeColor(stroke.colorKey);
      const baseWidth = STROKE_WIDTH_MAP[stroke.widthCode] ?? STROKE_WIDTH_MAP.m;
      const strokeWidth =
        stroke.colorKey === "eraser"
          ? Number((baseWidth * ERASER_WIDTH_MULTIPLIER).toFixed(2))
          : baseWidth;
      const first = stroke.points[0];
      if (!first) return null;
      if (stroke.points.length === 1) {
        return (
          <circle
            key={idx}
            cx={(first.x * 100).toFixed(1)}
            cy={(first.y * 100).toFixed(1)}
            r={(strokeWidth / 2).toFixed(1)}
            fill={color}
          />
        );
      }
      const d = stroke.points
        .map(
          (pt, pIdx) =>
            `${pIdx === 0 ? "M" : "L"}${(pt.x * 100).toFixed(1)} ${(pt.y * 100).toFixed(1)}`
        )
        .join(" ");
      return (
        <path
          key={idx}
          d={d}
          fill="none"
          stroke={color}
          strokeWidth={strokeWidth}
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      );
    });

    return (
      <svg
        viewBox="0 0 100 100"
        width={size}
        height={size}
        className={`icon-preview icon-preview-svg ${shapeClass}${framelessClass}`}
        role={decorative ? undefined : "img"}
        aria-label={decorative ? undefined : resolvedLabel}
        aria-hidden={decorative ? "true" : undefined}
      >
        {shape === "rounded" ? (
          <rect
            x="0"
            y="0"
            width="100"
            height="100"
            fill={SKETCH_PAPER_HEX}
            data-sketch-paper="true"
          />
        ) : (
          <circle
            cx="50"
            cy="50"
            r="50"
            fill={SKETCH_PAPER_HEX}
            data-sketch-paper="true"
          />
        )}
        {renderedStrokes}
      </svg>
    );
  }

  const trimmedKey = iconKey.trim();
  const parsedEmoji = EmojiIconCodec.parse(trimmedKey);
  if (parsedEmoji) {
    const resolvedLabel = label ?? EmojiIconCodec.labelFor(trimmedKey);
    const isCardColor = parsedEmoji.fontColorKey === "card";
    const tintedColor =
      parsedEmoji.fontColorKey === null || isCardColor
        ? undefined
        : EMOJI_TINT_KEYS.has(parsedEmoji.fontColorKey)
          ? `var(--emoji-tint-${parsedEmoji.fontColorKey})`
          : "var(--color-ink)";

    return (
      <span
        className={[
          "icon-preview icon-preview-glyph",
          parsedEmoji.fontColorKey === null ? "" : "icon-preview-silhouette",
          isCardColor ? "icon-preview-tinted" : ""
        ]
          .filter(Boolean)
          .join(" ")}
        data-pencil-color={isCardColor ? colorKey : undefined}
        style={{
          width: `${size}px`,
          height: `${size}px`,
          fontSize: `${Math.round(size * 0.68)}px`,
          color: tintedColor
        }}
        role={decorative ? undefined : "img"}
        aria-label={decorative ? undefined : resolvedLabel}
        aria-hidden={decorative ? "true" : undefined}
      >
        {parsedEmoji.emoji}
      </span>
    );
  }

  const fallbackIcon = resolveBuiltinIcon("star") ?? BUILTIN_ICONS[0]!;
  const builtin = resolveBuiltinIcon(trimmedKey) ?? fallbackIcon;
  const resolvedLabel = label ?? builtin.label;

  return (
    <span
      className="icon-preview icon-preview-tinted"
      data-pencil-color={colorKey}
      style={{ width: `${size}px`, height: `${size}px` }}
      role={decorative ? undefined : "img"}
      aria-label={decorative ? undefined : resolvedLabel}
      aria-hidden={decorative ? "true" : undefined}
    >
      <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
        <path d={BUILTIN_ICON_PATHS[builtin.key] ?? BUILTIN_ICON_PATHS.star} />
      </svg>
    </span>
  );
}
