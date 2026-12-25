import { TreeGrowthEngine, type TreeStageId } from "@rootines/domain";
import "./shared.css";

export interface GrowingTreeIllustrationProps {
  onTimeCompletions: number;
  totalCompletions?: number;
  isChristmas?: boolean;
  size?: number | "hero" | "thumb";
  label?: string;
}

const STAR_POSITIONS: readonly { readonly cx: number; readonly cy: number; readonly scale: number }[] = [
  { cx: 74, cy: 76, scale: 0.65 },
  { cx: 128, cy: 72, scale: 0.6 },
  { cx: 98, cy: 52, scale: 0.7 },
  { cx: 62, cy: 104, scale: 0.55 },
  { cx: 140, cy: 100, scale: 0.55 }
];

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

function renderStageArt(stageId: TreeStageId) {
  switch (stageId) {
    case "tiny_seed":
      return (
        <g data-stage-art="tiny_seed">
          {/* Gentle soil pocket */}
          <ellipse cx="100" cy="146" rx="28" ry="9" fill="var(--color-card-border)" opacity="0.35" />
          {/* Little root curl */}
          <path
            d="M100 146 Q96 156 90 160"
            fill="none"
            stroke="var(--color-tree-bark)"
            strokeWidth="3"
            strokeLinecap="round"
          />
          {/* Plump storybook seed */}
          <path
            d="M100 112 C116 122 119 144 100 147 C81 144 84 122 100 112 Z"
            fill="var(--color-tree-bark)"
            stroke="var(--color-ink)"
            strokeWidth="2.5"
          />
          {/* Highlight curve */}
          <path
            d="M93 124 C91 131 92 136 96 139"
            fill="none"
            stroke="var(--color-card)"
            strokeWidth="2.5"
            strokeLinecap="round"
          />
          {/* Tiny hopeful leaf tip */}
          <path
            d="M100 112 C104 100 114 96 116 102 C112 108 106 112 100 112 Z"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2"
            strokeLinejoin="round"
          />
        </g>
      );

    case "little_sprout":
      return (
        <g data-stage-art="little_sprout">
          <path
            d="M100 148 Q98 122 100 98"
            fill="none"
            stroke="var(--color-primary-fill)"
            strokeWidth="6"
            strokeLinecap="round"
          />
          {/* Left cotyledon leaf */}
          <path
            d="M99 116 C78 112 66 96 72 86 C84 88 96 100 99 116 Z"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
            strokeLinejoin="round"
          />
          {/* Right cotyledon leaf */}
          <path
            d="M101 110 C122 106 134 90 128 80 C116 82 104 94 101 110 Z"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
            strokeLinejoin="round"
          />
          {/* Soft leaf vein */}
          <path
            d="M101 108 Q114 97 123 86"
            fill="none"
            stroke="var(--color-chip-fill)"
            strokeWidth="2"
            strokeLinecap="round"
          />
          {/* Crown bud */}
          <circle
            cx="100"
            cy="92"
            r="6"
            fill="var(--color-chip-fill)"
            stroke="var(--color-primary-fill)"
            strokeWidth="2.5"
          />
        </g>
      );

    case "happy_sapling":
      return (
        <g data-stage-art="happy_sapling">
          {/* Slender trunk */}
          <path
            d="M94 150 Q96 118 96 90 L104 90 Q104 118 106 150 Z"
            fill="var(--color-tree-bark)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
            strokeLinejoin="round"
          />
          {/* Branches */}
          <path
            d="M97 116 L76 98 M103 110 L124 94"
            fill="none"
            stroke="var(--color-tree-bark)"
            strokeWidth="5"
            strokeLinecap="round"
          />
          {/* Three fluffy leaf puffs */}
          <circle
            cx="74"
            cy="90"
            r="20"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
          />
          <circle
            cx="126"
            cy="88"
            r="19"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
          />
          <circle
            cx="100"
            cy="72"
            r="24"
            fill="var(--color-primary-fill)"
            stroke="var(--color-ink)"
            strokeWidth="2.2"
          />
          <circle cx="94" cy="64" r="7" fill="var(--color-chip-fill)" opacity="0.7" />
        </g>
      );

    case "leafy_tree":
      return (
        <g data-stage-art="leafy_tree">
          {/* Sturdy trunk with roots */}
          <path
            d="M84 154 Q92 142 91 108 L109 108 Q108 142 116 154 Z"
            fill="var(--color-tree-bark)"
            stroke="var(--color-ink)"
            strokeWidth="2.4"
            strokeLinejoin="round"
          />
          <path
            d="M98 122 L98 144 M104 118 L105 138"
            fill="none"
            stroke="var(--color-ink)"
            strokeWidth="1.6"
            strokeLinecap="round"
            opacity="0.45"
          />
          {/* Multi-lobed lush canopy */}
          <g fill="var(--color-primary-fill)" stroke="var(--color-ink)" strokeWidth="2.4">
            <circle cx="64" cy="94" r="26" />
            <circle cx="136" cy="94" r="26" />
            <circle cx="78" cy="66" r="25" />
            <circle cx="122" cy="66" r="25" />
            <circle cx="100" cy="58" r="29" />
            <ellipse cx="100" cy="96" rx="42" ry="26" stroke="none" />
          </g>
          {/* Canopy sunlight highlights */}
          <circle cx="84" cy="56" r="8" fill="var(--color-chip-fill)" opacity="0.65" />
          <circle cx="120" cy="78" r="7" fill="var(--color-chip-fill)" opacity="0.55" />
        </g>
      );

    case "blooming_orchard":
      return (
        <g data-stage-art="blooming_orchard">
          {/* Tall graceful trunk */}
          <path
            d="M80 156 Q91 140 90 106 L110 106 Q109 140 120 156 Z"
            fill="var(--color-tree-bark)"
            stroke="var(--color-ink)"
            strokeWidth="2.5"
            strokeLinejoin="round"
          />
          {/* Wide orchard canopy */}
          <g fill="var(--color-primary-fill)" stroke="var(--color-ink)" strokeWidth="2.4">
            <circle cx="56" cy="94" r="27" />
            <circle cx="144" cy="94" r="27" />
            <circle cx="72" cy="62" r="27" />
            <circle cx="128" cy="62" r="27" />
            <circle cx="100" cy="50" r="30" />
            <ellipse cx="100" cy="94" rx="50" ry="28" stroke="none" />
          </g>
          {/* Storybook blossoms */}
          {[
            [64, 78],
            [102, 54],
            [134, 76],
            [82, 102],
            [122, 104],
            [100, 84]
          ].map(([bx, by], idx) => (
            <g key={idx} transform={`translate(${bx} ${by})`}>
              <circle cx="0" cy="-5" r="4" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1" />
              <circle cx="5" cy="0" r="4" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1" />
              <circle cx="0" cy="5" r="4" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1" />
              <circle cx="-5" cy="0" r="4" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1" />
              <circle cx="0" cy="0" r="3.2" fill="var(--color-tree-star)" />
            </g>
          ))}
        </g>
      );

    case "starlight_tree":
      return (
        <g data-stage-art="starlight_tree">
          {/* Shimmering starlight halo */}
          <circle
            cx="100"
            cy="78"
            r="68"
            fill="none"
            stroke="var(--color-tree-star)"
            strokeWidth="2.5"
            strokeDasharray="6 6"
            opacity="0.8"
          />
          {/* Grand trunk and roots */}
          <path
            d="M72 158 Q88 142 88 106 L112 106 Q112 142 128 158 Q110 153 100 158 Q90 153 72 158 Z"
            fill="var(--color-tree-bark)"
            stroke="var(--color-ink)"
            strokeWidth="2.5"
            strokeLinejoin="round"
          />
          {/* Majestic layered canopy */}
          <g fill="var(--color-primary-fill)" stroke="var(--color-ink)" strokeWidth="2.5">
            <circle cx="50" cy="96" r="28" />
            <circle cx="150" cy="96" r="28" />
            <circle cx="68" cy="60" r="28" />
            <circle cx="132" cy="60" r="28" />
            <circle cx="100" cy="46" r="32" />
            <ellipse cx="100" cy="96" rx="54" ry="29" stroke="none" />
          </g>
          {/* Inner glowing foliage arch */}
          <path
            d="M62 84 Q100 50 138 84"
            fill="none"
            stroke="var(--color-chip-fill)"
            strokeWidth="4"
            strokeLinecap="round"
            opacity="0.7"
          />
          {/* Radiant blossoms + starlight sparkles */}
          {(
            [
              [42, 46],
              [158, 48],
              [36, 118],
              [164, 118]
            ] as const
          ).map(([sx, sy], idx) => (
            <path
              key={idx}
              d={starPath(sx, sy, 7, 3)}
              fill="var(--color-tree-star)"
              stroke="var(--color-ink)"
              strokeWidth="1.2"
            />
          ))}
          <circle cx="72" cy="70" r="5" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1.2" />
          <circle cx="128" cy="68" r="5" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1.2" />
          <circle cx="100" cy="98" r="5.5" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1.2" />
        </g>
      );
  }
}

function renderChristmasDecor(stageId: TreeStageId) {
  const isSmall = stageId === "tiny_seed" || stageId === "little_sprout";
  const topperY =
    stageId === "tiny_seed"
      ? 86
      : stageId === "little_sprout"
        ? 64
        : stageId === "happy_sapling"
          ? 38
          : stageId === "leafy_tree"
            ? 24
            : 16;

  return (
    <g data-christmas-decor="true">
      {/* Golden star topper */}
      <path
        d={starPath(100, topperY, isSmall ? 10 : 13, isSmall ? 4.5 : 5.5)}
        fill="var(--color-tree-star)"
        stroke="var(--color-ink)"
        strokeWidth="1.8"
        strokeLinejoin="round"
      />
      {isSmall ? (
        /* Cozy festive bow & berries on ground mound */
        <g>
          <circle cx="88" cy="147" r="4.5" fill="var(--color-destructive-text)" stroke="var(--color-card)" strokeWidth="1.2" />
          <circle cx="112" cy="147" r="4.5" fill="var(--color-destructive-text)" stroke="var(--color-card)" strokeWidth="1.2" />
        </g>
      ) : (
        /* Garland swags & ornament baubles */
        <g>
          <path
            d="M62 84 Q100 108 138 84"
            fill="none"
            stroke="var(--color-card)"
            strokeWidth="3.5"
            strokeLinecap="round"
            strokeDasharray="1 0"
          />
          <path
            d="M72 64 Q100 82 128 64"
            fill="none"
            stroke="var(--color-tree-star)"
            strokeWidth="2.5"
            strokeLinecap="round"
            strokeDasharray="4 4"
          />
          <circle cx="72" cy="90" r="5" fill="var(--color-destructive-text)" stroke="var(--color-card)" strokeWidth="1.5" />
          <circle cx="100" cy="98" r="5.5" fill="var(--color-card)" stroke="var(--color-ink)" strokeWidth="1.5" />
          <circle cx="128" cy="90" r="5" fill="var(--color-destructive-text)" stroke="var(--color-card)" strokeWidth="1.5" />
          <circle cx="86" cy="72" r="4.5" fill="var(--color-destructive-text)" stroke="var(--color-card)" strokeWidth="1.4" />
          <circle cx="114" cy="72" r="4.5" fill="var(--color-tree-star)" stroke="var(--color-ink)" strokeWidth="1.4" />
        </g>
      )}
    </g>
  );
}

/**
 * Theme-reactive 6-stage storybook Growing Tree SVG illustration.
 * Uses CSS custom properties from tokens.css so switching across Daylight,
 * Bedtime Dark, Christmas Daylight, and Christmas Dark redraws immediately.
 */
export function GrowingTreeIllustration({
  onTimeCompletions,
  totalCompletions,
  isChristmas = false,
  size = "hero",
  label
}: GrowingTreeIllustrationProps) {
  const safeTotal = totalCompletions ?? onTimeCompletions;
  const state = TreeGrowthEngine.evaluate(onTimeCompletions, safeTotal);
  const stage = state.stage;
  const pixelSize = size === "hero" ? 200 : size === "thumb" ? 72 : Math.max(32, size);
  const sizeClass =
    size === "hero"
      ? "growing-tree--hero"
      : size === "thumb"
        ? "growing-tree--thumb"
        : "";
  const starWord = state.totalOnTimeCompletions === 1 ? "star" : "stars";
  const resolvedLabel =
    label ??
    `${stage.title} — ${state.totalOnTimeCompletions} on-time ${starWord}${
      isChristmas ? ", Christmas style" : ""
    }`;

  const canopyStarCount = Math.min(state.totalOnTimeCompletions, STAR_POSITIONS.length);

  const isWideBadge = state.totalOnTimeCompletions >= 1000;

  return (
    <div className="growing-tree-figure">
      <svg
        role="img"
        aria-label={resolvedLabel}
        viewBox="0 0 200 200"
        width={pixelSize}
        height={pixelSize}
        className={`growing-tree-svg ${sizeClass}`.trim()}
        data-stage={stage.id}
        data-christmas={String(Boolean(isChristmas))}
        data-stars={String(state.totalOnTimeCompletions)}
      >
        {/* Warm storybook medallion background */}
        <circle
          cx="100"
          cy="100"
          r="92"
          fill="var(--color-paper-warm)"
          stroke="var(--color-card-border)"
          strokeWidth="3"
        />

        {/* Ground hill mound */}
        <path
          d="M22 154 Q100 130 178 154 Q170 185 100 190 Q30 185 22 154 Z"
          fill="var(--color-chip-fill)"
          stroke="var(--color-primary-fill)"
          strokeWidth="2.5"
        />

        {/* Stage-specific storybook artwork */}
        {renderStageArt(stage.id)}

        {/* Dynamic canopy stars reflecting earned count */}
        {canopyStarCount > 0 && (
          <g data-testid="tree-canopy-stars">
            {STAR_POSITIONS.slice(0, canopyStarCount).map((pos, idx) => (
              <path
                key={idx}
                d={starPath(pos.cx, pos.cy, 10 * pos.scale, 4.5 * pos.scale)}
                fill="var(--color-tree-star)"
                stroke="var(--color-card)"
                strokeWidth="1.5"
                strokeLinejoin="round"
              />
            ))}
          </g>
        )}

        {/* Festive Christmas garland & topper */}
        {isChristmas && renderChristmasDecor(stage.id)}

        {/* High-contrast star count badge */}
        <g data-testid="tree-star-badge">
          <rect
            x={isWideBadge ? "112" : "126"}
            y="148"
            width={isWideBadge ? "72" : "58"}
            height="30"
            rx="15"
            fill="var(--color-card)"
            stroke="var(--color-primary-fill)"
            strokeWidth="2.5"
          />
          <path
            d={starPath(isWideBadge ? 128 : 142, 163, 8, 3.5)}
            fill="var(--color-tree-star)"
            stroke="var(--color-ink)"
            strokeWidth="1"
          />
          <text
            x={isWideBadge ? "158" : "164"}
            y="168"
            textAnchor="middle"
            fontSize={isWideBadge ? "12" : "14"}
            fontWeight="700"
            fill="var(--color-ink)"
          >
            {state.totalOnTimeCompletions}
          </text>
        </g>
      </svg>
    </div>
  );
}
