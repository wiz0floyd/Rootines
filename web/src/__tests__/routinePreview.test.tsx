import "fake-indexeddb/auto";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  DefaultRoutines,
  createDefaultChild,
  effectivePlannedSeconds,
  type Routine
} from "@rootines/domain";
import { App } from "../App";
import { resetVaultForTests, vault } from "../data/indexedDbVault";
import type { ActiveTimerState } from "../timer/timerEngine";

const household = "local_household";
const bedtime = () => DefaultRoutines.bedtimeRoutine(household, "local_user");
const savedTimer = () => vault.loadActiveTimerState<ActiveTimerState>();

async function openPreview(routine: Routine) {
  await vault.markInitialized();
  await vault.saveVaultSnapshot({
    householdId: household,
    children: [createDefaultChild(household)],
    routines: [routine],
    customIcons: [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  });
  const user = userEvent.setup();
  render(<App />);
  await user.click(await screen.findByTestId(`home-routine-preview-btn-${routine.id}`));
  await screen.findByTestId("routine-preview");
  return user;
}

beforeEach(async () => {
  window.localStorage.clear();
  window.history.replaceState(null, "");
  await resetVaultForTests();
});

afterEach(() => {
  vi.useRealTimers();
  Reflect.deleteProperty(window.navigator, "wakeLock");
});

describe("Routine preview", () => {
  it("AC-RP1: lists the steps without starting a timer", async () => {
    const routine = bedtime();
    await openPreview(routine);
    expect(screen.getAllByTestId("routine-preview-step")).toHaveLength(routine.segments.length);
    expect(await savedTimer()).toBeFalsy();
  });

  it("AC-RP2: Start begins that routine", async () => {
    const routine = bedtime();
    const user = await openPreview(routine);
    await user.click(screen.getByTestId("routine-preview-start-btn"));
    await waitFor(async () =>
      expect((await savedTimer())?.routineSnapshot.id).toBe(routine.id)
    );
    expect(screen.queryByTestId("routine-preview")).not.toBeInTheDocument();
  });

  it.each(["on screen", "on the device"])("AC-RP3: Back %s starts nothing", async (how) => {
    const user = await openPreview(bedtime());
    if (how === "on screen") await user.click(screen.getByTestId("routine-preview-back-btn"));
    else window.history.back();
    await waitFor(() =>
      expect(screen.queryByTestId("routine-preview")).not.toBeInTheDocument()
    );
    expect(await savedTimer()).toBeFalsy();
  });

  it("AC-RP4: a running routine offers no preview", async () => {
    const routine = bedtime();
    const user = await openPreview(routine);
    await user.click(screen.getByTestId("routine-preview-start-btn"));
    window.history.back();
    await screen.findByTestId(`home-routine-start-btn-${routine.id}`);
    await waitFor(() =>
      expect(
        screen.queryByTestId(`home-routine-preview-btn-${routine.id}`)
      ).not.toBeInTheDocument()
    );
  });

  it.each([
    ["onTime", 0],
    ["none", null]
  ] as const)("AC-RP5: applies the %s goal at the moment of Start", async (choice, offset) => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2027, 0, 4, 12, 0, 0));
    const routine = { ...bedtime(), targetTimeEnabled: true, targetHour: 11, targetMinute: 0, targetDays: [] };
    const total = routine.segments.reduce((sum, s) => sum + effectivePlannedSeconds(s), 0);
    const user = await openPreview(routine);
    await user.click(screen.getByTestId(`routine-preview-goal-${choice}`));
    const pressAt = new Date(2027, 0, 4, 12, 20, 0).getTime();
    vi.setSystemTime(pressAt);
    await user.click(screen.getByTestId("routine-preview-start-btn"));
    await waitFor(async () => expect(await savedTimer()).toBeTruthy());
    expect((await savedTimer())?.effectiveTargetEpochMillis).toBe(
      offset === null ? null : pressAt + total * 1000
    );
  });

  it("AC-RP6: keeps the screen awake", async () => {
    const request = vi.fn(async () => ({
      release: async () => {},
      addEventListener: () => {},
      removeEventListener: () => {}
    }));
    Object.defineProperty(window.navigator, "wakeLock", { configurable: true, value: { request } });
    await openPreview(bedtime());
    await waitFor(() => expect(request).toHaveBeenCalledWith("screen"));
  });
});
