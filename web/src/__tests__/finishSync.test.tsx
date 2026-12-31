import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { act, render, renderHook, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import type { SupabaseClient } from "@supabase/supabase-js";
import { DefaultRoutines, createDefaultChild, type LiveRoutineSession } from "@rootines/domain";
import { resetVaultForTests, vault } from "../data/indexedDbVault";
import { createSupabaseAdapter } from "../data/supabaseAdapter";
import { RoutineStoreProvider, useRoutineStore } from "../data/routineStore";
import { startRoutineRun, toLiveRoutineSession } from "../timer/timerEngine";
import { App } from "../App";

const user = { id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", email: "d@example.com", displayName: "Dad" };
const hh = {
  id: "11111111-1111-4111-8111-111111111111",
  ownerId: user.id,
  name: "Home",
  joinCode: "H7K9P2",
  proLiveSync: true
};
const child = { ...createDefaultChild(hh.id), name: "Kiddo" };
const routine = DefaultRoutines.morningPreschool(hh.id, user.id);

const cloud = vi.hoisted(() => ({ adapter: {} as Record<string, unknown> }));

vi.mock("../data/supabaseAdapter", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../data/supabaseAdapter")>();
  return { ...actual, supabaseAdapter: cloud.adapter };
});

function remoteSession(): LiveRoutineSession {
  const now = Date.now();
  const state = startRoutineRun({
    routine,
    childId: child.id,
    childName: child.name,
    deviceId: "other-device",
    updatedByName: "Mom",
    nowEpochMillis: now,
    serverClockOffsetMillis: 0
  });
  return { ...toLiveRoutineSession(state, now), serverUpdatedAtMillis: now };
}

let liveSessions: LiveRoutineSession[] = [];
const snapshot = () => ({
  children: [child],
  routines: [routine],
  customIcons: [],
  deleteRegister: [],
  liveSessions: [...liveSessions]
});

function fakeAdapter() {
  return {
    ...createSupabaseAdapter("", ""),
    isConfigured: true,
    getSession: vi.fn(async () => ({ user, session: {} as never })),
    ensureHousehold: vi.fn(async () => hh),
    pullHouseholdSnapshot: vi.fn(async () => snapshot()),
    listHouseholdMembers: vi.fn(async () => []),
    upsertChild: vi.fn(async (c) => c),
    upsertRoutine: vi.fn(async (r) => r),
    upsertCustomIcon: vi.fn(async (i) => i),
    deleteEntityWithTombstone: vi.fn(async () => {}),
    calibrateServerClockOffset: vi.fn(async () => 0),
    publishLiveSessionConflictAware: vi.fn(async (s: LiveRoutineSession) => ({
      applied: true,
      serverSession: { ...s, serverUpdatedAtMillis: Date.now() }
    })),
    subscribeHouseholdRealtime: vi.fn(() => () => {})
  };
}

const wake = () => document.dispatchEvent(new Event("visibilitychange"));

describe("AC-P1SYNC8: catch-up after sleep and remotely ended runs", () => {
  beforeEach(async () => {
    window.localStorage.clear();
    liveSessions = [];
    Object.assign(cloud.adapter, fakeAdapter());
    await resetVaultForTests();
  });

  function renderStore() {
    const adapter = fakeAdapter();
    const wrapper = ({ children }: { children: ReactNode }) => (
      <RoutineStoreProvider adapter={adapter}>{children}</RoutineStoreProvider>
    );
    return { adapter, ...renderHook(() => useRoutineStore(), { wrapper }) };
  }

  it("pulls again when the app becomes visible", async () => {
    const { adapter, result } = renderStore();
    await waitFor(() => expect(result.current.syncStatus.state).toBe("synced"));
    const before = adapter.pullHouseholdSnapshot.mock.calls.length;

    act(() => void wake());

    await waitFor(() =>
      expect(adapter.pullHouseholdSnapshot.mock.calls.length).toBeGreaterThan(before)
    );
  });

  it("keeps a session published while an older pull is in flight", async () => {
    const { adapter, result } = renderStore();
    await waitFor(() => expect(result.current.syncStatus.state).toBe("synced"));
    let release!: () => void;
    const stale = snapshot();
    adapter.pullHouseholdSnapshot.mockImplementationOnce(
      () => new Promise((resolve) => (release = () => resolve(stale)))
    );
    let syncing!: Promise<void>;
    act(() => {
      syncing = result.current.syncNow();
    });
    const session = remoteSession();
    await act(async () => {
      await result.current.publishLiveSession(session);
    });
    liveSessions = [session];
    await act(async () => {
      release();
      await syncing;
    });

    expect(result.current.liveSessions[child.id]?.runId).toBe(session.runId);
  });

  it("closes a watched timer after another device finishes and clears the run", async () => {
    const actor = userEvent.setup();
    liveSessions = [remoteSession()];
    render(<App />);
    await actor.click(await screen.findByTestId(`home-active-banner-open-${child.id}`));
    await waitFor(() => expect(screen.queryByRole("banner")).toBeNull());

    liveSessions = [];
    act(() => void wake());

    expect(await screen.findByRole("banner")).toBeInTheDocument();
  });

  it("closes a minimized timer when another device has moved the child to a new run", async () => {
    const actor = userEvent.setup();
    liveSessions = [remoteSession()];
    render(<App />);
    await actor.click(await screen.findByTestId(`home-active-banner-open-${child.id}`));
    await actor.click(await screen.findByRole("button", { name: "End Early" }));
    await actor.click(await screen.findByRole("button", { name: /keep running/i }));

    liveSessions = [remoteSession()];
    act(() => void wake());

    // The banner now offers the new run; resuming must not show the stale one
    await waitFor(async () =>
      expect((await vault.loadActiveTimerState())).toBeNull()
    );
  });

  it("re-syncs on remote session deletes and on channel (re)subscribe", () => {
    const listeners: { filter: Record<string, string>; cb: () => void }[] = [];
    let onStatus: (status: string) => void = () => {};
    const channel = {
      on: vi.fn((_type: string, filter: Record<string, string>, cb: () => void) => {
        listeners.push({ filter, cb });
        return channel;
      }),
      subscribe: vi.fn((cb?: (status: string) => void) => {
        if (cb) onStatus = cb;
        return channel;
      })
    };
    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: { channel: () => channel, removeChannel: vi.fn() } as unknown as SupabaseClient
    });
    const onChange = vi.fn();
    adapter.subscribeHouseholdRealtime(hh.id, onChange);

    // Supabase cannot filter DELETE events, so this listener must be unfiltered
    const deletes = listeners.find((l) => l.filter.event === "DELETE");
    expect(deletes?.filter).toEqual({ event: "DELETE", schema: "public", table: "active_sessions" });
    deletes?.cb();
    onStatus("SUBSCRIBED");
    expect(onChange).toHaveBeenCalledTimes(2);
  });
});
