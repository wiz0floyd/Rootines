import {
  LiveTimerSyncPolicy,
  ScheduleDays,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type LiveRoutineSession,
  type LiveSavedStepProgress,
  type Routine,
  type RoutineSegment
} from "@rootines/domain";

export type ActiveTimerStatus = "running" | "paused" | "finished";

export interface SerializableFlexPlan {
  effectiveDurations: Record<string, number>;
  effectiveItemCounts: Record<string, number>;
  shrunkSegmentIds: string[];
  trimmedSegmentIds: string[];
}

export interface ActiveTimerState {
  runId: string;
  householdId: string;
  childId: string;
  childName: string;
  routineSnapshot: Routine;
  status: ActiveTimerStatus;
  currentSegmentIndex: number;
  currentSegmentActiveItems: number;
  totalMillisInSegment: number;
  remainingMillisInSegment: number;
  overtimeMillisInSegment: number;
  segmentEndEpochMillis: number;
  pausedRemainingMillis: number;
  pausedOvertimeMillis: number;
  routineStartEpochMillis: number;
  totalPausedMillis: number;
  pausedAtEpochMillis: number | null;
  effectiveTargetEpochMillis: number | null;
  completedSegmentIds: string[];
  skippedSegmentIds: string[];
  savedProgressBySegment: Record<string, LiveSavedStepProgress>;
  segmentOvertimeMillisById: Record<string, number>;
  flexPlan: SerializableFlexPlan;
  finishedOnTime: boolean;
  hasLiveRoutineChanges: boolean;
  overtimeCuePlayedForSegmentId: string | null;
  revision: number;
  watermarkEpochMillis: number;
  updatedByDeviceId: string;
  updatedByName: string;
  serverClockOffsetMillis: number;
  completionCommitted: boolean;
  excusedStarAwarded: boolean;
  /** Set once the cloud has confirmed this run, so its later removal can be trusted. */
  cloudAcknowledged?: boolean;
}

export interface TimerActor {
  deviceId: string;
  updatedByName: string;
}

export interface StartRoutineRunParams {
  routine: Routine;
  childId: string;
  childName: string;
  deviceId: string;
  updatedByName: string;
  nowEpochMillis?: number;
  serverClockOffsetMillis?: number;
  overrideTargetEpochMillis?: number | null;
}

const MAX_ROUTINE_SEGMENTS = 25;
const ONE_MINUTE_MILLIS = 60_000;
const SIX_HOURS_MILLIS = 6 * 3_600_000;
const ONE_DAY_MILLIS = 24 * 3_600_000;

export function stampLocalActor(
  state: ActiveTimerState,
  actor?: TimerActor
): ActiveTimerState {
  if (!actor) return state;
  const nextDeviceId = actor.deviceId.trim() || state.updatedByDeviceId;
  const nextName = actor.updatedByName.trim() || state.updatedByName;
  if (nextDeviceId === state.updatedByDeviceId && nextName === state.updatedByName) {
    return state;
  }
  return {
    ...state,
    updatedByDeviceId: nextDeviceId,
    updatedByName: nextName
  };
}

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function isoDayOfLocalDate(epochMillis: number): number {
  const jsDay = new Date(epochMillis).getDay();
  return jsDay === 0 ? 7 : jsDay;
}

/**
 * Resolves the scheduled target finish epoch for a routine, rolling targets more than
 * 6 hours in the past forward by 1 day (matching Android TreeGrowthEngine midnight rollover).
 * Honors targetTimeEnabled on both daily (on scheduled days) and one-time routines.
 */
export function resolveScheduledTargetEpochMillis(
  routine: Routine,
  nowEpochMillis: number
): number | null {
  if (!routine.targetTimeEnabled) return null;
  if (!routine.oneTime) {
    const isoDay = isoDayOfLocalDate(nowEpochMillis);
    if (!ScheduleDays.isScheduledForDay(routine.targetDays, isoDay)) {
      return null;
    }
  }
  const nowDate = new Date(nowEpochMillis);
  let target = new Date(
    nowDate.getFullYear(),
    nowDate.getMonth(),
    nowDate.getDate(),
    clampInt(routine.targetHour, 0, 23),
    clampInt(routine.targetMinute, 0, 59),
    0,
    0
  ).getTime();
  if (target < nowEpochMillis - SIX_HOURS_MILLIS) {
    target += ONE_DAY_MILLIS;
  }
  return target;
}

export type FinishChoice = "onTime" | "late" | "none";

/** A scheduled finish time 1 minute to 3 hours ahead can be used without asking. */
export function isInLaunchWindow(targetEpochMillis: number, nowEpochMillis: number): boolean {
  const diff = targetEpochMillis - nowEpochMillis;
  return diff >= 60_000 && diff <= 3 * 3_600_000;
}

/** Finish goal for a grown-up's choice, measured from the moment of the press. */
export function finishChoiceTargetEpochMillis(
  routine: Routine,
  choice: FinishChoice,
  nowEpochMillis: number
): number | null {
  if (choice === "none") return null;
  const total = routine.segments.reduce((sum, seg) => sum + effectivePlannedSeconds(seg), 0);
  const seconds = choice === "late" ? Math.max(120, total - 300) : total;
  return nowEpochMillis + seconds * 1000;
}

function computeEffectiveTargetEpochMillis(
  routine: Routine,
  nowEpochMillis: number
): number | null {
  return resolveScheduledTargetEpochMillis(routine, nowEpochMillis);
}

function computeSecondsUntilDeadline(
  effectiveTargetEpochMillis: number | null,
  nowEpochMillis: number
): number | null {
  if (effectiveTargetEpochMillis === null) return null;
  return Math.max(0, Math.floor((effectiveTargetEpochMillis - nowEpochMillis) / 1000));
}

function buildSavedRemainingSecondsMap(
  savedProgressBySegment: Readonly<Record<string, LiveSavedStepProgress>>
): Record<string, number> {
  const out: Record<string, number> = {};
  for (const [segmentId, progress] of Object.entries(savedProgressBySegment)) {
    out[segmentId] =
      progress.remainingMillis > 0 ? Math.ceil(progress.remainingMillis / 1000) : 0;
  }
  return out;
}

function computeSerializableFlexPlan(params: {
  segments: readonly RoutineSegment[];
  currentIndex: number;
  remainingMillisInSegment: number;
  completedSegmentIds: readonly string[];
  skippedSegmentIds: readonly string[];
  savedProgressBySegment: Readonly<Record<string, LiveSavedStepProgress>>;
  effectiveTargetEpochMillis: number | null;
  nowEpochMillis: number;
}): SerializableFlexPlan {
  const remSec =
    params.remainingMillisInSegment > 0
      ? Math.ceil(params.remainingMillisInSegment / 1000)
      : 0;
  const plan = TreeGrowthEngine.computeFlexSchedule({
    segments: params.segments,
    currentIndex: params.currentIndex,
    remainingCurrentSegmentSeconds: remSec,
    completedIds: new Set(params.completedSegmentIds),
    skippedIds: new Set(params.skippedSegmentIds),
    savedRemainingSecondsById: buildSavedRemainingSecondsMap(params.savedProgressBySegment),
    secondsUntilTargetDeadline: computeSecondsUntilDeadline(
      params.effectiveTargetEpochMillis,
      params.nowEpochMillis
    )
  });
  return {
    effectiveDurations: { ...plan.effectiveDurations },
    effectiveItemCounts: { ...plan.effectiveItemCounts },
    shrunkSegmentIds: Array.from(plan.shrunkSegmentIds),
    trimmedSegmentIds: Array.from(plan.trimmedSegmentIds)
  };
}

function nextWatermark(state: ActiveTimerState, nowEpochMillis: number): number {
  return LiveTimerSyncPolicy.computeNextWatermark(
    nowEpochMillis + state.serverClockOffsetMillis,
    state.watermarkEpochMillis
  );
}

function closePauseWindow(
  state: ActiveTimerState,
  nowEpochMillis: number
): { totalPausedMillis: number; effectiveTargetEpochMillis: number | null } {
  if (state.status !== "paused" || state.pausedAtEpochMillis === null) {
    return {
      totalPausedMillis: state.totalPausedMillis,
      effectiveTargetEpochMillis: state.effectiveTargetEpochMillis
    };
  }
  const pauseDuration = Math.max(0, nowEpochMillis - state.pausedAtEpochMillis);
  return {
    totalPausedMillis: state.totalPausedMillis + pauseDuration,
    // Fixed wall-clock deadlines (e.g. school bus at 8:00 AM) never slide backward when paused.
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis
  };
}

function splitSignedMillis(signedMillis: number): {
  remainingMillis: number;
  overtimeMillis: number;
} {
  if (signedMillis >= 0) {
    return { remainingMillis: signedMillis, overtimeMillis: 0 };
  }
  return { remainingMillis: 0, overtimeMillis: -signedMillis };
}

function createLiveSegmentId(existingIds: ReadonlySet<string>, candidate?: string): string {
  const trimmed = (candidate ?? "").trim();
  if (trimmed.length > 0 && !existingIds.has(trimmed)) return trimmed;
  const cryptoObj = globalThis.crypto;
  const raw =
    cryptoObj && typeof cryptoObj.randomUUID === "function"
      ? cryptoObj.randomUUID().replace(/-/g, "").slice(0, 8)
      : Math.floor(Math.random() * 0xffffffff)
          .toString(16)
          .padStart(8, "0");
  return `live_${raw}`;
}

function findNextPlayableIndex(
  segments: readonly RoutineSegment[],
  currentIndex: number,
  completedIds: ReadonlySet<string>,
  skippedIds: ReadonlySet<string>,
  trimmedIds: ReadonlySet<string>
): number {
  const isPlayable = (seg: RoutineSegment) =>
    !completedIds.has(seg.segmentId) &&
    !skippedIds.has(seg.segmentId) &&
    !trimmedIds.has(seg.segmentId);

  for (let idx = currentIndex + 1; idx < segments.length; idx++) {
    const seg = segments[idx];
    if (seg && isPlayable(seg)) return idx;
  }
  for (let idx = 0; idx < currentIndex; idx++) {
    const seg = segments[idx];
    if (seg && isPlayable(seg)) return idx;
  }
  return -1;
}

function plannedRoutineTotalMillis(segments: readonly RoutineSegment[]): number {
  return segments.reduce((sum, seg) => sum + effectivePlannedSeconds(seg) * 1000, 0);
}

function cloneRoutineSnapshot(routine: Routine): Routine {
  return {
    ...routine,
    targetDays: [...routine.targetDays],
    assignedChildIds: [...routine.assignedChildIds],
    childOnTimeCounts: { ...routine.childOnTimeCounts },
    childTotalCounts: { ...routine.childTotalCounts },
    segments: routine.segments.map((s) => ({ ...s }))
  };
}

export function startRoutineRun(params: StartRoutineRunParams): ActiveTimerState {
  const now = params.nowEpochMillis ?? Date.now();
  const clockOffset = params.serverClockOffsetMillis ?? 0;
  const routineSnapshot = cloneRoutineSnapshot(params.routine);
  const segments = routineSnapshot.segments;
  const effectiveTargetEpochMillis =
    params.overrideTargetEpochMillis !== undefined
      ? params.overrideTargetEpochMillis
      : computeEffectiveTargetEpochMillis(routineSnapshot, now);
  const runId = LiveTimerSyncPolicy.createRunId();
  const watermarkEpochMillis = LiveTimerSyncPolicy.computeNextWatermark(now + clockOffset, 0);

  if (segments.length === 0) {
    return {
      runId,
      householdId: routineSnapshot.householdId,
      childId: params.childId,
      childName: params.childName,
      routineSnapshot,
      status: "finished",
      currentSegmentIndex: 0,
      currentSegmentActiveItems: 0,
      totalMillisInSegment: 0,
      remainingMillisInSegment: 0,
      overtimeMillisInSegment: 0,
      segmentEndEpochMillis: now,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      routineStartEpochMillis: now,
      totalPausedMillis: 0,
      pausedAtEpochMillis: null,
      effectiveTargetEpochMillis,
      completedSegmentIds: [],
      skippedSegmentIds: [],
      savedProgressBySegment: {},
      segmentOvertimeMillisById: {},
      flexPlan: {
        effectiveDurations: {},
        effectiveItemCounts: {},
        shrunkSegmentIds: [],
        trimmedSegmentIds: []
      },
      finishedOnTime: true,
      hasLiveRoutineChanges: false,
      overtimeCuePlayedForSegmentId: null,
      revision: 1,
      watermarkEpochMillis,
      updatedByDeviceId: params.deviceId,
      updatedByName: params.updatedByName,
      serverClockOffsetMillis: clockOffset,
      completionCommitted: false,
      excusedStarAwarded: false
    };
  }

  const preStartPlan = computeSerializableFlexPlan({
    segments,
    currentIndex: -1,
    remainingMillisInSegment: 0,
    completedSegmentIds: [],
    skippedSegmentIds: [],
    savedProgressBySegment: {},
    effectiveTargetEpochMillis,
    nowEpochMillis: now
  });
  const trimmedPreSet = new Set(preStartPlan.trimmedSegmentIds);
  const earliestIdx = findNextPlayableIndex(segments, -1, new Set(), new Set(), trimmedPreSet);
  const firstIndex = earliestIdx >= 0 ? earliestIdx : 0;
  const firstSeg = segments[firstIndex]!;

  const firstDurationSec = firstSeg.flexible
    ? Math.max(
        preStartPlan.effectiveDurations[firstSeg.segmentId] ?? effectivePlannedSeconds(firstSeg),
        30
      )
    : effectivePlannedSeconds(firstSeg);
  const firstItemCount = isCountedFlexSegment(firstSeg)
    ? Math.max(preStartPlan.effectiveItemCounts[firstSeg.segmentId] ?? firstSeg.flexUnitCount, 1)
    : 1;
  const firstDurationMs = firstDurationSec * 1000;

  const flexPlan = computeSerializableFlexPlan({
    segments,
    currentIndex: firstIndex,
    remainingMillisInSegment: firstDurationMs,
    completedSegmentIds: [],
    skippedSegmentIds: [],
    savedProgressBySegment: {},
    effectiveTargetEpochMillis,
    nowEpochMillis: now
  });

  return {
    runId,
    householdId: routineSnapshot.householdId,
    childId: params.childId,
    childName: params.childName,
    routineSnapshot,
    status: "running",
    currentSegmentIndex: firstIndex,
    currentSegmentActiveItems: firstItemCount,
    totalMillisInSegment: firstDurationMs,
    remainingMillisInSegment: firstDurationMs,
    overtimeMillisInSegment: 0,
    segmentEndEpochMillis: now + firstDurationMs,
    pausedRemainingMillis: 0,
    pausedOvertimeMillis: 0,
    routineStartEpochMillis: now,
    totalPausedMillis: 0,
    pausedAtEpochMillis: null,
    effectiveTargetEpochMillis,
    completedSegmentIds: [],
    skippedSegmentIds: [],
    savedProgressBySegment: {},
    segmentOvertimeMillisById: {},
    flexPlan,
    finishedOnTime: false,
    hasLiveRoutineChanges: false,
    overtimeCuePlayedForSegmentId: null,
    revision: 1,
    watermarkEpochMillis,
    updatedByDeviceId: params.deviceId,
    updatedByName: params.updatedByName,
    serverClockOffsetMillis: clockOffset,
    completionCommitted: false,
    excusedStarAwarded: false
  };
}

export function tickActiveTimer(
  state: ActiveTimerState,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status !== "running") return state;
  const { remainingMillis, overtimeMillis } = splitSignedMillis(
    state.segmentEndEpochMillis - nowEpochMillis
  );
  if (
    remainingMillis === state.remainingMillisInSegment &&
    overtimeMillis === state.overtimeMillisInSegment
  ) {
    return state;
  }

  const prevWholeSec = Math.ceil(state.remainingMillisInSegment / 1000);
  const nextWholeSec = Math.ceil(remainingMillis / 1000);
  const flexPlan =
    prevWholeSec !== nextWholeSec || overtimeMillis !== state.overtimeMillisInSegment
      ? computeSerializableFlexPlan({
          segments: state.routineSnapshot.segments,
          currentIndex: state.currentSegmentIndex,
          remainingMillisInSegment: remainingMillis,
          completedSegmentIds: state.completedSegmentIds,
          skippedSegmentIds: state.skippedSegmentIds,
          savedProgressBySegment: state.savedProgressBySegment,
          effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
          nowEpochMillis
        })
      : state.flexPlan;

  return {
    ...state,
    remainingMillisInSegment: remainingMillis,
    overtimeMillisInSegment: overtimeMillis,
    flexPlan
  };
}

export function togglePause(
  state: ActiveTimerState,
  nowEpochMillis: number,
  actor?: TimerActor
): ActiveTimerState {
  if (state.status === "finished") return state;

  if (state.status === "running") {
    const { remainingMillis, overtimeMillis } = splitSignedMillis(
      state.segmentEndEpochMillis - nowEpochMillis
    );
    return stampLocalActor(
      {
        ...state,
        status: "paused",
        remainingMillisInSegment: remainingMillis,
        overtimeMillisInSegment: overtimeMillis,
        pausedRemainingMillis: remainingMillis,
        pausedOvertimeMillis: overtimeMillis,
        pausedAtEpochMillis: nowEpochMillis,
        revision: state.revision + 1,
        watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
      },
      actor
    );
  }

  const { totalPausedMillis, effectiveTargetEpochMillis } = closePauseWindow(state, nowEpochMillis);
  const signedRemaining = state.pausedRemainingMillis - state.pausedOvertimeMillis;
  const { remainingMillis, overtimeMillis } = splitSignedMillis(signedRemaining);
  const flexPlan = computeSerializableFlexPlan({
    segments: state.routineSnapshot.segments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return stampLocalActor(
    {
      ...state,
      status: "running",
      segmentEndEpochMillis: nowEpochMillis + signedRemaining,
      remainingMillisInSegment: remainingMillis,
      overtimeMillisInSegment: overtimeMillis,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      pausedAtEpochMillis: null,
      totalPausedMillis,
      effectiveTargetEpochMillis,
      flexPlan,
      revision: state.revision + 1,
      watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
    },
    actor
  );
}

export function addOneMinute(
  state: ActiveTimerState,
  nowEpochMillis: number,
  actor?: TimerActor
): ActiveTimerState {
  if (state.status === "finished") return state;

  if (state.status === "running") {
    const nextSegmentEnd = state.segmentEndEpochMillis + ONE_MINUTE_MILLIS;
    const { remainingMillis, overtimeMillis } = splitSignedMillis(nextSegmentEnd - nowEpochMillis);
    const flexPlan = computeSerializableFlexPlan({
      segments: state.routineSnapshot.segments,
      currentIndex: state.currentSegmentIndex,
      remainingMillisInSegment: remainingMillis,
      completedSegmentIds: state.completedSegmentIds,
      skippedSegmentIds: state.skippedSegmentIds,
      savedProgressBySegment: state.savedProgressBySegment,
      effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
      nowEpochMillis
    });
    return stampLocalActor(
      {
        ...state,
        totalMillisInSegment: state.totalMillisInSegment + ONE_MINUTE_MILLIS,
        segmentEndEpochMillis: nextSegmentEnd,
        remainingMillisInSegment: remainingMillis,
        overtimeMillisInSegment: overtimeMillis,
        overtimeCuePlayedForSegmentId:
          overtimeMillis === 0 ? null : state.overtimeCuePlayedForSegmentId,
        flexPlan,
        revision: state.revision + 1,
        watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
      },
      actor
    );
  }

  const nextSigned =
    state.pausedRemainingMillis - state.pausedOvertimeMillis + ONE_MINUTE_MILLIS;
  const { remainingMillis, overtimeMillis } = splitSignedMillis(nextSigned);
  const nextTotal = Math.max(state.totalMillisInSegment, remainingMillis);
  const flexPlan = computeSerializableFlexPlan({
    segments: state.routineSnapshot.segments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return stampLocalActor(
    {
      ...state,
      totalMillisInSegment: nextTotal,
      pausedRemainingMillis: remainingMillis,
      pausedOvertimeMillis: overtimeMillis,
      remainingMillisInSegment: remainingMillis,
      overtimeMillisInSegment: overtimeMillis,
      overtimeCuePlayedForSegmentId:
        overtimeMillis === 0 ? null : state.overtimeCuePlayedForSegmentId,
      flexPlan,
      revision: state.revision + 1,
      watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
    },
    actor
  );
}

function advanceCurrentStep(
  state: ActiveTimerState,
  nowEpochMillis: number,
  mode: "complete" | "skip"
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  const currentSeg = segments[state.currentSegmentIndex];
  const { totalPausedMillis, effectiveTargetEpochMillis } = closePauseWindow(state, nowEpochMillis);

  const completedSet = new Set(state.completedSegmentIds);
  const skippedSet = new Set(state.skippedSegmentIds);
  const nextSaved: Record<string, LiveSavedStepProgress> = { ...state.savedProgressBySegment };
  const nextOvertimeById: Record<string, number> = { ...state.segmentOvertimeMillisById };

  if (currentSeg) {
    const overtimeMs =
      state.status === "running"
        ? Math.max(0, nowEpochMillis - state.segmentEndEpochMillis)
        : state.pausedOvertimeMillis;
    delete nextSaved[currentSeg.segmentId];
    if (mode === "complete") {
      completedSet.add(currentSeg.segmentId);
      skippedSet.delete(currentSeg.segmentId);
      if (overtimeMs > 0) {
        nextOvertimeById[currentSeg.segmentId] = overtimeMs;
      }
    } else {
      skippedSet.add(currentSeg.segmentId);
      completedSet.delete(currentSeg.segmentId);
    }
  }

  const completedSegmentIds = Array.from(completedSet);
  const skippedSegmentIds = Array.from(skippedSet);

  const preAdvancePlan = computeSerializableFlexPlan({
    segments,
    currentIndex: -1,
    remainingMillisInSegment: 0,
    completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    effectiveTargetEpochMillis,
    nowEpochMillis
  });
  const trimmedSet = new Set(preAdvancePlan.trimmedSegmentIds);
  const nextIdx = findNextPlayableIndex(
    segments,
    state.currentSegmentIndex,
    completedSet,
    skippedSet,
    trimmedSet
  );

  if (nextIdx < 0) {
    const activeElapsedMillis = Math.max(
      0,
      nowEpochMillis - state.routineStartEpochMillis - totalPausedMillis
    );
    const finishedOnTime =
      completedSegmentIds.length > 0 &&
      TreeGrowthEngine.isOverallRoutineOnTime({
        effectiveTargetEpochMillis,
        completionEpochMillis: nowEpochMillis,
        activeElapsedMillis,
        plannedRoutineMillis: plannedRoutineTotalMillis(segments)
      });
    return {
      ...state,
      status: "finished",
      remainingMillisInSegment: 0,
      overtimeMillisInSegment: 0,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      pausedAtEpochMillis: null,
      totalPausedMillis,
      effectiveTargetEpochMillis,
      completedSegmentIds,
      skippedSegmentIds,
      savedProgressBySegment: nextSaved,
      segmentOvertimeMillisById: nextOvertimeById,
      flexPlan: preAdvancePlan,
      finishedOnTime,
      overtimeCuePlayedForSegmentId: null,
      revision: state.revision + 1,
      watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
    };
  }

  const nextSeg = segments[nextIdx]!;
  const restored = nextSaved[nextSeg.segmentId];
  delete nextSaved[nextSeg.segmentId];

  let nextTotalMs: number;
  let nextRemainingMs: number;
  let nextOvertimeMs: number;
  let nextItemCount: number;

  if (restored) {
    nextTotalMs = restored.totalMillis;
    nextRemainingMs = restored.remainingMillis;
    nextOvertimeMs = restored.overtimeMillis;
    nextItemCount = isCountedFlexSegment(nextSeg)
      ? Math.max(
          Math.floor(restored.remainingMillis / (Math.max(nextSeg.flexUnitSeconds, 1) * 1000)),
          1
        )
      : 1;
  } else {
    const nextDurationSec = nextSeg.flexible
      ? Math.max(
          preAdvancePlan.effectiveDurations[nextSeg.segmentId] ?? effectivePlannedSeconds(nextSeg),
          30
        )
      : effectivePlannedSeconds(nextSeg);
    nextTotalMs = nextDurationSec * 1000;
    nextRemainingMs = nextTotalMs;
    nextOvertimeMs = 0;
    nextItemCount = isCountedFlexSegment(nextSeg)
      ? Math.max(preAdvancePlan.effectiveItemCounts[nextSeg.segmentId] ?? nextSeg.flexUnitCount, 1)
      : 1;
  }

  const nextFlexPlan = computeSerializableFlexPlan({
    segments,
    currentIndex: nextIdx,
    remainingMillisInSegment: nextRemainingMs,
    completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    status: "running",
    currentSegmentIndex: nextIdx,
    currentSegmentActiveItems: nextItemCount,
    totalMillisInSegment: nextTotalMs,
    remainingMillisInSegment: nextRemainingMs,
    overtimeMillisInSegment: nextOvertimeMs,
    segmentEndEpochMillis: nowEpochMillis + nextRemainingMs - nextOvertimeMs,
    pausedRemainingMillis: 0,
    pausedOvertimeMillis: 0,
    pausedAtEpochMillis: null,
    totalPausedMillis,
    effectiveTargetEpochMillis,
    completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    segmentOvertimeMillisById: nextOvertimeById,
    flexPlan: nextFlexPlan,
    overtimeCuePlayedForSegmentId: null,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function completeCurrentStep(
  state: ActiveTimerState,
  nowEpochMillis: number,
  actor?: TimerActor
): ActiveTimerState {
  const next = advanceCurrentStep(state, nowEpochMillis, "complete");
  return next === state ? state : stampLocalActor(next, actor);
}

export function skipCurrentStep(
  state: ActiveTimerState,
  nowEpochMillis: number,
  actor?: TimerActor
): ActiveTimerState {
  const next = advanceCurrentStep(state, nowEpochMillis, "skip");
  return next === state ? state : stampLocalActor(next, actor);
}

export function jumpToStep(
  state: ActiveTimerState,
  targetIndex: number,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  if (
    targetIndex < 0 ||
    targetIndex >= segments.length ||
    targetIndex === state.currentSegmentIndex
  ) {
    return state;
  }

  const { totalPausedMillis, effectiveTargetEpochMillis } = closePauseWindow(state, nowEpochMillis);
  const currentSeg = segments[state.currentSegmentIndex];
  const targetSeg = segments[targetIndex]!;
  const nextSaved: Record<string, LiveSavedStepProgress> = { ...state.savedProgressBySegment };
  const nextOvertimeById: Record<string, number> = { ...state.segmentOvertimeMillisById };
  const completedSet = new Set(state.completedSegmentIds);
  const skippedSet = new Set(state.skippedSegmentIds);

  if (currentSeg && !completedSet.has(currentSeg.segmentId)) {
    const timing =
      state.status === "running"
        ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
        : {
            remainingMillis: state.pausedRemainingMillis,
            overtimeMillis: state.pausedOvertimeMillis
          };
    nextSaved[currentSeg.segmentId] = {
      remainingMillis: timing.remainingMillis,
      overtimeMillis: timing.overtimeMillis,
      totalMillis: state.totalMillisInSegment
    };
  }

  const restoredTarget = nextSaved[targetSeg.segmentId];
  delete nextSaved[targetSeg.segmentId];
  completedSet.delete(targetSeg.segmentId);
  skippedSet.delete(targetSeg.segmentId);
  delete nextOvertimeById[targetSeg.segmentId];

  let nextTotalMs: number;
  let nextRemainingMs: number;
  let nextOvertimeMs: number;
  let nextItemCount: number;

  if (restoredTarget) {
    nextTotalMs = restoredTarget.totalMillis;
    nextRemainingMs = restoredTarget.remainingMillis;
    nextOvertimeMs = restoredTarget.overtimeMillis;
    nextItemCount = isCountedFlexSegment(targetSeg)
      ? Math.max(
          Math.floor(
            restoredTarget.remainingMillis / (Math.max(targetSeg.flexUnitSeconds, 1) * 1000)
          ),
          1
        )
      : 1;
  } else {
    nextTotalMs = effectivePlannedSeconds(targetSeg) * 1000;
    nextRemainingMs = nextTotalMs;
    nextOvertimeMs = 0;
    nextItemCount = isCountedFlexSegment(targetSeg) ? targetSeg.flexUnitCount : 1;
  }

  const completedSegmentIds = Array.from(completedSet);
  const skippedSegmentIds = Array.from(skippedSet);
  const flexPlan = computeSerializableFlexPlan({
    segments,
    currentIndex: targetIndex,
    remainingMillisInSegment: nextRemainingMs,
    completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    status: "running",
    currentSegmentIndex: targetIndex,
    currentSegmentActiveItems: nextItemCount,
    totalMillisInSegment: nextTotalMs,
    remainingMillisInSegment: nextRemainingMs,
    overtimeMillisInSegment: nextOvertimeMs,
    segmentEndEpochMillis: nowEpochMillis + nextRemainingMs - nextOvertimeMs,
    pausedRemainingMillis: 0,
    pausedOvertimeMillis: 0,
    pausedAtEpochMillis: null,
    totalPausedMillis,
    effectiveTargetEpochMillis,
    completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    segmentOvertimeMillisById: nextOvertimeById,
    flexPlan,
    overtimeCuePlayedForSegmentId: null,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function reorderLiveSegments(
  state: ActiveTimerState,
  orderedSegmentIds: readonly string[],
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const currentSegments = state.routineSnapshot.segments;
  const activeSegmentId = currentSegments[state.currentSegmentIndex]?.segmentId;
  const byId = new Map(currentSegments.map((s) => [s.segmentId, s]));
  const seen = new Set<string>();
  const reordered: RoutineSegment[] = [];

  for (const id of orderedSegmentIds) {
    if (seen.has(id)) continue;
    const seg = byId.get(id);
    if (seg) {
      seen.add(id);
      reordered.push(seg);
    }
  }
  for (const seg of currentSegments) {
    if (!seen.has(seg.segmentId)) {
      seen.add(seg.segmentId);
      reordered.push(seg);
    }
  }

  const nextCurrentIndex =
    activeSegmentId !== undefined
      ? Math.max(
          0,
          reordered.findIndex((s) => s.segmentId === activeSegmentId)
        )
      : Math.min(state.currentSegmentIndex, Math.max(0, reordered.length - 1));

  const liveTiming =
    state.status === "running"
      ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
      : {
          remainingMillis: state.pausedRemainingMillis,
          overtimeMillis: state.pausedOvertimeMillis
        };

  const flexPlan = computeSerializableFlexPlan({
    segments: reordered,
    currentIndex: nextCurrentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    routineSnapshot: { ...state.routineSnapshot, segments: reordered },
    currentSegmentIndex: nextCurrentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    overtimeMillisInSegment: liveTiming.overtimeMillis,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function addLiveSegment(
  state: ActiveTimerState,
  segment: RoutineSegment,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const currentSegments = state.routineSnapshot.segments;
  if (currentSegments.length >= MAX_ROUTINE_SEGMENTS) return state;

  const existingIds = new Set(currentSegments.map((s) => s.segmentId));
  const sanitized: RoutineSegment = {
    ...segment,
    segmentId: createLiveSegmentId(existingIds, segment.segmentId),
    title: segment.title.trim().slice(0, 40) || "New Step",
    durationSeconds: clampInt(segment.durationSeconds, 30, 7200)
  };

  const insertIndex = Math.min(state.currentSegmentIndex + 1, currentSegments.length);
  const nextSegments = [
    ...currentSegments.slice(0, insertIndex),
    sanitized,
    ...currentSegments.slice(insertIndex)
  ];

  const liveTiming =
    state.status === "running"
      ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
      : {
          remainingMillis: state.pausedRemainingMillis,
          overtimeMillis: state.pausedOvertimeMillis
        };

  const flexPlan = computeSerializableFlexPlan({
    segments: nextSegments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    routineSnapshot: { ...state.routineSnapshot, segments: nextSegments },
    remainingMillisInSegment: liveTiming.remainingMillis,
    overtimeMillisInSegment: liveTiming.overtimeMillis,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function updateLiveSegmentDuration(
  state: ActiveTimerState,
  segmentId: string,
  newDurationSeconds: number,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  const targetIdx = segments.findIndex((s) => s.segmentId === segmentId);
  if (targetIdx < 0) return state;

  const targetSeg = segments[targetIdx]!;
  const clampedSec = clampInt(newDurationSeconds, 30, 7200);
  const oldPlannedMs = effectivePlannedSeconds(targetSeg) * 1000;

  let updatedSeg: RoutineSegment;
  if (isCountedFlexSegment(targetSeg)) {
    let nextUnitCount = targetSeg.flexUnitCount;
    let nextUnitSeconds = Math.round(clampedSec / Math.max(nextUnitCount, 1));
    if (nextUnitSeconds < 30 && nextUnitCount > 1) {
      nextUnitCount = Math.max(1, Math.floor(clampedSec / 30));
      nextUnitSeconds = Math.max(30, Math.round(clampedSec / nextUnitCount));
    } else {
      nextUnitSeconds = Math.max(30, nextUnitSeconds);
    }
    updatedSeg = {
      ...targetSeg,
      durationSeconds: nextUnitCount * nextUnitSeconds,
      flexUnitCount: nextUnitCount,
      flexUnitSeconds: nextUnitSeconds
    };
  } else {
    updatedSeg = { ...targetSeg, durationSeconds: clampedSec };
  }

  const updatedPlannedMs = effectivePlannedSeconds(updatedSeg) * 1000;
  const deltaMs = updatedPlannedMs - oldPlannedMs;

  const nextSegments = segments.map((s, idx) => (idx === targetIdx ? updatedSeg : s));
  const nextSaved: Record<string, LiveSavedStepProgress> = { ...state.savedProgressBySegment };

  let nextTotalMs = state.totalMillisInSegment;
  let nextSegmentEnd = state.segmentEndEpochMillis;
  let nextPausedRem = state.pausedRemainingMillis;
  let nextPausedOt = state.pausedOvertimeMillis;
  let nextRemainingMs = state.remainingMillisInSegment;
  let nextOvertimeMs = state.overtimeMillisInSegment;
  let nextOvertimeCue = state.overtimeCuePlayedForSegmentId;

  if (targetIdx === state.currentSegmentIndex) {
    nextTotalMs = Math.max(30_000, state.totalMillisInSegment + deltaMs);

    if (state.status === "running") {
      nextSegmentEnd = state.segmentEndEpochMillis + deltaMs;
      const timing = splitSignedMillis(nextSegmentEnd - nowEpochMillis);
      nextRemainingMs = timing.remainingMillis;
      nextOvertimeMs = timing.overtimeMillis;
    } else {
      const signed = state.pausedRemainingMillis - state.pausedOvertimeMillis + deltaMs;
      const timing = splitSignedMillis(signed);
      nextPausedRem = timing.remainingMillis;
      nextPausedOt = timing.overtimeMillis;
      nextRemainingMs = timing.remainingMillis;
      nextOvertimeMs = timing.overtimeMillis;
    }

    if (nextOvertimeMs === 0 && nextOvertimeCue === segmentId) {
      nextOvertimeCue = null;
    }
  } else {
    const saved = nextSaved[segmentId];
    if (saved) {
      const updatedTotalMs = effectivePlannedSeconds(updatedSeg) * 1000;
      const deltaMs = updatedTotalMs - saved.totalMillis;
      const timing = splitSignedMillis(saved.remainingMillis - saved.overtimeMillis + deltaMs);
      nextSaved[segmentId] = {
        remainingMillis: timing.remainingMillis,
        overtimeMillis: timing.overtimeMillis,
        totalMillis: updatedTotalMs
      };
    }
    if (state.status === "running") {
      const timing = splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis);
      nextRemainingMs = timing.remainingMillis;
      nextOvertimeMs = timing.overtimeMillis;
    }
  }

  const flexPlan = computeSerializableFlexPlan({
    segments: nextSegments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: nextRemainingMs,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: nextSaved,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    routineSnapshot: { ...state.routineSnapshot, segments: nextSegments },
    totalMillisInSegment: nextTotalMs,
    segmentEndEpochMillis: nextSegmentEnd,
    pausedRemainingMillis: nextPausedRem,
    pausedOvertimeMillis: nextPausedOt,
    remainingMillisInSegment: nextRemainingMs,
    overtimeMillisInSegment: nextOvertimeMs,
    savedProgressBySegment: nextSaved,
    overtimeCuePlayedForSegmentId: nextOvertimeCue,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function toggleLiveSegmentFlexible(
  state: ActiveTimerState,
  segmentId: string,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  const targetIdx = segments.findIndex((s) => s.segmentId === segmentId);
  if (targetIdx < 0) return state;

  const nextSegments = segments.map((s, idx) =>
    idx === targetIdx ? { ...s, flexible: !s.flexible } : s
  );
  const liveTiming =
    state.status === "running"
      ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
      : {
          remainingMillis: state.pausedRemainingMillis,
          overtimeMillis: state.pausedOvertimeMillis
        };

  const flexPlan = computeSerializableFlexPlan({
    segments: nextSegments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds: state.skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    routineSnapshot: { ...state.routineSnapshot, segments: nextSegments },
    remainingMillisInSegment: liveTiming.remainingMillis,
    overtimeMillisInSegment: liveTiming.overtimeMillis,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function toggleLiveSegmentSkip(
  state: ActiveTimerState,
  segmentId: string,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  const targetIdx = segments.findIndex((s) => s.segmentId === segmentId);
  if (targetIdx < 0 || targetIdx === state.currentSegmentIndex) return state;
  if (state.completedSegmentIds.includes(segmentId)) return state;

  const skippedSet = new Set(state.skippedSegmentIds);
  if (skippedSet.has(segmentId)) {
    skippedSet.delete(segmentId);
  } else {
    skippedSet.add(segmentId);
  }
  const skippedSegmentIds = Array.from(skippedSet);

  const liveTiming =
    state.status === "running"
      ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
      : {
          remainingMillis: state.pausedRemainingMillis,
          overtimeMillis: state.pausedOvertimeMillis
        };

  const flexPlan = computeSerializableFlexPlan({
    segments,
    currentIndex: state.currentSegmentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment: state.savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    skippedSegmentIds,
    remainingMillisInSegment: liveTiming.remainingMillis,
    overtimeMillisInSegment: liveTiming.overtimeMillis,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function removeLiveSegment(
  state: ActiveTimerState,
  segmentId: string,
  nowEpochMillis: number
): ActiveTimerState {
  if (state.status === "finished") return state;
  const segments = state.routineSnapshot.segments;
  if (segments.length <= 1) return state;
  const targetIdx = segments.findIndex((s) => s.segmentId === segmentId);
  if (targetIdx < 0 || targetIdx === state.currentSegmentIndex) return state;
  if (state.completedSegmentIds.includes(segmentId)) return state;

  const activeSegmentId = segments[state.currentSegmentIndex]?.segmentId;
  const nextSegments = segments.filter((s) => s.segmentId !== segmentId);
  const nextCurrentIndex =
    activeSegmentId !== undefined
      ? Math.max(
          0,
          nextSegments.findIndex((s) => s.segmentId === activeSegmentId)
        )
      : Math.min(state.currentSegmentIndex, nextSegments.length - 1);

  const skippedSegmentIds = state.skippedSegmentIds.filter((id) => id !== segmentId);
  const savedProgressBySegment = { ...state.savedProgressBySegment };
  delete savedProgressBySegment[segmentId];
  const segmentOvertimeMillisById = { ...state.segmentOvertimeMillisById };
  delete segmentOvertimeMillisById[segmentId];

  const liveTiming =
    state.status === "running"
      ? splitSignedMillis(state.segmentEndEpochMillis - nowEpochMillis)
      : {
          remainingMillis: state.pausedRemainingMillis,
          overtimeMillis: state.pausedOvertimeMillis
        };

  const flexPlan = computeSerializableFlexPlan({
    segments: nextSegments,
    currentIndex: nextCurrentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    completedSegmentIds: state.completedSegmentIds,
    skippedSegmentIds,
    savedProgressBySegment,
    effectiveTargetEpochMillis: state.effectiveTargetEpochMillis,
    nowEpochMillis
  });

  return {
    ...state,
    routineSnapshot: { ...state.routineSnapshot, segments: nextSegments },
    currentSegmentIndex: nextCurrentIndex,
    remainingMillisInSegment: liveTiming.remainingMillis,
    overtimeMillisInSegment: liveTiming.overtimeMillis,
    skippedSegmentIds,
    savedProgressBySegment,
    segmentOvertimeMillisById,
    flexPlan,
    hasLiveRoutineChanges: true,
    revision: state.revision + 1,
    watermarkEpochMillis: nextWatermark(state, nowEpochMillis)
  };
}

export function formatTimerClock(remainingMillis: number, overtimeMillis: number): string {
  if (overtimeMillis > 0) {
    const totalSeconds = Math.ceil(overtimeMillis / 1000);
    return `+${TreeGrowthEngine.formatDurationMinutesSeconds(totalSeconds)}`;
  }
  const totalSeconds = Math.ceil(Math.max(0, remainingMillis) / 1000);
  return TreeGrowthEngine.formatDurationMinutesSeconds(totalSeconds);
}

export function toLiveRoutineSession(
  state: ActiveTimerState,
  nowEpochMillis: number,
  serverClockCalibrated: boolean = true
): LiveRoutineSession {
  const offset = state.serverClockOffsetMillis;
  return {
    householdId: state.householdId,
    childId: state.childId,
    childName: state.childName,
    routineSnapshot: cloneRoutineSnapshot(state.routineSnapshot),
    status: state.status,
    currentSegmentIndex: state.currentSegmentIndex,
    currentSegmentActiveItems: state.currentSegmentActiveItems,
    totalMillisInSegment: state.totalMillisInSegment,
    segmentEndEpochMillis:
      state.segmentEndEpochMillis > 0 ? state.segmentEndEpochMillis + offset : 0,
    pausedRemainingMillis: state.pausedRemainingMillis,
    pausedOvertimeMillis: state.pausedOvertimeMillis,
    routineStartEpochMillis:
      state.routineStartEpochMillis > 0 ? state.routineStartEpochMillis + offset : 0,
    totalPausedMillis: state.totalPausedMillis,
    effectiveTargetEpochMillis:
      state.effectiveTargetEpochMillis !== null && state.effectiveTargetEpochMillis > 0
        ? state.effectiveTargetEpochMillis + offset
        : 0,
    completedSegmentIds: [...state.completedSegmentIds],
    skippedSegmentIds: [...state.skippedSegmentIds],
    savedProgressBySegment: { ...state.savedProgressBySegment },
    segmentOvertimeMillisById: { ...state.segmentOvertimeMillisById },
    finishedOnTime: state.finishedOnTime,
    hasLiveRoutineChanges: state.hasLiveRoutineChanges,
    updatedByDeviceId: state.updatedByDeviceId,
    updatedByName: state.updatedByName,
    revision: state.revision,
    runId: state.runId,
    watermarkEpochMillis: state.watermarkEpochMillis,
    serverClockCalibrated,
    publishedAtClientEpochMillis: nowEpochMillis
  };
}

export function adoptRemoteLiveSession(
  local: ActiveTimerState | null,
  remote: LiveRoutineSession,
  localClockOffsetMillis: number,
  nowEpochMillis: number
): ActiveTimerState {
  if (local !== null) {
    const localSession = toLiveRoutineSession(local, nowEpochMillis);
    if (!LiveTimerSyncPolicy.shouldAdoptRemoteSession(localSession, remote)) {
      return local;
    }
  }

  const localSegmentEnd = LiveTimerSyncPolicy.resolveLocalSegmentEndEpochMillis(
    remote,
    localClockOffsetMillis
  );
  const localTarget = LiveTimerSyncPolicy.resolveLocalTargetEpochMillis(
    remote,
    localClockOffsetMillis
  );
  const localRoutineStart =
    remote.routineStartEpochMillis > 0 && remote.serverClockCalibrated
      ? remote.routineStartEpochMillis - localClockOffsetMillis
      : remote.routineStartEpochMillis;

  let remainingMillis = 0;
  let overtimeMillis = 0;
  if (remote.status === "running") {
    const timing = splitSignedMillis(localSegmentEnd - nowEpochMillis);
    remainingMillis = timing.remainingMillis;
    overtimeMillis = timing.overtimeMillis;
  } else if (remote.status === "paused") {
    remainingMillis = Math.max(0, remote.pausedRemainingMillis);
    overtimeMillis = Math.max(0, remote.pausedOvertimeMillis);
  }

  const sameRun = local !== null && local.runId === remote.runId;
  const routineSnapshot = cloneRoutineSnapshot(remote.routineSnapshot);
  const flexPlan = computeSerializableFlexPlan({
    segments: routineSnapshot.segments,
    currentIndex: remote.currentSegmentIndex,
    remainingMillisInSegment: remainingMillis,
    completedSegmentIds: remote.completedSegmentIds,
    skippedSegmentIds: remote.skippedSegmentIds,
    savedProgressBySegment: remote.savedProgressBySegment,
    effectiveTargetEpochMillis: localTarget,
    nowEpochMillis
  });

  return {
    runId: remote.runId,
    householdId: remote.householdId,
    childId: remote.childId,
    childName: remote.childName,
    routineSnapshot,
    status: remote.status,
    currentSegmentIndex: remote.currentSegmentIndex,
    currentSegmentActiveItems: remote.currentSegmentActiveItems,
    totalMillisInSegment: remote.totalMillisInSegment,
    remainingMillisInSegment: remainingMillis,
    overtimeMillisInSegment: overtimeMillis,
    segmentEndEpochMillis: localSegmentEnd,
    pausedRemainingMillis: remote.status === "paused" ? remainingMillis : 0,
    pausedOvertimeMillis: remote.status === "paused" ? overtimeMillis : 0,
    routineStartEpochMillis: localRoutineStart,
    totalPausedMillis: remote.totalPausedMillis,
    pausedAtEpochMillis:
      remote.status === "paused"
        ? sameRun && local.status === "paused" && local.pausedAtEpochMillis !== null
          ? local.pausedAtEpochMillis
          : nowEpochMillis
        : null,
    effectiveTargetEpochMillis: localTarget,
    completedSegmentIds: [...remote.completedSegmentIds],
    skippedSegmentIds: [...remote.skippedSegmentIds],
    savedProgressBySegment: { ...remote.savedProgressBySegment },
    segmentOvertimeMillisById: { ...remote.segmentOvertimeMillisById },
    flexPlan,
    finishedOnTime: remote.finishedOnTime,
    hasLiveRoutineChanges: remote.hasLiveRoutineChanges,
    overtimeCuePlayedForSegmentId: sameRun ? local.overtimeCuePlayedForSegmentId : null,
    revision: remote.revision,
    watermarkEpochMillis: remote.watermarkEpochMillis,
    updatedByDeviceId: remote.updatedByDeviceId,
    updatedByName: remote.updatedByName,
    serverClockOffsetMillis: localClockOffsetMillis,
    // A watching phone reports the finish too; the ledger counts each run ID once
    completionCommitted: sameRun ? local.completionCommitted : false,
    excusedStarAwarded: sameRun ? local.excusedStarAwarded : false
  };
}
