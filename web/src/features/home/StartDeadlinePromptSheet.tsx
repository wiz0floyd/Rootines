import { useMemo } from "react";
import {
  RoutineReminderCalculator,
  effectivePlannedSeconds,
  type Routine
} from "@rootines/domain";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";

export interface StartDeadlinePromptSheetProps {
  routine: Routine | null;
  onClose: () => void;
  onStartWithDeadline: (routine: Routine, targetEpochMillis: number | null) => void;
}

function formatEpochClock(epochMillis: number): string {
  const date = new Date(epochMillis);
  return RoutineReminderCalculator.formatClockTime(date.getHours(), date.getMinutes());
}

/**
 * Accessible prompt shown when starting a scheduled routine outside its active 1m..3h
 * launch window so afternoon or late launches never silently trim all flexible steps.
 */
export function StartDeadlinePromptSheet({
  routine,
  onClose,
  onStartWithDeadline
}: StartDeadlinePromptSheetProps) {
  const options = useMemo(() => {
    if (!routine) return null;
    const nowMillis = Date.now();
    const totalSeconds = routine.segments.reduce(
      (sum, seg) => sum + effectivePlannedSeconds(seg),
      0
    );
    const exactFitMillis = nowMillis + totalSeconds * 1000;
    const hasFlexible = routine.segments.some((seg) => seg.flexible);
    const lateTrimSeconds = Math.max(120, totalSeconds - 300);
    const lateTrimMillis = nowMillis + lateTrimSeconds * 1000;
    const usualGoal = RoutineReminderCalculator.formatClockTime(
      routine.targetHour,
      routine.targetMinute
    );
    return {
      exactFitMillis,
      exactFitLabel: formatEpochClock(exactFitMillis),
      hasFlexible,
      lateTrimMillis,
      lateTrimLabel: formatEpochClock(lateTrimMillis),
      usualGoal
    };
  }, [routine]);

  if (!routine || !options) return null;

  return (
    <ModalSheet
      isOpen={true}
      title={`Ready for ${routine.title}?`}
      onClose={onClose}
      testId="start-deadline-prompt-sheet"
    >
      <p className="card-copy">
        Your usual goal is {options.usualGoal}. Choose a finish goal for right now so flexible
        steps adjust accurately:
      </p>

      <div className="stack-md">
        <button
          type="button"
          className="primary-button"
          onClick={() => onStartWithDeadline(routine, options.exactFitMillis)}
        >
          Finish by {options.exactFitLabel} (On-Time)
        </button>

        {options.hasFlexible && (
          <button
            type="button"
            className="secondary-button start-deadline-late-button"
            data-pencil-color="tangerine"
            onClick={() => onStartWithDeadline(routine, options.lateTrimMillis)}
          >
            Running 5m Late (Goal {options.lateTrimLabel})
          </button>
        )}

        <button
          type="button"
          className="secondary-button start-deadline-neutral-button"
          onClick={() => onStartWithDeadline(routine, null)}
        >
          Run Without Clock Goal
        </button>
      </div>
    </ModalSheet>
  );
}
