import { useCallback, useEffect, useRef, useState } from "react";
import {
  LiveTimerSyncPolicy,
  StarAdjustmentMath,
  StarAdjustmentReason,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type RoutineSegment
} from "@rootines/domain";
import { playCue } from "../../audio/chimeAudioEngine";
import { IconPreview } from "../../components/IconPreview";
import { useRoutineStore } from "../../data/routineStore";
import {
  addLiveSegment,
  addOneMinute,
  adoptRemoteLiveSession,
  completeCurrentStep,
  formatTimerClock,
  jumpToStep,
  removeLiveSegment,
  reorderLiveSegments,
  skipCurrentStep,
  stampLocalActor,
  tickActiveTimer,
  toLiveRoutineSession,
  toggleLiveSegmentFlexible,
  toggleLiveSegmentSkip,
  togglePause,
  updateLiveSegmentDuration,
  type ActiveTimerState
} from "../../timer/timerEngine";
import { useWakeLock } from "../../timer/wakeLock";
import { LiveRoutineEditSheet } from "./LiveRoutineEditSheet";
import { RoutineCompleteCelebration } from "./RoutineCompleteCelebration";
import "../../components/shared.css";
import "./timer.css";

export interface ActiveTimerScreenProps {
  timerState: ActiveTimerState;
  isChristmas: boolean;
  onStateChange: (next: ActiveTimerState, persistToVault?: boolean) => void;
  onExitToHome: () => void;
  onMinimizeToHome?: () => void;
}

function formatTargetClock(epochMillis: number): string {
  try {
    return new Date(epochMillis).toLocaleTimeString([], {
      hour: "numeric",
      minute: "2-digit"
    });
  } catch {
    const d = new Date(epochMillis);
    const hours = d.getHours();
    const minutes = String(d.getMinutes()).padStart(2, "0");
    const period = hours >= 12 ? "PM" : "AM";
    const displayHour = hours % 12 === 0 ? 12 : hours % 12;
    return `${displayHour}:${minutes} ${period}`;
  }
}

export function ActiveTimerScreen({
  timerState,
  isChristmas,
  onStateChange,
  onExitToHome,
  onMinimizeToHome
}: ActiveTimerScreenProps) {
  const {
    authUser,
    customIcons,
    children,
    routines,
    parentSettings,
    liveSessions,
    deviceId,
    recordRoutineCompletion,
    adjustChildStars,
    updateRoutine,
    deleteRoutine,
    updateParentSettings,
    publishLiveSession,
    clearLiveSession,
    serverClockOffsetMillis,
    serverClockCalibrated
  } = useRoutineStore();

  const [isLiveEditOpen, setIsLiveEditOpen] = useState(false);
  const [isEndConfirmOpen, setIsEndConfirmOpen] = useState(false);
  const [saveChangesChecked, setSaveChangesChecked] = useState(false);
  const [oneTimeKeptAsDaily, setOneTimeKeptAsDaily] = useState(false);
  const [announcement, setAnnouncement] = useState("");

  const stateRef = useRef<ActiveTimerState>(timerState);
  stateRef.current = timerState;

  const committedRunIdRef = useRef<string | null>(
    timerState.completionCommitted ? timerState.runId : null
  );
  const completionPromiseRef = useRef<Promise<void> | null>(null);
  const preExcuseCountsRef = useRef<{ onTime: number; total: number } | null>(null);
  const preRunOnTimeRef = useRef<{ runId: string; onTime: number } | null>(null);
  const childrenRef = useRef(children);
  childrenRef.current = children;
  const routinesRef = useRef(routines ?? []);
  routinesRef.current = routines ?? [];

  // Capture baseline on-time star count per runId before completion commits
  if (
    preRunOnTimeRef.current?.runId !== timerState.runId &&
    !timerState.completionCommitted
  ) {
    const child = children.find((c) => c.id === timerState.childId);
    preRunOnTimeRef.current = {
      runId: timerState.runId,
      onTime: child?.onTimeCompletions ?? 0
    };
  }

  // Reset per-run celebration flags when switching to a brand-new runId
  const lastRunIdRef = useRef(timerState.runId);
  useEffect(() => {
    if (lastRunIdRef.current !== timerState.runId) {
      lastRunIdRef.current = timerState.runId;
      committedRunIdRef.current = timerState.completionCommitted ? timerState.runId : null;
      completionPromiseRef.current = null;
      preExcuseCountsRef.current = null;
      setSaveChangesChecked(false);
      setOneTimeKeptAsDaily(false);
    }
  }, [timerState.completionCommitted, timerState.runId]);

  const onStateChangeRef = useRef(onStateChange);
  onStateChangeRef.current = onStateChange;

  const wakeLock = useWakeLock(timerState.status === "running");

  const wakeLockLabel = wakeLock.held
    ? "Screen Awake"
    : !wakeLock.supported
      ? "Standard Screen"
      : timerState.status === "paused"
        ? "Awake Paused"
        : "Standard Screen";

  const commitState = useCallback(
    (
      next: ActiveTimerState,
      publishSession = false,
      nowEpochMillis = Date.now(),
      persistToVault = true
    ) => {
      const stamped = publishSession
        ? stampLocalActor(next, {
            deviceId,
            updatedByName: authUser?.displayName ?? "Parent"
          })
        : next;
      stateRef.current = stamped;
      onStateChangeRef.current(stamped, persistToVault);
      if (publishSession) {
        const synced =
          serverClockOffsetMillis !== stamped.serverClockOffsetMillis
            ? { ...stamped, serverClockOffsetMillis }
            : stamped;
        void Promise.resolve(
          publishLiveSession(
            toLiveRoutineSession(synced, nowEpochMillis, serverClockCalibrated)
          )
        ).then((result) => {
          if (result && !result.applied && result.serverSession) {
            const reconciled = adoptRemoteLiveSession(
              stateRef.current,
              result.serverSession,
              serverClockOffsetMillis,
              Date.now(),
              deviceId
            );
            if (reconciled !== stateRef.current) {
              stateRef.current = reconciled;
              onStateChangeRef.current(reconciled, true);
            }
          }
        });
      }
    },
    [
      authUser?.displayName,
      deviceId,
      publishLiveSession,
      serverClockCalibrated,
      serverClockOffsetMillis
    ]
  );

  // Adopt newer remote live session updates in real time without re-publishing
  const remoteSession = liveSessions[timerState.childId];
  useEffect(() => {
    if (!remoteSession) return;
    // Ignore echoes authored by this same device so in-flight ticks aren't jittered
    if (remoteSession.updatedByDeviceId && remoteSession.updatedByDeviceId === deviceId) {
      return;
    }
    const current = stateRef.current;
    const localWire = toLiveRoutineSession(current, Date.now(), serverClockCalibrated);
    if (!LiveTimerSyncPolicy.shouldAdoptRemoteSession(localWire, remoteSession)) {
      return;
    }
    const adopted = adoptRemoteLiveSession(
      current,
      remoteSession,
      serverClockOffsetMillis,
      Date.now(),
      deviceId
    );
    if (adopted !== current) {
      stateRef.current = adopted;
      onStateChangeRef.current(adopted, true);
    }
  }, [deviceId, remoteSession, serverClockCalibrated, serverClockOffsetMillis]);

  // 250ms tick interval + instant visibilitychange recalculation while running
  useEffect(() => {
    if (timerState.status !== "running") return;

    const runTick = () => {
      const current = stateRef.current;
      if (current.status !== "running") return;
      const now = Date.now();
      let next = tickActiveTimer(current, now);
      let enteredOvertime = false;
      const currentSeg = next.routineSnapshot.segments[next.currentSegmentIndex];
      if (
        currentSeg &&
        next.overtimeMillisInSegment > 0 &&
        next.overtimeCuePlayedForSegmentId !== currentSeg.segmentId
      ) {
        enteredOvertime = true;
        next = {
          ...next,
          overtimeCuePlayedForSegmentId: currentSeg.segmentId
        };
        void playCue("overtime", {
          isChristmas,
          enabled: parentSettings.chimesEnabled
        });
        setAnnouncement(
          `${currentSeg.title} is now in gentle overtime. Take your time.`
        );
      }
      if (next !== current) {
        // Only persist to IndexedDB on structural changes (e.g. entering overtime), not 4x/sec ticks
        commitState(next, false, now, enteredOvertime);
      }
    };

    const intervalId = window.setInterval(runTick, 250);
    const handleVisibilityChange = () => {
      if (document.visibilityState === "visible") {
        runTick();
      }
    };
    document.addEventListener("visibilitychange", handleVisibilityChange);

    return () => {
      window.clearInterval(intervalId);
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    };
  }, [commitState, isChristmas, parentSettings.chimesEnabled, timerState.status]);

  // Commit routine completion strictly ONCE when entering finished status (daily routines only)
  useEffect(() => {
    if (timerState.status !== "finished" || timerState.completionCommitted) {
      return;
    }
    if (committedRunIdRef.current === timerState.runId) {
      return;
    }
    committedRunIdRef.current = timerState.runId;

    if (timerState.routineSnapshot.oneTime) {
      preExcuseCountsRef.current = null;
      const latest = stateRef.current;
      if (latest.runId === timerState.runId && !latest.completionCommitted) {
        commitState({ ...latest, completionCommitted: true }, false);
      }
      return;
    }

    const childBefore = childrenRef.current.find((c) => c.id === timerState.childId);
    if (childBefore) {
      preExcuseCountsRef.current = {
        onTime: childBefore.onTimeCompletions + (timerState.finishedOnTime ? 1 : 0),
        total: childBefore.totalCompletions + 1
      };
    } else {
      preExcuseCountsRef.current = null;
    }

    const routineId = timerState.routineSnapshot.id;
    const finishedOnTime = timerState.finishedOnTime;
    const childId = timerState.childId;

    let completionTask: Promise<void> | null = null;
    completionTask = (async () => {
      try {
        await recordRoutineCompletion(routineId, finishedOnTime, childId);
        const latest = stateRef.current;
        if (latest.runId === timerState.runId && !latest.completionCommitted) {
          commitState({ ...latest, completionCommitted: true }, false);
        }
      } finally {
        if (completionPromiseRef.current === completionTask) {
          completionPromiseRef.current = null;
        }
      }
    })();
    completionPromiseRef.current = completionTask;
    void completionTask;
  }, [
    commitState,
    recordRoutineCompletion,
    timerState.childId,
    timerState.completionCommitted,
    timerState.finishedOnTime,
    timerState.routineSnapshot.id,
    timerState.routineSnapshot.oneTime,
    timerState.runId,
    timerState.status
  ]);

  const handleToggleExcusedStar = useCallback(
    async (awarded: boolean) => {
      if (completionPromiseRef.current) {
        await completionPromiseRef.current;
      }
      const current = stateRef.current;
      const latestChild = childrenRef.current.find((c) => c.id === current.childId);
      if (!latestChild) return;

      if (!preExcuseCountsRef.current) {
        preExcuseCountsRef.current = current.excusedStarAwarded
          ? {
              onTime: Math.max(0, latestChild.onTimeCompletions - 1),
              total: latestChild.totalCompletions
            }
          : {
              onTime: latestChild.onTimeCompletions,
              total: latestChild.totalCompletions
            };
      }

      const baseline = preExcuseCountsRef.current;
      if (awarded) {
        const targetOnTime = Math.min(StarAdjustmentMath.MAX_STARS, baseline.onTime + 1);
        const targetTotal = Math.max(baseline.total, targetOnTime);
        await adjustChildStars(
          current.childId,
          targetOnTime,
          targetTotal,
          StarAdjustmentReason.OUTSIDE_FACTOR
        );
        void playCue("starPop", {
          isChristmas,
          enabled: parentSettings.chimesEnabled
        });
      } else {
        await adjustChildStars(
          current.childId,
          baseline.onTime,
          baseline.total,
          StarAdjustmentReason.CORRECTION
        );
      }

      commitState({ ...stateRef.current, excusedStarAwarded: awarded }, false);
    },
    [adjustChildStars, commitState, isChristmas, parentSettings.chimesEnabled]
  );

  const handleKeepOneTimeAsDaily = useCallback(async () => {
    const current = stateRef.current;
    if (!current.routineSnapshot.oneTime || oneTimeKeptAsDaily) return;
    const promoted = { ...current.routineSnapshot, oneTime: false };
    await updateRoutine(promoted);
    await recordRoutineCompletion(promoted.id, current.finishedOnTime, current.childId);
    setOneTimeKeptAsDaily(true);
    commitState(
      {
        ...stateRef.current,
        routineSnapshot: promoted,
        hasLiveRoutineChanges: false,
        completionCommitted: true
      },
      false
    );
  }, [commitState, oneTimeKeptAsDaily, recordRoutineCompletion, updateRoutine]);

  const handleExit = useCallback(() => {
    const current = stateRef.current;
    const shouldSaveLive =
      current.status === "finished" &&
      saveChangesChecked &&
      current.hasLiveRoutineChanges &&
      !current.routineSnapshot.oneTime;
    const shouldDeleteUnpromotedOneTime =
      current.status === "finished" &&
      current.routineSnapshot.oneTime &&
      !oneTimeKeptAsDaily;

    void (async () => {
      if (completionPromiseRef.current) {
        await completionPromiseRef.current;
      }
      if (shouldSaveLive) {
        const latestRoutine = routinesRef.current.find(
          (r) => r.id === current.routineSnapshot.id
        );
        const routineToSave = latestRoutine
          ? {
              ...latestRoutine,
              segments: current.routineSnapshot.segments
            }
          : current.routineSnapshot;
        await updateRoutine(routineToSave);
      } else if (shouldDeleteUnpromotedOneTime) {
        await deleteRoutine(current.routineSnapshot.id);
      }
      await clearLiveSession(current.childId);
    })();
    onExitToHome();
  }, [clearLiveSession, deleteRoutine, oneTimeKeptAsDaily, onExitToHome, saveChangesChecked, updateRoutine]);

  const playTransitionCue = useCallback(
    (next: ActiveTimerState, completedStep = false) => {
      if (next.status === "finished") {
        void playCue(next.finishedOnTime ? "celebration" : "celebrationLate", {
          isChristmas,
          enabled: parentSettings.chimesEnabled
        });
        setAnnouncement(`${next.routineSnapshot.title} complete!`);
        return;
      }
      const nextSeg = next.routineSnapshot.segments[next.currentSegmentIndex];
      void playCue(completedStep ? "starPop" : nextSeg?.soundCue || "chime", {
        isChristmas,
        enabled: parentSettings.chimesEnabled
      });
      if (nextSeg) {
        setAnnouncement(`Now on step ${next.currentSegmentIndex + 1}: ${nextSeg.title}.`);
      }
    },
    [isChristmas, parentSettings.chimesEnabled]
  );

  const handleTogglePause = () => {
    const now = Date.now();
    const next = togglePause(stateRef.current, now);
    commitState(next, true, now);
    setAnnouncement(next.status === "paused" ? "Timer paused." : "Timer resumed.");
  };

  const handleAddOneMinute = () => {
    const now = Date.now();
    const next = addOneMinute(stateRef.current, now);
    commitState(next, true, now);
    setAnnouncement("Added one minute to current step.");
  };

  const handleCompleteStep = () => {
    const now = Date.now();
    const next = completeCurrentStep(stateRef.current, now);
    commitState(next, true, now);
    playTransitionCue(next, true);
  };

  const handlePreviousStep = () => {
    const current = stateRef.current;
    if (current.currentSegmentIndex <= 0) return;
    const now = Date.now();
    const next = jumpToStep(current, current.currentSegmentIndex - 1, now);
    commitState(next, true, now);
    playTransitionCue(next, false);
  };

  const handleSkipStep = () => {
    const now = Date.now();
    const next = skipCurrentStep(stateRef.current, now);
    commitState(next, true, now);
    playTransitionCue(next);
  };

  const handleJumpToStep = (targetIndex: number) => {
    const now = Date.now();
    const next = jumpToStep(stateRef.current, targetIndex, now);
    if (next === stateRef.current) return;
    commitState(next, true, now);
    playTransitionCue(next);
  };

  const handleLiveReorder = (orderedIds: string[]) => {
    const now = Date.now();
    const next = reorderLiveSegments(stateRef.current, orderedIds, now);
    commitState(next, true, now);
  };

  const handleLiveUpdateDuration = (segmentId: string, seconds: number) => {
    const now = Date.now();
    const next = updateLiveSegmentDuration(stateRef.current, segmentId, seconds, now);
    commitState(next, true, now);
  };

  const handleLiveAddStep = (segment: RoutineSegment) => {
    const now = Date.now();
    const next = addLiveSegment(stateRef.current, segment, now);
    commitState(next, true, now);
  };

  const handleLiveToggleFlexible = (segmentId: string) => {
    const now = Date.now();
    const next = toggleLiveSegmentFlexible(stateRef.current, segmentId, now);
    commitState(next, true, now);
  };

  const handleLiveToggleSkip = (segmentId: string) => {
    const now = Date.now();
    const next = toggleLiveSegmentSkip(stateRef.current, segmentId, now);
    commitState(next, true, now);
  };

  const handleLiveRemoveStep = (segmentId: string) => {
    const now = Date.now();
    const next = removeLiveSegment(stateRef.current, segmentId, now);
    commitState(next, true, now);
  };

  if (timerState.status === "finished") {
    return (
      <RoutineCompleteCelebration
        timerState={timerState}
        isChristmas={isChristmas}
        onBackToHome={handleExit}
        onToggleExcusedStar={handleToggleExcusedStar}
        previousOnTimeCount={
          preRunOnTimeRef.current?.runId === timerState.runId
            ? preRunOnTimeRef.current.onTime
            : undefined
        }
        saveChangesChecked={saveChangesChecked}
        onToggleSaveChanges={() => setSaveChangesChecked((prev) => !prev)}
        oneTimeKeptAsDaily={oneTimeKeptAsDaily}
        onKeepOneTimeAsDaily={handleKeepOneTimeAsDaily}
      />
    );
  }

  const segments = timerState.routineSnapshot.segments;
  const currentSeg = segments[timerState.currentSegmentIndex];
  const isPaused = timerState.status === "paused";
  const isOvertime = timerState.overtimeMillisInSegment > 0;
  const completedSet = new Set(timerState.completedSegmentIds);
  const skippedSet = new Set(timerState.skippedSegmentIds);
  const shrunkSet = new Set(timerState.flexPlan.shrunkSegmentIds);
  const trimmedSet = new Set(timerState.flexPlan.trimmedSegmentIds);
  const hasFlexAdjustments = shrunkSet.size > 0 || trimmedSet.size > 0;

  const progressPercent = isOvertime
    ? 100
    : timerState.totalMillisInSegment > 0
      ? Math.min(
          100,
          Math.max(
            0,
            Math.round(
              ((timerState.totalMillisInSegment - timerState.remainingMillisInSegment) /
                timerState.totalMillisInSegment) *
                100
            )
          )
        )
      : 0;

  return (
    <section
      className="timer-screen"
      aria-label={`${timerState.routineSnapshot.title} active timer`}
    >
      <div className="story-card timer-card">
        <div className="timer-header-top">
          <div className="timer-meta-pills">
            <span className="badge-pill badge-pill--muted">{timerState.childName}</span>
            {timerState.effectiveTargetEpochMillis !== null ? (
              <span className="badge-pill badge-pill--muted">
                By {formatTargetClock(timerState.effectiveTargetEpochMillis)}
              </span>
            ) : null}
            {timerState.updatedByDeviceId &&
            timerState.updatedByDeviceId !== deviceId &&
            timerState.updatedByName ? (
              <span className="badge-pill">
                Live · Updated by {timerState.updatedByName}
              </span>
            ) : null}
          </div>
          <span
            className={`badge-pill ${wakeLock.held ? "" : "badge-pill--muted"}`.trim()}
          >
            <span aria-hidden="true">{wakeLock.held ? "●" : "○"}</span>
            {wakeLockLabel}
          </span>
        </div>

        <h1 className="timer-routine-title">{timerState.routineSnapshot.title}</h1>

        <div className="action-row">
          {onMinimizeToHome ? (
            <button
              type="button"
              className="secondary-button"
              onClick={onMinimizeToHome}
            >
              Minimize
            </button>
          ) : null}
          <button
            type="button"
            className="choice-pill"
            aria-pressed={!parentSettings.chimesEnabled}
            onClick={() =>
              void updateParentSettings?.({ chimesEnabled: !parentSettings.chimesEnabled })
            }
          >
            <span aria-hidden="true">{parentSettings.chimesEnabled ? "🔔" : "🔇"}</span>
            <span>{parentSettings.chimesEnabled ? "Sound On" : "Muted"}</span>
          </button>
          {timerState.currentSegmentIndex > 0 ? (
            <button
              type="button"
              className="secondary-button"
              onClick={handlePreviousStep}
            >
              Previous Step
            </button>
          ) : null}
        </div>
      </div>

      {hasFlexAdjustments ? (
        <div className="inline-alert" role="status">
          <span>
            Flexible steps adjusted to help finish on time
            {shrunkSet.size > 0 ? ` (${shrunkSet.size} shortened)` : ""}
            {trimmedSet.size > 0 ? ` (${trimmedSet.size} trimmed)` : ""}.
          </span>
        </div>
      ) : null}

      {currentSeg ? (
        <div className="story-card timer-card timer-step-hero">
          <div className="timer-step-meta">
            <span className="timer-step-count">
              Step {timerState.currentSegmentIndex + 1} of {segments.length}
            </span>
            {isPaused ? <span className="badge-pill badge-pill--muted">Paused</span> : null}
            {isOvertime ? <span className="badge-pill badge-pill--alert">Overtime</span> : null}
            {currentSeg.flexible ? (
              <span className="badge-pill badge-pill--muted">
                {isCountedFlexSegment(currentSeg)
                  ? `Flexible · ${timerState.currentSegmentActiveItems} ${
                      timerState.currentSegmentActiveItems === 1 ? "item" : "items"
                    }`
                  : "Flexible"}
              </span>
            ) : null}
          </div>

          <div className="timer-step-identity">
            <IconPreview
              iconKey={currentSeg.iconKey}
              customIcons={customIcons}
              size={56}
              decorative
            />
            <h2 className="timer-step-title">{currentSeg.title}</h2>
          </div>

          <div
            className={`timer-clock-panel ${
              isOvertime
                ? "timer-clock-panel--overtime"
                : isPaused
                  ? "timer-clock-panel--paused"
                  : ""
            }`.trim()}
          >
            <div
              className={`timer-clock ${isOvertime ? "timer-clock--overtime" : ""}`.trim()}
              data-testid="timer-clock"
              aria-live="off"
            >
              {formatTimerClock(
                timerState.remainingMillisInSegment,
                timerState.overtimeMillisInSegment
              )}
            </div>
            <p
              className={`timer-clock-caption ${
                isOvertime ? "timer-clock-caption--overtime" : ""
              }`.trim()}
            >
              {isOvertime
                ? "Counting gently upward past planned time"
                : isPaused
                  ? "Timer paused"
                  : "Time remaining"}
            </p>
          </div>

          <div
            className="timer-progress-track"
            role="progressbar"
            aria-label={`Progress for ${currentSeg.title}`}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={progressPercent}
          >
            <div
              className={`timer-progress-fill ${
                isOvertime ? "timer-progress-fill--overtime" : ""
              }`.trim()}
              style={{ width: `${progressPercent}%` }}
            />
          </div>

          <div className="timer-controls-primary">
            <button
              type="button"
              className="secondary-button timer-control-btn"
              aria-pressed={isPaused}
              onClick={handleTogglePause}
            >
              {isPaused ? "Resume" : "Pause"}
            </button>
            <button
              type="button"
              className="primary-button timer-control-btn"
              onClick={handleCompleteStep}
            >
              Done Step
            </button>
          </div>

          <div className="timer-controls-secondary">
            <button
              type="button"
              className="secondary-button timer-control-btn"
              onClick={handleAddOneMinute}
            >
              +1 Min
            </button>
            <button
              type="button"
              className="secondary-button timer-control-btn"
              onClick={handleSkipStep}
            >
              Skip
            </button>
            <button
              type="button"
              className="secondary-button timer-control-btn"
              onClick={() => setIsLiveEditOpen(true)}
            >
              Edit Steps
            </button>
            <button
              type="button"
              className="danger-button timer-control-btn"
              onClick={() => setIsEndConfirmOpen(true)}
            >
              End Early
            </button>
          </div>

          {isEndConfirmOpen ? (
            <div
              className="timer-end-confirm"
              role="alertdialog"
              aria-labelledby="timer-end-confirm-heading"
              aria-describedby="timer-end-confirm-desc"
            >
              <h3 id="timer-end-confirm-heading" className="timer-end-confirm-title">
                End this routine early?
              </h3>
              <p id="timer-end-confirm-desc" className="timer-end-confirm-copy">
                Your progress in this run will stop and no star will be recorded.
              </p>
              <div className="timer-end-confirm-actions">
                <button
                  type="button"
                  className="secondary-button timer-control-btn"
                  onClick={() => setIsEndConfirmOpen(false)}
                >
                  Keep Going
                </button>
                <button
                  type="button"
                  className="danger-button timer-control-btn"
                  onClick={handleExit}
                >
                  End Routine
                </button>
              </div>
            </div>
          ) : null}
        </div>
      ) : null}

      <div className="story-card timer-card">
        <h2 className="section-heading">Step Queue</h2>
        <ol className="timer-queue">
          {segments.map((seg, idx) => {
            const isDone = completedSet.has(seg.segmentId);
            const isSkipped = skippedSet.has(seg.segmentId);
            const isTrimmed = trimmedSet.has(seg.segmentId);
            const isShrunk = shrunkSet.has(seg.segmentId);
            const isCurrent = idx === timerState.currentSegmentIndex;
            const effectiveSec =
              timerState.flexPlan.effectiveDurations[seg.segmentId] ??
              effectivePlannedSeconds(seg);

            const statusBadge = isDone ? (
              <span className="badge-pill">✓ Done</span>
            ) : isCurrent ? (
              <span className="badge-pill">Current</span>
            ) : isSkipped ? (
              <span className="badge-pill badge-pill--muted">Skipped</span>
            ) : isTrimmed ? (
              <span className="badge-pill badge-pill--muted">Trimmed</span>
            ) : isShrunk ? (
              <span className="badge-pill badge-pill--muted">Shortened</span>
            ) : (
              <span className="badge-pill badge-pill--muted">Up Next</span>
            );

            const content = (
              <>
                <span className="timer-queue-leading">
                  <IconPreview
                    iconKey={seg.iconKey}
                    customIcons={customIcons}
                    size={28}
                    decorative
                  />
                  <span className="timer-queue-title">{seg.title}</span>
                </span>
                <span className="timer-queue-trailing">
                  <span className="timer-queue-duration">
                    {TreeGrowthEngine.formatDurationMinutesSeconds(
                      isTrimmed ? 0 : effectiveSec
                    )}
                  </span>
                  {statusBadge}
                </span>
              </>
            );

            if (isDone) {
              return (
                <li key={seg.segmentId} className="timer-queue-item">
                  <div className="timer-queue-row timer-queue-row--done">{content}</div>
                </li>
              );
            }

            if (isCurrent) {
              return (
                <li key={seg.segmentId} className="timer-queue-item">
                  <div
                    className="timer-queue-row timer-queue-row--current"
                    aria-current="step"
                  >
                    {content}
                  </div>
                </li>
              );
            }

            return (
              <li key={seg.segmentId} className="timer-queue-item">
                <button
                  type="button"
                  className="timer-queue-button"
                  onClick={() => handleJumpToStep(idx)}
                >
                  {content}
                </button>
              </li>
            );
          })}
        </ol>
      </div>

      <LiveRoutineEditSheet
        isOpen={isLiveEditOpen}
        timerState={timerState}
        customIcons={customIcons}
        onClose={() => setIsLiveEditOpen(false)}
        onReorder={handleLiveReorder}
        onUpdateDuration={handleLiveUpdateDuration}
        onAddStep={handleLiveAddStep}
        onToggleFlexible={handleLiveToggleFlexible}
        onToggleSkip={handleLiveToggleSkip}
        onRemoveStep={handleLiveRemoveStep}
      />

      <div className="visually-hidden" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </section>
  );
}
