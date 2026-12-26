import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  DefaultRoutines,
  createDefaultChild,
  type CloudVaultSnapshot
} from "@rootines/domain";
import {
  DEFAULT_PARENT_SETTINGS,
  IndexedDbVault,
  VAULT_DB_NAME,
  VAULT_KEYS,
  VAULT_STORE_NAME,
  requestPersistentStorage,
  resetVaultForTests,
  vault
} from "../indexedDbVault";

function makeSnapshot(): CloudVaultSnapshot {
  return {
    householdId: "hh_test_1",
    children: [createDefaultChild("hh_test_1")],
    routines: [DefaultRoutines.morningPreschool("hh_test_1", "user_1")],
    customIcons: [
      {
        id: "icon_1",
        householdId: "hh_test_1",
        createdByUserId: "user_1",
        label: "Rocket",
        iconType: "vector",
        strokesData: "coral|m|0.100,0.200;0.800,0.900"
      }
    ],
    tombstones: {
      routine_old_1: {
        entityType: "routine",
        entityId: "old_1",
        deletedAtEpochMillis: 1_700_000_000_000,
        deletedByUid: "user_1",
        pendingCloudSync: true
      }
    },
    pendingChildUpserts: new Set(["child_primary"]),
    pendingRoutineUpserts: new Set(["default_morning_preschool"]),
    pendingIconUpserts: new Set(["icon_1"]),
    updatedAtMillis: 1_700_000_000_500
  };
}

describe("IndexedDbVault", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    localStorage.clear();
    await resetVaultForTests();
  });

  it("uses the canonical database name, store name, and keys", () => {
    expect(VAULT_DB_NAME).toBe("rootines_vault_v1");
    expect(VAULT_STORE_NAME).toBe("kv");
    expect(VAULT_KEYS.VAULT_SNAPSHOT).toBe("vault_snapshot");
    expect(VAULT_KEYS.ACTIVE_TIMER_STATE).toBe("active_timer_state");
    expect(VAULT_KEYS.PARENT_SETTINGS).toBe("parent_settings");
    expect(VAULT_KEYS.DEVICE_ID).toBe("device_id");
    expect(VAULT_KEYS.INITIALIZED_FLAG).toBe("initialized_flag");
  });

  it("round-trips CloudVaultSnapshot converting Set fields to arrays on write and back to Set on read", async () => {
    const snapshot = makeSnapshot();
    await vault.saveVaultSnapshot(snapshot);

    // Raw record stored in IndexedDB should serialize Sets as plain string arrays
    const raw = await vault.get<Record<string, unknown>>(VAULT_KEYS.VAULT_SNAPSHOT);
    expect(Array.isArray(raw?.pendingChildUpserts)).toBe(true);
    expect(Array.isArray(raw?.pendingRoutineUpserts)).toBe(true);
    expect(Array.isArray(raw?.pendingIconUpserts)).toBe(true);

    const loaded = await vault.loadVaultSnapshot();
    expect(loaded).not.toBeNull();
    expect(loaded?.pendingChildUpserts).toBeInstanceOf(Set);
    expect(loaded?.pendingRoutineUpserts).toBeInstanceOf(Set);
    expect(loaded?.pendingIconUpserts).toBeInstanceOf(Set);
    expect(Array.from(loaded!.pendingChildUpserts)).toEqual(["child_primary"]);
    expect(Array.from(loaded!.pendingRoutineUpserts)).toEqual(["default_morning_preschool"]);
    expect(Array.from(loaded!.pendingIconUpserts)).toEqual(["icon_1"]);
    expect(loaded?.tombstones.routine_old_1?.deletedAtEpochMillis).toBe(1_700_000_000_000);
    expect(loaded?.routines[0]?.title).toBe("Morning Preschool");
  });

  it("returns DEFAULT_PARENT_SETTINGS when unset and persists updates", async () => {
    const initial = await vault.loadParentSettings();
    expect(initial).toEqual(DEFAULT_PARENT_SETTINGS);
    expect(DEFAULT_PARENT_SETTINGS).toEqual({
      requireParentGate: true,
      chimesEnabled: true,
      defaultReminderLeadMinutes: 10,
      selectedChildId: null,
      showReorderButtons: false
    });

    const updated = {
      requireParentGate: false,
      chimesEnabled: false,
      defaultReminderLeadMinutes: 15,
      selectedChildId: "child_abc",
      showReorderButtons: true
    };
    await vault.saveParentSettings(updated);
    expect(await vault.loadParentSettings()).toEqual(updated);
  });

  it("generates a stable deviceId across repeated and concurrent calls", async () => {
    const [first, second] = await Promise.all([
      vault.getOrCreateDeviceId(),
      vault.getOrCreateDeviceId()
    ]);
    const third = await vault.getOrCreateDeviceId();

    expect(first.length).toBeGreaterThan(8);
    expect(second).toBe(first);
    expect(third).toBe(first);
  });

  it("persists and clears active timer state and tracks initialized flag", async () => {
    expect(await vault.isInitialized()).toBe(false);
    await vault.markInitialized();
    expect(await vault.isInitialized()).toBe(true);

    expect(await vault.loadActiveTimerState()).toBeNull();
    const timerState = { routineId: "r_1", remainingSeconds: 42, paused: false };
    await vault.saveActiveTimerState(timerState);
    expect(await vault.loadActiveTimerState<typeof timerState>()).toEqual(timerState);

    await vault.saveActiveTimerState(null);
    expect(await vault.loadActiveTimerState()).toBeNull();
  });

  it("falls back to localStorage when IndexedDB is unavailable", async () => {
    const originalIdb = globalThis.indexedDB;
    Object.defineProperty(globalThis, "indexedDB", {
      value: undefined,
      configurable: true
    });

    try {
      const fallbackVault = new IndexedDbVault("rootines_fallback_ls_test");
      const snapshot = makeSnapshot();
      await fallbackVault.saveVaultSnapshot(snapshot);
      const loaded = await fallbackVault.loadVaultSnapshot();

      expect(loaded).not.toBeNull();
      expect(loaded?.pendingRoutineUpserts).toBeInstanceOf(Set);
      expect(loaded?.pendingRoutineUpserts.has("default_morning_preschool")).toBe(true);
      expect(localStorage.length).toBeGreaterThan(0);

      await fallbackVault.remove(VAULT_KEYS.VAULT_SNAPSHOT);
      expect(await fallbackVault.loadVaultSnapshot()).toBeNull();
    } finally {
      Object.defineProperty(globalThis, "indexedDB", {
        value: originalIdb,
        configurable: true
      });
    }
  });

  it("falls back to in-memory storage when both IndexedDB and localStorage fail", async () => {
    const originalIdb = globalThis.indexedDB;
    Object.defineProperty(globalThis, "indexedDB", {
      value: undefined,
      configurable: true
    });
    const setItemSpy = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("QuotaExceededError");
    });
    const getItemSpy = vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("SecurityError");
    });
    const removeItemSpy = vi.spyOn(Storage.prototype, "removeItem").mockImplementation(() => {
      throw new Error("SecurityError");
    });

    try {
      const memVault = new IndexedDbVault("rootines_fallback_mem_test");
      await memVault.saveVaultSnapshot(makeSnapshot());
      const loaded = await memVault.loadVaultSnapshot();

      expect(loaded?.pendingIconUpserts).toBeInstanceOf(Set);
      expect(loaded?.pendingIconUpserts.has("icon_1")).toBe(true);

      await memVault.remove(VAULT_KEYS.VAULT_SNAPSHOT);
      expect(await memVault.loadVaultSnapshot()).toBeNull();
      expect(setItemSpy).toHaveBeenCalled();
      expect(getItemSpy).toHaveBeenCalled();
      expect(removeItemSpy).toHaveBeenCalled();
    } finally {
      Object.defineProperty(globalThis, "indexedDB", {
        value: originalIdb,
        configurable: true
      });
    }
  });

  it("handles requestPersistentStorage best-effort when available or unavailable", async () => {
    const originalStorage = navigator.storage;
    Object.defineProperty(navigator, "storage", {
      value: undefined,
      configurable: true
    });
    expect(await requestPersistentStorage()).toBe(false);

    Object.defineProperty(navigator, "storage", {
      value: { persist: vi.fn().mockResolvedValue(true) },
      configurable: true
    });
    expect(await requestPersistentStorage()).toBe(true);

    Object.defineProperty(navigator, "storage", {
      value: { persist: vi.fn().mockRejectedValue(new Error("Denied")) },
      configurable: true
    });
    expect(await requestPersistentStorage()).toBe(false);

    Object.defineProperty(navigator, "storage", {
      value: originalStorage,
      configurable: true
    });
  });

  it("isolates vault snapshots across local and cloud:(userId, householdId) scopes", async () => {
    const localSnap = makeSnapshot();
    localSnap.householdId = "local_household";
    const hhASnap = makeSnapshot();
    hhASnap.householdId = "hh_a";
    hhASnap.children = [{ ...hhASnap.children[0]!, name: "Alice" }];
    const hhBSnap = makeSnapshot();
    hhBSnap.householdId = "hh_b";
    hhBSnap.children = [{ ...hhBSnap.children[0]!, name: "Bob" }];

    await vault.saveScopedVaultSnapshot("local", localSnap);
    await vault.saveScopedVaultSnapshot("cloud:user_1:hh_a", hhASnap);
    await vault.saveScopedVaultSnapshot("cloud:user_1:hh_b", hhBSnap);

    expect((await vault.loadScopedVaultSnapshot("local"))?.householdId).toBe("local_household");
    expect((await vault.loadScopedVaultSnapshot("cloud:user_1:hh_a"))?.children[0]?.name).toBe("Alice");
    expect((await vault.loadScopedVaultSnapshot("cloud:user_1:hh_b"))?.children[0]?.name).toBe("Bob");
  });

  it("clears stale localStorage fallback copy once IndexedDB write succeeds", async () => {
    const staleKey = `${vault.dbName}:${VAULT_KEYS.PARENT_SETTINGS}`;
    localStorage.setItem(staleKey, JSON.stringify({ requireParentGate: false }));
    await vault.saveParentSettings({
      ...DEFAULT_PARENT_SETTINGS,
      requireParentGate: true
    });
    expect(localStorage.getItem(staleKey)).toBeNull();
    const loaded = await vault.loadParentSettings();
    expect(loaded.requireParentGate).toBe(true);
  });
});

