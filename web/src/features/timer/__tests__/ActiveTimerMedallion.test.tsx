import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { DefaultRoutines, createDefaultChild, type CustomSketchIcon } from "@rootines/domain";
import type { RoutineStoreContextValue } from "../../../data/routineStore";
import { startRoutineRun } from "../../../timer/timerEngine";
import { ActiveTimerScreen } from "../ActiveTimerScreen";

const customIconsMock: CustomSketchIcon[] = [
  {
    id: "plate_1",
    householdId: "hh_local",
    createdByUserId: "local_parent",
    label: "Set table",
    iconType: "vector",
    strokesData: "coral|m|0.200,0.500;0.800,0.500"
  }
];

vi.mock("../../../data/routineStore", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../../../data/routineStore")>();
  return {
    ...actual,
    useRoutineStore: () =>
      ({
        children: [createDefaultChild("hh_local")],
        customIcons: customIconsMock,
        liveSessions: {},
        parentSettings: {
          requireParentGate: true,
          chimesEnabled: false,
          defaultReminderLeadMinutes: 10,
          selectedChildId: "child_primary",
          showReorderButtons: false
        },
        deviceId: "dev_1",
        authUser: null,
        serverClockOffsetMillis: 0,
        serverClockCalibrated: false,
        recordRoutineCompletion: vi.fn(),
        adjustChildStars: vi.fn(),
        updateRoutine: vi.fn(),
        deleteRoutine: vi.fn(),
        updateParentSettings: vi.fn(),
        publishLiveSession: vi.fn().mockResolvedValue({ ok: true }),
        clearLiveSession: vi.fn().mockResolvedValue(undefined)
      }) as unknown as RoutineStoreContextValue
  };
});

describe("ActiveTimerScreen — Hero Medallion Icon Sizing (AC-TIM-MED1)", () => {
  it("renders custom drawing icons frameless and full-size inside timer-hero-medallion--custom", () => {
    const routine = DefaultRoutines.morningPreschool("hh_local", "local_parent");
    routine.segments[0]!.iconKey = "sketch_plate_1";

    const timerState = startRoutineRun({
      routine,
      childId: "child_primary",
      childName: "David",
      deviceId: "dev_1",
      updatedByName: "Parent",
      nowEpochMillis: Date.now()
    });

    const { container } = render(
      <ActiveTimerScreen
        timerState={timerState}
        isChristmas={false}
        onStateChange={vi.fn()}
        onExitToHome={vi.fn()}
      />
    );

    const medallion = container.querySelector(".timer-hero-medallion");
    expect(medallion).toHaveClass("timer-hero-medallion--custom");
    const svg = medallion?.querySelector("svg");
    expect(svg).not.toBeNull();
    expect(Number(svg?.getAttribute("width"))).toBeGreaterThanOrEqual(120);
    expect(screen.getByRole("heading", { name: routine.segments[0]!.title })).toBeInTheDocument();
  });

  it("renders built-in icons prominently (>= 96px) inside timer-hero-medallion", () => {
    const routine = DefaultRoutines.morningPreschool("hh_local", "local_parent");
    routine.segments[0]!.iconKey = "potty";

    const timerState = startRoutineRun({
      routine,
      childId: "child_primary",
      childName: "David",
      deviceId: "dev_1",
      updatedByName: "Parent",
      nowEpochMillis: Date.now()
    });

    const { container } = render(
      <ActiveTimerScreen
        timerState={timerState}
        isChristmas={false}
        onStateChange={vi.fn()}
        onExitToHome={vi.fn()}
      />
    );

    const medallion = container.querySelector(".timer-hero-medallion");
    expect(medallion).not.toHaveClass("timer-hero-medallion--custom");
    const iconEl = medallion?.querySelector(".icon-preview") as HTMLElement | null;
    expect(iconEl).not.toBeNull();
    expect(Number.parseInt(iconEl?.style.width ?? "0", 10)).toBeGreaterThanOrEqual(96);
  });
});
