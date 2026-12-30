import type { ChildProfile, Routine } from "./models.js";
import { StarAdjustmentCodec, StarAdjustmentMath } from "./starAdjustment.js";
import { NonDestructiveSyncMerger } from "./syncMerger.js";
import { TreeGroveCodec } from "./treeGrove.js";

/** One star change waiting to be sent to the household ledger (docs/plans/star-ledger.md). */
export type OutboxChange =
  | {
      kind: "run";
      childId: string;
      routineId: string;
      runId: string;
      onTime: boolean;
      /** Device clock; corrected to server time when sent. */
      startedAtMillis: number;
      finishedAtMillis: number;
      /** Seen finishing on another phone, so the counters may already include it. Not shown. */
      watched?: boolean;
    }
  | { kind: "excuse"; childId: string; routineId: string; runId: string; excused: boolean }
  | {
      kind: "adjust";
      childId: string;
      onTimeDelta: number;
      totalDelta: number;
      historyEntry: string;
    }
  | {
      kind: "redeem";
      childId: string;
      treeNumber: number;
      seenOnTime: number;
      seenTotal: number;
      groveEntry: string;
      keepIncentive: boolean;
      historyEntry: string;
    }
  | {
      kind: "legacy";
      childId: string;
      onTimeDelta: number;
      totalDelta: number;
      groveEntries: string[];
    };

export type OutboxEntry = OutboxChange & {
  id: string;
  /** `refused` and `discarded` stay only to tell a parent, and change no stars. */
  state: "pending" | "refused" | "discarded";
  error?: string;
  /** Names at the time, in case the child or routine is gone when a notice is shown. */
  childName?: string;
  routineTitle?: string;
};

export type LedgerHoldReason = "overlap" | "result_differs" | "bad_time" | "legacy";

/** A ledger entry the server holds until a parent decides. */
export interface HeldLedgerEntry {
  id: string;
  kind: "run" | "legacy";
  reason: LedgerHoldReason;
  childId: string;
  routineId: string | null;
  runId: string | null;
  onTime: boolean;
  onTimeDelta: number;
  totalDelta: number;
  groveEntries: string[];
  startedAtMillis: number | null;
  finishedAtMillis: number | null;
  recordedByName: string | null;
  createdAtMillis: number;
}

export interface LegacyDifference {
  onTimeDelta: number;
  totalDelta: number;
  groveEntries: string[];
}

function addCounts(on: number, total: number, onDelta: number, totalDelta: number) {
  const nextOn = Math.min(Math.max(on + onDelta, 0), StarAdjustmentMath.MAX_STARS);
  const nextTotal = Math.min(Math.max(total + totalDelta, nextOn), StarAdjustmentMath.MAX_STARS);
  return { on: nextOn, total: nextTotal };
}

function applyToChild(child: ChildProfile, entry: OutboxEntry): ChildProfile {
  let onDelta: number;
  let totalDelta: number;
  let patch: Partial<ChildProfile> = {};
  switch (entry.kind) {
    case "run":
      onDelta = entry.onTime ? 1 : 0;
      totalDelta = 1;
      break;
    case "excuse":
      onDelta = entry.excused ? 1 : -1;
      totalDelta = 0;
      break;
    case "adjust":
      onDelta = entry.onTimeDelta;
      totalDelta = entry.totalDelta;
      break;
    case "redeem":
      onDelta = -entry.seenOnTime;
      totalDelta = -entry.seenTotal;
      patch = {
        treeNumber: entry.treeNumber + 1,
        treeGroveHistory: [entry.groveEntry, ...(child.treeGroveHistory ?? [])].slice(
          0,
          TreeGroveCodec.MAX_GROVE_ENTRIES
        ),
        ...(entry.keepIncentive ? {} : { treeIncentiveTitle: "" })
      };
      break;
    case "legacy":
      return child;
  }
  if (entry.kind === "adjust" || entry.kind === "redeem") {
    patch.starAdjustmentHistory = [entry.historyEntry, ...child.starAdjustmentHistory].slice(
      0,
      StarAdjustmentCodec.MAX_HISTORY_ENTRIES
    );
  }
  const next = addCounts(child.onTimeCompletions, child.totalCompletions, onDelta, totalDelta);
  return { ...child, ...patch, onTimeCompletions: next.on, totalCompletions: next.total };
}

function applyToRoutine(
  routine: Routine,
  entry: Extract<OutboxEntry, { kind: "run" | "excuse" }>
): Routine {
  const onDelta = entry.kind === "run" ? (entry.onTime ? 1 : 0) : entry.excused ? 1 : -1;
  const totalDelta = entry.kind === "run" ? 1 : 0;
  const next = addCounts(routine.onTimeCompletions, routine.totalCompletions, onDelta, totalDelta);
  const forChild = addCounts(
    routine.childOnTimeCounts[entry.childId] ?? 0,
    routine.childTotalCounts[entry.childId] ?? 0,
    onDelta,
    totalDelta
  );
  return {
    ...routine,
    onTimeCompletions: next.on,
    totalCompletions: next.total,
    lastCompletedOnTime: entry.kind === "run" ? entry.onTime : entry.excused,
    childOnTimeCounts: { ...routine.childOnTimeCounts, [entry.childId]: forChild.on },
    childTotalCounts: { ...routine.childTotalCounts, [entry.childId]: forChild.total }
  };
}

export const StarLedger = {
  /** What the screen shows: server values plus unsent changes, in the order they were made. */
  applyOutbox(
    children: ChildProfile[],
    routines: Routine[],
    entries: readonly OutboxEntry[]
  ): { children: ChildProfile[]; routines: Routine[] } {
    for (const entry of entries) {
      if (entry.state !== "pending" || (entry.kind === "run" && entry.watched)) continue;
      children = children.map((c) => (c.id === entry.childId ? applyToChild(c, entry) : c));
      if (entry.kind === "run" || entry.kind === "excuse") {
        routines = routines.map((r) => (r.id === entry.routineId ? applyToRoutine(r, entry) : r));
      }
    }
    return { children, routines };
  },

  /**
   * Stars an app version from before the ledger left on this phone only, using that version's own
   * merge rule to tell "never sent" from "merely out of date". Null when there is nothing to report.
   */
  findLegacyDifference(local: ChildProfile, server: ChildProfile): LegacyDifference | null {
    const { merged } = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
      local,
      server,
      false
    );
    const serverGroveIds = new Set(
      (server.treeGroveHistory ?? []).map((raw) => TreeGroveCodec.decode(raw)?.id)
    );
    const difference: LegacyDifference = {
      onTimeDelta: merged.onTimeCompletions - server.onTimeCompletions,
      totalDelta: merged.totalCompletions - server.totalCompletions,
      groveEntries: TreeGroveCodec.sanitizeHistoryList(local.treeGroveHistory).filter(
        (raw) => !serverGroveIds.has(TreeGroveCodec.decode(raw)?.id)
      )
    };
    const isEmpty =
      difference.onTimeDelta === 0 &&
      difference.totalDelta === 0 &&
      difference.groveEntries.length === 0;
    return isEmpty ? null : difference;
  },

  /** Edits and imports change names and settings, never stars. */
  keepChildProgress(edited: ChildProfile, current: ChildProfile): ChildProfile {
    return {
      ...edited,
      onTimeCompletions: current.onTimeCompletions,
      totalCompletions: current.totalCompletions,
      progressRevision: current.progressRevision,
      starAdjustmentHistory: current.starAdjustmentHistory,
      treeGroveHistory: current.treeGroveHistory,
      treeNumber: current.treeNumber
    };
  },

  keepRoutineProgress(edited: Routine, current: Routine): Routine {
    return {
      ...edited,
      onTimeCompletions: current.onTimeCompletions,
      totalCompletions: current.totalCompletions,
      lastCompletedOnTime: current.lastCompletedOnTime,
      childOnTimeCounts: current.childOnTimeCounts,
      childTotalCounts: current.childTotalCounts
    };
  }
} as const;
