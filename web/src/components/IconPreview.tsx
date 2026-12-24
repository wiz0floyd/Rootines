import {
  BUILTIN_ICONS,
  SketchStrokeCodec,
  extractCustomIconId,
  isPhotoIconData,
  type CustomSketchIcon,
  type SketchStrokeWidthCode
} from "@rootines/domain";
import "./shared.css";

/**
 * Shared 10-entry storybook drawing palette (9 ink colors + eraser)
 * exported for SketchCanvasModal so vector rendering and canvas drawing
 * always share identical colors.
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
  ink: "#2D2926",
  eraser: "#FFFDF7"
};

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
  if (colorKey === "eraser") return "var(--color-card)";
  if (colorKey === "ink") return "var(--color-ink)";
  return SKETCH_COLOR_HEX[colorKey] ?? "var(--color-ink)";
}

/**
 * Renders built-in storybook icons, vector custom sketches (`sketch_<id>` / `custom:<id>`),
 * and encoded photo icons (`img_webp:`, `img_png:`, `img_jpeg:`).
 */
export function IconPreview({
  iconKey,
  customIcons = [],
  size = 40,
  label,
  decorative = false
}: IconPreviewProps) {
  const customId = extractCustomIconId(iconKey);
  const customIcon = customId
    ? customIcons.find((item) => item.id === customId)
    : undefined;

  if (customIcon) {
    const resolvedLabel = label ?? customIcon.label;
    const photoUri = getPhotoIconDataUri(customIcon.strokesData);

    if (photoUri) {
      return (
        <img
          src={photoUri}
          width={size}
          height={size}
          className="icon-preview icon-preview-img"
          alt={decorative ? "" : resolvedLabel}
          aria-hidden={decorative ? "true" : undefined}
        />
      );
    }

    const strokes = SketchStrokeCodec.decode(customIcon.strokesData ?? "");
    return (
      <svg
        viewBox="0 0 100 100"
        width={size}
        height={size}
        className="icon-preview icon-preview-svg"
        role={decorative ? undefined : "img"}
        aria-label={decorative ? undefined : resolvedLabel}
        aria-hidden={decorative ? "true" : undefined}
      >
        <rect x="0" y="0" width="100" height="100" rx="18" fill="var(--color-card)" />
        {strokes.map((stroke, idx) => {
          const color = resolveSvgStrokeColor(stroke.colorKey);
          const strokeWidth = STROKE_WIDTH_MAP[stroke.widthCode] ?? STROKE_WIDTH_MAP.m;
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
        })}
      </svg>
    );
  }

  const trimmedKey = iconKey.trim();
  const fallbackIcon = BUILTIN_ICONS[0]!;
  const builtin = BUILTIN_ICONS.find((item) => item.key === trimmedKey) ?? fallbackIcon;
  const resolvedLabel = label ?? builtin.label;

  return (
    <span
      className="icon-preview icon-preview-glyph"
      style={{
        width: `${size}px`,
        height: `${size}px`,
        fontSize: `${Math.round(size * 0.68)}px`
      }}
      role={decorative ? undefined : "img"}
      aria-label={decorative ? undefined : resolvedLabel}
      aria-hidden={decorative ? "true" : undefined}
    >
      {builtin.glyph}
    </span>
  );
}
