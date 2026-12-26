import { useRef, useState } from "react";
import { TreeGrowthEngine } from "@rootines/domain";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { useRoutineStore } from "../../data/routineStore";
import type { ActiveTimerState } from "../../timer/timerEngine";
import "../../components/shared.css";
import "./timer.css";

export interface RoutineCompleteCelebrationProps {
  timerState: ActiveTimerState;
  isChristmas: boolean;
  onBackToHome: () => void;
  onToggleExcusedStar: (awarded: boolean) => Promise<void>;
  previousOnTimeCount?: number;
  saveChangesChecked?: boolean;
  onToggleSaveChanges?: () => void;
  oneTimeKeptAsDaily?: boolean;
  onKeepOneTimeAsDaily?: () => Promise<void>;
}

function getHeadline(timerState: ActiveTimerState, oneTimeKeptAsDaily: boolean): string {
  if (timerState.routineSnapshot.oneTime && !oneTimeKeptAsDaily) {
    return "Adventure Complete!";
  }
  if (timerState.finishedOnTime) {
    return oneTimeKeptAsDaily
      ? "Saved as Daily! Golden Star!"
      : "Way to go! You earned a Golden Star!";
  }
  if (timerState.excusedStarAwarded) {
    return "Flexible & Focused! Golden Star!";
  }
  if (
    timerState.completedSegmentIds.length === 0 &&
    timerState.routineSnapshot.segments.length > 0
  ) {
    return "All Steps Skipped — Try Again Next Time!";
  }
  return "Routine Complete! Great Effort!";
}

export function RoutineCompleteCelebration({
  timerState,
  isChristmas,
  onBackToHome,
  onToggleExcusedStar,
  previousOnTimeCount,
  saveChangesChecked = false,
  onToggleSaveChanges,
  oneTimeKeptAsDaily = false,
  onKeepOneTimeAsDaily
}: RoutineCompleteCelebrationProps) {
  const { children } = useRoutineStore();
  const [isToggling, setIsToggling] = useState(false);
  const [isPromoting, setIsPromoting] = useState(false);
  const [announcement, setAnnouncement] = useState("");
  const toggleInFlightRef = useRef(false);

  const latestChild = children.find((c) => c.id === timerState.childId);
  const fallbackOnTime =
    timerState.finishedOnTime || timerState.excusedStarAwarded ? 1 : 0;
  const displayOnTime = latestChild ? latestChild.onTimeCompletions : fallbackOnTime;
  const displayTotal = latestChild
    ? Math.max(latestChild.totalCompletions, displayOnTime)
    : 1;

  const treeState = TreeGrowthEngine.evaluate(displayOnTime, displayTotal);
  const priorOnTime = previousOnTimeCount ?? displayOnTime;
  const priorTreeState = TreeGrowthEngine.evaluate(priorOnTime, Math.max(priorOnTime, displayTotal));
  const leveledUp =
    (!timerState.routineSnapshot.oneTime || oneTimeKeptAsDaily) &&
    treeState.stage.minOnTimeCompletions > priorTreeState.stage.minOnTimeCompletions;

  const progressPercent = Math.round(treeState.progressToNextStage * 100);
  const headline = getHeadline(timerState, oneTimeKeptAsDaily);
  const showExcusedCheckbox =
    !timerState.finishedOnTime && !timerState.routineSnapshot.oneTime;
  const showSaveLiveChangesCheckbox =
    timerState.hasLiveRoutineChanges &&
    !timerState.routineSnapshot.oneTime &&
    Boolean(onToggleSaveChanges);
  const showPromoteOneTime =
    (timerState.routineSnapshot.oneTime || oneTimeKeptAsDaily) &&
    Boolean(onKeepOneTimeAsDaily);
  const starWord = treeState.totalOnTimeCompletions === 1 ? "star" : "stars";
  const nextMilestone = treeState.stage.nextMilestone;

  const handleToggleExcused = async () => {
    if (toggleInFlightRef.current) return;
    toggleInFlightRef.current = true;
    setIsToggling(true);
    const nextAwarded = !timerState.excusedStarAwarded;
    try {
      await onToggleExcusedStar(nextAwarded);
      setAnnouncement(
        nextAwarded
          ? "Golden Star awarded for staying flexible."
          : "Golden Star removed."
      );
    } finally {
      toggleInFlightRef.current = false;
      setIsToggling(false);
    }
  };

  const handlePromote = async () => {
    if (!onKeepOneTimeAsDaily || oneTimeKeptAsDaily || isPromoting) return;
    setIsPromoting(true);
    try {
      await onKeepOneTimeAsDaily();
      setAnnouncement(`${timerState.routineSnapshot.title} saved as a daily routine.`);
    } finally {
      setIsPromoting(false);
    }
  };

  return (
    <section
      className="timer-screen"
      aria-label={`${timerState.routineSnapshot.title} complete`}
    >
      <div className="story-card celebration-card">
        {/* Android-parity Tree-First Hero */}
        <GrowingTreeIllustration
          onTimeCompletions={displayOnTime}
          totalCompletions={displayTotal}
          isChristmas={isChristmas}
          size="hero"
          showStarBadge={false}
        />

        {leveledUp ? (
          <div className="badge-pill celebration-levelup-pill" data-testid="celebration-level-up" role="status">
            <span aria-hidden="true">✨</span>
            <span>Level up! {treeState.stage.title}!</span>
          </div>
        ) : null}

        <h1 className="celebration-headline">{headline}</h1>

        <p className="celebration-subtitle">
          {timerState.routineSnapshot.oneTime && !oneTimeKeptAsDaily
            ? `${timerState.childName} finished ${timerState.routineSnapshot.title}!`
            : timerState.finishedOnTime
              ? `${timerState.childName} wrapped up ${timerState.routineSnapshot.title} right on time. Your Growing Tree loves it!`
              : timerState.excusedStarAwarded
                ? `${timerState.childName} stayed flexible on ${timerState.routineSnapshot.title}. Golden Star earned!`
                : `${timerState.childName} stuck with ${timerState.routineSnapshot.title} all the way to the finish.`}
        </p>

        {/* Android-parity 3-column metrics card */}
        <div className="celebration-metrics-grid" role="region" aria-label="Routine completion stats">
          <div className="celebration-metric">
            <span className="celebration-metric-value">
              {timerState.finishedOnTime || timerState.excusedStarAwarded ? "+1 ★" : "0 ★"}
            </span>
            <span className="celebration-metric-label">Stars Earned</span>
          </div>
          <div className="celebration-metric">
            <span className="celebration-metric-value">
              {timerState.finishedOnTime
                ? "Yes ✓"
                : timerState.excusedStarAwarded
                  ? "Excused ★"
                  : "Overtime"}
            </span>
            <span className="celebration-metric-label">Routine On-Time</span>
          </div>
          <div className="celebration-metric">
            <span className="celebration-metric-value">{treeState.totalOnTimeCompletions} ★</span>
            <span className="celebration-metric-label">Tree Stars</span>
          </div>
        </div>

        <div className="celebration-stage-box">
          <h2 className="celebration-stage-title">{treeState.stage.title}</h2>
          <p className="celebration-star-summary">
            {treeState.totalOnTimeCompletions} ★ {starWord} earned ·{" "}
            {treeState.totalCompletions} runs
          </p>
          <div
            className="tree-progress-track"
            role="progressbar"
            aria-label={`Progress toward next tree stage for ${timerState.childName}`}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={progressPercent}
          >
            <div
              className="tree-progress-fill"
              style={{
                width: `${Math.max(progressPercent, treeState.totalOnTimeCompletions > 0 ? 8 : 4)}%`
              }}
            />
          </div>
          <p className="celebration-next-note">
            {nextMilestone === null
              ? "Mighty Starlight Tree unlocked!"
              : `${treeState.remainingToNextStage} more ${
                  treeState.remainingToNextStage === 1 ? "star" : "stars"
                } to reach the next milestone.`}
          </p>
        </div>

        {(() => {
          const overtimeEntries = timerState.routineSnapshot.segments
            .map((seg) => ({
              id: seg.segmentId,
              title: seg.title,
              ms: timerState.segmentOvertimeMillisById[seg.segmentId] ?? 0
            }))
            .filter((item) => item.ms > 0);
          if (overtimeEntries.length === 0) {
            return (
              <div className="inline-alert inline-alert--success" role="region" aria-label="Overtime summary">
                <span>✓ No overtime — right on schedule!</span>
              </div>
            );
          }
          return (
            <div className="inline-alert" role="region" aria-label="Overtime summary">
              <p className="card-copy">
                <strong>Steps with extra time:</strong>{" "}
                {overtimeEntries
                  .map(
                    (entry) =>
                      `${entry.title} (+${TreeGrowthEngine.formatDurationMinutesSeconds(
                        Math.ceil(entry.ms / 1000)
                      )})`
                  )
                  .join(", ")}
                {timerState.finishedOnTime ? " · Caught up on time!" : ""}
              </p>
            </div>
          );
        })()}

        {showExcusedCheckbox ? (
          <button
            type="button"
            role="checkbox"
            aria-checked={timerState.excusedStarAwarded}
            className="excused-star-button"
            disabled={isToggling}
            onClick={() => {
              void handleToggleExcused();
            }}
          >
            <span className="excused-check-box" aria-hidden="true">
              {timerState.excusedStarAwarded ? "✓" : ""}
            </span>
            <span className="excused-check-text">
              <span className="excused-check-title">Award Golden Star anyway</span>
              <span className="excused-check-desc">
                Outside delay or late start? Celebrate staying flexible!
              </span>
            </span>
            <span className="excused-check-status" aria-hidden="true">
              {timerState.excusedStarAwarded ? "Checked" : "Unchecked"}
            </span>
          </button>
        ) : null}

        {showSaveLiveChangesCheckbox ? (
          <button
            type="button"
            role="checkbox"
            aria-checked={saveChangesChecked}
            className="excused-star-button"
            onClick={onToggleSaveChanges}
          >
            <span className="excused-check-box" aria-hidden="true">
              {saveChangesChecked ? "✓" : ""}
            </span>
            <span className="excused-check-text">
              <span className="excused-check-title">Save changes to routine</span>
              <span className="excused-check-desc">
                Keep your live step edits for next time this routine runs.
                {timerState.skippedSegmentIds.length > 0
                  ? " Skipped steps are kept for next time."
                  : ""}
              </span>
            </span>
            <span className="excused-check-status" aria-hidden="true">
              {saveChangesChecked ? "Checked" : "Unchecked"}
            </span>
          </button>
        ) : null}

        {showPromoteOneTime ? (
          <button
            type="button"
            className="secondary-button celebration-home-button"
            disabled={oneTimeKeptAsDaily || isPromoting}
            onClick={() => {
              void handlePromote();
            }}
          >
            {oneTimeKeptAsDaily ? "✓ Saved as Daily Routine" : "Keep as Daily Routine"}
          </button>
        ) : null}

        <button
          type="button"
          className="primary-button celebration-home-button"
          onClick={onBackToHome}
        >
          Back to Home
        </button>
      </div>

      <div className="visually-hidden" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </section>
  );
}
