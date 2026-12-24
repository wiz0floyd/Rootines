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
}

function getHeadline(timerState: ActiveTimerState): string {
  if (timerState.routineSnapshot.oneTime) {
    return "Adventure Complete!";
  }
  if (timerState.finishedOnTime) {
    return "Way to go! You earned a Golden Star!";
  }
  if (timerState.excusedStarAwarded) {
    return "Flexible & Focused! Golden Star!";
  }
  return "Routine Complete! Great Effort!";
}

export function RoutineCompleteCelebration({
  timerState,
  isChristmas,
  onBackToHome,
  onToggleExcusedStar
}: RoutineCompleteCelebrationProps) {
  const { children } = useRoutineStore();
  const [isToggling, setIsToggling] = useState(false);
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
  const progressPercent = Math.round(treeState.progressToNextStage * 100);
  const headline = getHeadline(timerState);
  const showExcusedCheckbox =
    !timerState.finishedOnTime && !timerState.routineSnapshot.oneTime;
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

  return (
    <section
      className="timer-screen"
      aria-label={`${timerState.routineSnapshot.title} complete`}
    >
      <div className="story-card celebration-card">
        <div className="timer-meta-pills">
          <span className="badge-pill badge-pill--muted">{timerState.childName}</span>
          <span className="badge-pill badge-pill--muted">
            {timerState.routineSnapshot.title}
          </span>
        </div>

        <h1 className="celebration-headline">{headline}</h1>

        <p className="celebration-subtitle">
          {timerState.routineSnapshot.oneTime
            ? "You finished this special adventure together."
            : timerState.finishedOnTime
              ? "Every step wrapped up right on time. Your Growing Tree loves it!"
              : timerState.excusedStarAwarded
                ? "Staying flexible counts. Your Growing Tree earned a Golden Star!"
                : "You stuck with the routine all the way to the finish."}
        </p>

        <GrowingTreeIllustration
          onTimeCompletions={displayOnTime}
          totalCompletions={displayTotal}
          isChristmas={isChristmas}
          size="hero"
        />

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
              style={{ width: `${progressPercent}%` }}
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
