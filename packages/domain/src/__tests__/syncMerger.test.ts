import { describe, expect, it } from "vitest";
import {
  CloudDeleteEntry,
  LiveTimerSyncPolicy,
  NonDestructiveSyncMerger,
  StarAdjustmentCodec,
  StarAdjustmentReason,
  type ChildProfile,
  type CloudVaultSnapshot,
  type CustomSketchIcon,
  type LiveRoutineSession,
  type Routine
} from "../index.js";

function makeChild(overrides: Partial<ChildProfile> = {}): ChildProfile {
  return {
    id: "child_1",
    householdId: "hh_1",
    name: "Maya",
    avatarIconKey: "star",
    colorKey: "mint",
    sortOrder: 0,
    onTimeCompletions: 5,
    totalCompletions: 6,
    progressRevision: 0,
    starAdjustmentHistory: [],
    ...overrides
  };
}

function makeRoutine(overrides: Partial<Routine> = {}): Routine {
  return {
    id: "routine_1",
    householdId: "hh_1",
    createdByUserId: "u1",
    title: "Morning",
    iconKey: "sun",
    themeKey: "sunrise",
    targetTimeEnabled: true,
    targetHour: 8,
    targetMinute: 0,
    targetDays: [1, 2, 3, 4, 5],
    startReminderEnabled: false,
    startReminderMinutesBefore: -1,
    sortOrder: 0,
    oneTime: false,
    assignedChildIds: [],
    onTimeCompletions: 5,
    totalCompletions: 6,
    lastCompletedOnTime: true,
    childOnTimeCounts: { child_1: 5 },
    childTotalCounts: { child_1: 6 },
    segments: [
      {
        segmentId: "s1",
        title: "Brush",
        iconKey: "brush_teeth",
        durationSeconds: 120,
        colorKey: "mint",
        flexible: false,
        soundCue: "bubbles",
        flexUnitCount: 1,
        flexUnitSeconds: 0
      }
    ],
    ...overrides
  };
}

function makeIcon(overrides: Partial<CustomSketchIcon> = {}): CustomSketchIcon {
  return {
    id: "icon_1",
    householdId: "hh_1",
    createdByUserId: "u1",
    label: "Starry",
    iconType: "vector",
    strokesData: "mint|m|0.100,0.100;0.900,0.900",
    ...overrides
  };
}

function makeVault(overrides: Partial<CloudVaultSnapshot> = {}): CloudVaultSnapshot {
  return {
    householdId: "hh_1",
    children: [],
    routines: [],
    customIcons: [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: 0,
    ...overrides
  };
}

function makeLiveSession(overrides: Partial<LiveRoutineSession> = {}): LiveRoutineSession {
  return {
    householdId: "hh_1",
    childId: "child_1",
    childName: "Maya",
    routineSnapshot: makeRoutine(),
    status: "running",
    currentSegmentIndex: 0,
    currentSegmentActiveItems: 1,
    totalMillisInSegment: 120_000,
    segmentEndEpochMillis: 2_000_000,
    pausedRemainingMillis: 0,
    pausedOvertimeMillis: 0,
    routineStartEpochMillis: 1_880_000,
    totalPausedMillis: 0,
    effectiveTargetEpochMillis: 2_500_000,
    completedSegmentIds: [],
    skippedSegmentIds: [],
    savedProgressBySegment: {},
    segmentOvertimeMillisById: {},
    finishedOnTime: false,
    hasLiveRoutineChanges: false,
    updatedByDeviceId: "dev_a",
    updatedByName: "Mom's Phone",
    revision: 1,
    runId: "run_aaaa1111bbbb2222",
    watermarkEpochMillis: 1_900_000,
    ...overrides
  };
}

describe("AC-P1SYNC3 & AC-P1SYNC4: NonDestructiveSyncMerger", () => {
  it("preserves missing local items when cloud snapshot is empty or partial without tombstones", () => {
    const vault = makeVault({
      children: [makeChild()],
      routines: [makeRoutine()],
      customIcons: [makeIcon()]
    });

    const result = NonDestructiveSyncMerger.merge(vault, {
      children: [],
      routines: [],
      customIcons: [],
      deleteRegister: []
    });

    expect(result.mergedVault.children).toHaveLength(1);
    expect(result.mergedVault.routines).toHaveLength(1);
    expect(result.mergedVault.customIcons).toHaveLength(1);
    expect(result.protectedMissingChildIds).toEqual(["child_1"]);
    expect(result.protectedMissingRoutineIds).toEqual(["routine_1"]);
    expect(result.protectedMissingIconIds).toEqual(["icon_1"]);
    expect(result.totalProtectedItems).toBe(3);
  });

  it("removes items matching explicit cloud delete tombstones and prevents resurrection", () => {
    const vault = makeVault({
      children: [makeChild()],
      routines: [makeRoutine()],
      customIcons: [makeIcon()]
    });

    const result = NonDestructiveSyncMerger.merge(vault, {
      children: [makeChild()],
      routines: [makeRoutine()],
      customIcons: [makeIcon()],
      deleteRegister: [
        {
          entityType: CloudDeleteEntry.TYPE_ROUTINE,
          entityId: "routine_1",
          deletedByUid: "parent_2",
          deletedAtEpochMillis: 5_000
        }
      ]
    });

    expect(result.mergedVault.routines).toHaveLength(0);
    expect(result.mergedVault.children).toHaveLength(1);
    expect(result.mergedVault.customIcons).toHaveLength(1);
    expect(result.executedExplicitDeletes).toContain(
      CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, "routine_1")
    );
  });

  it("protects locally revived pending items against older cloud tombstones", () => {
    const vault = makeVault({
      routines: [makeRoutine({ id: "revived_1" })],
      pendingRoutineUpserts: new Set(["revived_1"])
    });

    const result = NonDestructiveSyncMerger.merge(vault, {
      routines: [],
      deleteRegister: [
        {
          entityType: CloudDeleteEntry.TYPE_ROUTINE,
          entityId: "revived_1",
          deletedAtEpochMillis: 1_000
        }
      ]
    });

    expect(result.mergedVault.routines.map((r) => r.id)).toEqual(["revived_1"]);
    expect(
      result.mergedVault.tombstones[CloudDeleteEntry.entryId("routine", "revived_1")]
    ).toBeUndefined();
  });

  it("keeps monotonic star progress on equal progressRevision and accepts lower count on strictly higher progressRevision", () => {
    const histRev1 = [
      StarAdjustmentCodec.encode({
        timestampEpochMillis: 10_000,
        deltaStars: -1,
        resultingStars: 4,
        reasonKey: StarAdjustmentReason.CORRECTION,
        actorName: "Mom"
      })
    ];

    // Stale cloud snapshot (equal progressRevision = 0) cannot decrease stars
    const localEqual = makeChild({ onTimeCompletions: 5, totalCompletions: 6, progressRevision: 0 });
    const staleCloud = makeChild({ onTimeCompletions: 3, totalCompletions: 4, progressRevision: 0 });
    const eqRes = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
      localEqual,
      staleCloud,
      false
    );
    expect(eqRes.merged.onTimeCompletions).toBe(5);
    expect(eqRes.merged.totalCompletions).toBe(6);
    expect(eqRes.cloudNeedsProgressUpdate).toBe(true);

    // Cloud adjustment with higher progressRevision wins even when lower
    const cloudAdjusted = makeChild({
      onTimeCompletions: 4,
      totalCompletions: 6,
      progressRevision: 1,
      starAdjustmentHistory: histRev1
    });
    const cloudWins = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
      localEqual,
      cloudAdjusted,
      false
    );
    expect(cloudWins.merged.onTimeCompletions).toBe(4);
    expect(cloudWins.merged.totalCompletions).toBe(6);
    expect(cloudWins.merged.progressRevision).toBe(1);
    expect(cloudWins.merged.starAdjustmentHistory).toEqual(histRev1);
    expect(cloudWins.cloudNeedsProgressUpdate).toBe(false);

    // Local tree reset with higher progressRevision wins and flags cloud push
    const localReset = makeChild({
      onTimeCompletions: 0,
      totalCompletions: 0,
      progressRevision: 2
    });
    const localWins = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
      localReset,
      cloudAdjusted,
      true
    );
    expect(localWins.merged.onTimeCompletions).toBe(0);
    expect(localWins.merged.totalCompletions).toBe(0);
    expect(localWins.merged.progressRevision).toBe(2);
    expect(localWins.cloudNeedsProgressUpdate).toBe(true);
  });

  it("never lets empty remote segments wipe valid local routine segments and keeps pending local edits", () => {
    const local = makeRoutine({ title: "Updated Morning", onTimeCompletions: 4, totalCompletions: 5 });
    const cloudEmptySegs = makeRoutine({
      title: "Old Morning",
      segments: [],
      onTimeCompletions: 2,
      totalCompletions: 3
    });

    const vault = makeVault({
      routines: [local],
      pendingRoutineUpserts: new Set([local.id])
    });
    const result = NonDestructiveSyncMerger.merge(vault, { routines: [cloudEmptySegs] });

    expect(result.mergedVault.routines[0]?.title).toBe("Updated Morning");
    expect(result.mergedVault.routines[0]?.segments).toHaveLength(1);
    expect(result.mergedVault.routines[0]?.onTimeCompletions).toBe(4);
    expect(result.routinesNeedingProgressPush).toHaveLength(1);
  });

  it("absorbs Local-Only Mode bundle into cloud vault non-destructively while respecting tombstones", () => {
    const vault = makeVault({
      children: [makeChild({ id: "c_existing" })],
      tombstones: {
        [CloudDeleteEntry.entryId("routine", "r_deleted")]: {
          entityType: "routine",
          entityId: "r_deleted",
          deletedAtEpochMillis: 9_000
        }
      }
    });
    const merged = NonDestructiveSyncMerger.mergeLocalModeBundle(vault, {
      children: [makeChild({ id: "c_new", name: "Noah", sortOrder: 1 })],
      routines: [
        makeRoutine({ id: "r_local" }),
        makeRoutine({ id: "r_deleted" })
      ],
      customIcons: [makeIcon({ id: "i_local" })]
    });

    expect(merged.children.map((c) => c.id)).toEqual(["c_existing", "c_new"]);
    expect(merged.routines.map((r) => r.id)).toEqual(["r_local"]);
    expect(merged.customIcons.map((i) => i.id)).toEqual(["i_local"]);
    expect(merged.pendingChildUpserts.has("c_new")).toBe(true);
    expect(merged.pendingRoutineUpserts.has("r_local")).toBe(true);
    expect(merged.pendingIconUpserts.has("i_local")).toBe(true);
  });
});

describe("AC-P1SYNC5: LiveTimerSyncPolicy", () => {
  it("generates run_<hex> run IDs and strictly monotonic watermarks", () => {
    const runId = LiveTimerSyncPolicy.createRunId();
    expect(runId).toMatch(/^run_[0-9a-f]{16}$/);

    expect(LiveTimerSyncPolicy.computeNextWatermark(1_000, 900)).toBe(1_000);
    expect(LiveTimerSyncPolicy.computeNextWatermark(1_000, 1_000)).toBe(1_001);
    expect(LiveTimerSyncPolicy.computeNextWatermark(900, 1_500)).toBe(1_501);
  });

  it("compares sessions by watermark, then revision, then updatedByDeviceId", () => {
    const olderWm = makeLiveSession({ watermarkEpochMillis: 100, revision: 9 });
    const newerWm = makeLiveSession({ watermarkEpochMillis: 200, revision: 1 });
    expect(LiveTimerSyncPolicy.compareSessions(newerWm, olderWm)).toBeGreaterThan(0);
    expect(LiveTimerSyncPolicy.shouldAdoptRemoteSession(olderWm, newerWm)).toBe(true);
    expect(LiveTimerSyncPolicy.shouldAdoptRemoteSession(newerWm, olderWm)).toBe(false);

    const rev1 = makeLiveSession({ watermarkEpochMillis: 200, revision: 1, updatedByDeviceId: "dev_z" });
    const rev2 = makeLiveSession({ watermarkEpochMillis: 200, revision: 2, updatedByDeviceId: "dev_a" });
    expect(LiveTimerSyncPolicy.compareSessions(rev2, rev1)).toBeGreaterThan(0);

    const devA = makeLiveSession({ watermarkEpochMillis: 200, revision: 2, updatedByDeviceId: "dev_a" });
    const devB = makeLiveSession({ watermarkEpochMillis: 200, revision: 2, updatedByDeviceId: "dev_b" });
    expect(LiveTimerSyncPolicy.compareSessions(devB, devA)).toBeGreaterThan(0);
  });

  it("resolves local segment end epoch across calibrated and uncalibrated writers with clock skew", () => {
    // Calibrated writer published server end 2_000_000; receiver is 10s behind server (offset = +10_000)
    const calibrated = makeLiveSession({
      serverClockCalibrated: true,
      segmentEndEpochMillis: 2_000_000
    });
    expect(LiveTimerSyncPolicy.resolveLocalSegmentEndEpochMillis(calibrated, 10_000)).toBe(1_990_000);

    // Uncalibrated writer whose clock was 60s fast published 120s remaining
    const uncalibrated = makeLiveSession({
      serverClockCalibrated: false,
      segmentEndEpochMillis: 2_180_000,
      publishedAtClientEpochMillis: 2_060_000,
      serverUpdatedAtMillis: 2_000_000
    });
    // Derived server end = 2_000_000 + 120_000 = 2_120_000; receiver offset +10_000 -> local end 2_110_000
    expect(LiveTimerSyncPolicy.resolveLocalSegmentEndEpochMillis(uncalibrated, 10_000)).toBe(2_110_000);

    // Legacy writer without calibration metadata falls back directly
    const legacy = makeLiveSession({
      serverClockCalibrated: false,
      segmentEndEpochMillis: 2_000_000
    });
    expect(LiveTimerSyncPolicy.resolveLocalSegmentEndEpochMillis(legacy, 10_000)).toBe(2_000_000);
  });

  it("drops stale writes and protects finished runs unless a strictly newer run starts", () => {
    const finishedServer = makeLiveSession({
      status: "finished",
      runId: "run_1",
      watermarkEpochMillis: 500,
      revision: 4
    });
    const stalePause = makeLiveSession({
      status: "paused",
      runId: "run_1",
      watermarkEpochMillis: 600,
      revision: 5
    });
    const freshRun = makeLiveSession({
      status: "running",
      runId: "run_2",
      watermarkEpochMillis: 700,
      revision: 1
    });

    expect(LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(stalePause, finishedServer)).toBe(true);
    expect(LiveTimerSyncPolicy.shouldDropStaleWriteOnConflict(freshRun, finishedServer)).toBe(false);
  });

  it("revives tombstones and applies imported routine/icon metadata when explicit restore options are set", () => {
    const tombstoneRoutineKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, "routine_1");
    const tombstoneIconKey = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, "icon_1");
    const vault = makeVault({
      routines: [makeRoutine({ id: "routine_existing", title: "Old Title", onTimeCompletions: 8, totalCompletions: 9 })],
      customIcons: [makeIcon({ id: "icon_existing", label: "Old Label" })],
      tombstones: {
        [tombstoneRoutineKey]: {
          entityType: CloudDeleteEntry.TYPE_ROUTINE,
          entityId: "routine_1",
          deletedAtEpochMillis: 5_000,
          deletedByUid: "u1",
          pendingCloudSync: false
        },
        [tombstoneIconKey]: {
          entityType: CloudDeleteEntry.TYPE_ICON,
          entityId: "icon_1",
          deletedAtEpochMillis: 5_000,
          deletedByUid: "u1",
          pendingCloudSync: false
        }
      }
    });

    const restored = NonDestructiveSyncMerger.mergeLocalModeBundle(
      vault,
      {
        children: [],
        routines: [
          makeRoutine({ id: "routine_1", title: "Restored Deleted Routine" }),
          makeRoutine({ id: "routine_existing", title: "Updated Title", onTimeCompletions: 3, totalCompletions: 4 })
        ],
        customIcons: [
          makeIcon({ id: "icon_1", label: "Restored Icon" }),
          makeIcon({ id: "icon_existing", label: "Updated Icon" })
        ]
      },
      { reviveTombstones: true, preferImportedMetadata: true }
    );

    expect(restored.routines.find((r) => r.id === "routine_1")?.title).toBe("Restored Deleted Routine");
    expect(restored.tombstones[tombstoneRoutineKey]).toBeUndefined();
    expect(restored.tombstones[tombstoneIconKey]).toBeUndefined();
    expect(restored.routines.find((r) => r.id === "routine_existing")).toMatchObject({
      title: "Updated Title",
      onTimeCompletions: 8,
      totalCompletions: 9
    });
    expect(restored.customIcons.find((i) => i.id === "icon_1")?.label).toBe("Restored Icon");
    expect(restored.customIcons.find((i) => i.id === "icon_existing")?.label).toBe("Updated Icon");
    expect(restored.pendingRoutineUpserts.has("routine_1")).toBe(true);
    expect(restored.pendingRoutineUpserts.has("routine_existing")).toBe(true);
    expect(restored.pendingIconUpserts.has("icon_1")).toBe(true);
    expect(restored.pendingIconUpserts.has("icon_existing")).toBe(true);
  });
});

