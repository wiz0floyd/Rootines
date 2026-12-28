import { useCallback, useEffect, useRef, useState } from "react";
import {
  LiveTimerSyncPolicy,
  StarAdjustmentMath,
  StarAdjustmentReason,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  resolvedRoutineIconKey,
  type LiveRoutineSession,
  type RoutineSegment
} from "@rootines/domain";
import { playCue } from "../../audio/chimeAudioEngine";
import { IconPreview, hasResolvedCustomIcon } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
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
import { LiveCardCustomizeSheet } from "./LiveCardCustomizeSheet";
import { LiveRoutineEditSheet } from "./LiveRoutineEditSheet";
import { RoutineCompleteCelebration } from "./RoutineCompleteCelebration";
import { TimerStepActionSheet } from "./TimerStepActionSheet";
import "../../components/shared.css";
import "./timer.css";

export interface ActiveTimerScreenProps {
  timerState: ActiveTimerState;
  isChristmas: boolean;
  onStateChange: (next: ActiveTimerState, persistToVault?: boolean) => void;
  onExitToHome: () => void;
  onMinimizeToHome?: () => void;
  onSwitchChildSession?: (session: LiveRoutineSession) => void;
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
  onMinimizeToHome,
  onSwitchChildSession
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
  const [actionSheetStepIdx, setActionSheetStepIdx] = useState<number | null>(null);
  const [customizingSegmentId, setCustomizingSegmentId] = useState<string | null>(null);
  const [saveChangesChecked, setSaveChangesChecked] = useState(false);
  const [oneTimeKeptAsDaily, setOneTimeKeptAsDaily] = useState(false);
  const [announcement, setAnnouncement] = useState("");
  const [feedbackToast, setFeedbackToast] = useState<string | null>(null);
  const toastTimerRef = useRef<number | null>(null);

  const showFeedbackToast = useCallback((message: string) => {
    setFeedbackToast(message);
    if (toastTimerRef.current !== null) {
      window.clearTimeout(toastTimerRef.current);
    }
    toastTimerRef.current = window.setTimeout(() => {
      setFeedbackToast(null);
      toastTimerRef.current = null;
    }, 2200);
  }, []);

  useEffect(() => {
    return () => {
      if (toastTimerRef.current !== null) {
        window.clearTimeout(toastTimerRef.current);
      }
    };
  }, []);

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
    showFeedbackToast("+1 minute added");
  };

  const handleCompleteStep = () => {
    const now = Date.now();
    const next = completeCurrentStep(stateRef.current, now);
    commitState(next, true, now);
    playTransitionCue(next, true);
    if (next.status !== "finished") {
      showFeedbackToast("★ Great job!");
    }
  };

  const handlePreviousStep = () => {
    const current = stateRef.current;
    if (current.currentSegmentIndex <= 0) return;
    const now = Date.now();
    const next = jumpToStep(current, current.currentSegmentIndex - 1, now);
    commitState(next, true, now);
    playTransitionCue(next, false);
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

  const handleMarkAlreadyDone = (segmentId: string) => {
    const current = stateRef.current;
    if (current.completedSegmentIds.includes(segmentId)) return;
    const now = Date.now();
    const next: ActiveTimerState = {
      ...current,
      completedSegmentIds: [...current.completedSegmentIds, segmentId],
      skippedSegmentIds: current.skippedSegmentIds.filter((id) => id !== segmentId),
      hasLiveRoutineChanges: true
    };
    commitState(next, true, now);
    showFeedbackToast("★ Marked done!");
  };

  const handleUndoDone = (segmentId: string, jumpToIt: boolean) => {
    const current = stateRef.current;
    const now = Date.now();
    const reopened: ActiveTimerState = {
      ...current,
      completedSegmentIds: current.completedSegmentIds.filter((id) => id !== segmentId),
      hasLiveRoutineChanges: true
    };
    if (jumpToIt) {
      const idx = reopened.routineSnapshot.segments.findIndex((s) => s.segmentId === segmentId);
      if (idx >= 0) {
        const jumped = jumpToStep(reopened, idx, now);
        commitState(jumped, true, now);
        return;
      }
    }
    commitState(reopened, true, now);
  };

  const handleApplyStepLook = (
    segmentId: string,
    patch: { iconKey: string; colorKey: string },
    saveToRoutine: boolean
  ) => {
    const current = stateRef.current;
    const now = Date.now();
    const updatedSegments = current.routineSnapshot.segments.map((seg) =>
      seg.segmentId === segmentId
        ? { ...seg, iconKey: patch.iconKey, colorKey: patch.colorKey }
        : seg
    );
    const updatedSnapshot = { ...current.routineSnapshot, segments: updatedSegments };
    const next: ActiveTimerState = {
      ...current,
      routineSnapshot: updatedSnapshot,
      hasLiveRoutineChanges: true
    };
    commitState(next, true, now);
    if (saveToRoutine && !current.routineSnapshot.oneTime) {
      const latestRoutine = routinesRef.current.find((r) => r.id === current.routineSnapshot.id);
      if (latestRoutine) {
        const syncedSegments = latestRoutine.segments.map((seg) =>
          seg.segmentId === segmentId
            ? { ...seg, iconKey: patch.iconKey, colorKey: patch.colorKey }
            : seg
        );
        void updateRoutine({ ...latestRoutine, segments: syncedSegments });
      }
    }
    showFeedbackToast("Look updated!");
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
  const isFinalWarning = !isOvertime && !isPaused && timerState.remainingMillisInSegment > 0 && timerState.remainingMillisInSegment <= 30_000;
  const completedSet = new Set(timerState.completedSegmentIds);
  const skippedSet = new Set(timerState.skippedSegmentIds);
  const shrunkSet = new Set(timerState.flexPlan.shrunkSegmentIds);
  const trimmedSet = new Set(timerState.flexPlan.trimmedSegmentIds);
  const hasFlexAdjustments = shrunkSet.size > 0 || trimmedSet.size > 0;

  const activeTotalStepsCount = Math.max(
    1,
    segments.filter((s) => !skippedSet.has(s.segmentId) && !trimmedSet.has(s.segmentId)).length
  );
  const completedStepsCount = segments.filter((s) => completedSet.has(s.segmentId)).length;
  const vinePercent = Math.min(100, Math.round((completedStepsCount / activeTotalStepsCount) * 100));

  const otherActiveSessions = Object.values(liveSessions).filter(
    (s) => s.status !== "finished"
  );
  const routineIconKey = resolvedRoutineIconKey(timerState.routineSnapshot);
  const heroColorKey = isOvertime || isFinalWarning ? "coral" : currentSeg?.colorKey || "mint";
  const countedFlexTotal = currentSeg && isCountedFlexSegment(currentSeg) ? Math.max(1, currentSeg.flexUnitCount) : 0;
  const countedFlexActive = Math.min(countedFlexTotal, Math.max(0, timerState.currentSegmentActiveItems));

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
      {/* Multi-child active session switcher when >1 child is running */}
      {otherActiveSessions.length > 1 && onSwitchChildSession && (
        <div
          className="timer-child-switcher"
          role="group"
          aria-label="Active child routines"
          data-testid="timer-child-switcher"
        >
          {otherActiveSessions.map((session) => {
            const isActiveChild = session.childId === timerState.childId;
            const childProfile = children.find((c) => c.id === session.childId);
            return (
              <button
                key={session.childId}
                type="button"
                className="choice-pill timer-child-pill"
                data-pencil-color={childProfile?.colorKey || "mint"}
                aria-pressed={isActiveChild}
                onClick={() => {
                  if (!isActiveChild) onSwitchChildSession(session);
                }}
              >
                <span>{session.childName}</span>
                <span className="timer-child-pill-state">
                  {session.status === "paused" ? "Paused" : "Running"}
                </span>
              </button>
            );
          })}
        </div>
      )}

      {/* Android-parity TimerTopBar */}
      <div className="timer-top-bar">
        <div className="timer-top-row">
          <button
            type="button"
            className="sketch-icon-button"
            aria-label="End Early"
            onClick={() => setIsEndConfirmOpen(true)}
          >
            <svg
              viewBox="0 0 24 24"
              width="21"
              height="21"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.4"
              strokeLinecap="round"
              aria-hidden="true"
            >
              <path d="M18 6L6 18M6 6l12 12" />
            </svg>
          </button>

          <div className="timer-top-center">
            <div className="timer-top-title-line">
              <span
                className="timer-routine-badge"
                data-routine-theme={timerState.routineSnapshot.themeKey || "meadow"}
                aria-hidden="true"
              >
                <IconPreview
                  iconKey={routineIconKey}
                  customIcons={customIcons}
                  size={24}
                  decorative
                />
              </span>
              <h1 className="timer-routine-title">{timerState.routineSnapshot.title}</h1>
            </div>
            <div className="timer-status-strip">
              <span className="badge-pill badge-pill--muted timer-status-pill">
                {timerState.childName}
              </span>
              {timerState.effectiveTargetEpochMillis !== null ? (
                <span
                  className={`badge-pill timer-status-pill ${
                    isOvertime ? "badge-pill--alert" : "badge-pill--muted"
                  }`.trim()}
                >
                  Goal {formatTargetClock(timerState.effectiveTargetEpochMillis)}
                  {hasFlexAdjustments ? " · Flex shortened" : " · On track"}
                </span>
              ) : null}
              {timerState.updatedByDeviceId &&
              timerState.updatedByDeviceId !== deviceId &&
              timerState.updatedByName ? (
                <span className="badge-pill timer-status-pill">
                  Live · Updated by {timerState.updatedByName}
                </span>
              ) : null}
              <span
                className={`badge-pill timer-status-pill ${wakeLock.held ? "" : "badge-pill--muted"}`.trim()}
              >
                <span aria-hidden="true">{wakeLock.held ? "●" : "○"}</span>
                {wakeLockLabel}
              </span>
            </div>
          </div>

          <div className="timer-top-right-actions">
            <button
              type="button"
              className={`sketch-icon-button ${
                timerState.hasLiveRoutineChanges ? "sketch-icon-button--tangerine" : "sketch-icon-button--sky"
              }`}
              aria-label="Edit Steps"
              onClick={() => setIsLiveEditOpen(true)}
            >
              <svg
                viewBox="0 0 24 24"
                width="20"
                height="20"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.1"
                strokeLinecap="round"
                aria-hidden="true"
              >
                <path d="M4 6h16M4 12h16M4 18h16" />
                <circle cx="9" cy="6" r="2" fill="currentColor" />
                <circle cx="15" cy="12" r="2" fill="currentColor" />
                <circle cx="11" cy="18" r="2" fill="currentColor" />
              </svg>
            </button>
            <button
              type="button"
              className={`sketch-icon-button ${
                parentSettings.chimesEnabled ? "sketch-icon-button--mint" : ""
              }`}
              aria-label="Sound chimes"
              aria-pressed={parentSettings.chimesEnabled}
              onClick={() =>
                void updateParentSettings?.({ chimesEnabled: !parentSettings.chimesEnabled })
              }
            >
              {parentSettings.chimesEnabled ? (
                <svg
                  viewBox="0 0 24 24"
                  width="20"
                  height="20"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.1"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                >
                  <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                  <path d="M15.54 8.46a5 5 0 0 1 0 7.07" />
                  <path d="M19.07 4.93a10 10 0 0 1 0 14.14" />
                </svg>
              ) : (
                <svg
                  viewBox="0 0 24 24"
                  width="20"
                  height="20"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.1"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                >
                  <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                  <line x1="23" y1="9" x2="17" y2="15" />
                  <line x1="17" y1="9" x2="23" y2="15" />
                </svg>
              )}
            </button>
          </div>
        </div>
      </div>

      {/* Android-parity ClimbingVineProgressBar */}
      <div
        className="timer-vine-bar"
        role="progressbar"
        aria-label="Overall routine progress"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={vinePercent}
        data-testid="climbing-vine-progress"
      >
        <span className="timer-vine-label" aria-hidden="true">
          🌿 {completedStepsCount}/{activeTotalStepsCount}
        </span>
        <div className="timer-vine-track">
          <div className="timer-vine-fill" style={{ width: `${Math.max(vinePercent, 4)}%` }} />
        </div>
        <span className="timer-vine-star" aria-hidden="true">
          ★
        </span>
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

      {feedbackToast ? (
        <div className="timer-feedback-pill" role="status" data-testid="timer-feedback-pill">
          {feedbackToast}
        </div>
      ) : null}

      {/* Responsive 2-pane split on >= 720px; on phone, HorizontalStepStrip sits ABOVE hero */}
      <div className="timer-layout-grid">
        <div className="timer-path-pane">
          <h2 className="section-heading timer-path-heading">Routine Path</h2>
          <ol className="timer-step-strip" aria-label="Routine steps">
            {segments.map((seg, idx) => {
              const isDone = completedSet.has(seg.segmentId);
              const isSkipped = skippedSet.has(seg.segmentId);
              const isTrimmed = trimmedSet.has(seg.segmentId);
              const isShrunk = shrunkSet.has(seg.segmentId);
              const isCurrent = idx === timerState.currentSegmentIndex;
              const hasSavedProgress = Boolean(timerState.savedProgressBySegment[seg.segmentId]);
              const effectiveSec =
                timerState.flexPlan.effectiveDurations[seg.segmentId] ??
                effectivePlannedSeconds(seg);
              const segColor = seg.colorKey || "mint";

              const chipClasses = [
                "timer-strip-chip",
                isCurrent ? "timer-strip-chip--current" : "",
                isDone ? "timer-strip-chip--done" : "",
                isSkipped || isTrimmed ? "timer-strip-chip--muted" : ""
              ]
                .filter(Boolean)
                .join(" ");

              const statusText = isDone
                ? "✓ Done"
                : isCurrent
                  ? "Now"
                  : isSkipped
                    ? "Skipped"
                    : isTrimmed
                      ? "Trimmed"
                      : hasSavedProgress
                        ? "Paused"
                        : isShrunk
                          ? "Shortened"
                          : TreeGrowthEngine.formatDurationMinutesSeconds(effectiveSec);

              const inner = (
                <>
                  <span className="timer-strip-icon" aria-hidden="true">
                    {isDone ? (
                      <span className="timer-strip-star">★</span>
                    ) : (
                      <IconPreview
                        iconKey={seg.iconKey}
                        customIcons={customIcons}
                        size={26}
                        decorative
                      />
                    )}
                  </span>
                  <span className="timer-strip-text">
                    <span className="timer-strip-title">{seg.title}</span>
                    <span className="timer-strip-meta">{statusText}</span>
                  </span>
                </>
              );

              if (isCurrent) {
                return (
                  <li key={seg.segmentId} className="timer-strip-item">
                    <div
                      className={chipClasses}
                      data-pencil-color={segColor}
                      aria-current="step"
                    >
                      {inner}
                    </div>
                  </li>
                );
              }

              return (
                <li key={seg.segmentId} className="timer-strip-item">
                  <button
                    type="button"
                    className={chipClasses}
                    data-pencil-color={segColor}
                    onClick={() => setActionSheetStepIdx(idx)}
                  >
                    {inner}
                  </button>
                </li>
              );
            })}
          </ol>
        </div>

        <div className="timer-main-pane">
          {currentSeg ? (
            <>
              {/* Android-parity GiantActivityCard tinted with active step's PencilBox color */}
              <div
                className={`story-card timer-card timer-step-hero ${
                  isOvertime ? "timer-step-hero--overtime" : ""
                }`.trim()}
                data-pencil-color={heroColorKey}
              >
                <div className="timer-step-meta">
                  <span className="timer-step-count">
                    Step {Math.min(completedStepsCount + 1, activeTotalStepsCount)} of{" "}
                    {activeTotalStepsCount}
                  </span>
                  {isPaused ? <span className="badge-pill badge-pill--muted">Paused</span> : null}
                  {isOvertime ? (
                    <span className="badge-pill badge-pill--alert" data-testid="overtime-badge">
                      Overtime
                    </span>
                  ) : null}
                  {currentSeg.flexible ? (
                    <span className="badge-pill badge-pill--muted">
                      {countedFlexTotal > 1
                        ? `Flexible · ${countedFlexActive}/${countedFlexTotal}`
                        : "Flexible"}
                    </span>
                  ) : null}
                  <button
                    type="button"
                    className="choice-pill timer-look-pill"
                    aria-label={`Customize look for ${currentSeg.title}`}
                    onClick={() => setCustomizingSegmentId(currentSeg.segmentId)}
                  >
                    <span aria-hidden="true">🎨</span>
                    <span>Look</span>
                  </button>
                </div>

                {/* Giant centered circular colored-pencil medallion */}
                {(() => {
                  const isCustomHeroIcon = hasResolvedCustomIcon(currentSeg.iconKey, customIcons);
                  return (
                    <div
                      className={`timer-hero-medallion ${
                        isCustomHeroIcon ? "timer-hero-medallion--custom" : ""
                      }`.trim()}
                      aria-hidden="true"
                    >
                      <IconPreview
                        iconKey={currentSeg.iconKey}
                        customIcons={customIcons}
                        size={isCustomHeroIcon ? 152 : 104}
                        frameless={isCustomHeroIcon}
                        decorative
                      />
                    </div>
                  );
                })()}

                <h2 className="timer-step-title">{currentSeg.title}</h2>

                {countedFlexTotal > 1 && (
                  <div
                    className="timer-flex-pips"
                    aria-label={`${countedFlexActive} of ${countedFlexTotal} items active`}
                    data-testid="counted-flex-pips"
                  >
                    {Array.from({ length: Math.min(countedFlexTotal, 10) }).map((_, i) => (
                      <span
                        key={i}
                        className={`timer-flex-pip ${
                          i < countedFlexActive ? "timer-flex-pip--filled" : ""
                        }`.trim()}
                        aria-hidden="true"
                      />
                    ))}
                  </div>
                )}

                {/* Bare bold display digits matching Android GiantActivityCard */}
                <div
                  className={`timer-clock ${
                    isOvertime || isFinalWarning ? "timer-clock--overtime" : ""
                  }`.trim()}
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
                      : isFinalWarning
                        ? "Almost time!"
                        : "Time remaining"}
                </p>

                {/* ColoredPencilCountdownBar with optional counted-flex notches */}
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
                      isOvertime || isFinalWarning ? "timer-progress-fill--overtime" : ""
                    }`.trim()}
                    style={{ width: `${progressPercent}%` }}
                  />
                  {countedFlexActive > 1 &&
                    Array.from({ length: countedFlexActive - 1 }).map((_, notchIdx) => (
                      <span
                        key={notchIdx}
                        className="timer-progress-notch"
                        style={{
                          left: `${((notchIdx + 1) / countedFlexActive) * 100}%`
                        }}
                        aria-hidden="true"
                      />
                    ))}
                </div>
              </div>

              {/* Android-parity TimerControlsBar OUTSIDE/BELOW hero card */}
              <div className="timer-controls-bar">
                <button
                  type="button"
                  className="primary-button timer-done-giant-btn"
                  onClick={handleCompleteStep}
                >
                  <span aria-hidden="true">✓</span>
                  <span>Done Step</span>
                </button>

                <div className="timer-controls-trio">
                  {timerState.currentSegmentIndex > 0 ? (
                    <button
                      type="button"
                      className="secondary-button timer-trio-btn"
                      data-pencil-color="sky"
                      onClick={handlePreviousStep}
                    >
                      <span aria-hidden="true">←</span>
                      <span>Previous Step</span>
                    </button>
                  ) : null}
                  <button
                    type="button"
                    className="secondary-button timer-trio-btn timer-trio-btn--pause"
                    data-pencil-color={isPaused ? "mint" : "gold"}
                    aria-pressed={isPaused}
                    onClick={handleTogglePause}
                  >
                    <span aria-hidden="true">{isPaused ? "▶" : "⏸"}</span>
                    <span>{isPaused ? "Resume" : "Pause"}</span>
                  </button>
                  <button
                    type="button"
                    className="secondary-button timer-trio-btn"
                    data-pencil-color="tangerine"
                    onClick={handleAddOneMinute}
                  >
                    <span>+1 Min</span>
                  </button>
                </div>
              </div>
            </>
          ) : null}
        </div>
      </div>

      <LiveRoutineEditSheet
        isOpen={isLiveEditOpen}
        timerState={timerState}
        customIcons={customIcons}
        showMoveButtons={parentSettings.showReorderButtons}
        onClose={() => setIsLiveEditOpen(false)}
        onReorder={handleLiveReorder}
        onUpdateDuration={handleLiveUpdateDuration}
        onAddStep={handleLiveAddStep}
        onToggleFlexible={handleLiveToggleFlexible}
        onToggleSkip={handleLiveToggleSkip}
        onRemoveStep={handleLiveRemoveStep}
      />

      <TimerStepActionSheet
        isOpen={actionSheetStepIdx !== null}
        segment={actionSheetStepIdx !== null ? (segments[actionSheetStepIdx] ?? null) : null}
        segmentIndex={actionSheetStepIdx ?? 0}
        timerState={timerState}
        customIcons={customIcons}
        onClose={() => setActionSheetStepIdx(null)}
        onJumpToStep={handleJumpToStep}
        onMarkAlreadyDone={handleMarkAlreadyDone}
        onUndoDone={handleUndoDone}
        onToggleSkip={handleLiveToggleSkip}
        onUpdateDuration={handleLiveUpdateDuration}
        onCustomizeLook={(seg) => setCustomizingSegmentId(seg.segmentId)}
      />

      <LiveCardCustomizeSheet
        isOpen={customizingSegmentId !== null}
        segment={
          customizingSegmentId !== null
            ? (segments.find((s) => s.segmentId === customizingSegmentId) ?? null)
            : null
        }
        customIcons={customIcons}
        onClose={() => setCustomizingSegmentId(null)}
        onApply={handleApplyStepLook}
      />

      {/* Android-parity 3-way Exit Dialog (Stop Routine / Back to Home / Keep Going) */}
      <ModalSheet
        isOpen={isEndConfirmOpen}
        title={`Leave ${timerState.childName}'s routine?`}
        onClose={() => setIsEndConfirmOpen(false)}
        testId="timer-end-confirm-modal"
        footer={
          <div className="modal-footer-stack">
            {onMinimizeToHome ? (
              <button
                type="button"
                className="secondary-button timer-control-btn"
                onClick={() => {
                  setIsEndConfirmOpen(false);
                  onMinimizeToHome();
                }}
              >
                Back to Home (Keep Running)
              </button>
            ) : null}
            <div className="action-row">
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
        }
      >
        <p className="card-copy">
          You can return to Home while {timerState.childName}&apos;s timer keeps running, or stop
          this run completely without recording a star.
        </p>
      </ModalSheet>

      <div className="visually-hidden" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </section>
  );
}
