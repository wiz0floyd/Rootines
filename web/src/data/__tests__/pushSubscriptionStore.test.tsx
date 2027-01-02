import "fake-indexeddb/auto";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetVaultForTests, vault } from "../indexedDbVault";
import { RoutineStoreProvider, useRoutineStore } from "../routineStore";
import { createSupabaseAdapter } from "../supabaseAdapter";

vi.mock("../../pwa/pushReminders", async (load) => ({
  ...(await load<typeof import("../../pwa/pushReminders")>()),
  getConfiguredVapidPublicKey: () => "AAAA"
}));

const USER = { id: "11111111-2222-4333-8444-555555555555", email: "m@example.com", displayName: "Mom" };
const SUBSCRIPTION = {
  endpoint: "https://push.example.test/1",
  toJSON: () => ({ keys: { p256dh: "p", auth: "a" } }),
  unsubscribe: async () => true
};

function setup({ browserHasSubscription }: { browserHasSubscription: boolean }) {
  vi.stubGlobal("PushManager", class {});
  vi.stubGlobal("Notification", { permission: "granted", requestPermission: async () => "granted" });
  const pushManager = {
    getSubscription: async () => (browserHasSubscription ? SUBSCRIPTION : null),
    subscribe: async () => SUBSCRIPTION
  };
  Object.defineProperty(navigator, "serviceWorker", {
    configurable: true,
    value: { ready: Promise.resolve({ pushManager }) }
  });
  const adapter = {
    ...createSupabaseAdapter("", ""),
    isConfigured: true,
    getSession: vi.fn().mockResolvedValue({ user: USER, session: {} }),
    ensureHousehold: vi.fn().mockResolvedValue({
      id: "hh", ownerId: USER.id, name: "Family", joinCode: "ABC234", proLiveSync: true
    }),
    onAuthStateChange: vi.fn().mockReturnValue(() => {}),
    subscribeHouseholdRealtime: vi.fn().mockReturnValue(() => {}),
    calibrateServerClockOffset: vi.fn().mockResolvedValue(0),
    pullHouseholdSnapshot: vi.fn().mockResolvedValue({
      children: [], routines: [], customIcons: [], deleteRegister: [], liveSessions: []
    }),
    upsertChild: vi.fn(async (c) => c),
    upsertRoutine: vi.fn(async (r) => r),
    upsertCustomIcon: vi.fn(async (i) => i),
    getPushSubscription: vi.fn().mockResolvedValue(null),
    upsertPushSubscription: vi.fn().mockResolvedValue(undefined),
    updatePushSubscriptionPreferences: vi.fn().mockResolvedValue(undefined),
    deletePushSubscription: vi.fn().mockResolvedValue(undefined)
  };
  const wrapper = ({ children }: { children: ReactNode }) => (
    <RoutineStoreProvider adapter={adapter} vaultInstance={vault}>
      {children}
    </RoutineStoreProvider>
  );
  return { adapter, ...renderHook(() => useRoutineStore(), { wrapper }) };
}

describe("Push subscription for this device (AC-RRN5)", () => {
  beforeEach(async () => {
    window.localStorage.clear();
    await resetVaultForTests();
  });
  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, "serviceWorker");
  });

  it("registers Show Current Step after sign-in when it was turned on without an account", async () => {
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    const { adapter } = setup({ browserHasSubscription: false });
    await waitFor(() => expect(adapter.upsertPushSubscription).toHaveBeenCalled());
    expect(adapter.upsertPushSubscription.mock.calls[0]![0]).toMatchObject({
      showCurrentStepEnabled: true,
      startRemindersEnabled: false,
      stepOvertimeEnabled: false
    });
  });

  it("never overwrites saved switches when the server lookup fails at startup", async () => {
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    const { adapter, result } = setup({ browserHasSubscription: true });
    await waitFor(() => expect(adapter.getPushSubscription).toHaveBeenCalled());
    await waitFor(() => expect(result.current.syncStatus.state).toBe("synced"));
    await act(async () => new Promise((resolve) => setTimeout(resolve, 50)));
    expect(adapter.upsertPushSubscription).not.toHaveBeenCalled();
    expect(result.current.pushPrefs.showCurrentStep).toBe(true);
  });
});

describe("Media Player choice (AC-MPT3, AC-MPT6, AC-MPT7)", () => {
  beforeEach(async () => {
    window.localStorage.clear();
    await resetVaultForTests();
  });
  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, "serviceWorker");
  });

  it("turns the step notification and Step Overtime off on the server, then brings Step Overtime back", async () => {
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    const { adapter, result } = setup({ browserHasSubscription: true });
    adapter.getPushSubscription.mockResolvedValue({
      startRemindersEnabled: false,
      routineStartAlertsEnabled: false,
      stepOvertimeEnabled: true
    });
    await waitFor(() => expect(result.current.pushPrefs.stepOvertime).toBe(true));
    expect(result.current.currentStepMode).toBe("notification");

    await act(() => result.current.setCurrentStepMode("media"));
    expect(result.current.currentStepMode).toBe("media");
    expect(result.current.pushPrefs.showCurrentStep).toBe(false);
    expect(window.localStorage.getItem("rootines.mediaPlayer")).toBe("true");
    expect(adapter.updatePushSubscriptionPreferences.mock.calls.at(-1)![1]).toMatchObject({
      showCurrentStepEnabled: false,
      stepOvertimeEnabled: false
    });

    await act(() => result.current.setCurrentStepMode("off"));
    expect(result.current.currentStepMode).toBe("off");
    expect(adapter.updatePushSubscriptionPreferences.mock.calls.at(-1)![1]).toMatchObject({
      stepOvertimeEnabled: true
    });
  });

  it("remembers Step Overtime across a restart while Media Player is chosen", async () => {
    window.localStorage.setItem("rootines.mediaPlayer", "true");
    window.localStorage.setItem("rootines.heldStepOvertime", "true");
    const { adapter, result } = setup({ browserHasSubscription: true });
    adapter.getPushSubscription.mockResolvedValue({
      startRemindersEnabled: false,
      routineStartAlertsEnabled: false,
      stepOvertimeEnabled: false
    });
    await waitFor(() => expect(result.current.pushPrefs.stepOvertime).toBe(true));
    expect(result.current.currentStepMode).toBe("media");
  });
});
