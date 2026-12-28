import { describe, expect, it } from "vitest";
import {
  DEFAULT_TREE_INCENTIVE_TARGET_STARS,
  NonDestructiveSyncMerger,
  RoutineBackupCodec,
  TreeGroveCodec,
  createDefaultChild,
  type ChildProfile,
  type CloudVaultSnapshot
} from "../index.js";

function makeChild(overrides: Partial<ChildProfile> = {}): ChildProfile {
  return {
    ...createDefaultChild("hh_1"),
    id: "child_1",
    name: "Leo",
    onTimeCompletions: 14,
    totalCompletions: 16,
    progressRevision: 2,
    ...overrides
  };
}

describe("TreeGroveCodec (AC-TG2, AC-TG3, AC-TG6)", () => {
  it("encodes and decodes grove entries cleanly and strips pipes", () => {
    const encoded = TreeGroveCodec.encode({
      id: "grove_abc123",
      completedAtEpochMillis: 1_735_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Ice cream | double scoop!"
    });
    const decoded = TreeGroveCodec.decode(encoded);
    expect(decoded).toEqual({
      id: "grove_abc123",
      completedAtEpochMillis: 1_735_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Ice cream double scoop!"
    });
  });

  it("merges local and cloud grove histories via ID-deduplicated set-union newest-first", () => {
    const older = TreeGroveCodec.encode({
      id: "g_1",
      completedAtEpochMillis: 1_700_000_000_000,
      starsEarned: 11,
      targetStars: 11,
      stageId: "blooming_orchard",
      rewardTitle: "New storybook"
    });
    const newerLocal = TreeGroveCodec.encode({
      id: "g_2",
      completedAtEpochMillis: 1_720_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Zoo trip"
    });
    const newestCloud = TreeGroveCodec.encode({
      id: "g_3",
      completedAtEpochMillis: 1_730_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Ice cream trip"
    });

    const merged = TreeGroveCodec.mergeHistories([newerLocal, older], [newestCloud, older]);
    const ids = merged.map((raw) => TreeGroveCodec.decode(raw)?.id);
    expect(ids).toEqual(["g_3", "g_2", "g_1"]);
  });

  it("clamps incentive target stars to 1..999 and defaults to 20", () => {
    expect(DEFAULT_TREE_INCENTIVE_TARGET_STARS).toBe(20);
    expect(TreeGroveCodec.clampTargetStars(0)).toBe(1);
    expect(TreeGroveCodec.clampTargetStars(1500)).toBe(999);
    expect(TreeGroveCodec.clampTargetStars(Number.NaN)).toBe(20);
    expect(TreeGroveCodec.sanitizeIncentiveTitle("  Ice cream trip  ")).toBe("Ice cream trip");
  });
});

describe("NonDestructiveSyncMerger — Tree Incentive & Grove (AC-TG6)", () => {
  it("merges grove entries across devices and propagates 0-star restart via progressRevision", () => {
    const cloudEntry = TreeGroveCodec.encode({
      id: "g_cloud",
      completedAtEpochMillis: 1_700_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Zoo trip"
    });
    const localEntry = TreeGroveCodec.encode({
      id: "g_local",
      completedAtEpochMillis: 1_735_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Ice cream trip"
    });

    const localChild = makeChild({
      onTimeCompletions: 0,
      totalCompletions: 0,
      progressRevision: 3,
      treeIncentiveTitle: "",
      treeIncentiveTargetStars: 20,
      treeGroveHistory: [localEntry]
    });
    const cloudChild = makeChild({
      onTimeCompletions: 20,
      totalCompletions: 22,
      progressRevision: 2,
      treeIncentiveTitle: "Ice cream trip",
      treeIncentiveTargetStars: 20,
      treeGroveHistory: [cloudEntry]
    });

    const { merged, cloudNeedsProgressUpdate } =
      NonDestructiveSyncMerger.mergeChildProgressMonotonically(localChild, cloudChild, true);

    expect(cloudNeedsProgressUpdate).toBe(true);
    expect(merged.onTimeCompletions).toBe(0);
    expect(merged.totalCompletions).toBe(0);
    expect(merged.progressRevision).toBe(3);
    expect(merged.treeIncentiveTitle).toBe("");
    expect((merged.treeGroveHistory ?? []).map((raw) => TreeGroveCodec.decode(raw)?.id)).toEqual([
      "g_local",
      "g_cloud"
    ]);
  });

  it("marks child pending upsert when incentive or grove changes in local bundle merge", () => {
    const existing = makeChild({
      treeIncentiveTitle: "",
      treeIncentiveTargetStars: 20,
      treeGroveHistory: []
    });
    const updated = makeChild({
      treeIncentiveTitle: "Movie night",
      treeIncentiveTargetStars: 11,
      treeGroveHistory: []
    });

    const vault: CloudVaultSnapshot = {
      householdId: "hh_1",
      children: [existing],
      routines: [],
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: 100
    };

    const next = NonDestructiveSyncMerger.mergeLocalModeBundle(
      vault,
      { children: [updated], routines: [], customIcons: [] },
      { preferImportedMetadata: true }
    );

    expect(next.pendingChildUpserts.has("child_1")).toBe(true);
    expect(next.children[0]?.treeIncentiveTitle).toBe("Movie night");
    expect(next.children[0]?.treeIncentiveTargetStars).toBe(11);
  });
});

describe("RoutineBackupCodec v3 — Tree Incentive & Grove (AC-TG6)", () => {
  it("round-trips incentive fields and grove history and defaults missing legacy fields", () => {
    const entry = TreeGroveCodec.encode({
      id: "g_backup_1",
      completedAtEpochMillis: 1_735_000_000_000,
      starsEarned: 20,
      targetStars: 20,
      stageId: "starlight_tree",
      rewardTitle: "Ice cream trip"
    });
    const child = makeChild({
      treeIncentiveTitle: "LEGO set",
      treeIncentiveTargetStars: 15,
      treeGroveHistory: [entry]
    });

    const json = RoutineBackupCodec.encode([], [], [child]);
    const decoded = RoutineBackupCodec.decodeBundle(json, {
      householdId: "hh_1",
      userId: "user_1",
      remapLegacyIds: false
    });

    expect(decoded.bundle.children[0]?.treeIncentiveTitle).toBe("LEGO set");
    expect(decoded.bundle.children[0]?.treeIncentiveTargetStars).toBe(15);
    expect(decoded.bundle.children[0]?.treeGroveHistory).toEqual([entry]);

    const legacyJson = JSON.stringify({
      app: "Rootines",
      version: 3,
      children: [{ id: "child_legacy", name: "Mia", onTimeCompletions: 4, totalCompletions: 5 }],
      routines: []
    });
    const decodedLegacy = RoutineBackupCodec.decodeBundle(legacyJson, {
      householdId: "hh_1",
      userId: "user_1",
      remapLegacyIds: false
    });
    expect(decodedLegacy.bundle.children[0]?.treeIncentiveTitle).toBe("");
    expect(decodedLegacy.bundle.children[0]?.treeIncentiveTargetStars).toBe(20);
    expect(decodedLegacy.bundle.children[0]?.treeGroveHistory).toEqual([]);
  });
});
