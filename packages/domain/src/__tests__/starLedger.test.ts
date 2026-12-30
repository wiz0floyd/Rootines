import { describe, expect, it } from "vitest";
import {
  DefaultRoutines,
  NonDestructiveSyncMerger,
  StarLedger,
  createDefaultChild,
  type ChildProfile,
  type CloudVaultSnapshot,
  type OutboxEntry,
  type Routine
} from "../index.js";

const HH = "hh_1";
const child = (patch: Partial<ChildProfile> = {}): ChildProfile => ({
  ...createDefaultChild(HH),
  id: "c1",
  name: "Maya",
  ...patch
});
const routine = (patch: Partial<Routine> = {}): Routine => ({
  ...DefaultRoutines.morningPreschool(HH, "u1"),
  id: "r1",
  ...patch
});
const run = (runId: string, onTime = true, patch: object = {}): OutboxEntry => ({
  id: `run:${runId}`,
  state: "pending",
  kind: "run",
  childId: "c1",
  routineId: "r1",
  runId,
  onTime,
  startedAtMillis: 1_000,
  finishedAtMillis: 2_000,
  ...patch
});
const vault = (patch: Partial<CloudVaultSnapshot> = {}): CloudVaultSnapshot => ({
  householdId: HH,
  children: [],
  routines: [],
  customIcons: [],
  tombstones: {},
  pendingChildUpserts: new Set(),
  pendingRoutineUpserts: new Set(),
  pendingIconUpserts: new Set(),
  updatedAtMillis: 1,
  ...patch
});

describe("StarLedger.applyOutbox", () => {
  it("AC-RL2: adds two different unsent runs to child, routine and per-child counts", () => {
    const out = StarLedger.applyOutbox(
      [child({ onTimeCompletions: 3, totalCompletions: 5 })],
      [routine({ onTimeCompletions: 3, totalCompletions: 5, childOnTimeCounts: { c1: 3 }, childTotalCounts: { c1: 5 } })],
      [run("a"), run("b", false)]
    );
    expect(out.children[0]).toMatchObject({ onTimeCompletions: 4, totalCompletions: 7 });
    expect(out.routines[0]).toMatchObject({
      onTimeCompletions: 4,
      totalCompletions: 7,
      lastCompletedOnTime: false,
      childOnTimeCounts: { c1: 4 },
      childTotalCounts: { c1: 7 }
    });
  });

  it("ignores refused, discarded and legacy entries and leaves the input untouched", () => {
    const base = child({ onTimeCompletions: 1, totalCompletions: 1 });
    const out = StarLedger.applyOutbox([base], [], [
      { ...run("a"), state: "refused" },
      { ...run("b"), state: "discarded" },
      { id: "l", state: "pending", kind: "legacy", childId: "c1", onTimeDelta: 9, totalDelta: 9, groveEntries: [] }
    ]);
    expect(out.children[0]).toMatchObject({ onTimeCompletions: 1, totalCompletions: 1 });
    expect(base.onTimeCompletions).toBe(1);
  });

  it("AC-RL17: does not show a watched finish until the server has counted it", () => {
    const out = StarLedger.applyOutbox([child()], [routine()], [run("a", true, { watched: true })]);
    expect(out.children[0]?.totalCompletions).toBe(0);
  });

  it("AC-RL15: excusing and undoing an unsent run returns to the starting count", () => {
    const excuse = (id: string, excused: boolean): OutboxEntry => ({
      id,
      state: "pending",
      kind: "excuse",
      childId: "c1",
      routineId: "r1",
      runId: "a",
      excused
    });
    const at = (entries: OutboxEntry[]) =>
      StarLedger.applyOutbox([child()], [routine()], [run("a", false), ...entries]);
    expect(at([excuse("e1", true)]).children[0]).toMatchObject({ onTimeCompletions: 1, totalCompletions: 1 });
    expect(at([excuse("e1", true)]).routines[0]?.childOnTimeCounts).toEqual({ c1: 1 });
    expect(at([excuse("e1", true), excuse("e2", false)]).children[0]).toMatchObject({
      onTimeCompletions: 0,
      totalCompletions: 1
    });
  });

  it("applies an adjustment as a difference and never goes below zero", () => {
    const adjust = (on: number, total: number): OutboxEntry => ({
      id: "adj",
      state: "pending",
      kind: "adjust",
      childId: "c1",
      onTimeDelta: on,
      totalDelta: total,
      historyEntry: "1700000000000|-5|0|correction|Mom"
    });
    const out = StarLedger.applyOutbox([child({ onTimeCompletions: 2, totalCompletions: 9 })], [], [adjust(-5, 0)]);
    expect(out.children[0]).toMatchObject({ onTimeCompletions: 0, totalCompletions: 9 });
    expect(out.children[0]?.starAdjustmentHistory).toEqual(["1700000000000|-5|0|correction|Mom"]);
  });

  it("AC-RL9: a claim removes only the stars the parent saw and advances the tree", () => {
    const redeem: OutboxEntry = {
      id: "rd",
      state: "pending",
      kind: "redeem",
      childId: "c1",
      treeNumber: 1,
      seenOnTime: 5,
      seenTotal: 6,
      groveEntry: "grv_1|1700000000000|5|20|little_sprout|Zoo",
      keepIncentive: false,
      historyEntry: "1700000000000|-5|0|tree_reset|Mom"
    };
    const out = StarLedger.applyOutbox(
      [child({ onTimeCompletions: 7, totalCompletions: 8, treeNumber: 1, treeIncentiveTitle: "Zoo" })],
      [],
      [redeem]
    ).children[0]!;
    expect(out).toMatchObject({ onTimeCompletions: 2, totalCompletions: 2, treeNumber: 2, treeIncentiveTitle: "" });
    expect(out.treeGroveHistory).toEqual([redeem.groveEntry]);
  });
});

describe("StarLedger.findLegacyDifference", () => {
  it("reports stars and grove entries that exist only on this phone", () => {
    const grove = "grv_1|1700000000000|5|20|little_sprout|Zoo";
    expect(
      StarLedger.findLegacyDifference(
        child({ onTimeCompletions: 6, totalCompletions: 8, treeGroveHistory: [grove] }),
        child({ onTimeCompletions: 4, totalCompletions: 5 })
      )
    ).toEqual({ onTimeDelta: 2, totalDelta: 3, groveEntries: [grove] });
  });

  it("reports nothing when this phone is only out of date", () => {
    expect(
      StarLedger.findLegacyDifference(
        child({ onTimeCompletions: 2, totalCompletions: 2 }),
        child({ onTimeCompletions: 4, totalCompletions: 5 })
      )
    ).toBeNull();
  });

  it("reports a signed difference when this phone holds a newer unsent correction", () => {
    expect(
      StarLedger.findLegacyDifference(
        child({ onTimeCompletions: 1, totalCompletions: 5, progressRevision: 3 }),
        child({ onTimeCompletions: 4, totalCompletions: 5, progressRevision: 2 })
      )
    ).toEqual({ onTimeDelta: -3, totalDelta: 0, groveEntries: [] });
  });
});

describe("NonDestructiveSyncMerger.merge takes server values", () => {
  it("uses server counters even when local ones are higher, keeping pending name edits", () => {
    const merged = NonDestructiveSyncMerger.merge(
      vault({
        children: [child({ name: "New name", onTimeCompletions: 9, totalCompletions: 9, progressRevision: 7 })],
        routines: [routine({ title: "New title", onTimeCompletions: 9, totalCompletions: 9, childOnTimeCounts: { c1: 9 } })],
        pendingChildUpserts: new Set(["c1"]),
        pendingRoutineUpserts: new Set(["r1"])
      }),
      {
        children: [child({ onTimeCompletions: 2, totalCompletions: 3, progressRevision: 1, treeNumber: 4 })],
        routines: [routine({ onTimeCompletions: 2, totalCompletions: 3, childOnTimeCounts: { c1: 2 } })],
        deleteRegister: []
      }
    ).mergedVault;
    expect(merged.children[0]).toMatchObject({
      name: "New name",
      onTimeCompletions: 2,
      totalCompletions: 3,
      progressRevision: 1,
      treeNumber: 4
    });
    expect(merged.routines[0]).toMatchObject({
      title: "New title",
      onTimeCompletions: 2,
      totalCompletions: 3,
      childOnTimeCounts: { c1: 2 }
    });
  });

  it("AC-RL14: shows a child restored on another phone once the server tombstone is gone", () => {
    const tombstones = {
      child_c1: { entityType: "child", entityId: "c1", deletedAtEpochMillis: 5, pendingCloudSync: false }
    };
    const cloud = { children: [child()], routines: [], deleteRegister: [] };
    const merged = NonDestructiveSyncMerger.merge(vault({ tombstones }), cloud).mergedVault;
    expect(merged.children.map((c) => c.id)).toEqual(["c1"]);
    expect(merged.tombstones).toEqual({});

    // A delete this phone has not sent yet still wins
    const unsent = { child_c1: { ...tombstones.child_c1, pendingCloudSync: true } };
    expect(NonDestructiveSyncMerger.merge(vault({ tombstones: unsent }), cloud).mergedVault.children).toEqual([]);
  });
});
