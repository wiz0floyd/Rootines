import { useEffect, useId, useState, type FormEvent } from "react";
import {
  PENCIL_BOX,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  type CustomSketchIcon,
  type RoutineSegment
} from "@rootines/domain";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import { SortableList } from "../../components/SortableList";
import type { ActiveTimerState } from "../../timer/timerEngine";
import "../../components/shared.css";
import "./timer.css";

const MAX_ROUTINE_SEGMENTS = 25;
const MIN_DURATION_SECONDS = 30;
const MAX_DURATION_SECONDS = 7200;

export interface LiveRoutineEditSheetProps {
  isOpen: boolean;
  timerState: ActiveTimerState;
  customIcons: readonly CustomSketchIcon[];
  onClose: () => void;
  onReorder: (orderedIds: string[]) => void;
  onUpdateDuration: (segmentId: string, seconds: number) => void;
  onAddStep: (segment: RoutineSegment) => void;
  onToggleFlexible?: (segmentId: string) => void;
  onToggleSkip?: (segmentId: string) => void;
  onRemoveStep?: (segmentId: string) => void;
  showMoveButtons?: boolean;
}

function createQuickSegmentId(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return `live_${cryptoObj.randomUUID().replace(/-/g, "").slice(0, 8)}`;
  }
  return `live_${Math.floor(Math.random() * 0xffffffff)
    .toString(16)
    .padStart(8, "0")}`;
}

export function LiveRoutineEditSheet({
  isOpen,
  timerState,
  customIcons,
  onClose,
  onReorder,
  onUpdateDuration,
  onAddStep,
  onToggleFlexible,
  onToggleSkip,
  onRemoveStep,
  showMoveButtons = false
}: LiveRoutineEditSheetProps) {
  const titleInputId = useId();
  const titleErrorId = useId();
  const minutesInputId = useId();
  const quickAddPanelId = useId();

  const [showQuickAdd, setShowQuickAdd] = useState(false);
  const [quickTitle, setQuickTitle] = useState("");
  const [quickMinutes, setQuickMinutes] = useState("2");
  const [quickColorKey, setQuickColorKey] = useState("mint");
  const [quickFlexible, setQuickFlexible] = useState(false);
  const [titleError, setTitleError] = useState<string | null>(null);
  const [announcement, setAnnouncement] = useState("");

  useEffect(() => {
    if (!isOpen) {
      setShowQuickAdd(false);
      setTitleError(null);
    }
  }, [isOpen]);

  const segments = timerState.routineSnapshot.segments;
  const completedSet = new Set(timerState.completedSegmentIds);
  const skippedSet = new Set(timerState.skippedSegmentIds);
  const shrunkSet = new Set(timerState.flexPlan.shrunkSegmentIds);
  const trimmedSet = new Set(timerState.flexPlan.trimmedSegmentIds);
  const atLimit = segments.length >= MAX_ROUTINE_SEGMENTS;

  const handleAddQuickStep = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (atLimit) return;

    const trimmedTitle = quickTitle.trim();
    if (trimmedTitle.length === 0) {
      setTitleError("Please enter a step title.");
      return;
    }

    const parsedMinutes = Number.parseFloat(quickMinutes);
    const rawSeconds = Number.isFinite(parsedMinutes) ? Math.round(parsedMinutes * 60) : 120;
    const clampedSeconds = Math.min(
      MAX_DURATION_SECONDS,
      Math.max(MIN_DURATION_SECONDS, rawSeconds)
    );

    const newSegment: RoutineSegment = {
      segmentId: createQuickSegmentId(),
      title: trimmedTitle.slice(0, 40),
      iconKey: "star",
      durationSeconds: clampedSeconds,
      colorKey: quickColorKey,
      flexible: quickFlexible,
      soundCue: "chime",
      flexUnitCount: 1,
      flexUnitSeconds: 60
    };

    onAddStep(newSegment);
    setQuickTitle("");
    setQuickMinutes("2");
    setQuickFlexible(false);
    setTitleError(null);
    setShowQuickAdd(false);
    setAnnouncement(`Added step ${newSegment.title}.`);
  };

  const renderStatusBadge = (seg: RoutineSegment, index: number) => {
    if (completedSet.has(seg.segmentId)) {
      return <span className="badge-pill">✓ Done</span>;
    }
    if (skippedSet.has(seg.segmentId)) {
      return <span className="badge-pill badge-pill--muted">Skipped</span>;
    }
    if (index === timerState.currentSegmentIndex && timerState.status !== "finished") {
      return <span className="badge-pill">Current</span>;
    }
    if (trimmedSet.has(seg.segmentId)) {
      return <span className="badge-pill badge-pill--muted">Trimmed</span>;
    }
    if (shrunkSet.has(seg.segmentId)) {
      return <span className="badge-pill badge-pill--muted">Shortened</span>;
    }
    if (seg.flexible) {
      return <span className="badge-pill badge-pill--muted">Flexible</span>;
    }
    return null;
  };

  return (
    <ModalSheet
      isOpen={isOpen}
      title="Edit Steps"
      onClose={onClose}
      testId="live-edit-sheet"
      footer={
        <button
          type="button"
          className="primary-button live-edit-sheet-button"
          onClick={onClose}
        >
          Done
        </button>
      }
    >
      <p className="card-copy">
        Reorder steps, tweak durations, toggle flexibility, skip or remove upcoming steps, or add a
        quick step without resetting the running clock.
      </p>

      <button
        type="button"
        className="secondary-button live-edit-sheet-button live-edit-quick-toggle"
        aria-expanded={showQuickAdd}
        aria-controls={showQuickAdd ? quickAddPanelId : undefined}
        onClick={() => {
          setShowQuickAdd((prev) => !prev);
          setTitleError(null);
        }}
      >
        <span>+ Add Quick Step</span>
        <span aria-hidden="true">{showQuickAdd ? "▴" : "▾"}</span>
      </button>

      {showQuickAdd ? (
        <form
          id={quickAddPanelId}
          className="live-edit-quick-form"
          onSubmit={handleAddQuickStep}
          noValidate
        >
          <h3 className="section-heading">Add Quick Step</h3>
          {atLimit ? (
            <div className="inline-alert" role="status">
              Maximum of {MAX_ROUTINE_SEGMENTS} steps reached for this routine.
            </div>
          ) : (
            <>
              <div className="live-edit-quick-fields">
                <div className="form-field">
                  <label htmlFor={titleInputId} className="form-label">
                    Step title
                  </label>
                  <input
                    id={titleInputId}
                    type="text"
                    className="text-input"
                    maxLength={40}
                    value={quickTitle}
                    placeholder="e.g., Grab water bottle"
                    aria-invalid={titleError ? "true" : undefined}
                    aria-describedby={titleError ? titleErrorId : undefined}
                    onChange={(e) => {
                      setQuickTitle(e.target.value);
                      if (titleError) setTitleError(null);
                    }}
                  />
                  {titleError ? (
                    <span id={titleErrorId} className="form-error" role="alert">
                      {titleError}
                    </span>
                  ) : null}
                </div>

                <div className="form-field">
                  <label htmlFor={minutesInputId} className="form-label">
                    Minutes
                  </label>
                  <input
                    id={minutesInputId}
                    type="number"
                    className="text-input"
                    min={0.5}
                    max={120}
                    step={0.5}
                    value={quickMinutes}
                    onChange={(e) => setQuickMinutes(e.target.value)}
                  />
                </div>
              </div>

              <div className="form-field">
                <span className="form-label">Card Color</span>
                <div className="pencil-swatch-row" role="group" aria-label="Choose quick step color">
                  {PENCIL_BOX.map((swatch) => (
                    <button
                      key={swatch.key}
                      type="button"
                      className="pencil-swatch-circle"
                      data-pencil-color={swatch.key}
                      aria-pressed={quickColorKey === swatch.key}
                      aria-label={swatch.label}
                      onClick={() => setQuickColorKey(swatch.key)}
                    >
                      {quickColorKey === swatch.key ? (
                        <span className="pencil-swatch-check" aria-hidden="true">
                          ✓
                        </span>
                      ) : null}
                    </button>
                  ))}
                </div>
              </div>

              <AccessibleSwitchRow
                title="Flexible step"
                description="May shorten or trim gently if running behind target time."
                checked={quickFlexible}
                onToggle={() => setQuickFlexible((prev) => !prev)}
              />

              <button type="submit" className="primary-button live-edit-sheet-button">
                Add Step
              </button>
            </>
          )}
        </form>
      ) : null}

      <SortableList
        items={segments}
        getKey={(seg) => seg.segmentId}
        getLabel={(seg) => seg.title}
        onReorder={onReorder}
        showMoveButtons={showMoveButtons}
        ariaLabel="Routine steps order"
        renderItem={(seg, index, controls) => {
          const isCurrent =
            index === timerState.currentSegmentIndex && timerState.status !== "finished";
          const isCompleted = completedSet.has(seg.segmentId);
          const isSkipped = skippedSet.has(seg.segmentId);
          const isTrimmed = trimmedSet.has(seg.segmentId);
          const currentSec = effectivePlannedSeconds(seg);
          const minReached = currentSec <= MIN_DURATION_SECONDS;
          const maxReached = currentSec >= MAX_DURATION_SECONDS;
          const showStepActions =
            !isCompleted &&
            (Boolean(onToggleFlexible) ||
              (!isCurrent && (Boolean(onToggleSkip) || Boolean(onRemoveStep))));

          return (
            <div
              className={[
                "live-edit-row",
                isCurrent ? "live-edit-row--current" : "",
                isSkipped || isTrimmed ? "live-edit-row--muted" : ""
              ]
                .filter(Boolean)
                .join(" ")}
              data-pencil-color={seg.colorKey || "mint"}
            >
              <div className="live-edit-row-top">
                <div className="live-edit-step-info">
                  <span className="live-edit-icon-badge" aria-hidden="true">
                    {isCompleted ? (
                      <span className="timer-strip-star">★</span>
                    ) : (
                      <IconPreview
                        iconKey={seg.iconKey}
                        customIcons={customIcons}
                        size={28}
                        decorative
                      />
                    )}
                  </span>
                  <span className="live-edit-step-title">{seg.title}</span>
                  {renderStatusBadge(seg, index)}
                </div>
                {controls.renderControls()}
              </div>

              {isCompleted || isSkipped || isTrimmed ? (
                <div className="live-edit-duration-readonly">
                  <span className="badge-pill badge-pill--muted live-edit-duration-value">
                    {TreeGrowthEngine.formatDurationMinutesSeconds(currentSec)}
                  </span>
                </div>
              ) : (
                <div className="live-edit-duration-controls">
                  <button
                    type="button"
                    className="secondary-button live-edit-sheet-button"
                    disabled={minReached}
                    aria-label={`−1m — subtract 1 minute from ${seg.title}`}
                    onClick={() =>
                      onUpdateDuration(
                        seg.segmentId,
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
                    className="secondary-button live-edit-sheet-button"
                    disabled={maxReached}
                    aria-label={`+1m — add 1 minute to ${seg.title}`}
                    onClick={() =>
                      onUpdateDuration(
                        seg.segmentId,
                        Math.min(MAX_DURATION_SECONDS, currentSec + 60)
                      )
                    }
                  >
                    +1m
                  </button>
                </div>
              )}

              {showStepActions ? (
                <div className="live-edit-step-actions">
                  {onToggleFlexible ? (
                    <button
                      type="button"
                      className="choice-pill live-edit-sheet-button"
                      aria-pressed={seg.flexible}
                      aria-label={`Flexible for ${seg.title}`}
                      onClick={() => {
                        onToggleFlexible(seg.segmentId);
                        setAnnouncement(
                          `${seg.title} marked ${seg.flexible ? "fixed" : "flexible"}.`
                        );
                      }}
                    >
                      {seg.flexible ? <span aria-hidden="true">✓</span> : null}
                      <span>Flexible</span>
                    </button>
                  ) : null}

                  {!isCurrent && onToggleSkip ? (
                    <button
                      type="button"
                      className="secondary-button live-edit-sheet-button"
                      aria-label={`${isSkipped ? "Restore" : "Skip"} ${seg.title}`}
                      onClick={() => {
                        onToggleSkip(seg.segmentId);
                        setAnnouncement(
                          isSkipped ? `Restored ${seg.title}.` : `Skipped ${seg.title}.`
                        );
                      }}
                    >
                      {isSkipped ? "Restore" : "Skip"}
                    </button>
                  ) : null}

                  {!isCurrent && onRemoveStep ? (
                    <button
                      type="button"
                      className="danger-button live-edit-sheet-button"
                      disabled={segments.length <= 1}
                      aria-label={`Remove ${seg.title}`}
                      onClick={() => {
                        onRemoveStep(seg.segmentId);
                        setAnnouncement(`Removed ${seg.title}.`);
                      }}
                    >
                      Remove
                    </button>
                  ) : null}
                </div>
              ) : null}
            </div>
          );
        }}
      />

      <div className="visually-hidden" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </ModalSheet>
  );
}
