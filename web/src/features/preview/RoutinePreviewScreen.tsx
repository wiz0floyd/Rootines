import { useEffect, useRef, useState } from "react";
import {
  RoutineReminderCalculator,
  effectivePlannedSeconds,
  resolvedRoutineIconKey,
  type CustomSketchIcon,
  type Routine
} from "@rootines/domain";
import { IconPreview, hasResolvedCustomIcon } from "../../components/IconPreview";
import {
  finishChoiceTargetEpochMillis,
  isInLaunchWindow,
  resolveScheduledTargetEpochMillis,
  type FinishChoice
} from "../../timer/timerEngine";
import { useWakeLock } from "../../timer/wakeLock";
import "../../components/shared.css";
import "./preview.css";

export interface RoutinePreviewScreenProps {
  routine: Routine;
  childName: string;
  customIcons: CustomSketchIcon[];
  onStart: (targetEpochMillis: number | null) => void;
  onBack: () => void;
}

function clockLabel(epochMillis: number): string {
  const date = new Date(epochMillis);
  return RoutineReminderCalculator.formatClockTime(date.getHours(), date.getMinutes());
}

function minutesLabel(seconds: number): string {
  return `${Math.max(1, Math.ceil(seconds / 60))} min`;
}

/** Shows a routine before it starts, so a grown-up can hand it over for a child to press Start. */
export function RoutinePreviewScreen({
  routine,
  childName,
  customIcons,
  onStart,
  onBack
}: RoutinePreviewScreenProps) {
  useWakeLock(true);
  const [choice, setChoice] = useState<FinishChoice>("onTime");
  const [, setTick] = useState(0);
  const titleRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    titleRef.current?.focus();
  }, []);

  // The device may sit here a while; keep the clock times current.
  useEffect(() => {
    const id = window.setInterval(() => setTick((t) => t + 1), 15_000);
    return () => window.clearInterval(id);
  }, []);

  const resolveTarget = (now: number) => {
    const scheduled = resolveScheduledTargetEpochMillis(routine, now);
    if (scheduled === null || isInLaunchWindow(scheduled, now)) return scheduled;
    return finishChoiceTargetEpochMillis(routine, choice, now);
  };

  const now = Date.now();
  const scheduled = resolveScheduledTargetEpochMillis(routine, now);
  const needsChoice = scheduled !== null && !isInLaunchWindow(scheduled, now);
  const target = resolveTarget(now);
  const totalSeconds = routine.segments.reduce(
    (sum, seg) => sum + effectivePlannedSeconds(seg),
    0
  );
  const stepWord = routine.segments.length === 1 ? "step" : "steps";
  const iconKey = resolvedRoutineIconKey(routine);
  const isCustomIcon = hasResolvedCustomIcon(iconKey, customIcons);

  const choices: { value: FinishChoice; label: string }[] = [
    {
      value: "onTime",
      label: `Finish by ${clockLabel(finishChoiceTargetEpochMillis(routine, "onTime", now)!)}`
    },
    ...(routine.segments.some((seg) => seg.flexible)
      ? [{ value: "late" as const, label: "Running 5m late" }]
      : []),
    { value: "none", label: "No clock goal" }
  ];

  return (
    <div
      className="routine-preview"
      data-testid="routine-preview"
      data-routine-theme={routine.themeKey || "meadow"}
    >
      <button
        type="button"
        className="secondary-button routine-preview-back"
        data-testid="routine-preview-back-btn"
        onClick={onBack}
      >
        <span aria-hidden="true">←</span>
        <span>Back</span>
      </button>

      <header className="routine-preview-head">
        <span className="routine-preview-medallion">
          <IconPreview
            iconKey={iconKey}
            customIcons={customIcons}
            size={isCustomIcon ? 88 : 56}
            frameless={isCustomIcon}
            decorative
          />
        </span>
        <h1 ref={titleRef} tabIndex={-1} className="routine-preview-title">
          {routine.title}
        </h1>
        <p className="routine-preview-meta">
          For {childName} · {routine.segments.length} {stepWord} · {minutesLabel(totalSeconds)}
        </p>
        {/* Keeps its line with no goal, so choosing one never moves the buttons. */}
        {scheduled !== null && (
          <p className="routine-preview-meta">
            {target !== null ? `Done by ${clockLabel(target)}` : "No finish time"}
          </p>
        )}
      </header>

      {needsChoice && (
        <div className="routine-preview-goal" role="group" aria-label="Finish time">
          <p className="routine-preview-goal-hint">Grown-up: choose before handing over.</p>
          {choices.map((option) => (
            <button
              key={option.value}
              type="button"
              className="secondary-button routine-preview-goal-btn"
              data-testid={`routine-preview-goal-${option.value}`}
              aria-pressed={choice === option.value}
              onClick={() => setChoice(option.value)}
            >
              <span className="routine-preview-goal-check" aria-hidden="true">
                ✓
              </span>
              <span>{option.label}</span>
            </button>
          ))}
        </div>
      )}

      <ol className="routine-preview-steps">
        {routine.segments.map((segment) => (
          <li
            key={segment.segmentId}
            className="routine-preview-step"
            data-testid="routine-preview-step"
            data-pencil-color={segment.colorKey}
          >
            <span className="routine-preview-step-icon">
              <IconPreview
                iconKey={segment.iconKey}
                customIcons={customIcons}
                size={40}
                frameless={hasResolvedCustomIcon(segment.iconKey, customIcons)}
                decorative
              />
            </span>
            <span className="routine-preview-step-title">{segment.title}</span>
            <span className="routine-preview-step-time">
              {minutesLabel(effectivePlannedSeconds(segment))}
            </span>
          </li>
        ))}
      </ol>

      <div className="routine-preview-footer">
        <button
          type="button"
          className="primary-button routine-preview-start"
          data-testid="routine-preview-start-btn"
          disabled={routine.segments.length === 0}
          onClick={() => onStart(resolveTarget(Date.now()))}
        >
          <span aria-hidden="true">▶</span>
          <span>Start</span>
        </button>
      </div>
    </div>
  );
}
