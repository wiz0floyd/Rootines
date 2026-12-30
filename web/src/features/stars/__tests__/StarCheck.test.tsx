import { describe, expect, it, vi } from "vitest";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  DefaultRoutines,
  createDefaultChild,
  type HeldLedgerEntry,
  type OutboxEntry
} from "@rootines/domain";
import type { RoutineStoreContextValue } from "../../../data/routineStore";
import { StarCheck } from "../StarCheck";

const store = vi.hoisted(() => ({ current: {} as Record<string, unknown> }));
vi.mock("../../../data/routineStore", () => ({
  useRoutineStore: () => store.current as unknown as RoutineStoreContextValue
}));

const at = (h: number, m: number) => new Date(2026, 11, 29, h, m).getTime();
const NOW = at(20, 0);
const held = (patch: Partial<HeldLedgerEntry> = {}): HeldLedgerEntry => ({
  id: "run:a:1",
  kind: "run",
  reason: "overlap",
  childId: "c1",
  routineId: "r1",
  runId: "a",
  onTime: true,
  onTimeDelta: 1,
  totalDelta: 1,
  groveEntries: [],
  startedAtMillis: at(7, 5),
  finishedAtMillis: at(7, 28),
  recordedByName: "Dad",
  createdAtMillis: at(7, 30),
  ...patch
});

function setup(patch: Record<string, unknown> = {}) {
  vi.spyOn(Date, "now").mockReturnValue(NOW);
  store.current = {
    children: [{ ...createDefaultChild("hh"), id: "c1", name: "Maya", onTimeCompletions: 14 }],
    routines: [{ ...DefaultRoutines.morningPreschool("hh", "u"), id: "r1", title: "Morning Preschool" }],
    parentSettings: { requireParentGate: false },
    heldEntries: [],
    outboxNotices: [],
    unsentChangesAtRisk: false,
    resolveHeldEntry: vi.fn(async () => {}),
    dismissOutboxNotice: vi.fn(async () => {}),
    ...patch
  };
  const view = render(<StarCheck />);
  return { ...view, actor: userEvent.setup() };
}
const openSheet = async (actor: ReturnType<typeof userEvent.setup>) => {
  await actor.click(screen.getByRole("button", { name: "Check stars" }));
  return screen.findByRole("dialog", { name: "Check stars" });
};

describe("StarCheck (AC-RL5, AC-RL6, AC-RL10, AC-RL13)", () => {
  it("shows nothing when nothing is waiting", () => {
    const { container } = setup();
    expect(container).toBeEmptyDOMElement();
  });

  it("explains an overlapping run and counts it", async () => {
    const { actor } = setup({ heldEntries: [held()] });
    expect(screen.getByRole("heading", { name: "1 finish needs a grown-up" })).toBeInTheDocument();
    expect(screen.getByText(/Maya’s stars are safe/)).toBeInTheDocument();
    const sheet = await openSheet(actor);
    expect(within(sheet).getByRole("heading", { name: "Maya · Morning Preschool" })).toBeInTheDocument();
    expect(sheet).toHaveTextContent(/Today, 7:05.*7:28.* · from Dad’s phone/);
    expect(sheet).toHaveTextContent("Another Morning Preschool was already counted for the same time.");
    await actor.click(within(sheet).getByRole("button", { name: /^Count it/ }));
    expect(store.current.resolveHeldEntry).toHaveBeenCalledWith("run:a:1", true);
  });

  it("names both results when they differ, whichever way round", async () => {
    const { actor } = setup({
      heldEntries: [
        held({ reason: "result_differs" }),
        held({ id: "run:b:0", runId: "b", reason: "result_differs", onTime: false })
      ]
    });
    const sheet = await openSheet(actor);
    expect(within(sheet).getByRole("button", { name: /^Use on time/ })).toBeInTheDocument();
    expect(within(sheet).getByRole("button", { name: /^Keep late/ })).toBeInTheDocument();
    expect(within(sheet).getByRole("button", { name: /^Use late/ })).toBeInTheDocument();
    await actor.click(within(sheet).getByRole("button", { name: /^Keep on time/ }));
    expect(store.current.resolveHeldEntry).toHaveBeenCalledWith("run:b:0", false);
  });

  it("explains a wrong clock and stars found on one phone", async () => {
    const found = { kind: "legacy", reason: "legacy", routineId: null, startedAtMillis: null, finishedAtMillis: null } as const;
    const { actor } = setup({
      heldEntries: [
        held({ reason: "bad_time", finishedAtMillis: new Date(2031, 0, 3).getTime() }),
        held({ id: "l1", ...found, onTimeDelta: 3, totalDelta: 4, groveEntries: ["g"] }),
        held({ id: "l2", ...found, onTimeDelta: -2, totalDelta: 0, recordedByName: null })
      ]
    });
    expect(screen.getByRole("heading", { name: "3 things need a grown-up" })).toBeInTheDocument();
    const sheet = await openSheet(actor);
    expect(sheet).toHaveTextContent(/Saved as .*2031/);
    expect(sheet).toHaveTextContent("+3 ★ · 1 grown tree · from Dad’s phone");
    expect(within(sheet).getByRole("button", { name: /^Add 3 ★/ })).toBeInTheDocument();
    expect(sheet).toHaveTextContent("−2 ★ · from another phone");
    expect(within(sheet).getByRole("button", { name: /^Remove 2 ★/ })).toBeInTheDocument();
  });

  it("keeps the item and says so when a decision cannot be saved", async () => {
    const { actor } = setup({
      heldEntries: [held()],
      resolveHeldEntry: vi.fn(async () => {
        throw new Error("Failed to fetch");
      })
    });
    const sheet = await openSheet(actor);
    await actor.click(within(sheet).getByRole("button", { name: /^Discard/ }));
    expect(await within(sheet).findByRole("alert")).toHaveTextContent("Couldn’t save your choice.");
    expect(within(sheet).getByRole("button", { name: /^Count it/ })).toBeEnabled();
  });

  it("ends with a clear message and keeps focus in the sheet after the last decision", async () => {
    const { actor, rerender } = setup({ heldEntries: [held()] });
    store.current.resolveHeldEntry = vi.fn(async () => {
      store.current = { ...store.current, heldEntries: [] };
    });
    rerender(<StarCheck />);
    const sheet = await openSheet(actor);
    await actor.click(within(sheet).getByRole("button", { name: /^Count it/ }));
    const status = await within(sheet).findByText("All checked. Maya has 14 ★.");
    expect(status.closest('[role="status"]')).toHaveFocus();
    await actor.click(within(sheet).getByRole("button", { name: "Back to Home" }));
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("moves focus to the status message after each decision, not only the last", async () => {
    const { actor, rerender } = setup({ heldEntries: [held(), held({ id: "run:b:1", runId: "b" })] });
    let finishSync!: () => void;
    store.current.resolveHeldEntry = vi.fn(async () => {
      store.current = { ...store.current, heldEntries: [held({ id: "run:b:1", runId: "b" })] };
      rerender(<StarCheck />);
      await new Promise<void>((resolve) => (finishSync = resolve));
    });
    rerender(<StarCheck />);
    const sheet = await openSheet(actor);
    await actor.click(within(sheet).getAllByRole("button", { name: /^Count it/ })[0]!);
    const status = within(sheet).getByRole("status");
    expect(status).toHaveTextContent("Saved. 1 left to check.");
    expect(status).toHaveFocus();
    finishSync();
    await waitFor(() => expect(within(sheet).getByRole("button", { name: /^Count it/ })).toBeEnabled());
  });

  it("asks for the Parent Gate first when it is on", async () => {
    const { actor } = setup({ heldEntries: [held()], parentSettings: { requireParentGate: true } });
    await actor.click(screen.getByRole("button", { name: "Check stars" }));
    const gate = screen.getByTestId("parent-gate-modal");
    expect(screen.queryByRole("dialog", { name: "Check stars" })).toBeNull();
    const [a, b] = screen.getByTestId("parent-gate-question").textContent!.match(/\d+/g)!.map(Number);
    await actor.click(within(gate).getByRole("button", { name: String(a! + b!) }));
    expect(await screen.findByRole("dialog", { name: "Check stars" })).toBeInTheDocument();
  });

  it("lists refused changes and second claims until a parent dismisses them", async () => {
    const base = { childId: "c9", childName: "Leo" };
    const notices: OutboxEntry[] = [
      {
        ...base, id: "n1", state: "refused", error: "Child c9 no longer exists", kind: "run",
        routineId: "r1", routineTitle: "Bedtime", runId: "x", onTime: true, startedAtMillis: 1, finishedAtMillis: 2
      },
      {
        ...base, id: "n2", state: "discarded", kind: "redeem", treeNumber: 1, seenOnTime: 1, seenTotal: 1,
        groveEntry: "g", keepIncentive: false, historyEntry: "h"
      },
      { ...base, id: "n3", state: "refused", error: "Bad entry", kind: "adjust", onTimeDelta: 1, totalDelta: 1, historyEntry: "h" }
    ];
    const { actor } = setup({ outboxNotices: notices });
    const sheet = await openSheet(actor);
    expect(sheet).toHaveTextContent("Leo’s profile was deleted on another phone, so the Bedtime finish wasn’t counted.");
    expect(sheet).toHaveTextContent("Leo’s tree was claimed on another phone first.");
    expect(sheet).toHaveTextContent("The star correction for Leo wasn’t accepted (Bad entry).");
    await actor.click(within(sheet).getAllByRole("button", { name: /^OK, got it/ })[1]!);
    await waitFor(() => expect(store.current.dismissOutboxNotice).toHaveBeenCalledWith("n2"));
  });

  it("warns, without a button, when the browser cannot save unsent stars", () => {
    setup({ unsentChangesAtRisk: true });
    expect(screen.getByRole("heading", { name: "Keep Rootines open" })).toBeInTheDocument();
    expect(screen.queryByRole("button")).toBeNull();
  });
});
