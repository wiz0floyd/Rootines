import "fake-indexeddb/auto";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import {
  DefaultRoutines,
  RoutineBackupCodec,
  createDefaultChild,
  type ChildProfile,
  type CloudDeleteEntry,
  type HeldLedgerEntry,
  type LiveRoutineSession,
  type OutboxEntry,
  type Routine
} from "@rootines/domain";
import { startRoutineRun, toLiveRoutineSession } from "../../timer/timerEngine";
import { IndexedDbVault } from "../indexedDbVault";
import { Outbox } from "../outbox";
import {
  LedgerRefusedError,
  createSupabaseAdapter,
  type LedgerEntryState,
  type SupabaseAdapter
} from "../supabaseAdapter";
import { RoutineStoreProvider, UnsentChangesError, useRoutineStore } from "../routineStore";

const user = { id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", email: "d@example.com", displayName: "Dad" };
const hh = { id: "hh_1", ownerId: user.id, name: "Home", joinCode: "H7K9P2", proLiveSync: true };
const SCOPE = `cloud:${user.id}:${hh.id}`;

/** Just enough of the real ledger: IDs count once, and counters come only from entries. */
class FakeServer {
  children: ChildProfile[] = [{ ...createDefaultChild(hh.id), id: "c1", name: "Maya", treeNumber: 1 }];
  routines: Routine[] = [{ ...DefaultRoutines.morningPreschool(hh.id, user.id), id: "r1" }];
  deleteRegister: CloudDeleteEntry[] = [];
  liveSessions: LiveRoutineSession[] = [];
  held: HeldLedgerEntry[] = [];
  states = new Map<string, LedgerEntryState>();
  sent: OutboxEntry[] = [];
  online = true;
  loseNextResponse = false;
  refuse: string | null = null;
  failRoutineUploads = false;

  get stars() {
    return this.children.find((c) => c.id === "c1")!.onTimeCompletions;
  }

  private requireNetwork() {
    if (!this.online) throw new Error("Failed to fetch");
  }

  change(childId: string, on: number, total: number, patch: Partial<ChildProfile> = {}) {
    this.children = this.children.map((c) =>
      c.id === childId
        ? {
            ...c,
            ...patch,
            onTimeCompletions: Math.max(0, c.onTimeCompletions + on),
            totalCompletions: Math.max(0, c.totalCompletions + total)
          }
        : c
    );
  }

  submit(entry: OutboxEntry): LedgerEntryState {
    this.requireNetwork();
    if (this.refuse) throw new LedgerRefusedError(this.refuse);
    this.sent.push(entry);
    const id = entry.kind === "run" ? `${entry.id}:${entry.onTime ? 1 : 0}` : entry.id;
    let state = this.states.get(id);
    if (!state) {
      state = "counted";
      const child = this.children.find((c) => c.id === entry.childId)!;
      if (entry.kind === "run") this.change(entry.childId, entry.onTime ? 1 : 0, 1);
      if (entry.kind === "excuse") this.change(entry.childId, entry.excused ? 1 : -1, 0);
      if (entry.kind === "adjust") this.change(entry.childId, entry.onTimeDelta, entry.totalDelta);
      if (entry.kind === "legacy") state = "held";
      if (entry.kind === "redeem") {
        if (entry.treeNumber !== child.treeNumber) state = "discarded";
        else {
          this.change(entry.childId, -entry.seenOnTime, -entry.seenTotal, {
            treeNumber: entry.treeNumber + 1,
            ...(entry.keepIncentive ? {} : { treeIncentiveTitle: "" }),
            treeGroveHistory: [entry.groveEntry, ...(child.treeGroveHistory ?? [])]
          });
        }
      }
      this.states.set(id, state);
    }
    if (this.loseNextResponse) {
      this.loseNextResponse = false;
      throw new Error("Failed to fetch");
    }
    return state;
  }

  adapter() {
    const net = <A extends unknown[], R>(fn: (...args: A) => R) =>
      vi.fn(async (...args: A) => {
        this.requireNetwork();
        return fn(...args);
      });
    return {
      ...createSupabaseAdapter("", ""),
      isConfigured: true,
      getSession: net(() => ({ user, session: {} as never })),
      ensureHousehold: net(() => hh),
      leaveHousehold: net(() => undefined),
      signOut: vi.fn(async () => {}),
      listHouseholdMembers: net(() => []),
      calibrateServerClockOffset: vi.fn(async () => 0),
      pullHouseholdSnapshot: net(() => ({
        children: this.children,
        routines: this.routines,
        customIcons: [],
        deleteRegister: this.deleteRegister,
        liveSessions: this.liveSessions,
        held: this.held
      })),
      submitOutboxEntry: vi.fn(async (_hh: string, entry: OutboxEntry) => this.submit(entry)),
      resolveHeldEntry: net((_hh: string, id: string, accept: boolean) => {
        this.held = this.held.filter((h) => h.id !== id);
        if (accept) this.change("c1", 1, 1);
      }),
      upsertChild: net((child: ChildProfile, options?: { isNew: boolean }) => {
        if (options?.isNew) this.children = [...this.children, child];
        else {
          this.children = this.children.map((c) =>
            c.id === child.id
              ? { ...c, name: child.name, treeIncentiveTitle: child.treeIncentiveTitle }
              : c
          );
        }
      }),
      upsertRoutine: net((routine: Routine, options?: { isNew: boolean }) => {
        if (this.failRoutineUploads) throw new Error("Busy");
        if (options?.isNew) this.routines = [...this.routines, routine];
        else {
          this.routines = this.routines.map((r) =>
            r.id === routine.id ? { ...r, title: routine.title } : r
          );
        }
      }),
      upsertCustomIcon: vi.fn(async (i) => i),
      deleteEntityWithTombstone: net((_hh: string, entityType: string, entityId: string) => {
        this.children = this.children.filter((c) => c.id !== entityId);
        this.routines = this.routines.filter((r) => r.id !== entityId);
        this.deleteRegister = [...this.deleteRegister, { entityType, entityId, deletedAtEpochMillis: 1 }];
      }),
      clearEntityTombstone: net((_hh: string, _type: string, entityId: string) => {
        this.deleteRegister = this.deleteRegister.filter((d) => d.entityId !== entityId);
      }),
      publishLiveSessionConflictAware: vi.fn(async (s: LiveRoutineSession) => ({
        applied: true,
        serverSession: s
      })),
      clearLiveSession: vi.fn(async () => {}),
      subscribeHouseholdRealtime: vi.fn(() => () => {})
    } satisfies SupabaseAdapter;
  }
}

let server: FakeServer;
let nextPhone = 0;

interface Phone {
  vault: IndexedDbVault;
  outbox: Outbox;
}
const newPhone = (): Phone => {
  const n = `${Date.now()}_${nextPhone++}`;
  return { vault: new IndexedDbVault(`phone_vault_${n}`), outbox: new Outbox(`phone_outbox_${n}`) };
};
/** The same phone after the app was closed: same databases, nothing in memory. */
const reopened = (phone: Phone): Phone => ({
  vault: new IndexedDbVault(phone.vault.dbName),
  outbox: new Outbox(phone.outbox.dbName)
});

function open(phone: Phone, adapter = server.adapter()) {
  const starsShown: number[] = [];
  const wrapper = ({ children }: { children: ReactNode }) => (
    <RoutineStoreProvider adapter={adapter} vaultInstance={phone.vault} outboxInstance={phone.outbox}>
      {children}
    </RoutineStoreProvider>
  );
  const hook = renderHook(
    () => {
      const store = useRoutineStore();
      const maya = store.children.find((c) => c.id === "c1");
      if (maya) starsShown.push(maya.onTimeCompletions);
      return store;
    },
    { wrapper }
  );
  return {
    ...hook,
    adapter,
    starsShown,
    store: () => hook.result.current,
    maya: () => hook.result.current.children.find((c) => c.id === "c1")!
  };
}
type OpenPhone = ReturnType<typeof open>;

async function openSynced(phone = newPhone(), adapter = server.adapter()) {
  const app = open(phone, adapter);
  await waitFor(() => expect(app.store().syncStatus.state).toBe("synced"));
  return { ...app, phone };
}
const sync = (app: OpenPhone) => act(async () => app.store().syncNow());
const finish = (app: OpenPhone, runId: string, onTime = true) =>
  act(async () => {
    await app.store().recordRoutineCompletion("r1", onTime, "c1", {
      runId,
      startedAtMillis: 1_000,
      finishedAtMillis: 2_000
    });
  });

describe("star ledger on the phone", () => {
  beforeEach(() => {
    localStorage.clear();
    server = new FakeServer();
  });
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    Reflect.deleteProperty(navigator, "storage");
  });

  it("AC-RL1 & AC-RL17: a finish shows at once, counts once, and never shows twice", async () => {
    const app = await openSynced();
    await finish(app, "run_a");
    expect(app.maya().onTimeCompletions).toBe(1);
    await waitFor(() => expect(app.store().syncStatus.pendingWriteCount).toBe(0));
    await finish(app, "run_a");
    await sync(app);

    expect(server.stars).toBe(1);
    expect(app.maya()).toMatchObject({ onTimeCompletions: 1, totalCompletions: 1 });
    expect(Math.max(...app.starsShown)).toBe(1);
    expect(app.adapter.upsertChild).not.toHaveBeenCalled();
    expect(app.adapter.upsertRoutine).not.toHaveBeenCalled();
  });

  it("AC-RL17: a lost response does not show or count the star twice", async () => {
    const app = await openSynced();
    server.loseNextResponse = true;
    await finish(app, "run_a");
    await waitFor(() => expect(app.store().syncStatus.state).toBe("error"));
    expect(server.stars).toBe(1);
    expect(app.maya().onTimeCompletions).toBe(1);
    await sync(app);
    expect(server.stars).toBe(1);
    expect(app.maya().onTimeCompletions).toBe(1);
    expect(app.store().syncStatus.pendingWriteCount).toBe(0);
    expect(Math.max(...app.starsShown)).toBe(1);
  });

  it("AC-RL17: a finish seen on a watching phone never shows a second star", async () => {
    const app = await openSynced();
    server.change("c1", 1, 1);
    server.states.set("run:run_a:1", "counted");
    await sync(app);
    await act(async () => {
      await app.store().recordRoutineCompletion("r1", true, "c1", {
        runId: "run_a", startedAtMillis: 1_000, finishedAtMillis: 2_000, watched: true
      });
    });
    await sync(app);
    expect(server.sent).toHaveLength(1);
    expect(app.maya().onTimeCompletions).toBe(1);
    expect(Math.max(...app.starsShown)).toBe(1);
  });

  it("AC-RL2: different offline runs on two phones both count", async () => {
    const [a, b] = [await openSynced(), await openSynced()];
    server.online = false;
    await finish(a, "run_a");
    await finish(b, "run_b");
    server.online = true;
    await sync(a);
    await sync(b);
    await sync(a);
    expect([a.maya().onTimeCompletions, b.maya().onTimeCompletions]).toEqual([2, 2]);
  });

  it("AC-RL13: unsent stars survive closing and reopening the app offline", async () => {
    const first = await openSynced();
    server.online = false;
    await finish(first, "run_a");
    first.unmount();

    const second = open(reopened(first.phone));
    await waitFor(() => expect(second.store().isReady).toBe(true));
    expect(second.maya().onTimeCompletions).toBe(1);
    await finish(second, "run_b");
    expect(second.maya().onTimeCompletions).toBe(2);

    server.online = true;
    await sync(second);
    expect(server.stars).toBe(2);
    expect(second.maya().onTimeCompletions).toBe(2);
  });

  it("AC-RL13: tells the parent when the browser cannot save, and still sends", async () => {
    const app = await openSynced();
    vi.spyOn(app.phone.outbox, "add").mockImplementation(async (scope, entry) => {
      vi.spyOn(app.phone.outbox, "list").mockImplementation(async (s) =>
        s === scope && !server.sent.length ? [entry] : []
      );
      return false;
    });
    expect(app.store().unsentChangesAtRisk).toBe(false);
    server.online = false;
    await finish(app, "run_a");
    expect(app.store().unsentChangesAtRisk).toBe(true);
    server.online = true;
    await sync(app);
    expect(server.stars).toBe(1);
    expect(app.store().unsentChangesAtRisk).toBe(false);
  });

  it("AC-RL7: sign-out keeps unsent changes for the next sign-in", async () => {
    const app = await openSynced();
    server.online = false;
    await finish(app, "run_a");
    await act(async () => app.store().signOut());
    expect(app.store().children.some((c) => c.id === "c1")).toBe(false);
    app.unmount();
    server.online = true;
    const again = await openSynced(reopened(app.phone));
    expect(again.maya().onTimeCompletions).toBe(1);
    expect(server.stars).toBe(1);
  });

  it("AC-RL7: leaving sends unsent changes first, or warns when it cannot", async () => {
    const app = await openSynced();
    server.online = false;
    await finish(app, "run_a");
    let error: unknown;
    await act(async () => {
      error = await app.store().leaveHousehold().catch((e) => e);
    });
    expect(error).toBeInstanceOf(UnsentChangesError);
    expect((error as UnsentChangesError).count).toBe(1);
    expect(app.store().household).not.toBeNull();
    expect(app.adapter.leaveHousehold).not.toHaveBeenCalled();

    server.online = true;
    await act(async () => app.store().leaveHousehold());
    expect(server.stars).toBe(1);
    expect(app.store().household).toBeNull();
  });

  it("AC-RL7: a parent can leave anyway, which drops the unsent changes", async () => {
    const app = await openSynced();
    server.refuse = null;
    vi.mocked(app.adapter.submitOutboxEntry).mockRejectedValue(new Error("Failed to fetch"));
    await finish(app, "run_a");
    await act(async () => app.store().leaveHousehold({ discardUnsent: true }));
    expect(app.store().household).toBeNull();
    expect(await app.phone.outbox.list(SCOPE)).toEqual([]);
  });

  it("AC-RL5, AC-RL6 & AC-RL8: a joining phone sees server stars and held entries, and can decide", async () => {
    server.change("c1", 4, 6);
    server.held = [
      {
        id: "run:x:1", kind: "run", reason: "overlap", childId: "c1", routineId: "r1", runId: "x",
        onTime: true, onTimeDelta: 1, totalDelta: 1, groveEntries: [], startedAtMillis: 1,
        finishedAtMillis: 2, recordedByName: "Mom", createdAtMillis: 3
      }
    ];
    const app = await openSynced();
    expect(app.maya()).toMatchObject({ onTimeCompletions: 4, totalCompletions: 6 });
    expect(app.store().heldEntries.map((h) => h.id)).toEqual(["run:x:1"]);
    await act(async () => app.store().resolveHeldEntry("run:x:1", true));
    expect(app.adapter.resolveHeldEntry).toHaveBeenCalledWith(hh.id, "run:x:1", true);
    expect(app.store().heldEntries).toEqual([]);
    expect(app.maya().onTimeCompletions).toBe(5);
  });

  it("AC-RL9: an offline adjustment adds its difference and keeps another phone's run", async () => {
    server.change("c1", 3, 3);
    const app = await openSynced();
    server.online = false;
    await act(async () => {
      await app.store().adjustChildStars("c1", 5, 5, "bonus_effort");
    });
    expect(app.maya().onTimeCompletions).toBe(5);
    server.change("c1", 1, 1);
    server.online = true;
    await sync(app);
    expect(server.stars).toBe(6);
    expect(app.maya().onTimeCompletions).toBe(6);
  });

  it("AC-RL9: a claim keeps stars it did not see; a second claim is dropped with a notice", async () => {
    server.change("c1", 5, 5);
    const [a, b] = [await openSynced(), await openSynced()];
    server.online = false;
    for (const app of [a, b]) {
      await act(async () => {
        await app.store().redeemTreeIncentive("c1");
      });
      expect(app.maya()).toMatchObject({ onTimeCompletions: 0, treeNumber: 2 });
    }
    server.change("c1", 1, 1);
    server.online = true;
    await sync(a);
    await sync(b);
    expect(b.maya()).toMatchObject({ onTimeCompletions: 1, treeNumber: 2 });
    expect(b.maya().treeGroveHistory).toHaveLength(1);
    expect(a.store().outboxNotices).toEqual([]);
    expect(b.store().outboxNotices).toMatchObject([{ kind: "redeem", state: "discarded", childName: "Maya" }]);
  });

  it("keeps a new reward set after an unsent claim", async () => {
    server.change("c1", 5, 5);
    const app = await openSynced();
    server.online = false;
    await act(async () => {
      await app.store().redeemTreeIncentive("c1");
      await app.store().updateChildTreeIncentive("c1", "Zoo trip", 10);
    });
    expect(app.maya().treeIncentiveTitle).toBe("Zoo trip");
    server.online = true;
    await sync(app);
    expect(server.sent.at(-1)).toMatchObject({ kind: "redeem", keepIncentive: true });
  });

  it("AC-RL10: a refused change stops counting but stays visible until dismissed", async () => {
    const app = await openSynced();
    server.refuse = "Child c1 no longer exists";
    await finish(app, "run_a");
    await waitFor(() => expect(app.store().outboxNotices).toHaveLength(1));
    expect(app.store().outboxNotices[0]).toMatchObject({
      state: "refused",
      error: "Child c1 no longer exists",
      childName: "Maya",
      routineTitle: server.routines[0]!.title
    });
    expect(app.maya().onTimeCompletions).toBe(0);
    app.unmount();

    server.refuse = null;
    const again = await openSynced(reopened(app.phone));
    expect(again.store().outboxNotices).toHaveLength(1);
    expect(server.sent).toEqual([]);
    await act(async () => again.store().dismissOutboxNotice("run:run_a"));
    expect(again.store().outboxNotices).toEqual([]);
  });

  it("AC-RL4: an online finish is recorded with the server's result", async () => {
    const app = await openSynced();
    const state = startRoutineRun({
      routine: server.routines[0]!, childId: "c1", childName: "Maya", deviceId: "d",
      updatedByName: "Dad", nowEpochMillis: Date.now(), serverClockOffsetMillis: 0
    });
    const mine = { ...toLiveRoutineSession(state, Date.now()), status: "finished" as const, finishedOnTime: true };
    let answer!: () => void;
    app.adapter.publishLiveSessionConflictAware.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          answer = () => resolve({ applied: false, serverSession: { ...mine, finishedOnTime: false } });
        })
    );
    act(() => void app.store().publishLiveSession(mine));
    await finish(app, mine.runId, true);
    expect(server.sent).toEqual([]);
    await act(async () => answer());
    await waitFor(() => expect(server.sent).toMatchObject([{ runId: mine.runId, onTime: false }]));
  });

  it("AC-RL15: excusing a star and undoing it can be repeated", async () => {
    const app = await openSynced();
    await finish(app, "run_a", false);
    for (const excused of [true, false, true]) {
      await act(async () => app.store().setRunExcused("c1", "r1", "run_a", excused));
      expect(app.maya()).toMatchObject({ onTimeCompletions: excused ? 1 : 0, totalCompletions: 1 });
    }
    await sync(app);
    expect(server.stars).toBe(1);
  });

  it("reports stars an older app version left on this phone, once", async () => {
    server.change("c1", 2, 2);
    const phone = newPhone();
    await phone.vault.markInitialized();
    await phone.vault.saveScopedVaultSnapshot(SCOPE, {
      householdId: hh.id,
      children: [{ ...server.children[0]!, onTimeCompletions: 5, totalCompletions: 6 }],
      routines: server.routines,
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(["c1"]),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: 1
    });
    const app = await openSynced(phone);
    expect(server.sent).toMatchObject([{ kind: "legacy", onTimeDelta: 3, totalDelta: 4 }]);
    expect(app.maya().onTimeCompletions).toBe(2);
    await sync(app);
    app.unmount();
    await openSynced(reopened(phone));
    expect(server.sent).toHaveLength(1);
  });

  it("AC-RL14: restoring a deleted routine clears its tombstone and sends its counts once", async () => {
    const id = "55555555-5555-4555-8555-555555555555";
    server.routines = [{ ...server.routines[0]!, id, onTimeCompletions: 4, totalCompletions: 4 }];
    const app = await openSynced();
    const backup = app.store().exportBackupJson();
    await act(async () => app.store().deleteRoutine(id));
    await waitFor(() => expect(server.routines).toEqual([]));
    await act(async () => {
      await app.store().importBackupJson(backup);
    });
    await waitFor(() => expect(server.routines).toHaveLength(1));
    await sync(app);
    expect(server.deleteRegister).toEqual([]);
    expect(app.store().routines).toMatchObject([{ id, onTimeCompletions: 4 }]);
  });

  it("importing a backup changes names but not the stars of an existing child or routine", async () => {
    server.change("c1", 3, 3);
    const app = await openSynced();
    const json = RoutineBackupCodec.encode(
      [{ ...server.routines[0]!, title: "Renamed", onTimeCompletions: 50, totalCompletions: 50 }],
      [],
      [{ ...server.children[0]!, name: "Maya B", onTimeCompletions: 99, totalCompletions: 99, progressRevision: 9 }]
    );
    await act(async () => {
      await app.store().importBackupJson(json);
    });
    await sync(app);
    expect(app.maya()).toMatchObject({ name: "Maya B", onTimeCompletions: 3 });
    expect(app.store().routines[0]).toMatchObject({ title: "Renamed", onTimeCompletions: 0 });
    expect(server.sent).toEqual([]);
  });

  /** A signed-out phone's own data, as it is before the first sign-in. */
  async function signedOutPhone(edit: (app: OpenPhone) => Promise<void>): Promise<Phone> {
    const phone = newPhone();
    const app = open(phone, { ...server.adapter(), getSession: vi.fn(async () => null) } as never);
    await waitFor(() => expect(app.store().isReady).toBe(true));
    await act(async () => edit(app));
    app.unmount();
    return reopened(phone);
  }

  it("settles after the first sign-in when an untouched default routine was edited", async () => {
    const phone = await signedOutPhone(async (app) => {
      await app.store().updateRoutine({ ...app.store().routines[0]!, title: "Edited" });
    });
    const app = await openSynced(phone);
    expect(app.store().syncStatus.pendingWriteCount).toBe(0);
    await act(async () => new Promise((resolve) => setTimeout(resolve, 50)));
    const pulls = app.adapter.pullHouseholdSnapshot.mock.calls.length;
    await act(async () => new Promise((resolve) => setTimeout(resolve, 100)));
    expect(app.adapter.pullHouseholdSnapshot.mock.calls.length).toBe(pulls);
    await act(async () => app.store().leaveHousehold());
    expect(app.store().household).toBeNull();
  });

  it("never puts signed-out data into the household when sign-in finishes first", async () => {
    const phone = await signedOutPhone(async (app) => {
      await app.store().createChild({ name: "Signed-out child" });
    });
    await phone.vault.saveScopedVaultSnapshot(SCOPE, {
      householdId: hh.id, children: server.children, routines: server.routines, customIcons: [],
      tombstones: {}, pendingChildUpserts: new Set(), pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(), updatedAtMillis: 1, ledger: { settledEntryIds: [] }
    });
    let answerPrompt!: (granted: boolean) => void;
    Object.defineProperty(navigator, "storage", {
      configurable: true,
      value: { persist: () => new Promise((resolve) => (answerPrompt = resolve)) }
    });
    const adapter = {
      ...server.adapter(),
      onAuthStateChange: vi.fn((cb: (u: typeof user) => void) => {
        setTimeout(() => cb(user), 0);
        return () => {};
      })
    };
    const app = open(phone, adapter as never);
    await act(async () => new Promise((resolve) => setTimeout(resolve, 50)));
    await act(async () => answerPrompt(false));
    await waitFor(() => expect(app.store().syncStatus.state).toBe("synced"));
    expect(app.store().children.map((c) => c.name)).toEqual(["Maya"]);
    expect(server.children.map((c) => c.name)).toEqual(["Maya"]);
  });

  it("keeps a finish waiting until its new routine has reached the server", async () => {
    const app = await openSynced();
    server.failRoutineUploads = true;
    let id = "";
    await act(async () => {
      id = (await app.store().createRoutine({ ...server.routines[0]!, id: undefined, title: "New" })).id;
      await app.store().recordRoutineCompletion(id, true, "c1");
    });
    await sync(app);
    expect(server.sent).toEqual([]);
    expect(app.maya().onTimeCompletions).toBe(1);
    server.failRoutineUploads = false;
    await sync(app);
    expect(server.routines.map((r) => r.id)).toContain(id);
    expect(server.sent).toMatchObject([{ kind: "run", routineId: id }]);
  });

  it("AC-RL7: joining another household warns about unsent stars and keeps them", async () => {
    const other = { ...hh, id: "hh_2", name: "Other" };
    const adapter = { ...server.adapter(), joinHouseholdByCode: vi.fn(async () => other) };
    const app = await openSynced(newPhone(), adapter as never);
    vi.mocked(adapter.submitOutboxEntry).mockRejectedValue(new Error("Busy"));
    await finish(app, "run_a");
    let error: unknown;
    await act(async () => {
      error = await app.store().joinHouseholdByCode("ABC234").catch((e) => e);
    });
    expect(error).toBeInstanceOf(UnsentChangesError);
    expect(adapter.joinHouseholdByCode).not.toHaveBeenCalled();
    expect(app.maya().onTimeCompletions).toBe(1);
    await act(async () => {
      await app.store().joinHouseholdByCode("ABC234", undefined, { leaveUnsent: true });
    });
    expect(app.store().household?.id).toBe("hh_2");
    expect(await app.phone.outbox.list(SCOPE)).toHaveLength(1);
  });

  it("does not bring a claimed reward back when the child also had an unsent edit", async () => {
    server.change("c1", 5, 5, { treeIncentiveTitle: "Ice cream" });
    const app = await openSynced();
    server.online = false;
    await act(async () => {
      await app.store().updateChild({ ...app.maya(), name: "Maya B" });
      await app.store().redeemTreeIncentive("c1");
    });
    server.online = true;
    const submit = vi.mocked(app.adapter.submitOutboxEntry);
    submit.mockImplementationOnce(async (_hh, entry) => {
      const state = server.submit(entry);
      // Another edit lands while the claim is on its way
      await app.store().updateRoutine({ ...app.store().routines[0]!, title: "Edited meanwhile" });
      return state;
    });
    await sync(app);
    await sync(app);
    expect(server.children[0]).toMatchObject({ name: "Maya B", treeIncentiveTitle: "" });
    expect(app.maya().treeIncentiveTitle).toBe("");
  });

  it("does not replace the default child on import when it has an unsent star", async () => {
    server.children = [{ ...createDefaultChild(hh.id), treeNumber: 1 }];
    const kiddo = server.children[0]!.id;
    const app = await openSynced();
    server.online = false;
    await act(async () => {
      await app.store().recordRoutineCompletion("r1", true, kiddo);
      await app.store().importBackupJson(
        RoutineBackupCodec.encode(server.routines, [], [
          { ...createDefaultChild(hh.id), id: "44444444-4444-4444-8444-444444444444", name: "Zoe" }
        ])
      );
    });
    expect(app.store().children.find((c) => c.id === kiddo)?.onTimeCompletions).toBe(1);
  });

  it("AC-RL19: the vault stays at version 1 with plain server counters an older app can read", async () => {
    const app = await openSynced();
    server.online = false;
    await finish(app, "run_a");
    const db = await new Promise<IDBDatabase>((resolve, reject) => {
      const request = indexedDB.open(app.phone.vault.dbName);
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
    });
    expect(db.version).toBe(1);
    db.close();
    const saved = await reopened(app.phone).vault.loadScopedVaultSnapshot(SCOPE);
    expect(saved!.children.find((c) => c.id === "c1")).toMatchObject({ onTimeCompletions: 0 });
  });
});
