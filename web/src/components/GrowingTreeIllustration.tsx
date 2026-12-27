import { TreeGrowthEngine, type TreeStageId } from "@rootines/domain";
import treeSproutUrl from "../assets/illustrations/tree-sprout.webp";
import treeSaplingUrl from "../assets/illustrations/tree-sapling.webp";
import treeBloomingUrl from "../assets/illustrations/tree-blooming.webp";
import xmasTreeSproutUrl from "../assets/illustrations/xmas-tree-sprout.webp";
import xmasTreeSaplingUrl from "../assets/illustrations/xmas-tree-sapling.webp";
import xmasTreeBloomingUrl from "../assets/illustrations/xmas-tree-blooming.webp";
import "./shared.css";

export interface GrowingTreeIllustrationProps {
  onTimeCompletions: number;
  totalCompletions?: number;
  isChristmas?: boolean;
  size?: number | "hero" | "thumb" | "fullscreen";
  label?: string;
  showStarBadge?: boolean;
}

const CANOPY_STARS: readonly {
  readonly cx: number;
  readonly cy: number;
  readonly r: number;
  readonly delaySec: number;
}[] = [
  { cx: 58, cy: 52, r: 7.5, delaySec: 0 },
  { cx: 146, cy: 48, r: 7, delaySec: 0.35 },
  { cx: 100, cy: 34, r: 8.5, delaySec: 0.7 },
  { cx: 42, cy: 96, r: 6.5, delaySec: 1.05 },
  { cx: 160, cy: 92, r: 6.5, delaySec: 0.2 },
  { cx: 104, cy: 76, r: 6, delaySec: 0.55 },
  { cx: 74, cy: 84, r: 6, delaySec: 0.9 },
  { cx: 128, cy: 74, r: 6.5, delaySec: 0.15 },
  { cx: 82, cy: 54, r: 5.5, delaySec: 0.5 },
  { cx: 122, cy: 46, r: 5.8, delaySec: 0.85 },
  { cx: 56, cy: 118, r: 5.5, delaySec: 0.3 },
  { cx: 144, cy: 114, r: 5.5, delaySec: 0.65 }
];

function resolveTreeArtworkUrl(stageId: TreeStageId, isChristmas: boolean): string {
  switch (stageId) {
    case "tiny_seed":
    case "little_sprout":
      return isChristmas ? xmasTreeSproutUrl : treeSproutUrl;
    case "happy_sapling":
    case "leafy_tree":
      return isChristmas ? xmasTreeSaplingUrl : treeSaplingUrl;
    case "blooming_orchard":
    case "starlight_tree":
      return isChristmas ? xmasTreeBloomingUrl : treeBloomingUrl;
  }
}

function starPath(cx: number, cy: number, outerR: number, innerR: number): string {
  const pts: string[] = [];
  for (let i = 0; i < 10; i++) {
    const angle = (Math.PI / 5) * i - Math.PI / 2;
    const r = i % 2 === 0 ? outerR : innerR;
    const x = cx + Math.cos(angle) * r;
    const y = cy + Math.sin(angle) * r;
    pts.push(`${i === 0 ? "M" : "L"}${x.toFixed(1)} ${y.toFixed(1)}`);
  }
  return `${pts.join(" ")} Z`;
}

// Warm-paper-safe high-contrast colors for SVG accents drawn directly over
// the hand-painted warm-paper tree illustration across all 4 themes (>= 3.0:1).
const PAPER_OUTLINE_INK = "#2d2926";
const PAPER_STAR_GOLD = "#b87600";
const PAPER_LEAF_GREEN = "#2b6e36";
const PAPER_BERRY_RED = "#a62920";

/**
 * Subtle stage-specific hand-drawn sketchbook flair so all 6 TreeGrowthEngine stages
 * remain visually distinct even when sharing one of the 3 hand-painted POC artwork tiers.
 */
function renderStageAccent(stageId: TreeStageId) {
  switch (stageId) {
    case "tiny_seed":
      return <g data-stage-art="tiny_seed" />;
    case "little_sprout":
      return (
        <g data-stage-art="little_sprout">
          <circle
            cx="154"
            cy="42"
            r="4.5"
            fill={PAPER_LEAF_GREEN}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.2"
          />
          <circle
            cx="166"
            cy="52"
            r="3.2"
            fill={PAPER_STAR_GOLD}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.1"
          />
        </g>
      );
    case "happy_sapling":
      return (
        <g data-stage-art="happy_sapling">
          <path
            d="M36 38 Q46 30 58 34"
            fill="none"
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="2.4"
            strokeLinecap="round"
            opacity="0.82"
          />
        </g>
      );
    case "leafy_tree":
      return (
        <g data-stage-art="leafy_tree">
          <path
            d="M32 36 Q46 24 62 32"
            fill="none"
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="2.6"
            strokeLinecap="round"
            opacity="0.86"
          />
          <path
            d="M140 30 Q154 24 166 36"
            fill="none"
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="2.6"
            strokeLinecap="round"
            opacity="0.86"
          />
        </g>
      );
    case "blooming_orchard":
      return (
        <g data-stage-art="blooming_orchard">
          <circle
            cx="34"
            cy="40"
            r="4.2"
            fill={PAPER_STAR_GOLD}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.4"
          />
          <circle
            cx="168"
            cy="40"
            r="4.2"
            fill={PAPER_STAR_GOLD}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.4"
          />
        </g>
      );
    case "starlight_tree":
      return (
        <g data-stage-art="starlight_tree">
          <circle
            cx="100"
            cy="96"
            r="80"
            fill="none"
            stroke={PAPER_STAR_GOLD}
            strokeWidth="2.4"
            strokeDasharray="6 7"
            opacity="0.9"
          />
          <path
            d={starPath(32, 34, 7.5, 3.2)}
            fill={PAPER_STAR_GOLD}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.4"
          />
          <path
            d={starPath(168, 34, 7.5, 3.2)}
            fill={PAPER_STAR_GOLD}
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.4"
          />
        </g>
      );
  }
}

/**
 * Framed high-resolution colored-pencil & watercolor Growing Tree illustration
 * ported from the validated Android POC (Sprout, Sapling, and Blooming regular &
 * Christmas editions) with a double-pass hand-sketched pencil frame, twinkling
 * canopy stars, stage-specific flair, and a high-contrast star badge.
 */
export function GrowingTreeIllustration({
  onTimeCompletions,
  totalCompletions,
  isChristmas = false,
  size = "hero",
  label,
  showStarBadge = true
}: GrowingTreeIllustrationProps) {
  const safeTotal = totalCompletions ?? onTimeCompletions;
  const state = TreeGrowthEngine.evaluate(onTimeCompletions, safeTotal);
  const stage = state.stage;
  const isCustomSize = typeof size === "number";
  const pixelSize = isCustomSize ? Math.max(48, size) : undefined;
  const sizeClass =
    size === "hero"
      ? "growing-tree--hero"
      : size === "thumb"
        ? "growing-tree--thumb"
        : size === "fullscreen"
          ? "growing-tree--fullscreen"
          : "";
  const isThumb = size === "thumb" || (typeof size === "number" && size < 110);

  const starWord = state.totalOnTimeCompletions === 1 ? "star" : "stars";
  const resolvedLabel =
    label ??
    `${stage.title} — ${state.totalOnTimeCompletions} on-time ${starWord}${
      isChristmas ? ", Christmas style" : ""
    }`;

  const artworkSrc = resolveTreeArtworkUrl(stage.id, isChristmas);
  const canopyStarCount = Math.min(state.totalOnTimeCompletions, CANOPY_STARS.length);
  const isWideBadge = state.totalOnTimeCompletions >= 1000;

  return (
    <div className="growing-tree-figure">
      <div
        role="img"
        aria-label={resolvedLabel}
        className={`growing-tree-frame ${sizeClass}`.trim()}
        style={pixelSize ? { width: `${pixelSize}px`, height: `${pixelSize}px` } : undefined}
        data-stage={stage.id}
        data-christmas={String(Boolean(isChristmas))}
        data-stars={String(state.totalOnTimeCompletions)}
      >
        <img
          src={artworkSrc}
          alt=""
          aria-hidden="true"
          className={`growing-tree-artwork growing-tree-artwork--${stage.id}`}
          decoding="async"
        />

        {/* Hand-sketched double-pass colored-pencil border, twinkling canopy stars & stage flair */}
        <svg
          aria-hidden="true"
          viewBox="0 0 200 200"
          className="growing-tree-overlay"
          data-testid="tree-pencil-frame"
        >
          {renderStageAccent(stage.id)}

          {canopyStarCount > 0 && (
            <g data-testid="tree-canopy-stars">
              {CANOPY_STARS.slice(0, canopyStarCount).map((star, idx) => (
                <g
                  key={idx}
                  className="growing-tree-twinkle-star"
                  style={{ animationDelay: `${star.delaySec}s` }}
                >
                  <circle
                    cx={star.cx}
                    cy={star.cy}
                    r={star.r * 1.45}
                    fill="#f6cb58"
                    opacity="0.32"
                  />
                  <path
                    d={starPath(star.cx, star.cy, star.r, star.r * 0.45)}
                    fill={PAPER_STAR_GOLD}
                    stroke={PAPER_OUTLINE_INK}
                    strokeWidth="1.6"
                    strokeLinejoin="round"
                  />
                </g>
              ))}
            </g>
          )}

          {isChristmas && (
            <g data-christmas-decor="true">
              <path
                d={starPath(100, 20, 10, 4.4)}
                fill={PAPER_STAR_GOLD}
                stroke={PAPER_OUTLINE_INK}
                strokeWidth="1.4"
                strokeLinejoin="round"
              />
              <circle
                cx="26"
                cy="174"
                r="4.2"
                fill={PAPER_BERRY_RED}
                stroke={PAPER_OUTLINE_INK}
                strokeWidth="1.3"
              />
              <circle
                cx="36"
                cy="178"
                r="3.6"
                fill={PAPER_LEAF_GREEN}
                stroke={PAPER_OUTLINE_INK}
                strokeWidth="1.2"
              />
            </g>
          )}

          {/* Soft outer wax under-stroke + crisp organic hand-drawn pencil outline + inner echo */}
          <path
            d="M 28 6 C 72 4, 128 8, 172 6 C 188 6, 195 14, 194 30 C 196 74, 192 128, 194 172 C 194 188, 186 195, 170 194 C 126 196, 74 192, 28 194 C 12 194, 5 186, 6 170 C 4 126, 8 74, 6 28 C 6 12, 14 5, 32 6"
            fill="none"
            stroke={isChristmas ? PAPER_STAR_GOLD : PAPER_OUTLINE_INK}
            strokeWidth="6.2"
            strokeLinecap="round"
            strokeLinejoin="round"
            opacity="0.22"
          />
          <path
            d="M 26 6 C 72 4, 128 8, 172 6 C 188 6, 195 14, 194 30 C 196 74, 192 128, 194 172 C 194 188, 186 195, 170 194 C 126 196, 74 192, 28 194 C 12 194, 5 186, 6 170 C 4 126, 8 74, 6 28 C 6 12, 14 5, 34 6"
            fill="none"
            stroke={isChristmas ? PAPER_STAR_GOLD : PAPER_OUTLINE_INK}
            strokeWidth="3.2"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
          <path
            d="M 30 9.5 C 74 8.5, 126 11, 169 9.5 C 184 10, 190 16, 190 31 C 191 74, 188 126, 190 169 C 189 184, 183 190, 168 190 C 126 191, 74 188, 31 190 C 16 190, 10 183, 10 168 C 9 126, 11 74, 10 31 C 10 16, 16 10, 30 9.5 Z"
            fill="none"
            stroke={PAPER_OUTLINE_INK}
            strokeWidth="1.4"
            strokeLinecap="round"
            strokeLinejoin="round"
            opacity="0.45"
          />
        </svg>

        {/* Optional high-contrast hand-outlined star count pill */}
        {showStarBadge && (
          <span
            data-testid="tree-star-badge"
            aria-hidden="true"
            className={[
              "growing-tree-star-badge",
              isThumb ? "growing-tree-star-badge--thumb" : "",
              isWideBadge ? "growing-tree-star-badge--wide" : ""
            ]
              .filter(Boolean)
              .join(" ")}
          >
            <svg viewBox="0 0 20 20" width="14" height="14" className="growing-tree-star-badge-icon">
              <path
                d={starPath(10, 10, 8.5, 3.8)}
                fill="var(--color-tree-star)"
                stroke="var(--color-ink)"
                strokeWidth="1.2"
                strokeLinejoin="round"
              />
            </svg>
            <span>{state.totalOnTimeCompletions}</span>
          </span>
        )}
      </div>
    </div>
  );
}
