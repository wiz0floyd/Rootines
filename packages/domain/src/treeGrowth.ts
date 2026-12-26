import {
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type RoutineSegment
} from "./models.js";

export type TreeStageId =
  | "tiny_seed"
  | "little_sprout"
  | "happy_sapling"
  | "leafy_tree"
  | "blooming_orchard"
  | "starlight_tree";

export interface TreeStage {
  readonly id: TreeStageId;
  readonly title: string;
  readonly subtitle: string;
  readonly minOnTimeCompletions: number;
  readonly nextMilestone: number | null;
}

export const TREE_STAGES: readonly TreeStage[] = [
  {
    id: "tiny_seed",
    title: "Tiny Sprout",
    subtitle: "Finish your first routine on time to grow!",
    minOnTimeCompletions: 0,
    nextMilestone: 1
  },
  {
    id: "little_sprout",
    title: "Little Sprout",
    subtitle: "Your roots are taking hold!",
    minOnTimeCompletions: 1,
    nextMilestone: 3
  },
  {
    id: "happy_sapling",
    title: "Happy Sapling",
    subtitle: "Fresh green branches are reaching up!",
    minOnTimeCompletions: 3,
    nextMilestone: 6
  },
  {
    id: "leafy_tree",
    title: "Leafy Tree",
    subtitle: "So many blossoms and sunny leaves!",
    minOnTimeCompletions: 6,
    nextMilestone: 11
  },
  {
    id: "blooming_orchard",
    title: "Blooming Tree",
    subtitle: "Golden stars are twinkling in your canopy!",
    minOnTimeCompletions: 11,
    nextMilestone: 20
  },
  {
    id: "starlight_tree",
    title: "Mighty Starlight Tree",
    subtitle: "A storybook tree full of on-time magic!",
    minOnTimeCompletions: 20,
    nextMilestone: null
  }
] as const;

export interface TreeGrowthState {
  readonly totalOnTimeCompletions: number;
  readonly totalCompletions: number;
  readonly stage: TreeStage;
  readonly progressToNextStage: number;
  readonly remainingToNextStage: number;
}

export interface FlexScheduleInput {
  segments: readonly RoutineSegment[];
  currentIndex: number;
  remainingCurrentSegmentSeconds: number;
  completedIds: ReadonlySet<string>;
  secondsUntilTargetDeadline: number | null;
  savedRemainingSecondsById?: Readonly<Record<string, number>>;
  skippedIds?: ReadonlySet<string>;
}

export interface FlexSchedulePlan {
  effectiveDurations: Record<string, number>;
  effectiveItemCounts: Record<string, number>;
  shrunkSegmentIds: Set<string>;
  trimmedSegmentIds: Set<string>;
}

const MIN_CONTINUOUS_FLEX_SECONDS = 60;

function tryAllocateFlexBudget(
  activeFlex: readonly RoutineSegment[],
  budgetSeconds: number,
  savedRemainingSecondsById: Readonly<Record<string, number>>
): Map<string, [number, number]> | null {
  if (activeFlex.length === 0) return new Map();

  const caps = new Map<string, number>();
  const maxCounts = new Map<string, number>();
  const minimums = new Map<string, number>();
  let totalMin = 0;

  for (const seg of activeFlex) {
    const planned = effectivePlannedSeconds(seg);
    const saved = savedRemainingSecondsById[seg.segmentId];
    const capSec = saved !== undefined ? Math.min(Math.max(saved, 0), planned) : planned;
    caps.set(seg.segmentId, capSec);

    const counted = isCountedFlexSegment(seg);
    const maxCnt = !counted
      ? 1
      : saved !== undefined
        ? Math.min(Math.max(Math.floor(capSec / Math.max(seg.flexUnitSeconds, 1)), 0), seg.flexUnitCount)
        : seg.flexUnitCount;
    maxCounts.set(seg.segmentId, maxCnt);

    const minSec =
      capSec === 0
        ? 0
        : counted && maxCnt >= 1
          ? Math.min(capSec, seg.flexUnitSeconds)
          : Math.min(capSec, MIN_CONTINUOUS_FLEX_SECONDS);
    minimums.set(seg.segmentId, minSec);
    totalMin += minSec;
  }

  if (totalMin > budgetSeconds) return null;

  if (activeFlex.length === 1) {
    const seg = activeFlex[0]!;
    const hasSaved = savedRemainingSecondsById[seg.segmentId] !== undefined;
    if (isCountedFlexSegment(seg) && !hasSaved) {
      const count = Math.min(
        Math.max(Math.floor(budgetSeconds / seg.flexUnitSeconds), 1),
        seg.flexUnitCount
      );
      return new Map([[seg.segmentId, [count * seg.flexUnitSeconds, count]]]);
    }
    const minSec = minimums.get(seg.segmentId) ?? 0;
    const capSec = caps.get(seg.segmentId) ?? 0;
    const eff = Math.min(Math.max(budgetSeconds, minSec), capSec);
    const cnt = isCountedFlexSegment(seg)
      ? eff === 0
        ? 0
        : Math.min(Math.max(Math.floor(eff / Math.max(seg.flexUnitSeconds, 1)), 0), seg.flexUnitCount)
      : 1;
    return new Map([[seg.segmentId, [eff, cnt]]]);
  }

  const allocatedSec = new Map<string, number>();
  const allocatedCount = new Map<string, number>();
  let totalHeadroom = 0;

  for (const seg of activeFlex) {
    const minSec = minimums.get(seg.segmentId) ?? 0;
    const capSec = caps.get(seg.segmentId) ?? 0;
    allocatedSec.set(seg.segmentId, minSec);
    allocatedCount.set(
      seg.segmentId,
      !isCountedFlexSegment(seg) ? 1 : minSec === 0 ? 0 : 1
    );
    totalHeadroom += Math.max(capSec - minSec, 0);
  }

  let surplus = budgetSeconds - totalMin;

  if (surplus > 0 && totalHeadroom > 0) {
    const ratio = Math.min(Math.max(surplus / totalHeadroom, 0), 1);
    for (const seg of activeFlex) {
      const capSec = caps.get(seg.segmentId) ?? 0;
      const base = allocatedSec.get(seg.segmentId) ?? 0;
      const headroom = Math.max(capSec - base, 0);
      if (headroom === 0) continue;
      const share = Math.min(Math.floor(headroom * ratio), surplus);
      const hasSaved = savedRemainingSecondsById[seg.segmentId] !== undefined;

      if (isCountedFlexSegment(seg) && !hasSaved) {
        const curCnt = allocatedCount.get(seg.segmentId) ?? 0;
        const maxCnt = maxCounts.get(seg.segmentId) ?? 0;
        const extra = Math.min(
          Math.max(Math.floor(share / seg.flexUnitSeconds), 0),
          Math.max(maxCnt - curCnt, 0)
        );
        if (extra > 0) {
          const used = extra * seg.flexUnitSeconds;
          allocatedCount.set(seg.segmentId, curCnt + extra);
          allocatedSec.set(seg.segmentId, base + used);
          surplus -= used;
        }
      } else {
        allocatedSec.set(seg.segmentId, base + share);
        surplus -= share;
      }
    }

    let added = true;
    while (surplus > 0 && added) {
      added = false;
      for (const seg of activeFlex) {
        if (!isCountedFlexSegment(seg) || savedRemainingSecondsById[seg.segmentId] !== undefined) {
          continue;
        }
        const curCnt = allocatedCount.get(seg.segmentId) ?? 0;
        const maxCnt = maxCounts.get(seg.segmentId) ?? 0;
        if (curCnt < maxCnt && surplus >= seg.flexUnitSeconds) {
          allocatedCount.set(seg.segmentId, curCnt + 1);
          allocatedSec.set(
            seg.segmentId,
            (allocatedSec.get(seg.segmentId) ?? 0) + seg.flexUnitSeconds
          );
          surplus -= seg.flexUnitSeconds;
          added = true;
        }
      }
    }

    const open = activeFlex.filter(
      (seg) =>
        (!isCountedFlexSegment(seg) || savedRemainingSecondsById[seg.segmentId] !== undefined) &&
        (allocatedSec.get(seg.segmentId) ?? 0) < (caps.get(seg.segmentId) ?? 0)
    );
    let remainingPool = surplus;
    while (remainingPool > 0 && open.length > 0) {
      const shareEach = Math.max(Math.floor(remainingPool / open.length), 1);
      let distributed = false;
      for (let i = open.length - 1; i >= 0 && remainingPool > 0; i--) {
        const seg = open[i]!;
        const capSec = caps.get(seg.segmentId) ?? 0;
        const cur = allocatedSec.get(seg.segmentId) ?? 0;
        const room = capSec - cur;
        if (room <= 0) {
          open.splice(i, 1);
          continue;
        }
        const grant = Math.min(Math.min(shareEach, room), remainingPool);
        allocatedSec.set(seg.segmentId, cur + grant);
        remainingPool -= grant;
        distributed = true;
        if (cur + grant >= capSec) {
          open.splice(i, 1);
        }
      }
      if (!distributed) break;
    }
  }

  const result = new Map<string, [number, number]>();
  for (const seg of activeFlex) {
    const sec = allocatedSec.get(seg.segmentId) ?? 0;
    const cnt =
      isCountedFlexSegment(seg) && savedRemainingSecondsById[seg.segmentId] !== undefined
        ? sec === 0
          ? 0
          : Math.min(
              Math.max(Math.floor(sec / Math.max(seg.flexUnitSeconds, 1)), 0),
              seg.flexUnitCount
            )
        : (allocatedCount.get(seg.segmentId) ?? 1);
    result.set(seg.segmentId, [sec, cnt]);
  }
  return result;
}

export const TreeGrowthEngine = {
  MIN_CONTINUOUS_FLEX_SECONDS,

  evaluate(totalOnTimeCompletions: number, totalCompletions: number): TreeGrowthState {
    const safeOnTime = Math.max(0, totalOnTimeCompletions);
    let stage: TreeStage = TREE_STAGES[0]!;
    for (const candidate of TREE_STAGES) {
      if (safeOnTime >= candidate.minOnTimeCompletions) {
        stage = candidate;
      }
    }

    const next = stage.nextMilestone;
    const progress =
      next === null
        ? 1
        : Math.min(
            Math.max(
              (safeOnTime - stage.minOnTimeCompletions) /
                Math.max(next - stage.minOnTimeCompletions, 1),
              0
            ),
            1
          );
    const remaining = next === null ? 0 : Math.max(next - safeOnTime, 0);

    return {
      totalOnTimeCompletions: safeOnTime,
      totalCompletions: Math.max(totalCompletions, safeOnTime),
      stage,
      progressToNextStage: progress,
      remainingToNextStage: remaining
    };
  },

  computeFlexSchedule(input: FlexScheduleInput): FlexSchedulePlan {
    const {
      segments,
      currentIndex,
      remainingCurrentSegmentSeconds,
      completedIds,
      secondsUntilTargetDeadline,
      savedRemainingSecondsById = {},
      skippedIds = new Set<string>()
    } = input;

    if (segments.length === 0) {
      return {
        effectiveDurations: {},
        effectiveItemCounts: {},
        shrunkSegmentIds: new Set(),
        trimmedSegmentIds: new Set()
      };
    }

    const upcomingFlex = segments.filter(
      (seg, idx) =>
        idx !== currentIndex &&
        !completedIds.has(seg.segmentId) &&
        !skippedIds.has(seg.segmentId) &&
        seg.flexible
    );

    if (upcomingFlex.length === 0) {
      return {
        effectiveDurations: {},
        effectiveItemCounts: {},
        shrunkSegmentIds: new Set(),
        trimmedSegmentIds: new Set()
      };
    }

    const buildFullPlan = (): FlexSchedulePlan => {
      const effectiveDurations: Record<string, number> = {};
      const effectiveItemCounts: Record<string, number> = {};
      for (const seg of upcomingFlex) {
        const saved = savedRemainingSecondsById[seg.segmentId];
        const effSec =
          saved !== undefined ? Math.max(0, saved) : effectivePlannedSeconds(seg);
        effectiveDurations[seg.segmentId] = effSec;
        if (isCountedFlexSegment(seg)) {
          effectiveItemCounts[seg.segmentId] =
            saved !== undefined
              ? effSec === 0
                ? 0
                : Math.min(
                    Math.max(Math.floor(effSec / Math.max(seg.flexUnitSeconds, 1)), 0),
                    seg.flexUnitCount
                  )
              : seg.flexUnitCount;
        }
      }
      return {
        effectiveDurations,
        effectiveItemCounts,
        shrunkSegmentIds: new Set(),
        trimmedSegmentIds: new Set()
      };
    };

    if (secondsUntilTargetDeadline === null) {
      return buildFullPlan();
    }

    let requiredRemaining = Math.max(0, remainingCurrentSegmentSeconds);
    for (let idx = 0; idx < segments.length; idx++) {
      const seg = segments[idx]!;
      if (
        idx !== currentIndex &&
        !completedIds.has(seg.segmentId) &&
        !skippedIds.has(seg.segmentId) &&
        !seg.flexible
      ) {
        const saved = savedRemainingSecondsById[seg.segmentId];
        requiredRemaining +=
          saved !== undefined ? Math.max(0, saved) : effectivePlannedSeconds(seg);
      }
    }

    const availableFlexBudget = Math.max(0, secondsUntilTargetDeadline - requiredRemaining);
    const totalPlannedFlex = upcomingFlex.reduce((sum, seg) => {
      const saved = savedRemainingSecondsById[seg.segmentId];
      return sum + (saved !== undefined ? Math.max(0, saved) : effectivePlannedSeconds(seg));
    }, 0);

    if (availableFlexBudget >= totalPlannedFlex) {
      return buildFullPlan();
    }

    const activeFlex = [...upcomingFlex];
    const trimmedSegmentIds = new Set<string>();
    let allocation: Map<string, [number, number]> | null = null;

    while (activeFlex.length > 0) {
      const attempt = tryAllocateFlexBudget(
        activeFlex,
        availableFlexBudget,
        savedRemainingSecondsById
      );
      if (attempt !== null) {
        allocation = attempt;
        break;
      }
      const dropped = activeFlex.pop()!;
      trimmedSegmentIds.add(dropped.segmentId);
    }

    const effectiveDurations: Record<string, number> = {};
    const effectiveItemCounts: Record<string, number> = {};
    const shrunkSegmentIds = new Set<string>();

    for (const seg of upcomingFlex) {
      if (trimmedSegmentIds.has(seg.segmentId)) {
        effectiveDurations[seg.segmentId] = 0;
        if (isCountedFlexSegment(seg)) {
          effectiveItemCounts[seg.segmentId] = 0;
        }
      } else {
        const pair = allocation?.get(seg.segmentId);
        const planned = effectivePlannedSeconds(seg);
        const saved = savedRemainingSecondsById[seg.segmentId];
        const baselineSec = saved !== undefined ? Math.min(Math.max(saved, 0), planned) : planned;
        const effSec = pair ? pair[0] : baselineSec;
        const effCount = pair ? pair[1] : seg.flexUnitCount;
        effectiveDurations[seg.segmentId] = effSec;

        if (isCountedFlexSegment(seg)) {
          effectiveItemCounts[seg.segmentId] = effCount;
          const baselineCount =
            saved !== undefined
              ? Math.min(
                  Math.max(Math.floor(baselineSec / Math.max(seg.flexUnitSeconds, 1)), 0),
                  seg.flexUnitCount
                )
              : seg.flexUnitCount;
          if (effCount < baselineCount || effSec < baselineSec) {
            shrunkSegmentIds.add(seg.segmentId);
          }
        } else if (effSec < baselineSec) {
          shrunkSegmentIds.add(seg.segmentId);
        }
      }
    }

    return {
      effectiveDurations,
      effectiveItemCounts,
      shrunkSegmentIds,
      trimmedSegmentIds
    };
  },

  isOverallRoutineOnTime(params: {
    effectiveTargetEpochMillis: number | null;
    completionEpochMillis: number;
    activeElapsedMillis: number;
    plannedRoutineMillis: number;
  }): boolean {
    if (params.effectiveTargetEpochMillis !== null) {
      return params.completionEpochMillis <= params.effectiveTargetEpochMillis + 59_000;
    }
    return params.activeElapsedMillis <= Math.max(0, params.plannedRoutineMillis) + 1_000;
  },

  formatDurationMinutesSeconds(totalSeconds: number): string {
    const safe = Math.max(0, Math.floor(totalSeconds));
    const mins = Math.floor(safe / 60);
    const secs = safe % 60;
    return `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`;
  }
} as const;
