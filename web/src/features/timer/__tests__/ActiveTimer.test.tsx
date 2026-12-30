import { useState } from "react";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ChildProfile, CustomSketchIcon, LiveRoutineSession, Routine } from "@rootines/domain";
import { startRoutineRun, type ActiveTimerState } from "../../../timer/timerEngine";
import type { RoutineStoreContextValue } from "../../../data/routineStore";
import { ActiveTimerScreen, LiveRoutineEditSheet } from "../index";

const playCueMock = vi.fn().mockResolvedValue(true);

vi.mock("../../../audio/chimeAudioEngine", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../../../audio/chimeAudioEngine")>();
  return {
    ...actual,
    playCue: (...args: unknown[]) => playCueMock(...args)
  };
});

interface MockStoreState {
  children: ChildProfile[];
  customIcons: CustomSketchIcon[];
  parentSettings: {
    requireParentGate: boolean;
    chimesEnabled: boolean;
    defaultReminderLeadMinutes: number;
    selectedChildId: string | null;
    showReorderButtons: boolean;
  };
  liveSessions: Record<string, LiveRoutineSession>;
  serverClockOffsetMillis: number;
}

const mockStoreRef: { current: Partial<RoutineStoreContextValue> } = { current: {} };

vi.mock("../../../data/routineStore", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../../../data/routineStore")>();
  return {
    ...actual,
    useRoutineStore: () => mockStoreRef.current as RoutineStoreContextValue
  };
});

function createRoutine(overrides?: Partial<Routine>): Routine {
  return {
    id: "routine_morning",
    householdId: "hh_1",
    createdByUserId: "user_1",
    title: "Morning Magic",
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
    assignedChildIds: ["child_1"],
    onTimeCompletions: 2,
    totalCompletions: 3,
    lastCompletedOnTime: true,
    childOnTimeCounts: { child_1: 2 },
    childTotalCounts: { child_1: 3 },
    segments: [
      {
        segmentId: "seg_brush",
        title: "Brush Teeth",
        iconKey: "toothbrush",
        durationSeconds: 120,
        colorKey: "ocean",
        flexible: false,
        soundCue: "bubbles",
        flexUnitCount: 1,
        flexUnitSeconds: 60
      },
      {
        segmentId: "seg_shoes",
        title: "Put On Shoes",
        iconKey: "shoe",
        durationSeconds: 60,
        colorKey: "meadow",
        flexible: true,
        soundCue: "twinkle",
        flexUnitCount: 1,
        flexUnitSeconds: 60
      }
    ],
    ...overrides
  };
}

function createChild(overrides?: Partial<ChildProfile>): ChildProfile {
  return {
    id: "child_1",
    householdId: "hh_1",
    name: "Maya",
    avatarIconKey: "star",
    colorKey: "mint",
    sortOrder: 0,
    onTimeCompletions: 2,
    totalCompletions: 3,
    progressRevision: 1,
    starAdjustmentHistory: [],
    ...overrides
  };
}

interface HarnessOptions {
  initialState: ActiveTimerState;
  initialChild?: ChildProfile;
  chimesEnabled?: boolean;
  isChristmas?: boolean;
  customIcons?: CustomSketchIcon[];
  onExitToHome?: () => void;
  onMinimizeToHome?: () => void;
  onStateChangeSpy?: (next: ActiveTimerState) => void;
}

function createSpies() {
  return {
    recordRoutineCompletion: vi.fn<RoutineStoreContextValue["recordRoutineCompletion"]>(),
    setRunExcused: vi.fn<RoutineStoreContextValue["setRunExcused"]>(),
    publishLiveSession: vi.fn<(session: LiveRoutineSession) => Promise<{ applied: boolean; serverSession: LiveRoutineSession }>>(),
    clearLiveSession: vi.fn<(childId: string) => Promise<void>>(),
    updateRoutine: vi.fn<(routine: Routine) => Promise<void>>(),
    deleteRoutine: vi.fn<(routineId: string) => Promise<void>>(),
    updateParentSettings: vi.fn<(patch: Partial<MockStoreState["parentSettings"]>) => Promise<void>>()
  };
}

function TimerHarness({
  initialState,
  initialChild = createChild(),
  chimesEnabled = true,
  isChristmas = false,
  customIcons = [],
  onExitToHome = vi.fn(),
  onMinimizeToHome,
  onStateChangeSpy,
  remoteLiveSessions,
  spies
}: HarnessOptions & {
  spies: ReturnType<typeof createSpies>;
  remoteLiveSessions?: Record<string, LiveRoutineSession>;
}) {
  const [timerState, setTimerState] = useState<ActiveTimerState>(initialState);
  const [storeState, setStoreState] = useState<MockStoreState>({
    children: [initialChild],
    customIcons,
    parentSettings: {
      requireParentGate: true,
      chimesEnabled,
      defaultReminderLeadMinutes: 10,
      selectedChildId: initialChild.id,
      showReorderButtons: false
    },
    liveSessions: {},
    serverClockOffsetMillis: 0
  });

  if (!spies.recordRoutineCompletion.getMockImplementation()) {
    spies.recordRoutineCompletion.mockImplementation(async (_routineId, finishedOnTime, childId) => {
      setStoreState((prev) => ({
        ...prev,
        children: prev.children.map((c) => {
          if (c.id !== childId) return c;
          const nextOn = c.onTimeCompletions + (finishedOnTime ? 1 : 0);
          const nextTot = c.totalCompletions + 1;
          return { ...c, onTimeCompletions: nextOn, totalCompletions: nextTot };
        })
      }));
    });
  }

  if (!spies.setRunExcused.getMockImplementation()) {
    spies.setRunExcused.mockImplementation(async (childId, _routineId, _runId, excused) => {
      setStoreState((prev) => ({
        ...prev,
        children: prev.children.map((c) =>
          c.id === childId
            ? { ...c, onTimeCompletions: c.onTimeCompletions + (excused ? 1 : -1) }
            : c
        )
      }));
    });
  }

  spies.publishLiveSession.mockImplementation(async (session) => {
    setStoreState((prev) => ({
      ...prev,
      liveSessions: { ...prev.liveSessions, [session.childId]: session }
    }));
    return { applied: true, serverSession: session };
  });

  spies.clearLiveSession.mockImplementation(async (childId) => {
    setStoreState((prev) => {
      const next = { ...prev.liveSessions };
      delete next[childId];
      return { ...prev, liveSessions: next };
    });
  });

  if (!spies.updateRoutine.getMockImplementation()) {
    spies.updateRoutine.mockResolvedValue(undefined);
  }
  if (!spies.deleteRoutine.getMockImplementation()) {
    spies.deleteRoutine.mockResolvedValue(undefined);
  }
  if (!spies.updateParentSettings.getMockImplementation()) {
    spies.updateParentSettings.mockImplementation(async (patch) => {
      setStoreState((prev) => ({
        ...prev,
        parentSettings: { ...prev.parentSettings, ...patch }
      }));
    });
  }

  mockStoreRef.current = {
    ...storeState,
    liveSessions: remoteLiveSessions ?? storeState.liveSessions,
    deviceId: "dev_1",
    authUser: { id: "user_1", email: "mom@example.com", displayName: "Mom" },
    recordRoutineCompletion: spies.recordRoutineCompletion,
    setRunExcused: spies.setRunExcused,
    publishLiveSession: spies.publishLiveSession,
    clearLiveSession: spies.clearLiveSession,
    updateRoutine: spies.updateRoutine,
    deleteRoutine: spies.deleteRoutine,
    updateParentSettings: spies.updateParentSettings
  };

  return (
    <ActiveTimerScreen
      timerState={timerState}
      isChristmas={isChristmas}
      onStateChange={(next) => {
        onStateChangeSpy?.(next);
        setTimerState(next);
      }}
      onExitToHome={onExitToHome}
      onMinimizeToHome={onMinimizeToHome}
    />
  );
}

describe("ActiveTimerScreen (AC-P1TIM1..6, AC-PC5)", () => {
  const originalWakeLock = (navigator as Navigator & { wakeLock?: unknown }).wakeLock;

  beforeEach(() => {
    playCueMock.mockClear();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    vi.setSystemTime(new Date("2026-12-24T07:30:00.000"));
  });

  afterEach(() => {
    vi.useRealTimers();
    Object.defineProperty(navigator, "wakeLock", {
      value: originalWakeLock,
      configurable: true,
      writable: true
    });
  });

  it("renders countdown, toggles Pause/Resume, adds +1 Min, and transitions calmly into overtime with one cue", async () => {
    const spies = createSpies();
    const routine = createRoutine();
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    expect(screen.getByRole("heading", { level: 1, name: "Morning Magic" })).toBeInTheDocument();
    expect(screen.getByText("Maya")).toBeInTheDocument();
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("02:00");
    expect(screen.getByRole("progressbar", { name: /Overall routine progress/i })).toBeInTheDocument();
    expect(screen.getByRole("progressbar", { name: /Progress for Brush Teeth/i })).toBeInTheDocument();
    expect(screen.getByText("Standard Screen")).toBeInTheDocument();

    // Pause toggles cleanly and publishes live session
    fireEvent.click(screen.getByRole("button", { name: /Pause/i }));
    expect(screen.getByRole("button", { name: /Resume/i })).toBeInTheDocument();
    expect(screen.getByText("Paused")).toBeInTheDocument();
    expect(spies.publishLiveSession).toHaveBeenCalledTimes(1);

    // Resume resumes ticking
    fireEvent.click(screen.getByRole("button", { name: /Resume/i }));
    expect(screen.getByRole("button", { name: /Pause/i })).toBeInTheDocument();
    expect(spies.publishLiveSession).toHaveBeenCalledTimes(2);

    // +1 Min adds 60s
    fireEvent.click(screen.getByRole("button", { name: /\+1 Min/i }));
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("03:00");
    expect(spies.publishLiveSession).toHaveBeenCalledTimes(3);

    // Advance past 3:00 into overtime (+00:05)
    act(() => {
      vi.advanceTimersByTime(185_000);
    });
    expect(screen.getByTestId("timer-clock").textContent).toMatch(/^\+00:0[56]$/);
    expect(screen.getByText("Overtime")).toBeInTheDocument();
    expect(playCueMock).toHaveBeenCalledWith("overtime", { isChristmas: false, enabled: true });

    // Further overtime ticks must NOT replay overtime cue for the same segment
    const overtimeCallsBefore = playCueMock.mock.calls.filter(([cue]) => cue === "overtime").length;
    act(() => {
      vi.advanceTimersByTime(2_000);
    });
    const overtimeCallsAfter = playCueMock.mock.calls.filter(([cue]) => cue === "overtime").length;
    expect(overtimeCallsAfter).toBe(overtimeCallsBefore);
    expect(overtimeCallsAfter).toBe(1);
  });

  it("recalculates immediately on visibilitychange when returning to a visible tab", () => {
    const spies = createSpies();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("02:00");

    // Advance system time without running interval tick
    vi.setSystemTime(Date.now() + 45_000);
    Object.defineProperty(document, "visibilityState", {
      value: "visible",
      configurable: true
    });
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
    });

    expect(screen.getByTestId("timer-clock")).toHaveTextContent("01:15");
  });

  it("requests Screen Wake Lock while running and releases it on pause", async () => {
    const release = vi.fn().mockResolvedValue(undefined);
    const sentinel = {
      released: false,
      release,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn()
    };
    const request = vi.fn().mockResolvedValue(sentinel);
    Object.defineProperty(navigator, "wakeLock", {
      value: { request },
      configurable: true,
      writable: true
    });

    const spies = createSpies();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    await waitFor(() => {
      expect(request).toHaveBeenCalledWith("screen");
      expect(screen.getByText("Screen Awake")).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /Pause/i }));
    await waitFor(() => {
      expect(release).toHaveBeenCalled();
      expect(screen.getByText("Awake Paused")).toBeInTheDocument();
    });
  });

  it("completes all steps on time, commits completion once, plays chimes, and hides excused star checkbox", async () => {
    const spies = createSpies();
    const onExitToHome = vi.fn();
    const routine = createRoutine();
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(
      <TimerHarness
        initialState={initialState}
        isChristmas={true}
        chimesEnabled={true}
        onExitToHome={onExitToHome}
        spies={spies}
      />
    );

    // Finish step 1 -> plays tactile starPop chime with Christmas mode
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    expect(screen.getByRole("heading", { level: 2, name: "Put On Shoes" })).toBeInTheDocument();
    expect(playCueMock).toHaveBeenCalledWith("starPop", { isChristmas: true, enabled: true });

    // Finish step 2 -> enters celebration and commits completion once
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    expect(
      await screen.findByRole("heading", { level: 1, name: "Way to go! You earned a Golden Star!" })
    ).toBeInTheDocument();
    expect(playCueMock).toHaveBeenCalledWith("celebration", { isChristmas: true, enabled: true });
    expect(spies.recordRoutineCompletion).toHaveBeenCalledTimes(1);
    expect(spies.recordRoutineCompletion).toHaveBeenCalledWith("routine_morning", true, "child_1", {
      runId: initialState.runId,
      startedAtMillis: initialState.routineStartEpochMillis,
      finishedAtMillis: expect.any(Number),
      watched: false
    });

    // Tree updates immediately from 2 -> 3 stars (Happy Sapling)
    expect(screen.getByRole("img", { name: /Happy Sapling/i })).toHaveAttribute("data-stars", "3");

    // Excused star checkbox MUST be hidden for on-time completion
    expect(screen.queryByRole("checkbox", { name: /Award Golden Star anyway/i })).toBeNull();

    // Back to Home clears live session and exits
    fireEvent.click(screen.getByRole("button", { name: /Back to Home/i }));
    expect(spies.clearLiveSession).toHaveBeenCalledWith("child_1");
    expect(onExitToHome).toHaveBeenCalledTimes(1);
  });

  it("shows role='checkbox' Award Golden Star anyway on late daily completion, updates tree immediately, and reverts cleanly", async () => {
    const spies = createSpies();
    const routine = createRoutine(); // total planned = 180s
    const startMs = Date.now();
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: startMs
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    // Advance well past planned duration so finishing is late
    act(() => {
      vi.advanceTimersByTime(240_000);
    });
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));

    expect(
      await screen.findByRole("heading", { level: 1, name: "Routine Complete! Great Effort!" })
    ).toBeInTheDocument();
    expect(spies.recordRoutineCompletion).toHaveBeenCalledTimes(1);
    expect(spies.recordRoutineCompletion).toHaveBeenCalledWith("routine_morning", false, "child_1", {
      runId: initialState.runId,
      startedAtMillis: startMs,
      finishedAtMillis: startMs + 240_001, // two steps in one millisecond still get their own order
      watched: false
    });

    // Child started at 2/3, late run makes it 2/4
    expect(screen.getByRole("img")).toHaveAttribute("data-stars", "2");

    // Must be a full-row <button role="checkbox"> (NOT native <input type="checkbox">)
    const checkbox = screen.getByRole("checkbox", { name: /Award Golden Star anyway/i });
    expect(checkbox.tagName).toBe("BUTTON");
    expect(checkbox).toHaveAttribute("aria-checked", "false");
    expect(checkbox).toHaveTextContent("Unchecked");

    // Check it -> 3/4 (does NOT inflate totalCompletions from 4 to 5!)
    fireEvent.click(checkbox);
    await waitFor(() => {
      expect(checkbox).toHaveAttribute("aria-checked", "true");
      expect(checkbox).toHaveTextContent("Checked");
      expect(
        screen.getByRole("heading", { level: 1, name: "Flexible & Focused! Golden Star!" })
      ).toBeInTheDocument();
      expect(screen.getByRole("img", { name: /Happy Sapling/i })).toHaveAttribute(
        "data-stars",
        "3"
      );
    });
    expect(spies.setRunExcused).toHaveBeenCalledWith("child_1", "routine_morning", initialState.runId, true);
    expect(playCueMock).toHaveBeenCalledWith("starPop", { isChristmas: false, enabled: true });

    // Uncheck it -> reverts back to 2/4 cleanly
    fireEvent.click(checkbox);
    await waitFor(() => {
      expect(checkbox).toHaveAttribute("aria-checked", "false");
      expect(checkbox).toHaveTextContent("Unchecked");
      expect(
        screen.getByRole("heading", { level: 1, name: "Routine Complete! Great Effort!" })
      ).toBeInTheDocument();
      expect(screen.getByRole("img", { name: /Little Sprout/i })).toHaveAttribute(
        "data-stars",
        "2"
      );
    });
    expect(spies.setRunExcused).toHaveBeenLastCalledWith("child_1", "routine_morning", initialState.runId, false);
  });

  it("shows Adventure Complete! and hides Award Golden Star anyway for late one-time adventures", async () => {
    const spies = createSpies();
    const routine = createRoutine({ oneTime: true, title: "Trip to Zoo" });
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    act(() => {
      vi.advanceTimersByTime(300_000);
    });
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));

    expect(
      await screen.findByRole("heading", { level: 1, name: "Adventure Complete!" })
    ).toBeInTheDocument();
    expect(screen.queryByRole("checkbox", { name: /Award Golden Star anyway/i })).toBeNull();
  });

  it("displays target deadline pill, flex adjustment banner, and allows jumping to uncompleted steps", () => {
    const spies = createSpies();
    const routine = createRoutine({
      targetTimeEnabled: true,
      targetHour: 7,
      targetMinute: 32,
      segments: [
        {
          segmentId: "seg_1",
          title: "Wash Face",
          iconKey: "water",
          durationSeconds: 120,
          colorKey: "ocean",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 60
        },
        {
          segmentId: "seg_2",
          title: "Read Story",
          iconKey: "book",
          durationSeconds: 180,
          colorKey: "meadow",
          flexible: true,
          soundCue: "twinkle",
          flexUnitCount: 1,
          flexUnitSeconds: 60
        }
      ]
    });
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: new Date("2026-12-24T07:30:00.000").getTime()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    expect(screen.getByText(/Goal 7:32/i)).toBeInTheDocument();
    expect(screen.getByText(/Flexible steps adjusted/i)).toBeInTheDocument();
    expect(screen.getByText("Trimmed")).toBeInTheDocument();

    // Tapping a step in the strip opens TimerStepActionSheet with Jump / Mark Done / Customize Look
    fireEvent.click(screen.getByRole("button", { name: /Read Story/i }));
    const actionSheet = screen.getByTestId("timer-step-action-sheet");
    expect(within(actionSheet).getByRole("button", { name: /Mark Already Done/i })).toBeInTheDocument();
    expect(within(actionSheet).getByRole("button", { name: /Customize Look/i })).toBeInTheDocument();
    fireEvent.click(within(actionSheet).getByRole("button", { name: /Jump to This Step/i }));
    expect(screen.getByRole("heading", { level: 2, name: "Read Story" })).toBeInTheDocument();
  });

  it("Loop 4 parity: opens LiveCardCustomizeSheet from Look pill and renders 3-column metrics + No overtime banner on Celebration", () => {
    const spies = createSpies();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    fireEvent.click(screen.getByRole("button", { name: /Customize look for Brush Teeth/i }));
    const lookSheet = screen.getByTestId("live-card-customize-sheet");
    fireEvent.click(within(lookSheet).getByRole("button", { name: "Strawberry" }));
    fireEvent.click(within(lookSheet).getByRole("button", { name: /Apply Look/i }));
    expect(screen.queryByTestId("live-card-customize-sheet")).toBeNull();

    // Complete all steps -> Celebration
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    expect(screen.getByRole("region", { name: /Routine completion stats/i })).toBeInTheDocument();
    expect(screen.getByText(/No overtime — right on schedule!/i)).toBeInTheDocument();
  });

  it("opens Live Edit sheet, reorders steps, adjusts duration, and adds a quick step without resetting clock", () => {
    const spies = createSpies();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);

    act(() => {
      vi.advanceTimersByTime(15_000);
    });
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("01:45");

    fireEvent.click(screen.getByRole("button", { name: /Edit Steps/i }));
    const dialog = screen.getByRole("dialog", { name: /Edit Steps/i });
    expect(dialog).toBeInTheDocument();

    // Move Up/Down buttons are hidden by default; reorder Put On Shoes up via drag grip keyboard ArrowUp
    expect(within(dialog).queryByRole("button", { name: "Move Put On Shoes up" })).not.toBeInTheDocument();
    fireEvent.keyDown(within(dialog).getByRole("button", { name: "Drag Put On Shoes to reorder" }), {
      key: "ArrowUp"
    });
    expect(spies.publishLiveSession).toHaveBeenCalled();

    // Adjust Brush Teeth duration +1m
    fireEvent.click(within(dialog).getByRole("button", { name: "+1m — add 1 minute to Brush Teeth" }));
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("02:45");

    // Expand Quick Add Step disclosure at top of sheet
    const quickAddToggle = within(dialog).getByRole("button", { name: /\+ Add Quick Step/i });
    expect(quickAddToggle).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(quickAddToggle);
    expect(quickAddToggle).toHaveAttribute("aria-expanded", "true");

    // Validation error when submitting empty quick step title
    fireEvent.click(within(dialog).getByRole("button", { name: "Add Step" }));
    expect(within(dialog).getByText("Please enter a step title.")).toBeInTheDocument();

    // Add valid quick step right after current step
    fireEvent.change(within(dialog).getByLabelText("Step title"), {
      target: { value: "Grab Water" }
    });
    fireEvent.change(within(dialog).getByLabelText("Minutes"), {
      target: { value: "1.5" }
    });
    fireEvent.click(within(dialog).getByRole("switch", { name: /Flexible step/i }));
    fireEvent.click(within(dialog).getByRole("button", { name: "Add Step" }));

    expect(within(dialog).getByText("Grab Water")).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole("button", { name: "Done" }));

    // Clock kept running time and quick step appears in queue
    expect(screen.getByText("Grab Water")).toBeInTheDocument();
    expect(screen.getByTestId("timer-clock")).toHaveTextContent("02:45");
  });

  it("opens a ModalSheet confirmation before exiting on End Early (Issue #12)", () => {
    const spies = createSpies();
    const onExitToHome = vi.fn();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} onExitToHome={onExitToHome} spies={spies} />);

    fireEvent.click(screen.getByRole("button", { name: /End Early/i }));
    const modal = screen.getByTestId("timer-end-confirm-modal");
    expect(modal).toHaveAttribute("role", "dialog");
    expect(modal).toHaveAttribute("aria-modal", "true");
    expect(within(modal).getByRole("heading", { name: "Leave Maya's routine?" })).toBeInTheDocument();
    expect(
      within(modal).getByText(/return to Home while Maya's timer keeps running/i)
    ).toBeInTheDocument();
    expect(onExitToHome).not.toHaveBeenCalled();

    // Cancel keeps going
    fireEvent.click(within(modal).getByRole("button", { name: /Keep Going/i }));
    expect(screen.queryByTestId("timer-end-confirm-modal")).toBeNull();
    expect(onExitToHome).not.toHaveBeenCalled();

    // Confirm exits and clears live session
    fireEvent.click(screen.getByRole("button", { name: /End Early/i }));
    const reopenModal = screen.getByTestId("timer-end-confirm-modal");
    fireEvent.click(within(reopenModal).getByRole("button", { name: /End Routine/i }));
    expect(spies.clearLiveSession).toHaveBeenCalledWith("child_1");
    expect(onExitToHome).toHaveBeenCalledTimes(1);
  });

  it("renders LiveRoutineEditSheet duration clamp bounds (30s..7200s)", () => {
    const routine = createRoutine({
      segments: [
        {
          segmentId: "seg_min",
          title: "Quick Wave",
          iconKey: "hand",
          durationSeconds: 30,
          colorKey: "sunrise",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 60
        },
        {
          segmentId: "seg_max",
          title: "Long Trip",
          iconKey: "car",
          durationSeconds: 7200,
          colorKey: "ocean",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 60
        }
      ]
    });
    const timerState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });
    const onUpdateDuration = vi.fn();

    render(
      <LiveRoutineEditSheet
        isOpen={true}
        timerState={timerState}
        customIcons={[]}
        onClose={vi.fn()}
        onReorder={vi.fn()}
        onUpdateDuration={onUpdateDuration}
        onAddStep={vi.fn()}
      />
    );

    expect(screen.getByRole("button", { name: "−1m — subtract 1 minute from Quick Wave" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "+1m — add 1 minute to Long Trip" })).toBeDisabled();

    fireEvent.click(screen.getByRole("button", { name: "+1m — add 1 minute to Quick Wave" }));
    expect(onUpdateDuration).toHaveBeenCalledWith("seg_min", 90);
    fireEvent.click(screen.getByRole("button", { name: "−1m — subtract 1 minute from Long Trip" }));
    expect(onUpdateDuration).toHaveBeenCalledWith("seg_max", 7140);
  });

  it("adopts newer remote pause/finish session updates without double-committing completion", async () => {
    const spies = createSpies();
    const routine = createRoutine();
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });
    const remotePaused: LiveRoutineSession = {
      householdId: "hh_1",
      childId: "child_1",
      childName: "Maya",
      routineSnapshot: routine,
      status: "paused",
      currentSegmentIndex: 1,
      currentSegmentActiveItems: 1,
      totalMillisInSegment: 60_000,
      segmentEndEpochMillis: 0,
      pausedRemainingMillis: 45_000,
      pausedOvertimeMillis: 0,
      routineStartEpochMillis: initialState.routineStartEpochMillis,
      totalPausedMillis: 0,
      effectiveTargetEpochMillis: 0,
      completedSegmentIds: ["seg_brush"],
      skippedSegmentIds: [],
      savedProgressBySegment: {},
      segmentOvertimeMillisById: {},
      finishedOnTime: false,
      hasLiveRoutineChanges: false,
      updatedByDeviceId: "dev_partner",
      updatedByName: "Dad",
      revision: initialState.revision + 2,
      runId: initialState.runId,
      watermarkEpochMillis: initialState.watermarkEpochMillis + 5_000,
      serverClockCalibrated: true,
      publishedAtClientEpochMillis: Date.now()
    };

    const { rerender } = render(
      <TimerHarness initialState={initialState} spies={spies} remoteLiveSessions={{}} />
    );
    expect(screen.getByRole("heading", { level: 2, name: "Brush Teeth" })).toBeInTheDocument();

    rerender(
      <TimerHarness
        initialState={initialState}
        spies={spies}
        remoteLiveSessions={{ child_1: remotePaused }}
      />
    );
    expect(await screen.findByRole("heading", { level: 2, name: "Put On Shoes" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Resume" })).toBeInTheDocument();

    // Partner finishes a run we watch -> we report it too, in case their phone dies first (AC-RL1)
    const remoteFinished: LiveRoutineSession = {
      ...remotePaused,
      status: "finished",
      finishedOnTime: true,
      runId: "run_partner_done",
      revision: 3,
      watermarkEpochMillis: remotePaused.watermarkEpochMillis + 10_000
    };
    rerender(
      <TimerHarness
        initialState={initialState}
        spies={spies}
        remoteLiveSessions={{ child_1: remoteFinished }}
      />
    );
    expect(
      await screen.findByRole("heading", { level: 1, name: /Way to go! You earned a Golden Star!/i })
    ).toBeInTheDocument();
    expect(spies.recordRoutineCompletion).toHaveBeenCalledTimes(1);
    expect(spies.recordRoutineCompletion).toHaveBeenCalledWith(
      expect.any(String),
      true,
      "child_1",
      expect.objectContaining({ runId: "run_partner_done", watched: true })
    );
  });

  it("supports toggling Flexible, Skip/Restore, and Remove on uncompleted non-current steps in LiveRoutineEditSheet", () => {
    const spies = createSpies();
    const routine = createRoutine({
      segments: [
        {
          segmentId: "s_1",
          title: "Brush Teeth",
          iconKey: "toothbrush",
          durationSeconds: 120,
          colorKey: "ocean",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "s_2",
          title: "Read Story",
          iconKey: "book",
          durationSeconds: 180,
          colorKey: "meadow",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    });
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);
    fireEvent.click(screen.getByRole("button", { name: "Edit Steps" }));
    const sheet = screen.getByTestId("live-edit-sheet");

    const flexBtn = within(sheet).getByRole("button", { name: "Flexible for Read Story" });
    expect(flexBtn).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(flexBtn);
    expect(flexBtn).toHaveAttribute("aria-pressed", "true");

    const skipBtn = within(sheet).getByRole("button", { name: "Skip Read Story" });
    fireEvent.click(skipBtn);
    expect(within(sheet).getByRole("button", { name: "Restore Read Story" })).toBeInTheDocument();
    fireEvent.click(within(sheet).getByRole("button", { name: "Restore Read Story" }));
    expect(within(sheet).getByRole("button", { name: "Skip Read Story" })).toBeInTheDocument();

    fireEvent.click(within(sheet).getByRole("button", { name: "Remove Read Story" }));
    expect(within(sheet).queryByText("Read Story")).toBeNull();
  });

  it("shows level-up badge and Save changes to routine checkbox after live edits on celebration", async () => {
    const spies = createSpies();
    const routine = createRoutine({
      segments: [
        {
          segmentId: "s_only",
          title: "Quick Task",
          iconKey: "star",
          durationSeconds: 60,
          colorKey: "mint",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    });
    const initialState = {
      ...startRoutineRun({
        routine,
        childId: "child_1",
        childName: "Maya",
        deviceId: "dev_1",
        updatedByName: "Mom",
        nowEpochMillis: Date.now()
      }),
      hasLiveRoutineChanges: true
    };
    const onExitToHome = vi.fn();

    render(
      <TimerHarness
        initialState={initialState}
        initialChild={createChild({ onTimeCompletions: 0, totalCompletions: 0 })}
        onExitToHome={onExitToHome}
        spies={spies}
      />
    );

    fireEvent.click(screen.getByRole("button", { name: "Done Step" }));
    const levelUp = await screen.findByTestId("celebration-level-up");
    expect(levelUp).toHaveTextContent(/Little Sprout/i);

    const saveChangesCheckbox = screen.getByRole("checkbox", { name: /save changes to routine/i });
    expect(saveChangesCheckbox).toHaveAttribute("aria-checked", "false");
    fireEvent.click(saveChangesCheckbox);
    expect(saveChangesCheckbox).toHaveAttribute("aria-checked", "true");

    fireEvent.click(screen.getByRole("button", { name: "Back to Home" }));
    expect(spies.updateRoutine).toHaveBeenCalledWith(expect.objectContaining({ id: routine.id }));
    expect(onExitToHome).toHaveBeenCalledTimes(1);
  });

  it("promotes completed one-time adventure via Keep as Daily Routine without auto-counting stars", async () => {
    const spies = createSpies();
    const routine = createRoutine({
      oneTime: true,
      title: "Park Picnic",
      segments: [
        {
          segmentId: "s_picnic",
          title: "Pack Basket",
          iconKey: "breakfast",
          durationSeconds: 60,
          colorKey: "gold",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    });
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(<TimerHarness initialState={initialState} spies={spies} />);
    fireEvent.click(screen.getByRole("button", { name: "Done Step" }));

    expect(
      await screen.findByRole("heading", { level: 1, name: "Adventure Complete!" })
    ).toBeInTheDocument();
    expect(spies.recordRoutineCompletion).not.toHaveBeenCalled();

    const keepBtn = screen.getByRole("button", { name: /keep as daily routine/i });
    fireEvent.click(keepBtn);

    await waitFor(() => {
      expect(spies.updateRoutine).toHaveBeenCalledWith(
        expect.objectContaining({ id: routine.id, oneTime: false })
      );
      expect(spies.recordRoutineCompletion).toHaveBeenCalledWith(
        routine.id,
        true,
        "child_1",
        expect.objectContaining({ runId: initialState.runId })
      );
      expect(screen.getByRole("button", { name: /saved as daily routine/i })).toBeDisabled();
    });
  });

  it("awaits recordRoutineCompletion before toggling excused star or saving live edits on exit", async () => {
    const order: string[] = [];
    let resolveCompletion!: () => void;
    const completionGate = new Promise<void>((resolve) => {
      resolveCompletion = resolve;
    });
    const spies = createSpies();
    spies.recordRoutineCompletion.mockImplementation(async () => {
      order.push("completion:start");
      await completionGate;
      order.push("completion:end");
    });
    spies.setRunExcused.mockImplementation(async () => {
      order.push("excusedStar");
    });
    spies.updateRoutine.mockImplementation(async () => {
      order.push("saveLiveChanges");
    });

    const routine = createRoutine({
      targetTimeEnabled: true,
      targetHour: 0,
      targetMinute: 1,
      segments: [
        {
          segmentId: "s_late",
          title: "Shoes",
          iconKey: "shoes",
          durationSeconds: 60,
          colorKey: "mint",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    });
    const initialState = {
      ...startRoutineRun({
        routine,
        childId: "child_1",
        childName: "Maya",
        deviceId: "dev_1",
        updatedByName: "Mom",
        nowEpochMillis: Date.now()
      }),
      hasLiveRoutineChanges: true,
      effectiveTargetEpochMillis: Date.now() - 120_000
    };

    render(<TimerHarness initialState={initialState} spies={spies} />);
    fireEvent.click(screen.getByRole("button", { name: "Done Step" }));

    const awardCheckbox = await screen.findByRole("checkbox", { name: /award golden star anyway/i });
    const saveCheckbox = screen.getByRole("checkbox", { name: /save changes to routine/i });
    fireEvent.click(saveCheckbox);
    fireEvent.click(awardCheckbox);
    fireEvent.click(screen.getByRole("button", { name: "Back to Home" }));

    await act(async () => {
      resolveCompletion();
      await completionGate;
    });

    await waitFor(() => {
      expect(order[0]).toBe("completion:start");
      expect(order[1]).toBe("completion:end");
      expect(order).toContain("excusedStar");
      expect(order).toContain("saveLiveChanges");
    });
  });

  it("renders compact top bar with Minimize, static aria-pressed Sound chimes toggle, and Previous Step navigation (Issues #15, #21)", async () => {
    const spies = createSpies();
    const onMinimizeToHome = vi.fn();
    const initialState = startRoutineRun({
      routine: createRoutine(),
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    render(
      <TimerHarness
        initialState={initialState}
        chimesEnabled={true}
        onMinimizeToHome={onMinimizeToHome}
        spies={spies}
      />
    );

    // 3-way Exit Dialog allows returning to Home while keeping timer running
    fireEvent.click(screen.getByRole("button", { name: /End Early/i }));
    const exitModal = screen.getByTestId("timer-end-confirm-modal");
    fireEvent.click(within(exitModal).getByRole("button", { name: /Back to Home \(Keep Running\)/i }));
    expect(onMinimizeToHome).toHaveBeenCalledTimes(1);

    // Circular icon-only Sound chimes toggle with consistent aria-pressed
    const chimesBtn = screen.getByRole("button", { name: "Sound chimes" });
    expect(chimesBtn).toHaveAttribute("aria-pressed", "true");

    fireEvent.click(chimesBtn);
    await waitFor(() => {
      expect(spies.updateParentSettings).toHaveBeenCalledWith({ chimesEnabled: false });
      expect(screen.getByRole("button", { name: "Sound chimes" })).toHaveAttribute(
        "aria-pressed",
        "false"
      );
    });

    // Previous Step only appears after advancing past step 0
    expect(screen.queryByRole("button", { name: /Previous Step/i })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Done Step/i }));
    const prevBtn = screen.getByRole("button", { name: /Previous Step/i });
    expect(prevBtn).toBeInTheDocument();
    fireEvent.click(prevBtn);
    expect(screen.getByRole("heading", { level: 2, name: "Brush Teeth" })).toBeInTheDocument();
  });

  it("hides duration steppers on completed steps and places + Add Quick Step toggle at the top of LiveRoutineEditSheet (Issue #20)", () => {
    const routine = createRoutine();
    const started = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });
    const secondStepState: ActiveTimerState = {
      ...started,
      currentSegmentIndex: 1,
      completedSegmentIds: ["seg_brush"]
    };

    render(
      <LiveRoutineEditSheet
        isOpen={true}
        timerState={secondStepState}
        customIcons={[]}
        onClose={vi.fn()}
        onReorder={vi.fn()}
        onUpdateDuration={vi.fn()}
        onAddStep={vi.fn()}
      />
    );

    const sheet = screen.getByTestId("live-edit-sheet");

    // Completed step ("Brush Teeth") must NOT render active -1m/+1m duration steppers
    expect(
      within(sheet).queryByRole("button", { name: "−1m — subtract 1 minute from Brush Teeth" })
    ).toBeNull();
    expect(
      within(sheet).queryByRole("button", { name: "+1m — add 1 minute to Brush Teeth" })
    ).toBeNull();
    expect(within(sheet).getByText("02:00")).toBeInTheDocument();

    // Non-completed step ("Put On Shoes") still renders active -1m/+1m steppers
    expect(
      within(sheet).getByRole("button", { name: "−1m — subtract 1 minute from Put On Shoes" })
    ).toBeInTheDocument();
    expect(
      within(sheet).getByRole("button", { name: "+1m — add 1 minute to Put On Shoes" })
    ).toBeInTheDocument();

    // + Add Quick Step disclosure appears BEFORE the sortable step list in DOM order
    const quickToggle = within(sheet).getByRole("button", { name: /\+ Add Quick Step/i });
    const stepList = within(sheet).getByRole("list", { name: "Routine steps order" });
    expect(quickToggle).toHaveAttribute("aria-expanded", "false");
    expect(
      Boolean(quickToggle.compareDocumentPosition(stepList) & Node.DOCUMENT_POSITION_FOLLOWING)
    ).toBe(true);
    expect(within(sheet).queryByLabelText("Step title")).toBeNull();

    // Clicking opens the quick add form cleanly
    fireEvent.click(quickToggle);
    expect(quickToggle).toHaveAttribute("aria-expanded", "true");
    expect(within(sheet).getByLabelText("Step title")).toBeInTheDocument();

    // Clicking again collapses it
    fireEvent.click(quickToggle);
    expect(quickToggle).toHaveAttribute("aria-expanded", "false");
    expect(within(sheet).queryByLabelText("Step title")).toBeNull();
  });

  it("wraps Celebration overtime summary in a single p.card-copy and shows minimum visible progress sliver (Issue #21)", async () => {
    const spies = createSpies();
    const routine = createRoutine({
      segments: [
        {
          segmentId: "s_only",
          title: "Brush Teeth",
          iconKey: "toothbrush",
          durationSeconds: 60,
          colorKey: "ocean",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 60
        }
      ]
    });
    const initialState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });

    // 0 stars -> late finish stays at 0 on-time stars (progressPercent = 0, sliver = 4%)
    const { unmount } = render(
      <TimerHarness
        initialState={initialState}
        initialChild={createChild({ onTimeCompletions: 0, totalCompletions: 0 })}
        spies={spies}
      />
    );

    act(() => {
      vi.advanceTimersByTime(150_000);
    });
    fireEvent.click(screen.getByRole("button", { name: "Done Step" }));

    const overtimeRegion = await screen.findByRole("region", { name: "Overtime summary" });
    const overtimeParagraph = overtimeRegion.querySelector("p.card-copy");
    expect(overtimeParagraph).not.toBeNull();
    expect(overtimeParagraph?.querySelector("strong")).toHaveTextContent("Steps with extra time:");
    expect(overtimeParagraph).toHaveTextContent(/Brush Teeth \(\+/);

    const zeroProgress = screen.getByRole("progressbar", {
      name: /Progress toward next tree stage/i
    });
    expect(zeroProgress).toHaveAttribute("aria-valuenow", "0");
    expect(zeroProgress.querySelector(".tree-progress-fill")).toHaveStyle({ width: "4%" });

    unmount();

    // 3 stars (exact start of Happy Sapling stage -> progressPercent = 0, totalOnTimeCompletions = 3 -> sliver = 8%)
    const spies2 = createSpies();
    const onTimeState = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Maya",
      deviceId: "dev_1",
      updatedByName: "Mom",
      nowEpochMillis: Date.now()
    });
    render(
      <TimerHarness
        initialState={onTimeState}
        initialChild={createChild({ onTimeCompletions: 2, totalCompletions: 2 })}
        spies={spies2}
      />
    );
    fireEvent.click(screen.getByRole("button", { name: "Done Step" }));
    await screen.findByRole("heading", { level: 1, name: /Way to go! You earned a Golden Star!/i });

    const saplingProgress = screen.getByRole("progressbar", {
      name: /Progress toward next tree stage/i
    });
    expect(saplingProgress).toHaveAttribute("aria-valuenow", "0");
    expect(saplingProgress.querySelector(".tree-progress-fill")).toHaveStyle({ width: "8%" });
  });
});

