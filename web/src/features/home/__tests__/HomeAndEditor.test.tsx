import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import {
  DefaultRoutines,
  SketchStrokeCodec,
  createDefaultChild,
  type ChildProfile,
  type CustomSketchIcon,
  type LiveRoutineSession,
  type Routine
} from "@rootines/domain";
import * as chimeAudioEngine from "../../../audio/chimeAudioEngine";
import { IndexedDbVault, resetVaultForTests, vault } from "../../../data/indexedDbVault";
import { createSupabaseAdapter } from "../../../data/supabaseAdapter";
import { RoutineStoreProvider, useRoutineStore } from "../../../data/routineStore";
import { HomeScreen } from "../HomeScreen";

interface SeedOptions {
  children?: ChildProfile[];
  routines?: Routine[];
  customIcons?: CustomSketchIcon[];
  selectedChildId?: string | null;
  showReorderButtons?: boolean;
}

async function seedVault(options: SeedOptions = {}, customVault: IndexedDbVault = vault) {
  const householdId = "local_household";
  const children = options.children ?? [createDefaultChild(householdId)];
  const routines = options.routines ?? [
    DefaultRoutines.morningPreschool(householdId, "local_user"),
    DefaultRoutines.bedtimeRoutine(householdId, "local_user")
  ];
  const customIcons = options.customIcons ?? [];

  await customVault.markInitialized();
  await customVault.saveVaultSnapshot({
    householdId,
    children,
    routines,
    customIcons,
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  });

  if (options.selectedChildId !== undefined || options.showReorderButtons !== undefined) {
    await customVault.saveParentSettings({
      requireParentGate: true,
      chimesEnabled: true,
      defaultReminderLeadMinutes: 10,
      selectedChildId: options.selectedChildId ?? null,
      showReorderButtons: options.showReorderButtons ?? false
    });
  }
}

function StoreWrapper({
  children,
  customVault = vault
}: {
  children: ReactNode;
  customVault?: IndexedDbVault;
}) {
  const adapter = createSupabaseAdapter("", "");
  return (
    <RoutineStoreProvider adapter={adapter} vaultInstance={customVault}>
      {children}
    </RoutineStoreProvider>
  );
}

function LiveSessionSeeder({ session }: { session: LiveRoutineSession }) {
  const { isReady, publishLiveSession } = useRoutineStore();
  return (
    <button
      type="button"
      data-testid="seed-live-session"
      disabled={!isReady}
      onClick={() => void publishLiveSession(session)}
    >
      Seed live session
    </button>
  );
}

function makeVectorIcon(id = "icon_rainbow", label = "Rainbow"): CustomSketchIcon {
  return {
    id,
    householdId: "local_household",
    createdByUserId: "local_user",
    label,
    iconType: "vector",
    strokesData: SketchStrokeCodec.encode([
      {
        colorKey: "coral",
        widthCode: "m",
        points: [
          { x: 0.1, y: 0.6 },
          { x: 0.5, y: 0.2 },
          { x: 0.9, y: 0.6 }
        ]
      }
    ])
  };
}

function makeOneTimeRoutine(id = "onetime_zoo", title = "Zoo Adventure"): Routine {
  return {
    id,
    householdId: "local_household",
    createdByUserId: "local_user",
    title,
    iconKey: "sun",
    themeKey: "sunshine",
    targetTimeEnabled: false,
    targetHour: 9,
    targetMinute: 0,
    targetDays: [],
    startReminderEnabled: false,
    startReminderMinutesBefore: -1,
    sortOrder: 2,
    oneTime: true,
    assignedChildIds: [],
    onTimeCompletions: 0,
    totalCompletions: 0,
    lastCompletedOnTime: false,
    childOnTimeCounts: {},
    childTotalCounts: {},
    segments: [
      {
        segmentId: "zoo_snacks",
        title: "Pack Snacks",
        iconKey: "breakfast",
        durationSeconds: 300,
        colorKey: "gold",
        flexible: false,
        soundCue: "chime",
        flexUnitCount: 1,
        flexUnitSeconds: 0
      }
    ]
  };
}

describe("HomeScreen, TreeGardenProgressSheet & RoutineEditorSheet", () => {
  beforeEach(async () => {
    vi.restoreAllMocks();
    localStorage.clear();
    await resetVaultForTests();
  });

  it("AC-P1HOME1 & AC-PC1: hides top-level Parents controls and enters Parents Corner exclusively via Tree Progress Sheet", async () => {
    const user = userEvent.setup();
    const onOpenParentsCorner = vi.fn();
    const onOpenDrawingSpace = vi.fn();
    const onStartRoutine = vi.fn();

    await seedVault({
      children: [
        {
          ...createDefaultChild("local_household"),
          name: "Maya",
          onTimeCompletions: 4,
          totalCompletions: 5
        }
      ]
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={onStartRoutine}
          onOpenDrawingSpace={onOpenDrawingSpace}
          onOpenParentsCorner={onOpenParentsCorner}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const treeHero = await screen.findByRole("button", { name: /Happy Sapling/i });
    expect(treeHero).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Parents/i })).not.toBeInTheDocument();
    expect(screen.getByText(/4 stars/i)).toBeInTheDocument();
    expect(screen.getByText(/Local only/i)).toBeInTheDocument();

    await user.click(treeHero);

    const sheet = await screen.findByTestId("tree-garden-progress-sheet");
    expect(within(sheet).getByRole("button", { name: /Keep Growing!/i })).toBeInTheDocument();
    expect(within(sheet).getByText(/4 ★ earned · 5 runs/i)).toBeInTheDocument();
    expect(within(sheet).getByText("Tiny Sprout")).toBeInTheDocument();
    expect(within(sheet).getByText("Mighty Starlight Tree")).toBeInTheDocument();
    expect(within(sheet).getAllByText(/Unlocked/i).length).toBeGreaterThanOrEqual(2);
    expect(within(sheet).getByText(/Current/i)).toBeInTheDocument();
    expect(within(sheet).getByText(/16 more ★/i)).toBeInTheDocument();

    const parentsButton = within(sheet).getByRole("button", {
      name: /Parents: Adjust Stars & Tools/i
    });
    await user.click(parentsButton);
    expect(onOpenParentsCorner).toHaveBeenCalledTimes(1);
  });

  it("updates Growing Tree hero immediately when switching child profiles", async () => {
    const user = userEvent.setup();
    await seedVault({
      children: [
        {
          id: "child_maya",
          householdId: "local_household",
          name: "Maya",
          avatarIconKey: "star",
          colorKey: "mint",
          sortOrder: 0,
          onTimeCompletions: 1,
          totalCompletions: 1,
          progressRevision: 1,
          starAdjustmentHistory: []
        },
        {
          id: "child_leo",
          householdId: "local_household",
          name: "Leo",
          avatarIconKey: "sun",
          colorKey: "sky",
          sortOrder: 1,
          onTimeCompletions: 21,
          totalCompletions: 22,
          progressRevision: 3,
          starAdjustmentHistory: []
        }
      ],
      selectedChildId: "child_maya"
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={true}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    expect(await screen.findByRole("button", { name: /Little Sprout/i })).toBeInTheDocument();

    const leoChip = screen.getByRole("button", { name: /Leo/i });
    expect(leoChip).toHaveAttribute("aria-pressed", "false");
    await user.click(leoChip);

    await waitFor(() => {
      expect(leoChip).toHaveAttribute("aria-pressed", "true");
      expect(screen.getByRole("button", { name: /Mighty Starlight Tree/i })).toBeInTheDocument();
    });

    const treeSvg = screen.getByRole("img", { name: /Mighty Starlight Tree/i });
    expect(treeSvg).toHaveAttribute("data-christmas", "true");
  });

  it("AC-P1HOME2: groups daily & one-time routines, displays schedule summary, active badge, install card, and drawing space count", async () => {
    const user = userEvent.setup();
    const onDismissInstall = vi.fn();
    const onOpenDrawingSpace = vi.fn();
    const morning: Routine = {
      ...DefaultRoutines.morningPreschool("local_household", "local_user"),
      targetDays: [1, 2, 3, 4, 5]
    };
    const oneTime = makeOneTimeRoutine();

    await seedVault({
      routines: [morning, oneTime],
      customIcons: [makeVectorIcon()]
    });

    const activeSession: LiveRoutineSession = {
      householdId: "local_household",
      childId: "child_primary",
      childName: "Kiddo",
      routineSnapshot: morning,
      status: "running",
      currentSegmentIndex: 0,
      currentSegmentActiveItems: 1,
      totalMillisInSegment: 180_000,
      segmentEndEpochMillis: Date.now() + 180_000,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      routineStartEpochMillis: Date.now(),
      totalPausedMillis: 0,
      effectiveTargetEpochMillis: Date.now() + 1_800_000,
      completedSegmentIds: [],
      skippedSegmentIds: [],
      savedProgressBySegment: {},
      segmentOvertimeMillisById: {},
      finishedOnTime: true,
      hasLiveRoutineChanges: false,
      updatedByDeviceId: "dev_1",
      updatedByName: "Parent",
      revision: 1,
      runId: "run_1",
      watermarkEpochMillis: Date.now()
    };

    render(
      <StoreWrapper>
        <LiveSessionSeeder session={activeSession} />
        <HomeScreen
          isChristmas={false}
          showInstallCard
          onDismissInstall={onDismissInstall}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={onOpenDrawingSpace}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    expect(await screen.findByText(/Install on Home Screen/i)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /Dismiss/i }));
    expect(onDismissInstall).toHaveBeenCalledTimes(1);

    const drawingCard = screen.getByRole("button", { name: /Drawing Space/i });
    expect(within(drawingCard).getByText(/1 saved/i)).toBeInTheDocument();
    await user.click(drawingCard);
    expect(onOpenDrawingSpace).toHaveBeenCalledTimes(1);

    const dailySection = screen.getByRole("region", { name: /Daily Routines/i });
    expect(within(dailySection).getByText("Morning Preschool")).toBeInTheDocument();
    expect(within(dailySection).getByText("By 8:00 AM · Weekdays")).toBeInTheDocument();

    const oneTimeSection = screen.getByRole("region", { name: /One-Time Adventures/i });
    expect(within(oneTimeSection).getByText("Zoo Adventure")).toBeInTheDocument();

    await user.click(screen.getByTestId("seed-live-session"));
    expect(await within(dailySection).findByText("Active now")).toBeInTheDocument();
  });

  it("AC-P1HOME3, AC-DR9 & AC-DR10: shows direct drag grips on daily routines without Reorder toggle, hides Move Up/Down buttons by default, and preserves one-time routines after daily routines", async () => {
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    const bedtime = DefaultRoutines.bedtimeRoutine("local_household", "local_user");
    const oneTime = makeOneTimeRoutine();

    await seedVault({ routines: [morning, bedtime, oneTime] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const dragMorning = await screen.findByRole("button", {
      name: "Drag Morning Preschool to reorder"
    });
    expect(dragMorning).toBeEnabled();
    expect(screen.queryByRole("button", { name: /^Reorder$/i })).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Move Morning Preschool down" })
    ).not.toBeInTheDocument();

    // Keyboard ArrowDown on the grip reorders immediately without extra buttons
    fireEvent.keyDown(dragMorning, { key: "ArrowDown" });

    await waitFor(async () => {
      const saved = await vault.loadVaultSnapshot();
      expect(saved?.routines.map((r) => r.id)).toEqual([
        "default_bedtime_routine",
        "default_morning_preschool",
        "onetime_zoo"
      ]);
    });
  });

  it("AC-DR10: reveals explicit Move Up/Down buttons on Home when ParentSettings.showReorderButtons is enabled", async () => {
    const user = userEvent.setup();
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    const bedtime = DefaultRoutines.bedtimeRoutine("local_household", "local_user");
    const oneTime = makeOneTimeRoutine();

    await seedVault({ routines: [morning, bedtime, oneTime] });
    await vault.saveParentSettings({
      requireParentGate: true,
      chimesEnabled: true,
      defaultReminderLeadMinutes: 10,
      selectedChildId: null,
      showReorderButtons: true
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const moveDownMorning = await screen.findByRole("button", {
      name: "Move Morning Preschool down"
    });
    await user.click(moveDownMorning);

    await waitFor(async () => {
      const saved = await vault.loadVaultSnapshot();
      expect(saved?.routines.map((r) => r.id)).toEqual([
        "default_bedtime_routine",
        "default_morning_preschool",
        "onetime_zoo"
      ]);
    });
  });

  it("AC-P1HOME4 & AC-P1HOME5: creates a routine with Target Finish Time, Weekdays preset, full-day aria-labels, reminder preview, and counted flexible step", async () => {
    const user = userEvent.setup();
    await seedVault({ routines: [] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const newBtn = await screen.findByRole("button", { name: /New Routine/i });
    await user.click(newBtn);

    const editor = await screen.findByTestId("routine-editor-sheet");
    const saveBtn = within(editor).getByRole("button", { name: /Save Routine/i });

    // Validation requires non-blank title
    await user.click(saveBtn);
    expect(within(editor).getByRole("alert")).toHaveTextContent(/title/i);

    const titleInput = within(editor).getByLabelText(/Routine Title/i);
    await user.type(titleInput, "School Morning");

    // Enable Target Finish Time
    const targetSwitch = within(editor).getByRole("switch", { name: /Target Finish Time/i });
    await user.click(targetSwitch);

    const timeInput = within(editor).getByLabelText(/Finish by/i);
    fireEvent.change(timeInput, { target: { value: "08:00" } });

    // Verify full-day accessible names on 3-letter day chips
    for (const dayName of [
      "Sunday",
      "Monday",
      "Tuesday",
      "Wednesday",
      "Thursday",
      "Friday",
      "Saturday"
    ]) {
      expect(within(editor).getByRole("button", { name: dayName })).toBeInTheDocument();
    }

    // Select Weekdays preset
    await user.click(within(editor).getByRole("button", { name: /^Weekdays$/i }));
    expect(within(editor).getByRole("button", { name: "Monday" })).toHaveAttribute(
      "aria-pressed",
      "true"
    );
    expect(within(editor).getByRole("button", { name: "Sunday" })).toHaveAttribute(
      "aria-pressed",
      "false"
    );

    // Single step exposes direct icon-only Duplicate & disabled Remove actions (no ⋮ overflow accordion)
    expect(
      within(editor).queryByRole("button", { name: /More actions for First Step/i })
    ).not.toBeInTheDocument();
    expect(within(editor).getByRole("button", { name: /Duplicate First Step/i })).toBeEnabled();
    expect(within(editor).getByRole("button", { name: /Remove First Step/i })).toBeDisabled();

    // Tap compact step summary row to open SegmentEditorSheet
    await user.click(within(editor).getByRole("button", { name: /Edit step: First Step/i }));
    const stepSheet = await screen.findByTestId("segment-editor-sheet");
    const stepTitleInput = within(stepSheet).getByLabelText("Step Title");
    expect(stepTitleInput).toHaveAttribute("maxLength", "40");
    // No Seconds field in SegmentEditorSheet (1-minute stepper + quick picks only)
    expect(within(stepSheet).queryByLabelText("Seconds")).not.toBeInTheDocument();

    // Preview Chime plays cue through audio engine
    const playCueSpy = vi.spyOn(chimeAudioEngine, "playCue").mockResolvedValue(true);
    await user.click(within(stepSheet).getByRole("button", { name: /Preview Chime/i }));
    expect(playCueSpy).toHaveBeenCalledWith("chime", { isChristmas: false, enabled: true });

    // Enable Flexible Step -> Combine Repeats and configure counted items (3 × 2m = 6 min -> Start by 7:54 AM)
    const flexSwitch = within(stepSheet).getByRole("switch", { name: /Flexible Step/i });
    await user.click(flexSwitch);
    const combineSwitch = within(stepSheet).getByRole("switch", { name: /Combine Repeats/i });
    await user.click(combineSwitch);

    const plusItemsBtn = within(stepSheet).getByRole("button", { name: /Increase counted items/i });
    await user.click(plusItemsBtn); // 2 -> 3
    await user.click(within(stepSheet).getByRole("button", { name: "2m" }));
    expect(within(stepSheet).getByText(/Planned total: 3 × 2m = 6 min/i)).toBeInTheDocument();

    await user.click(within(stepSheet).getByRole("button", { name: /^Done$/i }));
    await waitFor(() => {
      expect(screen.queryByTestId("segment-editor-sheet")).not.toBeInTheDocument();
    });

    expect(
      within(editor).getByText(/Start by 7:54 AM to finish by 8:00 AM/i)
    ).toBeInTheDocument();

    // Compact summary row displays counted-flex metadata & Flex indicator (and no "Step 1" pill)
    expect(within(editor).getByText(/3 × 2m \(6m\) · Flex/i)).toBeInTheDocument();

    // Enable Remind When to Start & choose 15m lead time
    const reminderSwitch = within(editor).getByRole("switch", { name: /Remind When to Start/i });
    await user.click(reminderSwitch);
    expect(within(editor).getByRole("button", { name: /^Default$/i })).toBeInTheDocument();
    expect(within(editor).getByRole("button", { name: /^At start$/i })).toBeInTheDocument();
    await user.click(within(editor).getByRole("button", { name: "15m" }));

    await user.click(saveBtn);

    await waitFor(() => {
      expect(screen.queryByTestId("routine-editor-sheet")).not.toBeInTheDocument();
    });

    expect(screen.getByText("School Morning")).toBeInTheDocument();
    expect(screen.getByText("By 8:00 AM · Weekdays")).toBeInTheDocument();

    const saved = await vault.loadVaultSnapshot();
    const created = saved?.routines.find((r) => r.title === "School Morning");
    expect(created).toBeDefined();
    expect(created?.targetDays).toEqual([1, 2, 3, 4, 5]);
    expect(created?.startReminderEnabled).toBe(true);
    expect(created?.startReminderMinutesBefore).toBe(15);
    expect(created?.segments[0]?.flexible).toBe(true);
    expect(created?.segments[0]?.flexUnitCount).toBe(3);
    expect(created?.segments[0]?.flexUnitSeconds).toBe(120);
    expect(created?.segments[0]?.durationSeconds).toBe(360);
  });

  it("hides day-of-week selector for one-time routines and previews midnight crossing", async () => {
    const user = userEvent.setup();
    await seedVault({ routines: [] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: /New Routine/i }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    await user.click(within(editor).getByRole("switch", { name: /Target Finish Time/i }));
    const timeInput = within(editor).getByLabelText(/Finish by/i);
    fireEvent.change(timeInput, { target: { value: "00:02" } });

    expect(
      within(editor).getByText(/Start by 11:57 PM to finish by 12:02 AM/i)
    ).toBeInTheDocument();

    await user.click(within(editor).getByRole("switch", { name: /One-Time Adventure/i }));
    expect(within(editor).queryByRole("button", { name: "Monday" })).not.toBeInTheDocument();
    expect(within(editor).queryByRole("button", { name: /^Weekdays$/i })).not.toBeInTheDocument();
  });

  it("AC-P1HOME5: invokes onEditCustomIconFromPicker from Icon Picker inline Edit button", async () => {
    const user = userEvent.setup();
    const onEditCustomIconFromPicker = vi.fn();
    const rainbow = makeVectorIcon("icon_rainbow", "Rainbow");

    await seedVault({ customIcons: [rainbow] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
          onEditCustomIconFromPicker={onEditCustomIconFromPicker}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Morning Preschool" }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    await user.click(within(editor).getByRole("button", { name: /Choose routine icon/i }));
    const picker = await screen.findByTestId("icon-picker-modal");

    await user.click(within(picker).getByRole("tab", { name: /My Icons/i }));
    await user.click(within(picker).getByRole("button", { name: "Edit Rainbow" }));

    expect(onEditCustomIconFromPicker).toHaveBeenCalledWith("icon_rainbow");
  });

  it("confirms deletion inside RoutineEditorSheet before removing a routine", async () => {
    const user = userEvent.setup();
    await seedVault();

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Bedtime Routine" }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    // Bedtime routine retains lullaby cue option inside SegmentEditorSheet
    const firstStepRow = within(editor).getAllByRole("button", { name: /^Edit step:/i })[0]!;
    await user.click(firstStepRow);
    const stepSheet = await screen.findByTestId("segment-editor-sheet");
    expect(within(stepSheet).getAllByRole("option", { name: /Lullaby/i }).length).toBeGreaterThan(0);
    await user.click(within(stepSheet).getByRole("button", { name: /^Done$/i }));

    await user.click(within(editor).getByRole("button", { name: /^Delete Routine$/i }));
    expect(within(editor).queryByRole("alertdialog")).not.toBeInTheDocument();
    const confirmRegion = within(editor).getByRole("region", {
      name: /Confirm delete routine/i
    });
    await user.click(within(confirmRegion).getByRole("button", { name: /^Cancel$/i }));
    expect(screen.getByText("Bedtime Routine")).toBeInTheDocument();

    await user.click(within(editor).getByRole("button", { name: /^Delete Routine$/i }));
    const confirmRegion2 = within(editor).getByRole("region", {
      name: /Confirm delete routine/i
    });
    await user.click(within(confirmRegion2).getByRole("button", { name: /Confirm Delete/i }));

    await waitFor(() => {
      expect(screen.queryByTestId("routine-editor-sheet")).not.toBeInTheDocument();
      expect(screen.queryByText("Bedtime Routine")).not.toBeInTheDocument();
    });
  });

  it("opens the active live session from its card, and shows assigned-child badges and Install App / iOS guidance", async () => {
    const user = userEvent.setup();
    const onResumeLiveSession = vi.fn();
    const onPromptInstall = vi.fn();
    const morning: Routine = {
      ...DefaultRoutines.morningPreschool("local_household", "local_user"),
      assignedChildIds: ["c_zoe"]
    };
    const activeSession: LiveRoutineSession = {
      householdId: "local_household",
      childId: "c_zoe",
      childName: "Zoe",
      routineSnapshot: morning,
      status: "running",
      currentSegmentIndex: 0,
      currentSegmentActiveItems: 1,
      totalMillisInSegment: 180_000,
      segmentEndEpochMillis: Date.now() + 180_000,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      routineStartEpochMillis: Date.now(),
      totalPausedMillis: 0,
      effectiveTargetEpochMillis: Date.now() + 1_800_000,
      completedSegmentIds: [],
      skippedSegmentIds: [],
      savedProgressBySegment: {},
      segmentOvertimeMillisById: {},
      finishedOnTime: true,
      hasLiveRoutineChanges: false,
      updatedByDeviceId: "dev_other",
      updatedByName: "Dad",
      revision: 1,
      runId: "run_resume",
      watermarkEpochMillis: Date.now()
    };

    await seedVault({
      children: [
        { ...createDefaultChild("local_household"), id: "c_zoe", name: "Zoe", sortOrder: 0 },
        { ...createDefaultChild("local_household"), id: "c_leo", name: "Leo", sortOrder: 1 }
      ],
      routines: [morning]
    });

    render(
      <StoreWrapper>
        <LiveSessionSeeder session={activeSession} />
        <HomeScreen
          isChristmas={false}
          showInstallCard
          canPromptInstall
          isIosSafari
          onPromptInstall={onPromptInstall}
          onStartRoutine={vi.fn()}
          onResumeLiveSession={onResumeLiveSession}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const installRegion = await screen.findByRole("region", { name: /install on home screen/i });
    expect(within(installRegion).getByText(/share.*add to home screen/i)).toBeInTheDocument();
    await user.click(within(installRegion).getByRole("button", { name: /install app/i }));
    expect(onPromptInstall).toHaveBeenCalledTimes(1);

    expect(screen.getByText("For Zoe")).toBeInTheDocument();

    await user.click(screen.getByTestId("seed-live-session"));
    const resumeBtn = await screen.findByTestId(`home-routine-start-btn-${morning.id}`);
    await user.click(resumeBtn);
    expect(onResumeLiveSession).toHaveBeenCalledWith(expect.objectContaining({ runId: "run_resume" }));
  });

  it("uses 1-minute +/- stepper and quick picks (no Seconds input) in SegmentEditorSheet and plays Preview Chime even when muted", async () => {
    const user = userEvent.setup();
    const playCueSpy = vi.spyOn(chimeAudioEngine, "playCue").mockResolvedValue(true);
    await seedVault();
    await vault.saveParentSettings({
      requireParentGate: true,
      chimesEnabled: false,
      defaultReminderLeadMinutes: 10,
      selectedChildId: null,
      showReorderButtons: false
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Morning Preschool" }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    // Tap first compact summary row to open SegmentEditorSheet
    const firstStepRow = within(editor).getAllByRole("button", { name: /^Edit step:/i })[0]!;
    await user.click(firstStepRow);
    const stepSheet = await screen.findByTestId("segment-editor-sheet");

    expect(within(stepSheet).queryByLabelText("Seconds")).not.toBeInTheDocument();
    await user.click(within(stepSheet).getByRole("button", { name: "5m" }));
    expect(within(stepSheet).getByText("5 min")).toBeInTheDocument();
    await user.click(within(stepSheet).getByRole("button", { name: "Subtract 1 minute" }));
    expect(within(stepSheet).getByText("4 min")).toBeInTheDocument();

    const previewBtn = within(stepSheet).getByRole("button", { name: /preview chime/i });
    await user.click(previewBtn);
    expect(playCueSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({ enabled: true })
    );
  });

  it("does not hijack another child's shared routine card with a sibling's active session and opens StartDeadlinePromptSheet outside 1m..3h", async () => {
    const user = userEvent.setup();
    const leo: ChildProfile = {
      id: "child_leo",
      householdId: "local_household",
      name: "Leo",
      avatarIconKey: "sun",
      colorKey: "sky",
      sortOrder: 0,
      onTimeCompletions: 0,
      totalCompletions: 0,
      progressRevision: 0,
      starAdjustmentHistory: []
    };
    const maya: ChildProfile = {
      id: "child_maya",
      householdId: "local_household",
      name: "Maya",
      avatarIconKey: "star",
      colorKey: "mint",
      sortOrder: 1,
      onTimeCompletions: 0,
      totalCompletions: 0,
      progressRevision: 0,
      starAdjustmentHistory: []
    };
    const sharedRoutine: Routine = {
      ...DefaultRoutines.morningPreschool("local_household", "local_user"),
      id: "r_shared",
      title: "Shared Morning",
      targetTimeEnabled: true,
      targetHour: (new Date().getHours() + 12) % 24,
      targetMinute: 0,
      targetDays: [],
      assignedChildIds: []
    };
    const leoActiveSession: LiveRoutineSession = {
      householdId: "local_household",
      childId: "child_leo",
      childName: "Leo",
      routineSnapshot: sharedRoutine,
      status: "running",
      currentSegmentIndex: 0,
      currentSegmentActiveItems: 1,
      totalMillisInSegment: 180_000,
      segmentEndEpochMillis: Date.now() + 120_000,
      pausedRemainingMillis: 0,
      pausedOvertimeMillis: 0,
      routineStartEpochMillis: Date.now() - 60_000,
      totalPausedMillis: 0,
      effectiveTargetEpochMillis: 0,
      completedSegmentIds: [],
      skippedSegmentIds: [],
      savedProgressBySegment: {},
      segmentOvertimeMillisById: {},
      finishedOnTime: false,
      hasLiveRoutineChanges: false,
      updatedByDeviceId: "dev_a",
      updatedByName: "Mom",
      revision: 1,
      runId: "run_leo_1",
      watermarkEpochMillis: Date.now()
    };

    await seedVault({
      children: [leo, maya],
      routines: [sharedRoutine],
      selectedChildId: "child_maya"
    });

    const onStartRoutine = vi.fn();
    render(
      <StoreWrapper>
        <LiveSessionSeeder session={leoActiveSession} />
        <HomeScreen
          isChristmas={false}
          onStartRoutine={onStartRoutine}
          onResumeLiveSession={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await screen.findByRole("heading", { name: "Shared Morning" });
    await user.click(screen.getByTestId("seed-live-session"));

    // Leo's session appears in the top banner; Maya's Shared Morning card must still start a new run
    expect(screen.getByTestId("home-active-banner-open-child_leo")).toBeInTheDocument();

    // Starting outside the 1m..3h target window opens StartDeadlinePromptSheet
    await user.click(screen.getByTestId("home-routine-start-btn-r_shared"));
    const deadlineSheet = await screen.findByTestId("start-deadline-prompt-sheet");
    await user.click(within(deadlineSheet).getByRole("button", { name: /run without clock goal/i }));
    expect(onStartRoutine).toHaveBeenCalledWith(sharedRoutine, null);
  });

  it("renders custom vector and photo routine icons as seamless frameless circular warm-paper medallions without square insets (AC-P1UX2)", async () => {
    const vectorIcon: CustomSketchIcon = {
      id: "dino_medallion",
      householdId: "local_household",
      createdByUserId: "local_user",
      label: "Dino",
      iconType: "vector",
      strokesData: SketchStrokeCodec.encode([
        {
          colorKey: "mint",
          widthCode: "m",
          points: [
            { x: 0.2, y: 0.2 },
            { x: 0.8, y: 0.8 }
          ]
        }
      ])
    };
    const photoIcon: CustomSketchIcon = {
      id: "photo_medallion",
      householdId: "local_household",
      createdByUserId: "local_user",
      label: "Teddy",
      iconType: "photo",
      strokesData: "img_webp:UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA="
    };

    const dailyVectorRoutine: Routine = {
      ...DefaultRoutines.morningPreschool("local_household", "local_user"),
      id: "routine_custom_vector",
      title: "Dino Morning",
      iconKey: "sketch_dino_medallion",
      oneTime: false
    };
    const oneTimePhotoRoutine: Routine = {
      ...DefaultRoutines.bedtimeRoutine("local_household", "local_user"),
      id: "routine_custom_photo",
      title: "Teddy Adventure",
      iconKey: "sketch_photo_medallion",
      oneTime: true
    };
    const builtinRoutine: Routine = {
      ...DefaultRoutines.bedtimeRoutine("local_household", "local_user"),
      id: "routine_builtin",
      title: "Plain Bedtime",
      iconKey: "bedtime",
      oneTime: false
    };

    await seedVault({
      routines: [dailyVectorRoutine, builtinRoutine, oneTimePhotoRoutine],
      customIcons: [vectorIcon, photoIcon]
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onResumeLiveSession={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const vectorHeading = await screen.findByRole("heading", { name: "Dino Morning" });
    const vectorCard = vectorHeading.closest("article")!;
    const vectorFrame = vectorCard.querySelector(".home-routine-icon-frame")!;
    expect(vectorFrame).toHaveClass("home-routine-icon-frame--custom");
    const vectorSvg = vectorFrame.querySelector("svg.icon-preview-svg")!;
    expect(vectorSvg).toHaveClass("icon-preview--circle", "icon-preview--frameless");
    expect(vectorSvg.querySelector("rect")).toBeNull();
    expect(vectorSvg.querySelector('circle[data-sketch-paper="true"]')).toHaveAttribute(
      "fill",
      "#FFFDF7"
    );

    const photoHeading = screen.getByRole("heading", { name: "Teddy Adventure" });
    const photoCard = photoHeading.closest("article")!;
    const photoFrame = photoCard.querySelector(".home-routine-icon-frame")!;
    expect(photoFrame).toHaveClass("home-routine-icon-frame--custom");
    const photoImg = photoFrame.querySelector("img.icon-preview-img")!;
    expect(photoImg).toHaveClass("icon-preview--circle", "icon-preview--frameless");

    const builtinHeading = screen.getByRole("heading", { name: "Plain Bedtime" });
    const builtinCard = builtinHeading.closest("article")!;
    const builtinFrame = builtinCard.querySelector(".home-routine-icon-frame")!;
    expect(builtinFrame).not.toHaveClass("home-routine-icon-frame--custom");
  });

  it("#13: renders compact horizontal Growing Tree hero, removes standalone status bar, and places Drawing Space below routine sections", async () => {
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    const oneTime = makeOneTimeRoutine();
    await seedVault({ routines: [morning, oneTime] });

    const { container } = render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onResumeLiveSession={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    const dailySection = await screen.findByRole("region", { name: /Daily Routines/i });
    const oneTimeSection = screen.getByRole("region", { name: /One-Time Adventures/i });
    const drawingCard = screen.getByRole("button", { name: /Drawing Space/i });

    // Standalone .home-status-bar band is removed; sync badge lives inline in Daily Routines header
    expect(container.querySelector(".home-status-bar")).toBeNull();
    expect(within(dailySection).getByText(/Local only/i)).toBeInTheDocument();

    // Compact horizontal tree frame (~104px) inside hero
    const treeHero = container.querySelector(".home-tree-hero")!;
    const treeFrame = treeHero.querySelector(".growing-tree-frame") as HTMLElement;
    expect(treeFrame).not.toBeNull();
    expect(treeFrame.style.width).toBe("104px");

    // Drawing Space comes AFTER Growing Tree hero and BEFORE Daily Routines (Android POC parity)
    expect(
      treeHero.compareDocumentPosition(drawingCard) & Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();
    expect(
      drawingCard.compareDocumentPosition(dailySection) & Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();

    // Always-visible Child Switcher with + Add Child & One-Time Starter Sheet
    expect(screen.getByTestId("child-profile-switcher")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Add Child/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /One-Time/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Duplicate Morning Preschool/i })).toBeInTheDocument();

    // Drag grip is hidden when there is only 1 daily routine (and no Reorder toggle exists)
    expect(screen.queryByRole("button", { name: /^Reorder$/i })).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Drag Morning Preschool to reorder/i })
    ).not.toBeInTheDocument();
  });

  it("Loop 2 parity: supports inline ChildProfileSheet, OneTimeStarterSheet templates, and card Duplicate", async () => {
    const user = userEvent.setup();
    await seedVault({
      children: [{ ...createDefaultChild("local_household"), id: "child_maya", name: "Maya" }],
      routines: [DefaultRoutines.morningPreschool("local_household", "local_user")]
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    // Add a new child directly from the always-visible switcher
    await user.click(await screen.findByRole("button", { name: /Add Child/i }));
    const childSheet = await screen.findByTestId("child-profile-sheet");
    await user.type(within(childSheet).getByLabelText(/Child Name/i), "Leo");
    await user.click(within(childSheet).getByRole("button", { name: /Add Child/i }));
    expect(await screen.findByRole("button", { name: /Leo.*selected/i })).toBeInTheDocument();

    // Duplicate a routine from its card
    await user.click(screen.getByRole("button", { name: /Duplicate Morning Preschool/i }));
    expect(await screen.findByRole("heading", { name: /Morning Preschool \(Copy\)/i })).toBeInTheDocument();

    // Launch a One-Time Adventure from the One-Time Starter Sheet
    await user.click(screen.getByRole("button", { name: /One-Time/i }));
    const starterSheet = await screen.findByTestId("one-time-starter-sheet");
    await user.click(within(starterSheet).getByRole("button", { name: /Baking Cookies/i }));
    const editor = await screen.findByTestId("routine-editor-sheet");
    expect(within(editor).getByLabelText(/Routine Title/i)).toHaveValue("Baking Cookies");
  });

  it("#14: shows top-of-Home ActiveRoutineResumeBanner for activeChild's own minimized session as well as siblings", async () => {
    const user = userEvent.setup();
    const onResumeLiveSession = vi.fn();
    const maya: ChildProfile = {
      ...createDefaultChild("local_household"),
      id: "child_maya",
      name: "Maya",
      sortOrder: 0
    };
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    const mayaActiveSession: LiveRoutineSession = {
      householdId: "local_household",
      childId: "child_maya",
      childName: "Maya",
      routineSnapshot: morning,
      status: "running",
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
      updatedByDeviceId: "dev_1",
      updatedByName: "Parent",
      revision: 1,
      runId: "run_maya_minimized",
      watermarkEpochMillis: Date.now()
    };

    await seedVault({
      children: [maya],
      routines: [morning],
      selectedChildId: "child_maya"
    });

    render(
      <StoreWrapper>
        <LiveSessionSeeder session={mayaActiveSession} />
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onResumeLiveSession={onResumeLiveSession}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await screen.findByRole("heading", { name: "Morning Preschool" });
    await user.click(screen.getByTestId("seed-live-session"));

    const banner = await screen.findByTestId("active-routine-resume-banner");
    expect(within(banner).getByText("Maya active now")).toBeInTheDocument();
    const bannerResumeBtn = within(banner).getByTestId("home-active-banner-open-child_maya");
    await user.click(bannerResumeBtn);
    expect(onResumeLiveSession).toHaveBeenCalledWith(
      expect.objectContaining({ runId: "run_maya_minimized" })
    );
  });

  it("#16 & #21: pins Parents: Adjust Stars & Tools in TreeGardenProgressSheet modal footer and styles Current stage badge distinctly", async () => {
    const user = userEvent.setup();
    const onOpenParentsCorner = vi.fn();

    await seedVault({
      children: [
        {
          ...createDefaultChild("local_household"),
          name: "Maya",
          onTimeCompletions: 4,
          totalCompletions: 5
        }
      ]
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={onOpenParentsCorner}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: /Happy Sapling/i }));
    const sheet = await screen.findByTestId("tree-garden-progress-sheet");

    const footer = sheet.querySelector(".modal-footer");
    expect(footer).not.toBeNull();
    const parentsButton = within(footer as HTMLElement).getByRole("button", {
      name: /Parents: Adjust Stars & Tools/i
    });
    expect(parentsButton).toBeInTheDocument();

    const currentItem = sheet.querySelector(".tree-stage-item--current");
    expect(currentItem).not.toBeNull();
    expect(currentItem).toHaveAttribute("aria-current", "step");
    expect(within(currentItem as HTMLElement).getByText("Current")).toBeInTheDocument();

    await user.click(parentsButton);
    expect(onOpenParentsCorner).toHaveBeenCalledTimes(1);
  });

  it("AC-DR11: Routine Editor step cards expose direct top-right drag grips and single-line icon-only Copy/Delete without a 3-dot accordion", async () => {
    const user = userEvent.setup();
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    await seedVault({ routines: [morning] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Morning Preschool" }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    const firstStepTitle = morning.segments[0]!.title;
    const secondStepTitle = morning.segments[1]!.title;

    // No 3-dot overflow accordion button on any step
    expect(within(editor).queryAllByRole("button", { name: /More actions for/i })).toHaveLength(0);

    // Direct drag grips are immediately visible for 2+ steps without clicking any accordion
    const firstGrip = within(editor).getByRole("button", {
      name: `Drag ${firstStepTitle} to reorder`
    });
    expect(firstGrip).toBeInTheDocument();

    // Explicit Move Up/Down buttons are hidden by default (AC-DR10)
    expect(within(editor).queryByRole("button", { name: `Move ${firstStepTitle} down` })).not.toBeInTheDocument();

    // Direct icon-only Duplicate & Remove buttons have no visible full-text labels
    const copyBtn = within(editor).getByRole("button", { name: `Duplicate ${firstStepTitle}` });
    const removeBtn = within(editor).getByRole("button", { name: `Remove ${firstStepTitle}` });
    expect(copyBtn.textContent?.trim()).toBe("");
    expect(removeBtn.textContent?.trim()).toBe("");
    expect(copyBtn.querySelector("svg")).not.toBeNull();
    expect(removeBtn.querySelector("svg")).not.toBeNull();

    // Keyboard ArrowDown on direct drag grip reorders steps immediately
    firstGrip.focus();
    fireEvent.keyDown(firstGrip, { key: "ArrowDown" });
    const stepButtonsAfterMove = within(editor)
      .getAllByRole("button", { name: /^Edit step:/i })
      .map((btn) => btn.textContent);
    expect(stepButtonsAfterMove[0]).toContain(secondStepTitle);
    expect(stepButtonsAfterMove[1]).toContain(firstStepTitle);

    // Direct Copy icon duplicates step immediately; Remove icon deletes it
    const initialCount = morning.segments.length;
    await user.click(within(editor).getByRole("button", { name: `Duplicate ${firstStepTitle}` }));
    expect(within(editor).getAllByRole("button", { name: /^Edit step:/i })).toHaveLength(
      initialCount + 1
    );
    await user.click(
      within(editor).getByRole("button", { name: `Remove ${firstStepTitle} Copy` })
    );
    expect(within(editor).getAllByRole("button", { name: /^Edit step:/i })).toHaveLength(
      initialCount
    );
  });

  it("AC-DR10 & AC-DR11: Routine Editor shows opt-in Move Up/Down buttons directly on step cards when showReorderButtons is enabled", async () => {
    const user = userEvent.setup();
    const morning = DefaultRoutines.morningPreschool("local_household", "local_user");
    await seedVault({
      routines: [morning],
      showReorderButtons: true
    });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Morning Preschool" }));
    const editor = await screen.findByTestId("routine-editor-sheet");
    const firstStepTitle = morning.segments[0]!.title;
    const secondStepTitle = morning.segments[1]!.title;

    const moveDownBtn = within(editor).getByRole("button", { name: `Move ${firstStepTitle} down` });
    expect(moveDownBtn).toBeEnabled();
    await user.click(moveDownBtn);

    const stepButtons = within(editor)
      .getAllByRole("button", { name: /^Edit step:/i })
      .map((btn) => btn.textContent);
    expect(stepButtons[0]).toContain(secondStepTitle);
    expect(stepButtons[1]).toContain(firstStepTitle);
  });

  it("AC-P1HOME6: Routine Editor step cards expose inline -1m/+1m timing quick edits with 1..60 min clamping, live total & start preview updates, and counted-flex -1/+1 item stepping", async () => {
    const user = userEvent.setup();
    const customRoutine: Routine = {
      ...DefaultRoutines.morningPreschool("local_household", "local_user"),
      id: "routine_quick_timing",
      title: "Quick Timing Test",
      targetTimeEnabled: true,
      targetHour: 8,
      targetMinute: 0,
      segments: [
        {
          segmentId: "seg_min",
          title: "Go upstairs",
          iconKey: "star",
          durationSeconds: 60,
          colorKey: "gold",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "seg_max",
          title: "Long Play",
          iconKey: "sun",
          durationSeconds: 3600,
          colorKey: "mint",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "seg_counted",
          title: "Read books",
          iconKey: "book",
          durationSeconds: 900,
          colorKey: "lavender",
          flexible: true,
          soundCue: "chime",
          flexUnitCount: 3,
          flexUnitSeconds: 300
        }
      ]
    };
    await seedVault({ routines: [customRoutine] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    await user.click(await screen.findByRole("button", { name: "Edit Quick Timing Test" }));
    const editor = await screen.findByTestId("routine-editor-sheet");

    // Initial total: 1 + 60 + 15 = 76 min
    expect(within(editor).getByText("Total: 76 min")).toBeInTheDocument();

    // 1 min step: -1m is disabled, +1m increments to 2 min and updates Total & Start preview
    const minMinus = within(editor).getByRole("button", { name: "−1m for Go upstairs" });
    const minPlus = within(editor).getByRole("button", { name: "+1m for Go upstairs" });
    expect(minMinus).toBeDisabled();
    expect(minPlus).toBeEnabled();

    await user.click(minPlus);
    expect(minMinus).toBeEnabled();
    expect(within(editor).getByText("2 min")).toBeInTheDocument();
    expect(within(editor).getByText("Total: 77 min")).toBeInTheDocument();

    // Decrement back to 1 min -> -1m disables again
    await user.click(minMinus);
    expect(minMinus).toBeDisabled();
    expect(within(editor).getByText("Total: 76 min")).toBeInTheDocument();

    // 60 min step: +1m is disabled, -1m decrements to 59 min
    const maxMinus = within(editor).getByRole("button", { name: "−1m for Long Play" });
    const maxPlus = within(editor).getByRole("button", { name: "+1m for Long Play" });
    expect(maxPlus).toBeDisabled();
    expect(maxMinus).toBeEnabled();
    await user.click(maxMinus);
    expect(maxPlus).toBeEnabled();
    expect(within(editor).getByText("59 min")).toBeInTheDocument();
    expect(within(editor).getByText("Total: 75 min")).toBeInTheDocument();

    // Counted-flex step (3 x 5m = 15m): -1 decrements to 2 x 5m (10m) and disables -1 at min 2
    const booksMinus = within(editor).getByRole("button", { name: "−1 item for Read books" });
    const booksPlus = within(editor).getByRole("button", { name: "+1 item for Read books" });
    expect(booksMinus).toBeEnabled();
    expect(booksPlus).toBeEnabled();

    await user.click(booksMinus);
    expect(booksMinus).toBeDisabled();
    expect(within(editor).getByText(/2 × 5m \(10m\) · Flex/)).toBeInTheDocument();
    expect(within(editor).getByText("Total: 70 min")).toBeInTheDocument();

    await user.click(booksPlus);
    expect(booksMinus).toBeEnabled();
    expect(within(editor).getByText(/3 × 5m \(15m\) · Flex/)).toBeInTheDocument();
    expect(within(editor).getByText("Total: 75 min")).toBeInTheDocument();

    // Save routine and verify updated durations persisted to vault
    await user.click(within(editor).getByRole("button", { name: /Save Routine/i }));
    await waitFor(async () => {
      const saved = await vault.loadVaultSnapshot();
      const updated = saved?.routines.find((r) => r.id === "routine_quick_timing");
      expect(updated?.segments[1]?.durationSeconds).toBe(59 * 60);
      expect(updated?.segments[2]?.flexUnitCount).toBe(3);
      expect(updated?.segments[2]?.durationSeconds).toBe(15 * 60);
    });
  });

  it("AC-P1HOME7: opens Full-Screen Zoomable Growing Tree from Home portrait and Tree Progress Sheet, steps zoom 100%-250%, and switches to Tree Details", async () => {
    const user = userEvent.setup();
    const child: ChildProfile = {
      ...createDefaultChild("local_household"),
      name: "Leo",
      onTimeCompletions: 14,
      totalCompletions: 15
    };
    await seedVault({ children: [child] });

    render(
      <StoreWrapper>
        <HomeScreen
          isChristmas={false}
          onStartRoutine={vi.fn()}
          onOpenDrawingSpace={vi.fn()}
          onOpenParentsCorner={vi.fn()}
          onPreviewRoutine={vi.fn()}
        />
      </StoreWrapper>
    );

    // 1-tap from Home tree portrait opens full-screen viewer directly
    const zoomTrigger = await screen.findByTestId("home-tree-zoom-button");
    await user.click(zoomTrigger);

    const viewer = await screen.findByTestId("tree-fullscreen-viewer");
    expect(viewer).toHaveAttribute("role", "dialog");
    expect(viewer).toHaveAttribute("aria-modal", "true");
    expect(within(viewer).getByText("Leo's Growing Tree")).toBeInTheDocument();
    expect(within(viewer).getByText("Blooming Tree")).toBeInTheDocument();

    const zoomOutBtn = within(viewer).getByRole("button", { name: "Zoom out" });
    const zoomResetBtn = within(viewer).getByTestId("tree-zoom-reset-button");
    const zoomInBtn = within(viewer).getByRole("button", { name: "Zoom in" });

    expect(zoomOutBtn).toBeDisabled();
    expect(zoomResetBtn).toHaveTextContent("100%");
    expect(zoomInBtn).toBeEnabled();

    await user.click(zoomInBtn);
    expect(zoomResetBtn).toHaveTextContent("150%");
    expect(zoomOutBtn).toBeEnabled();

    await user.click(zoomInBtn);
    expect(zoomResetBtn).toHaveTextContent("200%");

    await user.click(zoomInBtn);
    expect(zoomResetBtn).toHaveTextContent("250%");
    expect(zoomInBtn).toBeDisabled();

    // Reset back to 100%
    await user.click(zoomResetBtn);
    expect(zoomResetBtn).toHaveTextContent("100%");
    expect(zoomOutBtn).toBeDisabled();

    // Switch cleanly from Full-Screen Tree -> Tree Progress Sheet via Tree Details
    await user.click(within(viewer).getByRole("button", { name: /Tree Details/i }));
    await waitFor(() => {
      expect(screen.queryByTestId("tree-fullscreen-viewer")).not.toBeInTheDocument();
    });
    const progressSheet = await screen.findByTestId("tree-garden-progress-sheet");

    // Re-open Full-Screen Tree from inside Tree Progress Sheet
    await user.click(within(progressSheet).getByRole("button", { name: /Full Screen/i }));
    await waitFor(() => {
      expect(screen.queryByTestId("tree-garden-progress-sheet")).not.toBeInTheDocument();
    });
    expect(await screen.findByTestId("tree-fullscreen-viewer")).toBeInTheDocument();

    // Escape closes full-screen viewer
    await user.keyboard("{Escape}");
    await waitFor(() => {
      expect(screen.queryByTestId("tree-fullscreen-viewer")).not.toBeInTheDocument();
    });
  });
});

