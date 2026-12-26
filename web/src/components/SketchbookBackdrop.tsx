import "./shared.css";

export interface SketchbookBackdropProps {
  isChristmas: boolean;
}

const SNOWFLAKES: readonly {
  readonly leftPercent: number;
  readonly delaySec: number;
  readonly durationSec: number;
  readonly sizePx: number;
  readonly isStar: boolean;
  readonly opacity: number;
}[] = [
  { leftPercent: 3, delaySec: -2, durationSec: 15, sizePx: 10, isStar: true, opacity: 0.54 },
  { leftPercent: 8, delaySec: -9, durationSec: 19, sizePx: 4, isStar: false, opacity: 0.42 },
  { leftPercent: 14, delaySec: -5, durationSec: 17, sizePx: 5, isStar: false, opacity: 0.46 },
  { leftPercent: 19, delaySec: -12, durationSec: 14, sizePx: 11, isStar: true, opacity: 0.5 },
  { leftPercent: 25, delaySec: -3, durationSec: 20, sizePx: 4, isStar: false, opacity: 0.38 },
  { leftPercent: 31, delaySec: -8, durationSec: 16, sizePx: 5, isStar: false, opacity: 0.44 },
  { leftPercent: 36, delaySec: -14, durationSec: 18, sizePx: 10, isStar: true, opacity: 0.5 },
  { leftPercent: 42, delaySec: -1, durationSec: 15, sizePx: 4, isStar: false, opacity: 0.42 },
  { leftPercent: 48, delaySec: -10, durationSec: 19, sizePx: 5, isStar: false, opacity: 0.45 },
  { leftPercent: 53, delaySec: -6, durationSec: 16, sizePx: 12, isStar: true, opacity: 0.52 },
  { leftPercent: 59, delaySec: -11, durationSec: 21, sizePx: 4, isStar: false, opacity: 0.4 },
  { leftPercent: 65, delaySec: -4, durationSec: 17, sizePx: 5, isStar: false, opacity: 0.44 },
  { leftPercent: 71, delaySec: -7, durationSec: 15, sizePx: 10, isStar: true, opacity: 0.5 },
  { leftPercent: 76, delaySec: -13, durationSec: 18, sizePx: 4, isStar: false, opacity: 0.42 },
  { leftPercent: 82, delaySec: -2.5, durationSec: 16, sizePx: 11, isStar: true, opacity: 0.52 },
  { leftPercent: 87, delaySec: -9.5, durationSec: 20, sizePx: 4, isStar: false, opacity: 0.4 },
  { leftPercent: 92, delaySec: -5.5, durationSec: 17, sizePx: 5, isStar: false, opacity: 0.45 },
  { leftPercent: 96, delaySec: -12.5, durationSec: 15, sizePx: 10, isStar: true, opacity: 0.48 }
];

/**
 * Full-bleed cold-press watercolor & colored-pencil paper backdrop matching
 * Android's SketchbookPaperBackground: soft corner pastel washes, subtle paper
 * fibers, delicate hand-drawn margin doodles, and gentle Christmas snowfall.
 * Strictly decorative (`aria-hidden="true"`, `pointer-events: none`).
 */
export function SketchbookBackdrop({ isChristmas }: SketchbookBackdropProps) {
  return (
    <div
      className="sketchbook-backdrop"
      data-testid="sketchbook-backdrop"
      aria-hidden="true"
    >
      <div className="sketchbook-wash sketchbook-wash--top" />
      <div className="sketchbook-wash sketchbook-wash--bottom" />
      <div className="sketchbook-paper-grain" />

      {/* Delicate hand-drawn margin doodles */}
      <svg
        className="sketchbook-doodle sketchbook-doodle--top"
        viewBox="0 0 64 64"
        width="64"
        height="64"
      >
        <path
          d="M 42 10 L 45 18 L 54 19 L 47 25 L 49 33 L 42 29 L 35 33 L 37 25 L 30 19 L 39 18 Z"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.2"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <path
          d="M 56 44 Q 40 38 28 52"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
        />
        <path
          d="M 41 43 Q 36 35 31 39 Q 35 45 41 43 Z"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinejoin="round"
        />
      </svg>

      <svg
        className="sketchbook-doodle sketchbook-doodle--bottom"
        viewBox="0 0 48 48"
        width="48"
        height="48"
      >
        <path
          d="M 24 8 L 27 17 L 36 18 L 29 24 L 31 33 L 24 28 L 17 33 L 19 24 L 12 18 L 21 17 Z"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.1"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>

      {isChristmas && (
        <div
          className="sketchbook-snowfall"
          data-testid="sketchbook-snowfall"
        >
          {SNOWFLAKES.map((flake, idx) => (
            <span
              key={idx}
              className={
                flake.isStar
                  ? "sketchbook-snowflake sketchbook-snowflake--star"
                  : "sketchbook-snowflake"
              }
              style={{
                left: `${flake.leftPercent}%`,
                width: `${flake.sizePx}px`,
                height: `${flake.sizePx}px`,
                opacity: flake.opacity,
                animationDelay: `${flake.delaySec}s`,
                animationDuration: `${flake.durationSec}s`
              }}
            >
              {flake.isStar && (
                <svg viewBox="0 0 16 16" width={flake.sizePx} height={flake.sizePx} aria-hidden="true">
                  <path
                    d="M8 1v14M1 8h14M3.05 3.05l9.9 9.9M12.95 3.05l-9.9 9.9"
                    stroke="currentColor"
                    strokeWidth="1.8"
                    strokeLinecap="round"
                  />
                </svg>
              )}
            </span>
          ))}
        </div>
      )}
    </div>
  );
}
