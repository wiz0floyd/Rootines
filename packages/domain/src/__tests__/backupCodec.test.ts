import { describe, expect, it } from "vitest";
import {
  BACKUP_VERSION,
  BackupMergePlanner,
  DEFAULT_CHILD_ID,
  MAX_BACKUP_BYTES,
  RoutineBackupCodec,
  StarAdjustmentCodec,
  StarAdjustmentReason,
  USE_DEFAULT_REMINDER_MINUTES,
  createDefaultChild,
  formatCustomIconKey,
  extractCustomIconId,
  isPhotoIconData,
  resolvedRoutineIconKey,
  type ChildProfile,
  type CustomSketchIcon,
  type Routine
} from "../index.js";

const UUID_REGEX =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const SAMPLE_PHOTO_DATA = "img_webp:UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=";
const SAMPLE_VECTOR_DATA = "mint|m|0.100,0.200;0.800,0.900";

describe("models helpers and constants", () => {
  it("detects photo icon prefixes accurately", () => {
    expect(isPhotoIconData(SAMPLE_PHOTO_DATA)).toBe(true);
    expect(isPhotoIconData("img_png:iVBORw0KGgo=")).toBe(true);
    expect(isPhotoIconData("img_jpeg:/9j/4AAQ=")).toBe(true);
    expect(isPhotoIconData(SAMPLE_VECTOR_DATA)).toBe(false);
    expect(isPhotoIconData("")).toBe(false);
    expect(isPhotoIconData(null)).toBe(false);
    expect(isPhotoIconData(undefined)).toBe(false);
  });

  it("extracts and formats custom icon IDs across both sketch_ and legacy custom: prefixes", () => {
    expect(extractCustomIconId("sketch_drw_123")).toBe("drw_123");
    expect(extractCustomIconId("custom:drw_legacy")).toBe("drw_legacy");
    expect(extractCustomIconId("sketch_")).toBeNull();
    expect(extractCustomIconId("custom:")).toBeNull();
    expect(extractCustomIconId("star")).toBeNull();
    expect(formatCustomIconKey("abc-123")).toBe("sketch_abc-123");
  });

  it("resolves routine icon key preferring explicit iconKey, then first segment, then star", () => {
    const base: Routine = {
      id: "r1",
      householdId: "hh1",
      createdByUserId: "u1",
      title: "Morning",
      iconKey: "  car  ",
      themeKey: "sunrise",
      targetTimeEnabled: false,
      targetHour: 8,
      targetMinute: 0,
      targetDays: [],
      startReminderEnabled: false,
      startReminderMinutesBefore: USE_DEFAULT_REMINDER_MINUTES,
      sortOrder: 0,
      oneTime: false,
      assignedChildIds: [],
      onTimeCompletions: 0,
      totalCompletions: 0,
      lastCompletedOnTime: false,
      childOnTimeCounts: {},
      childTotalCounts: {},
      segments: [
        {
          segmentId: "s1",
          title: "Brush",
          iconKey: "brush_teeth",
          durationSeconds: 120,
          colorKey: "mint",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "s2",
          title: "Sleep",
          iconKey: "sleep",
          durationSeconds: 120,
          colorKey: "lavender",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    };

    expect(resolvedRoutineIconKey(base)).toBe("car");
    expect(resolvedRoutineIconKey({ ...base, iconKey: "   " })).toBe("brush_teeth");
    expect(
      resolvedRoutineIconKey({
        ...base,
        iconKey: "",
        segments: [{ ...base.segments[0]!, iconKey: "  " }]
      })
    ).toBe("star");
    expect(resolvedRoutineIconKey({ ...base, iconKey: "", segments: [] })).toBe("star");
  });
});

describe("AC-P1BK1..AC-P1BK4 & Issue #6: RoutineBackupCodec v3", () => {
  const sampleHistoryEntry = StarAdjustmentCodec.encode({
    timestampEpochMillis: 1_735_000_000_000,
    deltaStars: 1,
    resultingStars: 4,
    reasonKey: StarAdjustmentReason.BONUS_EFFORT,
    actorName: "Mom"
  });

  const legacyAndroidV3 = JSON.stringify({
    app: "Rootines",
    version: 3,
    exportedAtMillis: 1_735_000_000_000,
    children: [
      {
        id: "child_abc123",
        name: "Maya",
        avatarIconKey: "custom:drw_avatar",
        colorKey: "berry",
        sortOrder: 0,
        onTimeCompletions: 4,
        totalCompletions: 6,
        progressRevision: 2,
        starAdjustmentHistory: [sampleHistoryEntry]
      }
    ],
    routines: [
      {
        id: "routine_firestoreDoc99",
        title: "Bedtime Magic",
        iconKey: "custom:drw_moon",
        themeKey: "twilight",
        targetTimeEnabled: true,
        targetHour: 19,
        targetMinute: 30,
        targetDays: [5, 1, 3, 1],
        startReminderEnabled: true,
        startReminderMinutesBefore: 15,
        sortOrder: 1,
        oneTime: false,
        assignedChildIds: ["child_abc123"],
        onTimeCompletions: 4,
        totalCompletions: 6,
        lastCompletedOnTime: true,
        childOnTimeCounts: { child_abc123: 4 },
        childTotalCounts: { child_abc123: 6 },
        segments: [
          {
            segmentId: "seg_books",
            title: "Books",
            iconKey: "sketch_drw_moon",
            durationSeconds: 1200,
            colorKey: "gold",
            flexible: true,
            soundCue: "twinkle",
            flexUnitCount: 4,
            flexUnitSeconds: 300
          }
        ]
      }
    ],
    customIcons: [
      {
        id: "drw_moon",
        label: "Sleepy Moon",
        strokesData: SAMPLE_VECTOR_DATA
      },
      {
        id: "drw_avatar",
        label: "Maya Photo",
        strokesData: SAMPLE_PHOTO_DATA
      }
    ]
  });

  it("remaps legacy non-UUID IDs to RFC 4122 UUIDs and rewrites every cross-reference consistently (AC-P1BK2)", () => {
    const result = RoutineBackupCodec.decodeBundle(legacyAndroidV3, {
      householdId: "hh_1",
      userId: "user_1",
      remapLegacyIds: true
    });

    const child = result.bundle.children[0]!;
    const routine = result.bundle.routines[0]!;
    const moonIcon = result.bundle.customIcons.find((i) => i.label === "Sleepy Moon")!;
    const avatarIcon = result.bundle.customIcons.find((i) => i.label === "Maya Photo")!;

    expect(child.id).toMatch(UUID_REGEX);
    expect(routine.id).toMatch(UUID_REGEX);
    expect(moonIcon.id).toMatch(UUID_REGEX);
    expect(avatarIcon.id).toMatch(UUID_REGEX);

    expect(result.idRemap.children["child_abc123"]).toBe(child.id);
    expect(result.idRemap.routines["routine_firestoreDoc99"]).toBe(routine.id);
    expect(result.idRemap.icons["drw_moon"]).toBe(moonIcon.id);
    expect(result.idRemap.icons["drw_avatar"]).toBe(avatarIcon.id);

    // Every cross-reference matches remapped UUID and iconKeys are NOT truncated at 40 chars
    expect(child.avatarIconKey).toBe(`sketch_${avatarIcon.id}`);
    expect(child.avatarIconKey.length).toBe(43);
    expect(routine.iconKey).toBe(`sketch_${moonIcon.id}`);
    expect(routine.iconKey.length).toBe(43);
    expect(routine.segments[0]?.iconKey).toBe(`sketch_${moonIcon.id}`);
    expect(routine.assignedChildIds).toEqual([child.id]);
    expect(routine.childOnTimeCounts).toEqual({ [child.id]: 4 });
    expect(routine.childTotalCounts).toEqual({ [child.id]: 6 });

    // Photo vs vector detection
    expect(moonIcon.iconType).toBe("vector");
    expect(avatarIcon.iconType).toBe("photo");

    // Preserved fields (AC-P1BK1)
    expect(child.householdId).toBe("hh_1");
    expect(child.progressRevision).toBe(2);
    expect(child.starAdjustmentHistory).toEqual([sampleHistoryEntry]);
    expect(routine.householdId).toBe("hh_1");
    expect(routine.createdByUserId).toBe("user_1");
    expect(routine.targetDays).toEqual([1, 3, 5]);
    expect(routine.startReminderEnabled).toBe(true);
    expect(routine.startReminderMinutesBefore).toBe(15);
    expect(routine.onTimeCompletions).toBe(4);
    expect(routine.totalCompletions).toBe(6);
    expect(routine.segments[0]).toMatchObject({
      flexible: true,
      flexUnitCount: 4,
      flexUnitSeconds: 300,
      soundCue: "twinkle"
    });
  });

  it("preserves existing RFC 4122 UUIDs idempotently across v3 encode/decode round-trip (AC-P1BK4)", () => {
    const childId = "11111111-1111-4111-8111-111111111111";
    const routineId = "22222222-2222-4222-8222-222222222222";
    const iconId = "33333333-3333-4333-8333-333333333333";

    const children: ChildProfile[] = [
      {
        id: childId,
        householdId: "hh_1",
        name: "Leo",
        avatarIconKey: `sketch_${iconId}`,
        colorKey: "sky",
        sortOrder: 0,
        onTimeCompletions: 7,
        totalCompletions: 9,
        progressRevision: 3,
        starAdjustmentHistory: [sampleHistoryEntry]
      }
    ];
    const customIcons: CustomSketchIcon[] = [
      {
        id: iconId,
        householdId: "hh_1",
        createdByUserId: "u1",
        label: "Dino",
        iconType: "photo",
        strokesData: SAMPLE_PHOTO_DATA
      }
    ];
    const routines: Routine[] = [
      {
        id: routineId,
        householdId: "hh_1",
        createdByUserId: "u1",
        title: "Morning",
        iconKey: `sketch_${iconId}`,
        themeKey: "sunrise",
        targetTimeEnabled: true,
        targetHour: 8,
        targetMinute: 0,
        targetDays: [1, 2, 3, 4, 5],
        startReminderEnabled: true,
        startReminderMinutesBefore: USE_DEFAULT_REMINDER_MINUTES,
        sortOrder: 0,
        oneTime: false,
        assignedChildIds: [childId],
        onTimeCompletions: 7,
        totalCompletions: 9,
        lastCompletedOnTime: true,
        childOnTimeCounts: { [childId]: 7 },
        childTotalCounts: { [childId]: 9 },
        segments: [
          {
            segmentId: "seg_1",
            title: "Brush",
            iconKey: `sketch_${iconId}`,
            durationSeconds: 120,
            colorKey: "mint",
            flexible: false,
            soundCue: "bubbles",
            flexUnitCount: 1,
            flexUnitSeconds: 0
          }
        ]
      }
    ];

    const exported = RoutineBackupCodec.encode(routines, customIcons, children);
    const parsed = JSON.parse(exported);
    expect(parsed.app).toBe("Rootines");
    expect(parsed.version).toBe(BACKUP_VERSION);
    expect(parsed.children).toHaveLength(1);
    expect(parsed.customIcons).toHaveLength(1);
    expect(parsed.routines).toHaveLength(1);

    const reimported = RoutineBackupCodec.decodeBundle(exported, {
      householdId: "hh_2",
      userId: "u2",
      remapLegacyIds: true
    });
    expect(reimported.idRemap.children).toEqual({});
    expect(reimported.idRemap.routines).toEqual({});
    expect(reimported.idRemap.icons).toEqual({});
    expect(reimported.bundle.children[0]?.id).toBe(childId);
    expect(reimported.bundle.children[0]?.avatarIconKey).toBe(`sketch_${iconId}`);
    expect(reimported.bundle.routines[0]?.id).toBe(routineId);
    expect(reimported.bundle.routines[0]?.iconKey).toBe(`sketch_${iconId}`);
    expect(reimported.bundle.customIcons[0]?.id).toBe(iconId);
    expect(reimported.bundle.customIcons[0]?.iconType).toBe("photo");
  });

  it("can disable legacy ID remapping when requested", () => {
    const result = RoutineBackupCodec.decodeBundle(legacyAndroidV3, {
      householdId: "hh_1",
      userId: "user_1",
      remapLegacyIds: false
    });
    expect(result.bundle.children[0]?.id).toBe("child_abc123");
    expect(result.bundle.routines[0]?.id).toBe("routine_firestoreDoc99");
    expect(result.bundle.customIcons[0]?.id).toBe("drw_moon");
    expect(result.idRemap.children).toEqual({});
  });

  it("rejects empty, oversized (>5MB), malformed JSON, missing routines, and empty-entity bundles (AC-P1BK3)", () => {
    const opts = { householdId: "hh", userId: "u" };
    expect(() => RoutineBackupCodec.decodeBundle("   ", opts)).toThrow(/empty/i);
    expect(() => RoutineBackupCodec.decodeBundle("x".repeat(MAX_BACKUP_BYTES + 1), opts)).toThrow(
      /5\s*MB|size|large/i
    );
    expect(() => RoutineBackupCodec.decodeBundle("{bad json", opts)).toThrow(/json/i);
    expect(() => RoutineBackupCodec.decodeBundle('{"app":"Rootines"}', opts)).toThrow(/routines/i);
    expect(() =>
      RoutineBackupCodec.decodeBundle('{"app":"Rootines","routines":[]}', opts)
    ).toThrow(/no valid/i);
  });

  it("encodes and decodes standalone custom icon packs in envelope, array, and single-object formats (AC-P1BK4)", () => {
    const icons: CustomSketchIcon[] = [
      {
        id: "drw_vec",
        householdId: "hh_1",
        createdByUserId: "u1",
        label: "Rocket",
        iconType: "vector",
        strokesData: SAMPLE_VECTOR_DATA
      },
      {
        id: "drw_photo",
        householdId: "hh_1",
        createdByUserId: "u1",
        label: "Puppy",
        iconType: "photo",
        strokesData: SAMPLE_PHOTO_DATA
      }
    ];
    const encoded = RoutineBackupCodec.encodeCustomIconsOnly(icons);
    const parsedEnv = JSON.parse(encoded);
    expect(parsedEnv.type).toBe("custom_icons");
    expect(parsedEnv.version).toBe(3);

    const fromEnv = RoutineBackupCodec.decodeCustomIconsOnly(encoded, {
      householdId: "hh_2",
      userId: "u2",
      remapLegacyIds: true
    });
    expect(fromEnv).toHaveLength(2);
    expect(fromEnv[0]?.id).toMatch(UUID_REGEX);
    expect(fromEnv[0]?.iconType).toBe("vector");
    expect(fromEnv[1]?.iconType).toBe("photo");

    const fromArray = RoutineBackupCodec.decodeCustomIconsOnly(
      JSON.stringify([{ id: "drw_1", label: "One", strokesData: SAMPLE_VECTOR_DATA }]),
      { householdId: "hh_2", userId: "u2", remapLegacyIds: false }
    );
    expect(fromArray).toHaveLength(1);
    expect(fromArray[0]?.id).toBe("drw_1");

    const fromSingle = RoutineBackupCodec.decodeCustomIconsOnly(
      JSON.stringify({ id: "drw_single", label: "Solo", strokesData: SAMPLE_PHOTO_DATA }),
      { householdId: "hh_2", userId: "u2", remapLegacyIds: false }
    );
    expect(fromSingle).toHaveLength(1);
    expect(fromSingle[0]?.iconType).toBe("photo");

    expect(() =>
      RoutineBackupCodec.decodeCustomIconsOnly("{}", { householdId: "hh", userId: "u" })
    ).toThrow(/no valid/i);
  });

  it("preserves optional storagePath on CustomSketchIcon across v3 encode/decode round-trips", () => {
    const iconId = "33333333-3333-4333-8333-333333333333";
    const icons: CustomSketchIcon[] = [
      {
        id: iconId,
        householdId: "hh_1",
        createdByUserId: "u1",
        label: "Cloud Photo",
        iconType: "photo",
        strokesData: SAMPLE_PHOTO_DATA,
        storagePath: "hh_1/33333333-3333-4333-8333-333333333333.webp"
      }
    ];
    const encodedPack = RoutineBackupCodec.encodeCustomIconsOnly(icons);
    const decodedPack = RoutineBackupCodec.decodeCustomIconsOnly(encodedPack, {
      householdId: "hh_2",
      userId: "u2",
      remapLegacyIds: false
    });
    expect(decodedPack[0]?.storagePath).toBe("hh_1/33333333-3333-4333-8333-333333333333.webp");
  });
});

describe("BackupMergePlanner", () => {
  const sampleHistory = [
    StarAdjustmentCodec.encode({
      timestampEpochMillis: 2_000,
      deltaStars: 1,
      resultingStars: 5,
      reasonKey: StarAdjustmentReason.BONUS_EFFORT,
      actorName: "Dad"
    })
  ];

  it("identifies untouched default Kiddo placeholder and replaces it on v3 import", () => {
    const defaultChild = createDefaultChild("hh_1");
    expect(BackupMergePlanner.isUntouchedDefaultChild(defaultChild)).toBe(true);
    expect(
      BackupMergePlanner.isUntouchedDefaultChild({ ...defaultChild, onTimeCompletions: 1 })
    ).toBe(false);

    const importedChild: ChildProfile = {
      id: "11111111-1111-4111-8111-111111111111",
      householdId: "hh_1",
      name: "Luna",
      avatarIconKey: "sketch_33333333-3333-4333-8333-333333333333",
      colorKey: "berry",
      sortOrder: 0,
      onTimeCompletions: 5,
      totalCompletions: 6,
      progressRevision: 2,
      starAdjustmentHistory: sampleHistory
    };

    const plan = BackupMergePlanner.planChildMerge([defaultChild], {
      children: [importedChild],
      routines: [],
      customIcons: []
    });

    expect(plan.childIdsToDelete).toEqual([DEFAULT_CHILD_ID]);
    expect(plan.childrenToCreate).toHaveLength(1);
    expect(plan.childrenToCreate[0]?.id).toBe(importedChild.id);
    expect(plan.childrenToCreate[0]?.avatarIconKey).toBe(importedChild.avatarIconKey);
    expect(plan.childrenToCreate[0]?.progressRevision).toBe(2);
    expect(plan.childrenToCreate[0]?.starAdjustmentHistory).toEqual(sampleHistory);
    expect(plan.mergedChildren).toHaveLength(1);
  });

  it("preserves progressRevision and starAdjustmentHistory when updating an existing child", () => {
    const existing: ChildProfile = {
      id: "c1",
      householdId: "hh_1",
      name: "Leo",
      avatarIconKey: "star",
      colorKey: "mint",
      sortOrder: 0,
      onTimeCompletions: 6,
      totalCompletions: 8,
      progressRevision: 1,
      starAdjustmentHistory: []
    };
    const importedNewerRev: ChildProfile = {
      ...existing,
      onTimeCompletions: 4,
      totalCompletions: 8,
      progressRevision: 2,
      starAdjustmentHistory: sampleHistory
    };

    const plan = BackupMergePlanner.planChildMerge([existing], {
      children: [importedNewerRev],
      routines: [],
      customIcons: []
    });
    expect(plan.childrenToUpdate).toHaveLength(1);
    expect(plan.childrenToUpdate[0]?.onTimeCompletions).toBe(4);
    expect(plan.childrenToUpdate[0]?.totalCompletions).toBe(8);
    expect(plan.childrenToUpdate[0]?.progressRevision).toBe(2);
    expect(plan.childrenToUpdate[0]?.starAdjustmentHistory).toEqual(sampleHistory);
  });

  it("merges progress monotonically for equal revisions and recovers 0-star children from routines", () => {
    const existing: ChildProfile = {
      id: "c1",
      householdId: "hh_1",
      name: "Kiddo",
      avatarIconKey: "star",
      colorKey: "mint",
      sortOrder: 0,
      onTimeCompletions: 3,
      totalCompletions: 4,
      progressRevision: 0,
      starAdjustmentHistory: []
    };
    expect(BackupMergePlanner.mergeProgressMonotonically(existing, 5, 5)).toMatchObject({
      onTimeCompletions: 5,
      totalCompletions: 6
    });

    const recovered = BackupMergePlanner.recoverZeroStarChildrenFromRoutines(
      [{ ...existing, onTimeCompletions: 0, totalCompletions: 0 }],
      [
        {
          id: "r1",
          householdId: "hh_1",
          createdByUserId: "u1",
          title: "AM",
          iconKey: "sun",
          themeKey: "sunrise",
          targetTimeEnabled: false,
          targetHour: 8,
          targetMinute: 0,
          targetDays: [],
          startReminderEnabled: false,
          startReminderMinutesBefore: -1,
          sortOrder: 0,
          oneTime: false,
          assignedChildIds: ["c1"],
          onTimeCompletions: 4,
          totalCompletions: 7,
          lastCompletedOnTime: true,
          childOnTimeCounts: { c1: 4 },
          childTotalCounts: { c1: 7 },
          segments: []
        }
      ]
    );
    expect(recovered[0]?.onTimeCompletions).toBe(4);
    expect(recovered[0]?.totalCompletions).toBe(7);

    // Explicit tree reset (progressRevision > 0, 0/0) must NOT be re-inflated from routine totals
    const resetNotInflated = BackupMergePlanner.recoverZeroStarChildrenFromRoutines(
      [{ ...existing, onTimeCompletions: 0, totalCompletions: 0, progressRevision: 2 }],
      [
        {
          id: "r1",
          householdId: "hh_1",
          createdByUserId: "u1",
          title: "AM",
          iconKey: "sun",
          themeKey: "sunrise",
          targetTimeEnabled: false,
          targetHour: 8,
          targetMinute: 0,
          targetDays: [],
          startReminderEnabled: false,
          startReminderMinutesBefore: -1,
          sortOrder: 0,
          oneTime: false,
          assignedChildIds: ["c1"],
          onTimeCompletions: 4,
          totalCompletions: 7,
          lastCompletedOnTime: true,
          childOnTimeCounts: { c1: 4 },
          childTotalCounts: { c1: 7 },
          segments: []
        }
      ]
    );
    expect(resetNotInflated[0]?.onTimeCompletions).toBe(0);
    expect(resetNotInflated[0]?.totalCompletions).toBe(0);
  });

  it("remaps legacy non-UUID IDs deterministically via RFC 4122 UUIDv5 across repeated imports", () => {
    const legacyJson = JSON.stringify({
      app: "Rootines",
      version: 3,
      children: [{ id: "child_legacy_det", name: "Zoe", sortOrder: 0, onTimeCompletions: 2, totalCompletions: 2 }],
      routines: [
        {
          id: "routine_legacy_det",
          title: "Evening",
          iconKey: "custom:drw_det",
          assignedChildIds: ["child_legacy_det"],
          childOnTimeCounts: { child_legacy_det: 2 },
          childTotalCounts: { child_legacy_det: 2 },
          segments: [{ segmentId: "s1", title: "Brush", iconKey: "custom:drw_det", durationSeconds: 120 }]
        }
      ],
      customIcons: [{ id: "drw_det", label: "Moon", strokesData: SAMPLE_VECTOR_DATA }]
    });

    const first = RoutineBackupCodec.decodeBundle(legacyJson, {
      householdId: "hh_1",
      userId: "u1",
      remapLegacyIds: true
    });
    const second = RoutineBackupCodec.decodeBundle(legacyJson, {
      householdId: "hh_1",
      userId: "u1",
      remapLegacyIds: true
    });

    expect(first.bundle.children[0]?.id).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-5[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i
    );
    expect(first.bundle.children[0]?.id).toBe(second.bundle.children[0]?.id);
    expect(first.bundle.routines[0]?.id).toBe(second.bundle.routines[0]?.id);
    expect(first.bundle.customIcons[0]?.id).toBe(second.bundle.customIcons[0]?.id);
  });

  it("preserves existing local non-UUID IDs when preserveExistingIds is passed and keeps child_primary on legacy v1/v2 bundles without children", () => {
    const pwaRoundTrip = JSON.stringify({
      app: "Rootines",
      version: 3,
      children: [{ id: "child_primary", name: "Kiddo", sortOrder: 0, onTimeCompletions: 3, totalCompletions: 3 }],
      routines: [
        {
          id: "default_morning_preschool",
          title: "Morning Preschool",
          iconKey: "sun",
          assignedChildIds: ["child_primary"],
          segments: [{ segmentId: "s1", title: "Potty", iconKey: "potty", durationSeconds: 180 }]
        }
      ],
      customIcons: []
    });

    const preserved = RoutineBackupCodec.decodeBundle(pwaRoundTrip, {
      householdId: "hh_1",
      userId: "u1",
      remapLegacyIds: true,
      preserveExistingIds: {
        children: new Set(["child_primary"]),
        routines: new Set(["default_morning_preschool"])
      }
    });
    expect(preserved.bundle.children[0]?.id).toBe("child_primary");
    expect(preserved.bundle.routines[0]?.id).toBe("default_morning_preschool");
    expect(preserved.bundle.routines[0]?.assignedChildIds).toEqual(["child_primary"]);

    const legacyV2NoChildren = JSON.stringify({
      app: "Rootines",
      version: 2,
      routines: [
        {
          id: "routine_v2",
          title: "Old Morning",
          assignedChildIds: ["child_primary"],
          childOnTimeCounts: { child_primary: 4 },
          childTotalCounts: { child_primary: 5 },
          segments: [{ segmentId: "s1", title: "Brush", durationSeconds: 120 }]
        }
      ]
    });
    const decodedV2 = RoutineBackupCodec.decodeBundle(legacyV2NoChildren, {
      householdId: "hh_1",
      userId: "u1",
      remapLegacyIds: true
    });
    expect(decodedV2.bundle.routines[0]?.assignedChildIds).toEqual([DEFAULT_CHILD_ID]);
    expect(decodedV2.bundle.routines[0]?.childOnTimeCounts).toEqual({ [DEFAULT_CHILD_ID]: 4 });
    expect(decodedV2.bundle.routines[0]?.childTotalCounts).toEqual({ [DEFAULT_CHILD_ID]: 5 });
  });
});

