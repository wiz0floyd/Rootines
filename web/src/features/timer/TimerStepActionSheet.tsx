import {
  TreeGrowthEngine,
  effectivePlannedSeconds,
  type CustomSketchIcon,
  type RoutineSegment
} from "@rootines/domain";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import type { ActiveTimerState } from "../../timer/timerEngine";
import "../../components/shared.css";
import "./timer.css";

const MIN_DURATION_SECONDS = 30;
const MAX_DURATION_SECONDS = 7200;

export interface TimerStepActionSheetProps {
  isOpen: boolean;
  segment: RoutineSegment | null;
  segmentIndex: number;
  timerState: ActiveTimerState;
  customIcons: readonly CustomSketchIcon[];
  onClose: () => void;
  onJumpToStep: (index: number) => void;
  onMarkAlreadyDone: (segmentId: string) => void;
  onUndoDone: (segmentId: string, jumpToIt: boolean) => void;
  onToggleSkip: (segmentId: string) => void;
  onUpdateDuration: (segmentId: string, seconds: number) => void;
  onCustomizeLook: (segment: RoutineSegment) => void;
}

/**
 * Android-parity TimerStepActionSheet opened when tapping any non-current step
 * in the Active Timer step strip / Routine Path checklist.
 */
export function TimerStepActionSheet({
  isOpen,
  segment,
  segmentIndex,
  timerState,
  customIcons,
  onClose,
  onJumpToStep,
  onMarkAlreadyDone,
  onUndoDone,
  onToggleSkip,
  onUpdateDuration,
  onCustomizeLook
}: TimerStepActionSheetProps) {
  if (!segment) return null;

  const isDone = timerState.completedSegmentIds.includes(segment.segmentId);
  const isSkipped = timerState.skippedSegmentIds.includes(segment.segmentId);
  const isTrimmed = timerState.flexPlan.trimmedSegmentIds.includes(segment.segmentId);
  const savedProgress = timerState.savedProgressBySegment[segment.segmentId];
  const recordedOvertimeMs = timerState.segmentOvertimeMillisById[segment.segmentId] ?? 0;
  const currentSec = effectivePlannedSeconds(segment);

  const statusText = isDone
    ? "Completed · Star earned!"
    : isSkipped
      ? "Skipped for this run"
      : isTrimmed
        ? "Trimmed (running late)"
        : savedProgress
          ? `Paused · ${TreeGrowthEngine.formatDurationMinutesSeconds(Math.ceil(savedProgress.remainingMillis / 1000))} left`
          : `Planned · ${TreeGrowthEngine.formatDurationMinutesSeconds(currentSec)}`;

  return (
    <ModalSheet
      isOpen={isOpen}
      onClose={onClose}
      title={segment.title}
      testId="timer-step-action-sheet"
      footer={
        <button type="button" className="secondary-button" onClick={onClose}>
          Close
        </button>
      }
    >
      <div className="step-action-header" data-pencil-color={segment.colorKey || "mint"}>
        <span className="step-action-medallion" aria-hidden="true">
          <IconPreview iconKey={segment.iconKey} customIcons={customIcons} size={40} decorative />
        </span>
        <div className="step-action-header-text">
          <span className="badge-pill badge-pill--muted">{statusText}</span>
          {recordedOvertimeMs > 0 && (
            <span className="badge-pill badge-pill--alert">
              Overtime +{TreeGrowthEngine.formatDurationMinutesSeconds(Math.ceil(recordedOvertimeMs / 1000))}
            </span>
          )}
        </div>
      </div>

      <div className="stack-md">
        {isDone ? (
          <>
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                onUndoDone(segment.segmentId, true);
                onClose();
              }}
            >
              Redo This Step
            </button>
            <button
              type="button"
              className="secondary-button"
              onClick={() => {
                onUndoDone(segment.segmentId, false);
                onClose();
              }}
            >
              Undo Done (Reopen)
            </button>
          </>
        ) : (
          <>
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                onJumpToStep(segmentIndex);
                onClose();
              }}
            >
              Jump to This Step
            </button>
            {!isSkipped && (
              <button
                type="button"
                className="secondary-button"
                onClick={() => {
                  onMarkAlreadyDone(segment.segmentId);
                  onClose();
                }}
              >
                ✓ Mark Already Done
              </button>
            )}
            <button
              type="button"
              className="secondary-button"
              onClick={() => {
                onToggleSkip(segment.segmentId);
                onClose();
              }}
            >
              {isSkipped ? "Restore Step" : "Skip Step"}
            </button>

            {!isSkipped && !isTrimmed && (
              <div className="live-edit-duration-controls step-action-duration">
                <button
                  type="button"
                  className="secondary-button"
                  disabled={currentSec <= MIN_DURATION_SECONDS}
                  aria-label={`−1m — subtract 1 minute from ${segment.title}`}
                  onClick={() =>
                    onUpdateDuration(
                      segment.segmentId,
                      Math.max(MIN_DURATION_SECONDS, currentSec - 60)
                    )
                  }
                >
                  −1m
                </button>
                <span className="live-edit-duration-value">
                  {TreeGrowthEngine.formatDurationMinutesSeconds(currentSec)}
                </span>
                <button
                  type="button"
                  className="secondary-button"
                  disabled={currentSec >= MAX_DURATION_SECONDS}
                  aria-label={`+1m — add 1 minute to ${segment.title}`}
                  onClick={() =>
                    onUpdateDuration(
                      segment.segmentId,
                      Math.min(MAX_DURATION_SECONDS, currentSec + 60)
                    )
                  }
                >
                  +1m
                </button>
              </div>
            )}
          </>
        )}

        <button
          type="button"
          className="secondary-button"
          onClick={() => {
            onClose();
            onCustomizeLook(segment);
          }}
        >
          🎨 Customize Look
        </button>
      </div>
    </ModalSheet>
  );
}
