import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { act, renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { DefaultRoutines, createDefaultChild } from "@rootines/domain";
import { IndexedDbVault, resetVaultForTests, vault } from "../indexedDbVault";
import { createSupabaseAdapter } from "../supabaseAdapter";
import { RoutineStoreProvider, useRoutineStore } from "../routineStore";

function makeWrapper(customVault: IndexedDbVault = vault) {
  const unconfiguredAdapter = createSupabaseAdapter("", "");
  return function Wrapper({ children }: { children: ReactNode }) {
    return (
      <RoutineStoreProvider adapter={unconfiguredAdapter} vaultInstance={customVault}>
        {children}
      </RoutineStoreProvider>
    );
  };
}

describe("routineStore", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    localStorage.clear();
    await resetVaultForTests();
  });

  it("seeds default child and two default routines only on first run", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });

    await waitFor(() => expect(result.current.isReady).toBe(true));

    expect(result.current.children).toHaveLength(1);
    expect(result.current.children[0]?.name).toBe("Kiddo");
    expect(result.current.routines.map((r) => r.id)).toEqual([
      "default_morning_preschool",
      "default_bedtime_routine"
    ]);
    expect(await vault.isInitialized()).toBe(true);
    expect(result.current.syncStatus.state).toBe("local");
  });

  it("does NOT re-seed routines after initialized_flag is true even if routine list is empty", async () => {
    await vault.markInitialized();
    await vault.saveVaultSnapshot({
      householdId: "local_household",
      children: [createDefaultChild("local_household")],
      routines: [],
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });

    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    expect(result.current.routines).toHaveLength(0);
    expect(result.current.children).toHaveLength(1);
  });

  it("shows an edit only once it is saved, and loses neither of two edits made at once", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));
    const [first, second] = result.current.routines;
    let finishSaving!: () => void;
    const saving = new Promise<void>((resolve) => (finishSaving = resolve));
    const save = vault.saveScopedVaultSnapshot.bind(vault);
    vi.spyOn(vault, "saveScopedVaultSnapshot").mockImplementation(async (scope, snapshot) => {
      await saving;
      await save(scope, snapshot);
    });

    let edits!: Promise<unknown>;
    await act(async () => {
      edits = Promise.all([
        result.current.updateRoutine({ ...first!, title: "First edit" }),
        result.current.updateRoutine({ ...second!, title: "Second edit" })
      ]);
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    // Closing the app now would lose these, so the screen must not claim otherwise
    expect(result.current.routines.map((r) => r.title)).toEqual([first!.title, second!.title]);

    await act(async () => {
      finishSaving();
      await edits;
    });
    expect(result.current.routines.map((r) => r.title)).toEqual(["First edit", "Second edit"]);
    const saved = await vault.loadVaultSnapshot();
    expect(saved?.routines.map((r) => r.title)).toEqual(["First edit", "Second edit"]);
  });

  it("keeps a setting changed before saved settings load, and the other saved settings (AC-SSR9)", async () => {
    await vault.saveParentSettings({
      requireParentGate: false,
      chimesEnabled: false,
      defaultReminderLeadMinutes: 30,
      selectedChildId: "child_saved",
      showReorderButtons: true
    });
    let finishLoading!: () => void;
    const loading = new Promise<void>((resolve) => (finishLoading = resolve));
    const load = vault.loadParentSettings.bind(vault);
    vi.spyOn(vault, "loadParentSettings").mockImplementation(async () => {
      const stored = await load();
      await loading;
      return stored;
    });

    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await act(async () => {
      const change = result.current.updateParentSettings({ defaultReminderLeadMinutes: 0 });
      await new Promise((resolve) => setTimeout(resolve, 20));
      finishLoading();
      await change;
    });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const expected = {
      requireParentGate: false,
      chimesEnabled: false,
      defaultReminderLeadMinutes: 0,
      selectedChildId: "child_saved",
      showReorderButtons: true
    };
    expect(result.current.parentSettings).toEqual(expected);
    expect(await load()).toEqual(expected);
  });

  it("loses neither of two settings changed at once (AC-SSR9)", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await act(async () => {
      await Promise.all([
        result.current.updateParentSettings({ chimesEnabled: false }),
        result.current.updateParentSettings({ defaultReminderLeadMinutes: 0 })
      ]);
    });

    const expected = { chimesEnabled: false, defaultReminderLeadMinutes: 0 };
    expect(result.current.parentSettings).toMatchObject(expected);
    expect(await vault.loadParentSettings()).toMatchObject(expected);
  });

  it("supports child CRUD while enforcing at least 1 child", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await expect(result.current.deleteChild(result.current.children[0]!.id)).rejects.toThrow(
      /at least one child/i
    );

    let createdId = "";
    await act(async () => {
      const leo = await result.current.createChild({
        name: "Leo",
        avatarIconKey: "sun",
        colorKey: "sky"
      });
      createdId = leo.id;
    });

    expect(result.current.children).toHaveLength(2);
    const leo = result.current.children.find((c) => c.id === createdId)!;
    await act(async () => {
      await result.current.updateChild({ ...leo, name: "Leonardo" });
    });
    expect(result.current.children.find((c) => c.id === createdId)?.name).toBe("Leonardo");

    await act(async () => {
      await result.current.deleteChild(createdId);
    });
    expect(result.current.children).toHaveLength(1);
  });

  it("increments progressRevision and prepends history on adjustChildStars", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const childId = result.current.children[0]!.id;
    await act(async () => {
      await result.current.adjustChildStars(childId, 5, 6, "bonus_effort", "Mom");
    });

    const updated = result.current.children[0]!;
    expect(updated.onTimeCompletions).toBe(5);
    expect(updated.totalCompletions).toBe(6);
    expect(updated.progressRevision).toBe(1);
    expect(updated.starAdjustmentHistory).toHaveLength(1);
    expect(updated.starAdjustmentHistory[0]).toContain("|5|5|bonus_effort|Mom");
  });

  it("reorders routines sequentially and updates completion star math monotonically per child", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const [first, second] = result.current.routines;
    await act(async () => {
      await result.current.reorderRoutines([second!.id, first!.id]);
    });

    expect(result.current.routines[0]?.id).toBe(second!.id);
    expect(result.current.routines[0]?.sortOrder).toBe(0);
    expect(result.current.routines[1]?.id).toBe(first!.id);
    expect(result.current.routines[1]?.sortOrder).toBe(1);

    const childId = result.current.children[0]!.id;
    await act(async () => {
      await result.current.recordRoutineCompletion(second!.id, true, childId);
      await result.current.recordRoutineCompletion(second!.id, false, childId);
    });

    const updatedRoutine = result.current.routines.find((r) => r.id === second!.id)!;
    const updatedChild = result.current.children.find((c) => c.id === childId)!;

    expect(updatedRoutine.onTimeCompletions).toBe(1);
    expect(updatedRoutine.totalCompletions).toBe(2);
    expect(updatedRoutine.lastCompletedOnTime).toBe(false);
    expect(updatedRoutine.childOnTimeCounts[childId]).toBe(1);
    expect(updatedRoutine.childTotalCounts[childId]).toBe(2);
    expect(updatedChild.onTimeCompletions).toBe(1);
    expect(updatedChild.totalCompletions).toBe(2);
  });

  it("tracks custom icon usage counts across children, routines, and steps and deletes with tombstone", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await act(async () => {
      await result.current.saveCustomIcon({
        id: "dino_icon",
        householdId: "local_household",
        createdByUserId: "local_user",
        label: "Dino",
        iconType: "vector",
        strokesData: "mint|m|0.100,0.200;0.900,0.800"
      });
    });

    const child = result.current.children[0]!;
    const routine = result.current.routines[0]!;
    await act(async () => {
      await result.current.updateChild({ ...child, avatarIconKey: "sketch_dino_icon" });
      await result.current.updateRoutine({
        ...routine,
        iconKey: "sketch_dino_icon",
        segments: routine.segments.map((seg, idx) =>
          idx === 0 ? { ...seg, iconKey: "custom:dino_icon" } : seg
        )
      });
    });

    expect(result.current.countIconUsages("dino_icon")).toBe(3);

    await act(async () => {
      await result.current.deleteCustomIcon("dino_icon");
    });

    expect(result.current.customIcons).toHaveLength(0);
    const saved = await vault.loadVaultSnapshot();
    expect(saved?.tombstones.icon_dino_icon).toBeDefined();
  });

  it("imports Android v3 JSON backup with legacy non-UUID IDs and preserves vault on invalid input (Issue #6)", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const androidV3Backup = JSON.stringify({
      app: "Rootines",
      version: 3,
      exportedAtMillis: 1_700_000_000_000,
      children: [
        {
          id: "legacy_kid_maya",
          name: "Maya",
          avatarIconKey: "sketch_legacy_icon_cat",
          colorKey: "berry",
          sortOrder: 0,
          onTimeCompletions: 12,
          totalCompletions: 15,
          progressRevision: 2,
          starAdjustmentHistory: ["1700000000000|2|12|bonus_effort|Dad"]
        }
      ],
      customIcons: [
        {
          id: "legacy_icon_cat",
          label: "Cat",
          strokesData: "berry|m|0.200,0.200;0.800,0.800"
        }
      ],
      routines: [
        {
          ...DefaultRoutines.morningPreschool("old_hh", "old_u"),
          id: "legacy_morning_1",
          title: "Imported Morning",
          iconKey: "sketch_legacy_icon_cat",
          assignedChildIds: ["legacy_kid_maya"],
          onTimeCompletions: 4,
          totalCompletions: 5,
          childOnTimeCounts: { legacy_kid_maya: 4 },
          childTotalCounts: { legacy_kid_maya: 5 }
        }
      ]
    });

    let summary;
    await act(async () => {
      summary = await result.current.importBackupJson(androidV3Backup);
    });

    expect(summary).toEqual({
      childrenImported: 1,
      routinesImported: 1,
      iconsImported: 1,
      remappedIdsCount: 3
    });

    const importedChild = result.current.children.find((c) => c.name === "Maya");
    const importedRoutine = result.current.routines.find((r) => r.title === "Imported Morning");
    const importedIcon = result.current.customIcons.find((i) => i.label === "Cat");

    expect(importedChild).toBeDefined();
    expect(importedChild?.onTimeCompletions).toBe(12);
    expect(importedChild?.totalCompletions).toBe(15);
    expect(importedChild?.id).toMatch(/^[0-9a-f-]{36}$/i);
    expect(importedRoutine?.id).toMatch(/^[0-9a-f-]{36}$/i);
    expect(importedIcon?.id).toMatch(/^[0-9a-f-]{36}$/i);
    expect(importedChild?.avatarIconKey).toBe(`sketch_${importedIcon!.id}`);
    expect(importedRoutine?.iconKey).toBe(`sketch_${importedIcon!.id}`);
    expect(importedRoutine?.assignedChildIds).toEqual([importedChild!.id]);

    const routinesBeforeError = result.current.routines.map((r) => r.id);
    await expect(result.current.importBackupJson("{not valid json")).rejects.toThrow(/valid JSON/i);
    expect(result.current.routines.map((r) => r.id)).toEqual(routinesBeforeError);

    const exported = result.current.exportBackupJson();
    const parsedExport = JSON.parse(exported) as { version: number; routines: unknown[]; children: unknown[] };
    expect(parsedExport.version).toBe(3);
    expect(parsedExport.routines.length).toBeGreaterThanOrEqual(3);
    expect(parsedExport.children.length).toBeGreaterThanOrEqual(1);
  });

  it("does not increment child or routine Growing Tree counts on one-time adventure completion", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    let oneTimeId = "";
    await act(async () => {
      const created = await result.current.createRoutine({
        ...DefaultRoutines.morningPreschool("local_household", "local_user"),
        id: "one_time_zoo",
        title: "Zoo Trip",
        oneTime: true,
        onTimeCompletions: 0,
        totalCompletions: 0,
        childOnTimeCounts: {},
        childTotalCounts: {}
      });
      oneTimeId = created.id;
    });

    const childId = result.current.children[0]!.id;
    await act(async () => {
      await result.current.recordRoutineCompletion(oneTimeId, true, childId);
    });

    expect(result.current.children[0]?.onTimeCompletions).toBe(0);
    expect(result.current.children[0]?.totalCompletions).toBe(0);
    const routineAfter = result.current.routines.find((r) => r.id === oneTimeId)!;
    expect(routineAfter.onTimeCompletions).toBe(0);
    expect(routineAfter.totalCompletions).toBe(0);
  });

  it("reorders children atomically even when initial sortOrder values are equal and cleans assignedChildIds on delete", async () => {
    await vault.markInitialized();
    await vault.saveVaultSnapshot({
      householdId: "local_household",
      children: [
        { ...createDefaultChild("local_household"), id: "c_alpha", name: "Alpha", sortOrder: 0 },
        { ...createDefaultChild("local_household"), id: "c_beta", name: "Beta", sortOrder: 0 }
      ],
      routines: [
        {
          ...DefaultRoutines.morningPreschool("local_household", "local_user"),
          assignedChildIds: ["c_alpha", "c_beta"]
        }
      ],
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });

    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await act(async () => {
      await result.current.reorderChildren(["c_beta", "c_alpha"]);
    });

    expect(result.current.children.map((c) => c.id)).toEqual(["c_beta", "c_alpha"]);
    expect(result.current.children.map((c) => c.sortOrder)).toEqual([0, 1]);

    await act(async () => {
      await result.current.deleteChild("c_beta");
    });

    expect(result.current.children.map((c) => c.id)).toEqual(["c_alpha"]);
    expect(result.current.routines[0]?.assignedChildIds).toEqual(["c_alpha"]);
    const saved = await vault.loadVaultSnapshot();
    expect(saved?.pendingRoutineUpserts.has("default_morning_preschool")).toBe(true);
  });

  it("normalizes householdId and non-UUID createdByUserId when pushing upserts in syncNow", async () => {
    const activeUuid = "11111111-2222-4333-8444-555555555555";
    const hhId = "hh_cloud_1";
    const pushedChildren: Array<{ id: string; householdId: string }> = [];
    const pushedRoutines: Array<{ id: string; householdId: string; createdByUserId: string }> = [];
    const pushedIcons: Array<{ id: string; householdId: string; createdByUserId: string }> = [];

    const mockAdapter = {
      ...createSupabaseAdapter("", ""),
      isConfigured: true,
      getSession: vi.fn().mockResolvedValue({
        user: { id: activeUuid, email: "mom@example.com", displayName: "Mom" },
        session: {}
      }),
      ensureHousehold: vi.fn().mockResolvedValue({
        id: hhId,
        ownerId: activeUuid,
        name: "Cloud Family",
        joinCode: "ABC234",
        proLiveSync: true
      }),
      onAuthStateChange: vi.fn().mockReturnValue(() => {}),
      subscribeHouseholdRealtime: vi.fn().mockReturnValue(() => {}),
      calibrateServerClockOffset: vi.fn().mockResolvedValue(0),
      deleteEntityWithTombstone: vi.fn().mockResolvedValue(undefined),
      submitOutboxEntry: vi.fn().mockResolvedValue("held"),
      pullHouseholdSnapshot: vi.fn().mockResolvedValue({
        children: [
          {
            ...createDefaultChild(hhId),
            id: "c_cloud",
            name: "Maya",
            onTimeCompletions: 1,
            totalCompletions: 1,
            progressRevision: 0
          }
        ],
        routines: [
          {
            ...DefaultRoutines.morningPreschool(hhId, "firebase_legacy_uid"),
            id: "r_ahead",
            onTimeCompletions: 1,
            totalCompletions: 1
          }
        ],
        customIcons: [],
        deleteRegister: [],
        liveSessions: []
      }),
      upsertChild: vi.fn().mockImplementation(async (child) => {
        pushedChildren.push({ id: child.id, householdId: child.householdId });
        return child;
      }),
      upsertRoutine: vi.fn().mockImplementation(async (routine) => {
        pushedRoutines.push({
          id: routine.id,
          householdId: routine.householdId,
          createdByUserId: routine.createdByUserId
        });
        return routine;
      }),
      upsertCustomIcon: vi.fn().mockImplementation(async (icon) => {
        pushedIcons.push({
          id: icon.id,
          householdId: icon.householdId,
          createdByUserId: icon.createdByUserId
        });
        return icon;
      })
    };

    await vault.markInitialized();
    await vault.saveVaultSnapshot({
      householdId: "old_local_hh",
      children: [
        {
          ...createDefaultChild("old_local_hh"),
          id: "c_cloud",
          name: "Maya",
          onTimeCompletions: 3,
          totalCompletions: 3,
          progressRevision: 0
        }
      ],
      routines: [
        {
          ...DefaultRoutines.morningPreschool("old_local_hh", "firebase_legacy_uid"),
          id: "r_ahead",
          onTimeCompletions: 5,
          totalCompletions: 5
        }
      ],
      customIcons: [
        {
          id: "icon_legacy",
          householdId: "old_local_hh",
          createdByUserId: "firebase_legacy_uid",
          label: "Star",
          iconType: "vector",
          strokesData: "coral|m|0.100,0.100;0.900,0.900"
        }
      ],
      tombstones: {},
      pendingChildUpserts: new Set(["c_cloud"]),
      pendingRoutineUpserts: new Set(["r_ahead"]),
      pendingIconUpserts: new Set(["icon_legacy"]),
      updatedAtMillis: Date.now()
    });

    const Wrapper = ({ children }: { children: ReactNode }) => (
      <RoutineStoreProvider adapter={mockAdapter} vaultInstance={vault}>
        {children}
      </RoutineStoreProvider>
    );

    const { result } = renderHook(() => useRoutineStore(), { wrapper: Wrapper });
    await waitFor(() => expect(result.current.syncStatus.state).toBe("synced"));

    expect(pushedChildren).toContainEqual({ id: "c_cloud", householdId: hhId });
    expect(pushedRoutines).toContainEqual({
      id: "r_ahead",
      householdId: hhId,
      createdByUserId: activeUuid
    });
    expect(pushedIcons).toContainEqual({
      id: "icon_legacy",
      householdId: hhId,
      createdByUserId: activeUuid
    });
  });

  it("updates selectedChildId when backup import replaces untouched default child", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await act(async () => {
      await result.current.updateParentSettings({ selectedChildId: result.current.children[0]!.id });
    });

    const backup = JSON.stringify({
      app: "Rootines",
      version: 3,
      children: [
        {
          id: "legacy_zoe",
          name: "Zoe",
          avatarIconKey: "star",
          colorKey: "lavender",
          sortOrder: 0,
          onTimeCompletions: 3,
          totalCompletions: 3
        }
      ],
      routines: [DefaultRoutines.morningPreschool("old_hh", "old_u")],
      customIcons: []
    });

    await act(async () => {
      await result.current.importBackupJson(backup);
    });

    const zoe = result.current.children.find((c) => c.name === "Zoe")!;
    expect(result.current.parentSettings.selectedChildId).toBe(zoe.id);
    expect(result.current.selectedChild?.id).toBe(zoe.id);
  });

  it("monotonically preserves higher completion and star counts on stale updateRoutine and updateChild", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const child = result.current.children[0]!;
    const routine = result.current.routines[0]!;
    const staleRoutine = { ...routine };
    const staleChild = { ...child };

    await act(async () => {
      await result.current.recordRoutineCompletion(routine.id, true, child.id);
    });
    expect(result.current.routines.find((r) => r.id === routine.id)?.onTimeCompletions).toBe(1);
    expect(result.current.children.find((c) => c.id === child.id)?.onTimeCompletions).toBe(1);

    await act(async () => {
      await result.current.updateRoutine({ ...staleRoutine, title: "Updated Title" });
      await result.current.updateChild({ ...staleChild, name: "Updated Name" });
    });

    const afterRoutine = result.current.routines.find((r) => r.id === routine.id)!;
    const afterChild = result.current.children.find((c) => c.id === child.id)!;
    expect(afterRoutine.title).toBe("Updated Title");
    expect(afterRoutine.onTimeCompletions).toBe(1);
    expect(afterRoutine.totalCompletions).toBe(1);
    expect(afterRoutine.childOnTimeCounts[child.id]).toBe(1);
    expect(afterChild.name).toBe("Updated Name");
    expect(afterChild.onTimeCompletions).toBe(1);
    expect(afterChild.totalCompletions).toBe(1);
  });

  it("tombstones replaced untouched child_primary on backup import and isolates joinHouseholdByCode vault state", async () => {
    const hhA = {
      id: "11111111-1111-4111-8111-111111111111",
      ownerId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      name: "Family A",
      joinCode: "ABC234",
      proLiveSync: true
    };
    const hhB = {
      id: "22222222-2222-4222-8222-222222222222",
      ownerId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
      name: "Family B",
      joinCode: "XYZ789",
      proLiveSync: true
    };
    const user = {
      id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      email: "mom@example.com",
      displayName: "Mom"
    };
    const pushedRoutinesToB: string[] = [];
    const mockAdapter = {
      ...createSupabaseAdapter("", ""),
      isConfigured: true,
      getSession: vi.fn(async () => ({ user, session: {} as never })),
      ensureHousehold: vi.fn(async () => hhA),
      joinHouseholdByCode: vi.fn(async () => hhB),
      pullHouseholdSnapshot: vi.fn(async (hhId: string) => {
        if (hhId === hhB.id) {
          return {
            children: [
              {
                id: "33333333-3333-4333-8333-333333333333",
                householdId: hhB.id,
                name: "Bee",
                avatarIconKey: "star",
                colorKey: "gold",
                sortOrder: 0,
                onTimeCompletions: 2,
                totalCompletions: 2,
                progressRevision: 0,
                starAdjustmentHistory: []
              }
            ],
            routines: [],
            customIcons: [],
            deleteRegister: [],
            liveSessions: []
          };
        }
        return {
          children: [],
          routines: [],
          customIcons: [],
          deleteRegister: [],
          liveSessions: []
        };
      }),
      upsertChild: vi.fn(async (c) => c),
      upsertRoutine: vi.fn(async (r) => {
        if (r.householdId === hhB.id) pushedRoutinesToB.push(r.title);
        return r;
      }),
      upsertCustomIcon: vi.fn(async (i) => i),
      deleteEntityWithTombstone: vi.fn(async () => {}),
      calibrateServerClockOffset: vi.fn(async () => 0),
      subscribeHouseholdRealtime: vi.fn(() => () => {})
    };

    const Wrapper = ({ children }: { children: ReactNode }) => (
      <RoutineStoreProvider adapter={mockAdapter} vaultInstance={vault}>
        {children}
      </RoutineStoreProvider>
    );

    const { result } = renderHook(() => useRoutineStore(), { wrapper: Wrapper });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    // Import v3 backup replacing untouched child_primary -> must record tombstone
    const backup = JSON.stringify({
      app: "Rootines",
      version: 3,
      children: [
        {
          id: "44444444-4444-4444-8444-444444444444",
          name: "Zoe",
          avatarIconKey: "star",
          colorKey: "lavender",
          sortOrder: 0,
          onTimeCompletions: 3,
          totalCompletions: 3
        }
      ],
      routines: [
        {
          ...DefaultRoutines.morningPreschool(hhA.id, user.id),
          id: "55555555-5555-4555-8555-555555555555",
          title: "Household A Private Routine"
        }
      ],
      customIcons: []
    });

    await act(async () => {
      await result.current.importBackupJson(backup);
    });
    const afterImport = await vault.loadScopedVaultSnapshot(`cloud:${user.id}:${hhA.id}`);
    expect(afterImport?.tombstones["child_child_primary"]).toBeDefined();

    // Join Household B -> Household A's private routine must NOT be uploaded into Household B
    pushedRoutinesToB.length = 0;
    await act(async () => {
      await result.current.joinHouseholdByCode("XYZ789", "Mom");
    });
    expect(pushedRoutinesToB).not.toContain("Household A Private Routine");
    expect(result.current.children.map((c) => c.name)).toEqual(["Bee"]);
  });

  it("isolates failing upsert errors in syncNow without blocking healthy rows or remote pull", async () => {
    const hhId = "11111111-1111-4111-8111-111111111111";
    const userId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    const user = { id: userId, email: "dad@example.com", displayName: "Dad" };
    const hh = { id: hhId, ownerId: userId, name: "Home", joinCode: "H7K9P2", proLiveSync: true };

    const mockAdapter = {
      ...createSupabaseAdapter("", ""),
      isConfigured: true,
      getSession: vi.fn(async () => ({ user, session: {} as never })),
      ensureHousehold: vi.fn(async () => hh),
      pullHouseholdSnapshot: vi.fn(async () => ({
        children: [
          {
            id: "99999999-9999-4999-8999-999999999999",
            householdId: hhId,
            name: "RemoteKid",
            avatarIconKey: "star",
            colorKey: "mint",
            sortOrder: 0,
            onTimeCompletions: 5,
            totalCompletions: 5,
            progressRevision: 0,
            starAdjustmentHistory: []
          }
        ],
        routines: [],
        customIcons: [],
        deleteRegister: [],
        liveSessions: []
      })),
      upsertChild: vi.fn(async (c) => c),
      upsertRoutine: vi.fn(async (r) => {
        if (r.id === "default_morning_preschool") {
          throw new Error("Simulated single-row rejection");
        }
        return r;
      }),
      upsertCustomIcon: vi.fn(async (i) => i),
      deleteEntityWithTombstone: vi.fn(async () => {}),
      calibrateServerClockOffset: vi.fn(async () => 0),
      subscribeHouseholdRealtime: vi.fn(() => () => {})
    };

    const Wrapper = ({ children }: { children: ReactNode }) => (
      <RoutineStoreProvider adapter={mockAdapter} vaultInstance={vault}>
        {children}
      </RoutineStoreProvider>
    );

    const { result } = renderHook(() => useRoutineStore(), { wrapper: Wrapper });
    await waitFor(() => expect(result.current.isReady).toBe(true));
    await waitFor(() =>
      expect(result.current.children.some((c) => c.name === "RemoteKid")).toBe(true)
    );
    expect(mockAdapter.upsertRoutine).toHaveBeenCalledWith(
      expect.objectContaining({ id: "default_bedtime_routine" }),
      { isNew: true }
    );
  });

  it("prunes remotely deleted liveSessions on syncNow, tracks serverClockCalibrated, and does not recreate household on TOKEN_REFRESHED after leaveHousehold", async () => {
    const vault = new IndexedDbVault(`test_vault_p1_sync_${Date.now()}`);
    const hh = {
      id: "11111111-1111-4111-8111-111111111111",
      ownerId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      name: "Family",
      joinCode: "ABC234",
      proLiveSync: true
    };
    const user = {
      id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      email: "mom@example.com",
      displayName: "Mom"
    };
    let remoteSessions = [
      {
        householdId: hh.id,
        childId: "child_primary",
        childName: "Kiddo",
        routineSnapshot: DefaultRoutines.morningPreschool(hh.id, user.id),
        status: "running" as const,
        currentSegmentIndex: 0,
        currentSegmentActiveItems: 1,
        totalMillisInSegment: 180_000,
        segmentEndEpochMillis: Date.now() + 180_000,
        pausedRemainingMillis: 0,
        pausedOvertimeMillis: 0,
        routineStartEpochMillis: Date.now(),
        totalPausedMillis: 0,
        effectiveTargetEpochMillis: 0,
        completedSegmentIds: [],
        skippedSegmentIds: [],
        savedProgressBySegment: {},
        segmentOvertimeMillisById: {},
        finishedOnTime: false,
        hasLiveRoutineChanges: false,
        updatedByDeviceId: "dev_remote",
        updatedByName: "Dad",
        revision: 1,
        runId: "run_1",
        watermarkEpochMillis: Date.now(),
        serverClockCalibrated: true,
        publishedAtClientEpochMillis: Date.now()
      }
    ];
    let authCb: ((u: typeof user | null) => void) | null = null;
    const ensureHousehold = vi.fn(async () => hh);
    const mockAdapter = {
      ...createSupabaseAdapter("", ""),
      isConfigured: true,
      getSession: vi.fn(async () => ({ user, session: {} as never })),
      onAuthStateChange: vi.fn((cb) => {
        authCb = cb;
        return () => {};
      }),
      ensureHousehold,
      leaveHousehold: vi.fn(async () => {}),
      pullHouseholdSnapshot: vi.fn(async () => ({
        children: [],
        routines: [],
        customIcons: [],
        deleteRegister: [],
        liveSessions: remoteSessions
      })),
      upsertChild: vi.fn(async (c) => c),
      upsertRoutine: vi.fn(async (r) => r),
      upsertCustomIcon: vi.fn(async (i) => i),
      deleteEntityWithTombstone: vi.fn(async () => {}),
      calibrateServerClockOffset: vi.fn(async () => 250),
      subscribeHouseholdRealtime: vi.fn(() => () => {})
    };

    const Wrapper = ({ children }: { children: ReactNode }) => (
      <RoutineStoreProvider adapter={mockAdapter} vaultInstance={vault}>
        {children}
      </RoutineStoreProvider>
    );

    const { result } = renderHook(() => useRoutineStore(), { wrapper: Wrapper });
    await waitFor(() => expect(result.current.serverClockCalibrated).toBe(true));
    expect(result.current.serverClockOffsetMillis).toBe(250);
    expect(result.current.liveSessions.child_primary?.runId).toBe("run_1");

    // Remote clears session -> next syncNow prunes it cleanly!
    remoteSessions = [];
    await act(async () => {
      await result.current.syncNow();
    });
    expect(result.current.liveSessions.child_primary).toBeUndefined();

    // Leave household -> subsequent TOKEN_REFRESHED (same user) must NOT recreate household
    const ensureCallsBeforeLeave = ensureHousehold.mock.calls.length;
    await act(async () => {
      await result.current.leaveHousehold();
    });
    expect(result.current.household).toBeNull();
    expect(result.current.serverClockCalibrated).toBe(false);

    await act(async () => {
      authCb?.(user);
    });
    expect(ensureHousehold.mock.calls.length).toBe(ensureCallsBeforeLeave);
  });

  it("prepends new custom icons to index 0 and clears dangling icon references on deleteCustomIcon", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    await act(async () => {
      await result.current.saveCustomIcon({
        id: "icon_older",
        householdId: "local_household",
        createdByUserId: "local_user",
        label: "Older",
        iconType: "vector",
        strokesData: "mint|m|0.100,0.100;0.900,0.900"
      });
      await result.current.saveCustomIcon({
        id: "icon_newer",
        householdId: "local_household",
        createdByUserId: "local_user",
        label: "Newer",
        iconType: "vector",
        strokesData: "sky|m|0.100,0.100;0.900,0.900"
      });
    });

    expect(result.current.customIcons.map((i) => i.id)).toEqual(["icon_newer", "icon_older"]);

    const child = result.current.children[0]!;
    const routine = result.current.routines[0]!;
    await act(async () => {
      await result.current.updateChild({ ...child, avatarIconKey: "sketch_icon_newer" });
      await result.current.updateRoutine({
        ...routine,
        iconKey: "sketch_icon_newer",
        segments: routine.segments.map((seg, idx) =>
          idx === 0 ? { ...seg, iconKey: "custom:icon_newer" } : seg
        )
      });
    });

    await act(async () => {
      await result.current.deleteCustomIcon("icon_newer");
    });

    const updatedChild = result.current.children.find((c) => c.id === child.id)!;
    const updatedRoutine = result.current.routines.find((r) => r.id === routine.id)!;
    expect(updatedChild.avatarIconKey).toBe("star");
    expect(updatedRoutine.iconKey).toBe("");
    expect(updatedRoutine.segments[0]?.iconKey).toBe("star");
  });

  it("duplicates a routine with fresh segmentIds, zero completions, and max+1 sortOrder", async () => {
    const { result } = renderHook(() => useRoutineStore(), { wrapper: makeWrapper() });
    await waitFor(() => expect(result.current.isReady).toBe(true));

    const source = result.current.routines[0]!;
    await act(async () => {
      await result.current.recordRoutineCompletion(source.id, true, result.current.children[0]!.id);
    });

    let copyId = "";
    await act(async () => {
      const copy = await result.current.duplicateRoutine(source.id);
      expect(copy).not.toBeNull();
      copyId = copy!.id;
    });

    const copy = result.current.routines.find((r) => r.id === copyId)!;
    expect(copy.id).not.toBe(source.id);
    expect(copy.title).toContain("Copy");
    expect(copy.onTimeCompletions).toBe(0);
    expect(copy.totalCompletions).toBe(0);
    expect(copy.childOnTimeCounts).toEqual({});
    expect(copy.childTotalCounts).toEqual({});
    expect(copy.sortOrder).toBeGreaterThan(
      Math.max(...result.current.routines.filter((r) => r.id !== copyId).map((r) => r.sortOrder))
    );
    expect(copy.segments.map((s) => s.segmentId)).not.toEqual(
      source.segments.map((s) => s.segmentId)
    );
  });
});

