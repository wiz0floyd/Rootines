import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  ALL_THEME_KEYS,
  ParentGateChallenge,
  RoutineBackupCodec,
  StarAdjustmentCodec,
  StarAdjustmentReason,
  THEME_TOKENS,
  type ChildProfile,
  type CloudVaultSnapshot,
  type Household,
  type ThemeKey
} from "@rootines/domain";
import * as chimeAudioEngine from "../../../audio/chimeAudioEngine";
import { IndexedDbVault, DEFAULT_PARENT_SETTINGS } from "../../../data/indexedDbVault";
import { RoutineStoreProvider, useRoutineStore } from "../../../data/routineStore";
import type { AuthUser, SupabaseAdapter, SyncCheckReport } from "../../../data/supabaseAdapter";
import { ParentGateModal, ParentsCornerScreen } from "../index";

const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function createLocalMockAdapter(overrides: Partial<SupabaseAdapter> = {}): SupabaseAdapter {
  const defaultReport: SyncCheckReport = {
    checkedAtMillis: Date.now(),
    overallStatus: "warn",
    mode: "local",
    steps: [
      {
        id: "config",
        title: "Cloud configuration",
        status: "warn",
        summary: "Running in local-only mode (VITE_SUPABASE_URL / ANON_KEY not set)."
      }
    ]
  };

  return {
    isConfigured: false,
    oauthProviders: ["google", "apple", "facebook"],
    getSession: vi.fn(async () => null),
    signInWithPassword: vi.fn(async () => {
      throw new Error("Not configured");
    }),
    signUpWithPassword: vi.fn(async () => null),
    signInWithMagicLink: vi.fn(async () => {}),
    signInWithOAuth: vi.fn(async () => {}),
    signOut: vi.fn(async () => {}),
    onAuthStateChange: vi.fn(() => () => {}),
    ensureHousehold: vi.fn(async () => {
      throw new Error("Not configured");
    }),
    createHousehold: vi.fn(async () => {
      throw new Error("Not configured");
    }),
    joinHouseholdByCode: vi.fn(async () => {
      throw new Error("Not configured");
    }),
    regenerateJoinCode: vi.fn(async () => "ABC234"),
    leaveHousehold: vi.fn(async () => {}),
    deleteMyAccountData: vi.fn(async () => {}),
    calibrateServerClockOffset: vi.fn(async () => null),
    pullHouseholdSnapshot: vi.fn(async () => ({
      children: [],
      routines: [],
      customIcons: [],
      deleteRegister: [],
      liveSessions: []
    })),
    upsertChild: vi.fn(async (c) => c),
    upsertRoutine: vi.fn(async (r) => r),
    upsertCustomIcon: vi.fn(async (i) => i),
    deleteEntityWithTombstone: vi.fn(async () => {}),
    publishLiveSessionConflictAware: vi.fn(async (s) => ({ applied: true, serverSession: s })),
    clearLiveSession: vi.fn(async () => {}),
    submitOutboxEntry: vi.fn(async () => "counted" as const),
    resolveHeldEntry: vi.fn(async () => {}),
    clearEntityTombstone: vi.fn(async () => {}),
    subscribeHouseholdRealtime: vi.fn(() => () => {}),
    runDiagnostics: vi.fn(async () => defaultReport),
    ...overrides
  };
}

function createCloudMockAdapter(
  user: AuthUser | null,
  household: Household | null,
  overrides: Partial<SupabaseAdapter> = {}
): SupabaseAdapter {
  const sampleHousehold: Household = household ?? {
    id: "hh_test_1",
    ownerId: user?.id ?? "u1",
    name: "Rivera Family",
    joinCode: "H7K9P2",
    proLiveSync: true
  };
  return createLocalMockAdapter({
    isConfigured: true,
    getSession: vi.fn(async () =>
      user
        ? {
            user,
            session: { user: { id: user.id } } as never
          }
        : null
    ),
    signInWithPassword: vi.fn(async (email) => ({
      id: "u_signed_in",
      email,
      displayName: "Pat"
    })),
    signUpWithPassword: vi.fn(async (email, _pw, name) => ({
      id: "u_new",
      email,
      displayName: name || "Pat"
    })),
    ensureHousehold: vi.fn(async () => sampleHousehold),
    createHousehold: vi.fn(async (_u, name) => ({
      ...sampleHousehold,
      id: "hh_created",
      name,
      joinCode: "M4N8Q3"
    })),
    joinHouseholdByCode: vi.fn(async (_u, code) => ({
      ...sampleHousehold,
      id: "hh_joined",
      name: "Joined Family",
      joinCode: code.toUpperCase()
    })),
    regenerateJoinCode: vi.fn(async () => "R9T3W5"),
    runDiagnostics: vi.fn(async () => ({
      checkedAtMillis: Date.now(),
      overallStatus: "pass" as const,
      mode: "cloud",
      steps: [
        {
          id: "config",
          title: "Cloud configuration",
          status: "pass" as const,
          summary: "Supabase connection is configured."
        },
        {
          id: "household",
          title: "Household access",
          status: "pass" as const,
          summary: "Household read probe succeeded."
        }
      ]
    })),
    ...overrides
  });
}

function StoreObserver({
  onReady
}: {
  onReady: (snapshot: ReturnType<typeof useRoutineStore>) => void;
}) {
  const store = useRoutineStore();
  if (store.isReady) {
    onReady(store);
  }
  return null;
}

async function seedVault(vaultInstance: IndexedDbVault, children: ChildProfile[]) {
  const snapshot: CloudVaultSnapshot = {
    householdId: "local_household",
    children,
    routines: [
      {
        id: "routine_morning_1",
        householdId: "local_household",
        createdByUserId: "local_user",
        title: "Morning Routine",
        iconKey: "sun",
        themeKey: "sunrise",
        targetTimeEnabled: true,
        targetHour: 8,
        targetMinute: 0,
        targetDays: [],
        startReminderEnabled: false,
        startReminderMinutesBefore: -1,
        sortOrder: 0,
        oneTime: false,
        assignedChildIds: [],
        onTimeCompletions: 5,
        totalCompletions: 6,
        lastCompletedOnTime: true,
        childOnTimeCounts: {},
        childTotalCounts: {},
        segments: [
          {
            segmentId: "seg_1",
            title: "Brush Teeth",
            iconKey: "brush_teeth",
            durationSeconds: 120,
            colorKey: "mint",
            flexible: false,
            soundCue: "chime",
            flexUnitCount: 1,
            flexUnitSeconds: 0
          }
        ]
      }
    ],
    customIcons: [],
    tombstones: {},
    pendingChildUpserts: new Set(),
    pendingRoutineUpserts: new Set(),
    pendingIconUpserts: new Set(),
    updatedAtMillis: Date.now()
  };
  await vaultInstance.saveVaultSnapshot(snapshot);
  await vaultInstance.saveParentSettings({
    ...DEFAULT_PARENT_SETTINGS,
    selectedChildId: children[0]?.id ?? null
  });
  await vaultInstance.markInitialized();
}

function renderParentsCorner(options?: {
  vaultInstance?: IndexedDbVault;
  adapter?: SupabaseAdapter;
  themeKey?: ThemeKey;
  isDark?: boolean;
  isChristmas?: boolean;
  onSelectTheme?: (key: ThemeKey) => void;
  onToggleDark?: () => void;
  onToggleChristmas?: () => void;
  onBack?: () => void;
  onStoreSnapshot?: (store: ReturnType<typeof useRoutineStore>) => void;
}) {
  const vaultInstance = options?.vaultInstance ?? new IndexedDbVault(`test_parents_${Math.random()}`);
  const adapter = options?.adapter ?? createLocalMockAdapter();
  const onSelectTheme = options?.onSelectTheme ?? vi.fn();
  const onToggleDark = options?.onToggleDark ?? vi.fn();
  const onToggleChristmas = options?.onToggleChristmas ?? vi.fn();
  const onBack = options?.onBack ?? vi.fn();

  const view = render(
    <RoutineStoreProvider adapter={adapter} vaultInstance={vaultInstance}>
      {options?.onStoreSnapshot ? <StoreObserver onReady={options.onStoreSnapshot} /> : null}
      <ParentsCornerScreen
        themeKey={options?.themeKey ?? "daylight"}
        isDark={options?.isDark ?? false}
        isChristmas={options?.isChristmas ?? false}
        onSelectTheme={onSelectTheme}
        onToggleDark={onToggleDark}
        onToggleChristmas={onToggleChristmas}
        onBack={onBack}
      />
    </RoutineStoreProvider>
  );

  return {
    ...view,
    vaultInstance,
    adapter,
    onSelectTheme,
    onToggleDark,
    onToggleChristmas,
    onBack
  };
}

describe("ParentGateModal (AC-P1PC1)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("does not render when closed", () => {
    render(<ParentGateModal isOpen={false} onClose={vi.fn()} onPassed={vi.fn()} />);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("shows gentle alert feedback and generates a fresh challenge on wrong answer, then calls onPassed on right answer", async () => {
    const user = userEvent.setup();
    const generateSpy = vi
      .spyOn(ParentGateChallenge, "generate")
      .mockReturnValueOnce({
        questionText: "What is 6 + 5?",
        correctAnswer: 11,
        options: [9, 10, 11, 13],
        isCorrect: (n) => n === 11
      })
      .mockReturnValueOnce({
        questionText: "What is 8 + 7?",
        correctAnswer: 15,
        options: [12, 14, 15, 17],
        isCorrect: (n) => n === 15
      });

    const onPassed = vi.fn();
    const onClose = vi.fn();

    render(<ParentGateModal isOpen={true} onClose={onClose} onPassed={onPassed} />);

    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(screen.getByText("What is 6 + 5?")).toBeInTheDocument();

    // Tap wrong answer
    await user.click(screen.getByRole("button", { name: "10" }));
    expect(onPassed).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent(/not quite/i);
    expect(generateSpy).toHaveBeenCalledTimes(2);
    expect(screen.getByText("What is 8 + 7?")).toBeInTheDocument();

    // Tap correct answer on fresh question
    await user.click(screen.getByRole("button", { name: "15" }));
    expect(onPassed).toHaveBeenCalledTimes(1);
  });

  it("calls onClose when Cancel is clicked", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(<ParentGateModal isOpen={true} onClose={onClose} onPassed={vi.fn()} />);
    await user.click(screen.getByRole("button", { name: /cancel/i }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("generates a fresh challenge synchronously on open without flashing a stale question", () => {
    const generateSpy = vi.spyOn(ParentGateChallenge, "generate");
    const { rerender } = render(
      <ParentGateModal isOpen={false} onClose={vi.fn()} onPassed={vi.fn()} />
    );
    expect(generateSpy).not.toHaveBeenCalled();

    rerender(<ParentGateModal isOpen={true} onClose={vi.fn()} onPassed={vi.fn()} />);
    expect(generateSpy).toHaveBeenCalledTimes(1);
  });
});

describe("ParentsCornerScreen", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it("adjusts stars accurately (5/6 -> 6/6 -> 7/7 -> 6/7), resets to 0/0, and logs Recent Adjustments (AC-P1PC2)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_stars_${Math.random()}`);
    await seedVault(vaultInstance, [
      {
        id: "child_maya",
        householdId: "local_household",
        name: "Maya",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 5,
        totalCompletions: 6,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    renderParentsCorner({ vaultInstance });

    await screen.findByRole("heading", { level: 1, name: "Parents Corner" });
    expect(await screen.findByText(/5 ★ earned · 6 runs/i)).toBeInTheDocument();

    const saveBtn = screen.getByRole("button", { name: /^save$/i });
    expect(saveBtn).toBeDisabled();

    // 5/6 + (+1 ★) -> 6/6 (excuses missed run without inflating totalCompletions)
    await user.click(screen.getByRole("button", { name: "Add 1 star" }));
    expect(screen.getByText(/6 ★ earned · 6 runs/i)).toBeInTheDocument();
    expect(saveBtn).toBeEnabled();
    await user.click(screen.getByRole("button", { name: /bonus effort/i }));
    await user.click(saveBtn);

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const maya = snap?.children.find((c) => c.id === "child_maya");
      expect(maya?.onTimeCompletions).toBe(6);
      expect(maya?.totalCompletions).toBe(6);
      expect(maya?.progressRevision).toBe(1);
    });

    // Recent Adjustments displays saved entry
    const recentHeading = screen.getByRole("heading", { name: /recent adjustments/i });
    const recentCard = recentHeading.closest("section")!;
    expect(within(recentCard).getByText(/\+1 ★/)).toBeInTheDocument();
    expect(within(recentCard).getByText(/bonus effort/i)).toBeInTheDocument();

    // 6/6 + (+1 ★) -> 7/7
    await user.click(screen.getByRole("button", { name: "Add 1 star" }));
    expect(screen.getByText(/7 ★ earned · 7 runs/i)).toBeInTheDocument();
    await user.click(saveBtn);

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const maya = snap?.children.find((c) => c.id === "child_maya");
      expect(maya?.onTimeCompletions).toBe(7);
      expect(maya?.totalCompletions).toBe(7);
    });

    // 7/7 + (−1 ★) -> 6/7
    await user.click(screen.getByRole("button", { name: "Subtract 1 star" }));
    expect(screen.getByText(/6 ★ earned · 7 runs/i)).toBeInTheDocument();
    await user.click(saveBtn);

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const maya = snap?.children.find((c) => c.id === "child_maya");
      expect(maya?.onTimeCompletions).toBe(6);
      expect(maya?.totalCompletions).toBe(7);
    });

    // Progressive disclosure: exact count & Reset Tree confirmation
    await user.click(
      screen.getByRole("button", { name: /more options: set exact count or reset tree/i })
    );

    const exactInput = screen.getByLabelText(/exact star count/i);
    await user.clear(exactInput);
    await user.type(exactInput, "12");
    await user.click(screen.getByRole("button", { name: /^apply$/i }));
    expect(screen.getByText(/12 ★ earned · 12 runs/i)).toBeInTheDocument();

    // Reset Tree inline confirmation has alertdialog + aria-labelledby (#19)
    await user.click(screen.getByRole("button", { name: /reset tree to 0/i }));
    const resetDialog = screen.getByRole("alertdialog", { name: /reset maya's growing tree/i });
    expect(resetDialog).toHaveAttribute("aria-labelledby");
    await user.click(within(resetDialog).getByRole("button", { name: /confirm reset/i }));

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const maya = snap?.children.find((c) => c.id === "child_maya");
      expect(maya?.onTimeCompletions).toBe(0);
      expect(maya?.totalCompletions).toBe(0);
    });
    expect(within(recentCard).getByText(/fresh tree start/i)).toBeInTheDocument();
  });

  it("enforces min-1 child guard and supports adding, editing, switching, and deleting children (AC-P1PC3)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_children_${Math.random()}`);
    await seedVault(vaultInstance, [
      {
        id: "child_1",
        householdId: "local_household",
        name: "Leo",
        avatarIconKey: "star",
        colorKey: "sky",
        sortOrder: 0,
        onTimeCompletions: 2,
        totalCompletions: 2,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    renderParentsCorner({ vaultInstance });
    await screen.findByText(/keep at least one child profile/i);
    expect(screen.getByRole("button", { name: "Delete Leo" })).toBeDisabled();

    // Add child
    await user.click(screen.getByRole("button", { name: /add child/i }));
    await user.type(screen.getByLabelText(/child name/i), "Nora");
    await user.click(screen.getByRole("button", { name: /add profile/i }));

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      expect(snap?.children).toHaveLength(2);
    });

    // Switch active child via switcher chip
    await user.click(screen.getByRole("button", { name: /Nora.*0 ★/i }));
    expect(screen.getByText(/0 ★ earned · 0 runs/i)).toBeInTheDocument();

    // Edit Nora
    await user.click(screen.getByRole("button", { name: "Edit Nora" }));
    const editInput = screen.getByLabelText(/edit child name/i);
    await user.clear(editInput);
    await user.type(editInput, "Norah");
    await user.click(screen.getByRole("button", { name: /save child/i }));

    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Edit Norah" })).toBeInTheDocument();
    });

    // Delete Norah with confirmation (alertdialog + aria-labelledby, #19)
    await user.click(screen.getByRole("button", { name: "Delete Norah" }));
    const deleteDialog = screen.getByRole("alertdialog", { name: /delete norah's profile/i });
    expect(deleteDialog).toHaveAttribute("aria-labelledby");
    await user.click(within(deleteDialog).getByRole("button", { name: /confirm delete/i }));

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      expect(snap?.children).toHaveLength(1);
    });
    expect(screen.getByRole("button", { name: "Delete Leo" })).toBeDisabled();
  });

  it("toggles Require Parent Gate, Sound Chimes, themes, and reminder defaults (AC-P1PC1, AC-P1PC4)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_settings_${Math.random()}`);
    await seedVault(vaultInstance, [
      {
        id: "child_1",
        householdId: "local_household",
        name: "Sam",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 1,
        totalCompletions: 1,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);
    const onSelectTheme = vi.fn();
    const onToggleDark = vi.fn();
    const onToggleChristmas = vi.fn();
    const onBack = vi.fn();

    renderParentsCorner({
      vaultInstance,
      themeKey: "daylight",
      onSelectTheme,
      onToggleDark,
      onToggleChristmas,
      onBack
    });

    const gateSwitch = await screen.findByRole("switch", { name: /require parent gate/i });
    expect(gateSwitch).toHaveAttribute("aria-checked", "true");
    await user.click(gateSwitch);

    await waitFor(async () => {
      const settings = await vaultInstance.loadParentSettings();
      expect(settings.requireParentGate).toBe(false);
    });

    const chimeSwitch = screen.getByRole("switch", { name: /sound chimes/i });
    await user.click(chimeSwitch);
    await waitFor(async () => {
      const settings = await vaultInstance.loadParentSettings();
      expect(settings.chimesEnabled).toBe(false);
    });

    // Redundant theme switches removed (#19); 4-theme Color Theme picker handles all themes
    expect(screen.queryByRole("switch", { name: /bedtime dark/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("switch", { name: /christmas storybook/i })).not.toBeInTheDocument();

    const themeGroup = screen.getByRole("group", { name: /color theme choices/i });
    for (const key of ALL_THEME_KEYS) {
      await user.click(
        within(themeGroup).getByRole("button", {
          name: new RegExp(`^\\s*✓?\\s*${THEME_TOKENS[key].label}(?:\\s|$)`, "i")
        })
      );
      expect(onSelectTheme).toHaveBeenCalledWith(key);
    }

    await user.click(screen.getByRole("button", { name: /default reminder 30 minutes/i }));
    await waitFor(async () => {
      const settings = await vaultInstance.loadParentSettings();
      expect(settings.defaultReminderLeadMinutes).toBe(30);
    });

    const playCueSpy = vi.spyOn(chimeAudioEngine, "playCue").mockResolvedValue(true);
    await user.click(screen.getByRole("button", { name: /^test chime$/i }));
    expect(playCueSpy).toHaveBeenCalledWith("celebration", {
      isChristmas: false,
      enabled: true
    });

    await user.click(screen.getByRole("button", { name: "Back to Home" }));
    expect(onBack).toHaveBeenCalledTimes(1);
  });

  it("shows Local-First Offline Mode & runs Sync Diagnostics when Supabase is unconfigured (AC-P1SYNC2, AC-P1PC5)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_local_sync_${Math.random()}`);
    await seedVault(vaultInstance, [
      {
        id: "child_1",
        householdId: "local_household",
        name: "Eli",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 0,
        totalCompletions: 0,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    renderParentsCorner({ vaultInstance });

    expect(await screen.findByText(/local-first offline mode/i)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /run sync diagnostics/i }));
    expect(await screen.findByText(/cloud configuration/i)).toBeInTheDocument();
    expect(screen.getAllByText(/warn/i).length).toBeGreaterThanOrEqual(2);
  });

  it("shows auth controls when signed out and household management + account delete when signed in (AC-P1SYNC6, AC-P1PC5)", async () => {
    const user = userEvent.setup();
    const vaultA = new IndexedDbVault(`test_cloud_out_${Math.random()}`);
    await seedVault(vaultA, [
      {
        id: "child_1",
        householdId: "local_household",
        name: "Eli",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 0,
        totalCompletions: 0,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    const adapterOut = createCloudMockAdapter(null, null);
    const { unmount } = renderParentsCorner({ vaultInstance: vaultA, adapter: adapterOut });
    expect(await screen.findByLabelText(/email/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /send magic link/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /continue with google/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /continue with apple/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /continue with facebook/i })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /continue with google/i }));
    expect(adapterOut.signInWithOAuth).toHaveBeenCalledWith("google");
    unmount();

    // Verify subset filtering and calm alert on provider failure (AC-P1SYNC7)
    const adapterSubset = createCloudMockAdapter(null, null, {
      oauthProviders: ["google", "apple"],
      signInWithOAuth: vi.fn(async () => {
        throw new Error(
          "Apple sign-in isn't enabled on this server yet. Try another option or sign in with email."
        );
      })
    });
    const subsetView = renderParentsCorner({ vaultInstance: vaultA, adapter: adapterSubset });
    expect(await screen.findByRole("button", { name: /continue with google/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /continue with apple/i })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /continue with facebook/i })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /continue with apple/i }));
    expect(await screen.findByRole("alert")).toHaveTextContent(
      /apple sign-in isn't enabled on this server yet/i
    );
    subsetView.unmount();

    const vaultB = new IndexedDbVault(`test_cloud_in_${Math.random()}`);
    await seedVault(vaultB, [
      {
        id: "child_1",
        householdId: "hh_test_1",
        name: "Eli",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 1,
        totalCompletions: 1,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);
    const adapterIn = createCloudMockAdapter(
      { id: "u1", email: "parent@example.com", displayName: "Alex" },
      { id: "hh_test_1", ownerId: "u1", name: "Rivera Family", joinCode: "H7K9P2", proLiveSync: true }
    );
    renderParentsCorner({ vaultInstance: vaultB, adapter: adapterIn });

    expect(await screen.findByText("Rivera Family")).toBeInTheDocument();
    expect(screen.getByText("H7K9P2")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /regenerate code/i }));
    await waitFor(() => {
      expect(screen.getByText("R9T3W5")).toBeInTheDocument();
    });

    await user.click(screen.getByRole("button", { name: /delete account & cloud data/i }));
    const deleteAccountDialog = screen.getByRole("alertdialog", {
      name: /permanently delete your account/i
    });
    expect(deleteAccountDialog).toHaveAttribute("aria-labelledby");
    await user.click(
      within(deleteAccountDialog).getByRole("button", { name: /confirm delete account/i })
    );
    await waitFor(() => {
      expect(adapterIn.deleteMyAccountData).toHaveBeenCalledTimes(1);
    });
  });

  it("imports valid Android v3 JSON backup with legacy ID remapping, rejects malformed JSON safely, and exports v3 JSON (AC-P1BK1..4)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_backup_${Math.random()}`);
    await seedVault(vaultInstance, [
      {
        id: "child_existing",
        householdId: "local_household",
        name: "Existing Kid",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 3,
        totalCompletions: 4,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    let latestStore: ReturnType<typeof useRoutineStore> | null = null;
    const { container } = renderParentsCorner({
      vaultInstance,
      onStoreSnapshot: (s) => {
        latestStore = s;
      }
    });

    await screen.findByRole("heading", { name: /backup & restore/i });

    const validV3Json = JSON.stringify({
      app: "Rootines",
      version: 3,
      exportedAtMillis: 1700000000000,
      children: [
        {
          id: "child_legacy",
          name: "Zoe",
          avatarIconKey: "custom:drw_rocket",
          colorKey: "lavender",
          sortOrder: 1,
          onTimeCompletions: 4,
          totalCompletions: 5
        }
      ],
      customIcons: [
        {
          id: "drw_rocket",
          label: "Rocket",
          strokesData: "coral|m|0.100,0.200;0.800,0.900"
        }
      ],
      routines: [
        {
          id: "routine_legacy",
          title: "Space Bedtime",
          iconKey: "custom:drw_rocket",
          themeKey: "twilight",
          assignedChildIds: ["child_legacy"],
          childOnTimeCounts: { child_legacy: 4 },
          childTotalCounts: { child_legacy: 5 },
          onTimeCompletions: 4,
          totalCompletions: 5,
          segments: [
            {
              segmentId: "seg_rocket",
              title: "Blast off",
              iconKey: "sketch_drw_rocket",
              durationSeconds: 180,
              colorKey: "coral",
              flexible: false,
              soundCue: "chime",
              flexUnitCount: 1,
              flexUnitSeconds: 0
            }
          ]
        }
      ]
    });

    const backupFileInput = container.querySelector('input[data-testid="backup-file-input"]') as HTMLInputElement;
    expect(backupFileInput).not.toBeNull();
    expect(backupFileInput.type).toBe("file");

    const goodFile = new File([validV3Json], "android-backup.json", { type: "application/json" });
    fireEvent.change(backupFileInput, { target: { files: [goodFile] } });

    const statusMsg = await screen.findByRole("status");
    expect(statusMsg).toHaveTextContent(/1 child/i);
    expect(statusMsg).toHaveTextContent(/1 routine/i);
    expect(statusMsg).toHaveTextContent(/1 icon/i);

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const zoe = snap?.children.find((c) => c.name === "Zoe");
      const routine = snap?.routines.find((r) => r.title === "Space Bedtime");
      const rocket = snap?.customIcons.find((i) => i.label === "Rocket");
      expect(zoe).toBeDefined();
      expect(routine).toBeDefined();
      expect(rocket).toBeDefined();
      expect(zoe!.id).toMatch(UUID_PATTERN);
      expect(routine!.id).toMatch(UUID_PATTERN);
      expect(rocket!.id).toMatch(UUID_PATTERN);
      expect(zoe!.avatarIconKey).toBe(`sketch_${rocket!.id}`);
      expect(routine!.iconKey).toBe(`sketch_${rocket!.id}`);
      expect(routine!.segments[0]?.iconKey).toBe(`sketch_${rocket!.id}`);
      expect(routine!.assignedChildIds).toEqual([zoe!.id]);
      expect(routine!.childOnTimeCounts[zoe!.id]).toBe(4);
      expect(routine!.childTotalCounts[zoe!.id]).toBe(5);
    });

    // Reject malformed JSON without wiping existing data
    const badFile = new File(["{ not valid json"], "broken.json", { type: "application/json" });
    fireEvent.change(backupFileInput, { target: { files: [badFile] } });

    const alertMsg = await screen.findByRole("alert");
    expect(alertMsg).toHaveTextContent(/valid json/i);

    const afterBad = await vaultInstance.loadVaultSnapshot();
    expect(afterBad?.children.some((c) => c.name === "Existing Kid")).toBe(true);
    expect(afterBad?.children.some((c) => c.name === "Zoe")).toBe(true);
    expect(afterBad?.routines.some((r) => r.title === "Space Bedtime")).toBe(true);

    // Export backup triggers download cleanly and matches v3 format
    const exportSpy = vi.spyOn(RoutineBackupCodec, "encode");
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});

    await user.click(screen.getByRole("button", { name: /export backup/i }));
    expect(exportSpy).toHaveBeenCalledTimes(1);
    expect(clickSpy).toHaveBeenCalledTimes(1);

    const exported = JSON.parse(latestStore!.exportBackupJson());
    expect(exported.version).toBe(3);
    expect(exported.app).toBe("Rootines");
  });

  it("supports picking a custom vector drawing avatar via IconPickerModal and reordering children with equal sortOrder (AC-P1PC3)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_avatars_${Math.random()}`);
    await vaultInstance.markInitialized();
    await vaultInstance.saveVaultSnapshot({
      householdId: "local_household",
      children: [
        {
          id: "c_1",
          householdId: "local_household",
          name: "Alpha",
          avatarIconKey: "star",
          colorKey: "sky",
          sortOrder: 0,
          onTimeCompletions: 1,
          totalCompletions: 1,
          progressRevision: 0,
          starAdjustmentHistory: []
        },
        {
          id: "c_2",
          householdId: "local_household",
          name: "Beta",
          avatarIconKey: "sun",
          colorKey: "mint",
          sortOrder: 0,
          onTimeCompletions: 2,
          totalCompletions: 2,
          progressRevision: 0,
          starAdjustmentHistory: []
        }
      ],
      routines: [],
      customIcons: [
        {
          id: "drw_rocket_avatar",
          householdId: "local_household",
          createdByUserId: "local_user",
          label: "Rocket",
          iconType: "vector",
          strokesData: "coral|m|0.100,0.800;0.500,0.100;0.900,0.800"
        }
      ],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });

    renderParentsCorner({ vaultInstance });
    await screen.findByRole("button", { name: "Move Beta up" });

    // Reorder when both start at sortOrder: 0
    await user.click(screen.getByRole("button", { name: "Move Beta up" }));
    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      expect(snap?.children.map((c) => c.id)).toEqual(["c_2", "c_1"]);
      expect(snap?.children.map((c) => c.sortOrder)).toEqual([0, 1]);
    });

    // Pick custom vector icon in Edit Child form
    await user.click(screen.getByRole("button", { name: "Edit Alpha" }));
    await user.click(screen.getByRole("button", { name: /choose avatar icon/i }));
    const picker = await screen.findByTestId("icon-picker-modal");
    await user.click(within(picker).getByRole("tab", { name: /my icons/i }));
    await user.click(within(picker).getByRole("button", { name: /rocket/i }));
    await user.click(screen.getByRole("button", { name: /save child/i }));

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const alpha = snap?.children.find((c) => c.id === "c_1");
      expect(alpha?.avatarIconKey).toBe("sketch_drw_rocket_avatar");
    });

    // Pick custom vector icon in Add Child form
    await user.click(screen.getByRole("button", { name: /add child/i }));
    await user.type(screen.getByLabelText(/child name/i), "Nova");
    await user.click(screen.getByRole("button", { name: /choose avatar icon/i }));
    const picker2 = await screen.findByTestId("icon-picker-modal");
    await user.click(within(picker2).getByRole("tab", { name: /my icons/i }));
    await user.click(within(picker2).getByRole("button", { name: /rocket/i }));
    await user.click(screen.getByRole("button", { name: /add profile/i }));

    await waitFor(async () => {
      const snap = await vaultInstance.loadVaultSnapshot();
      const nova = snap?.children.find((c) => c.name === "Nova");
      expect(nova?.avatarIconKey).toBe("sketch_drw_rocket_avatar");
    });
  });

  it("requires explicit confirmation warning before leaving a household (especially sole-member deletion)", async () => {
    const user = userEvent.setup();
    const userObj: AuthUser = { id: "u_owner", email: "owner@example.com", displayName: "Owner" };
    const leaveHousehold = vi.fn(async () => {});
    const adapter = createCloudMockAdapter(userObj, null, { leaveHousehold });
    const vaultInstance = new IndexedDbVault("parents_leave_confirm_test");
    await vaultInstance.markInitialized();
    await vaultInstance.saveVaultSnapshot({
      householdId: "hh_test_1",
      children: [
        {
          id: "child_1",
          householdId: "hh_test_1",
          name: "Maya",
          avatarIconKey: "star",
          colorKey: "mint",
          sortOrder: 0,
          onTimeCompletions: 1,
          totalCompletions: 1,
          progressRevision: 0,
          starAdjustmentHistory: []
        }
      ],
      routines: [],
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });

    renderParentsCorner({ adapter, vaultInstance });
    const leaveBtn = await screen.findByRole("button", { name: /^leave household$/i });
    await user.click(leaveBtn);

    // Must NOT immediately call leaveHousehold without confirmation
    expect(leaveHousehold).not.toHaveBeenCalled();
    const alertDialog = await screen.findByRole("alertdialog");
    expect(alertDialog).toHaveTextContent(/delete|permanently/i);

    // Cancel keeps household intact
    await user.click(within(alertDialog).getByRole("button", { name: /cancel/i }));
    expect(leaveHousehold).not.toHaveBeenCalled();

    // Confirm executes leave
    await user.click(screen.getByRole("button", { name: /^leave household$/i }));
    const alertDialog2 = await screen.findByRole("alertdialog");
    await user.click(within(alertDialog2).getByRole("button", { name: /confirm leave|leave household/i }));
    await waitFor(() => expect(leaveHousehold).toHaveBeenCalledWith("hh_test_1"));
  });

  it("AC-RL7: warns before leaving with unsent changes, and leaves only when told to lose them", async () => {
    const user = userEvent.setup();
    const leaveHousehold = vi.fn(async () => {});
    const adapter = createCloudMockAdapter(
      { id: "u_owner", email: "owner@example.com", displayName: "Owner" },
      null,
      {
        leaveHousehold,
        upsertRoutine: vi.fn(async () => {
          throw new Error("Failed to fetch");
        })
      }
    );
    renderParentsCorner({ adapter, vaultInstance: new IndexedDbVault("parents_unsent_leave_test") });
    const confirmLeave = async () => {
      await user.click(await screen.findByRole("button", { name: /^leave household$/i }));
      await user.click(await screen.findByRole("button", { name: /confirm leave/i }));
      return screen.findByRole("alertdialog", { name: "Unsent changes" });
    };

    let warning = await confirmLeave();
    expect(warning).toHaveTextContent("2 changes haven’t been sent");
    expect(warning).toHaveTextContent("If you leave now, they will be lost for good.");
    expect(leaveHousehold).not.toHaveBeenCalled();
    await user.click(within(warning).getByRole("button", { name: "Stay and try again" }));
    expect(screen.queryByRole("alertdialog", { name: "Unsent changes" })).toBeNull();
    expect(leaveHousehold).not.toHaveBeenCalled();

    warning = await confirmLeave();
    await user.click(within(warning).getByRole("button", { name: "Leave and lose them" }));
    await waitFor(() => expect(leaveHousehold).toHaveBeenCalledWith("hh_test_1"));
  });

  it("shows the app version, so each phone can be checked after an update", async () => {
    renderParentsCorner({ adapter: createLocalMockAdapter() });
    expect(await screen.findByText(/^Rootines version \S+ \(\S+\)$/)).toBeInTheDocument();
  });

  it("collapses Recent Adjustments to latest 3 items with Show all / Show fewer, removes redundant quick avatar grids, hides file inputs from AT, and shows tree progress sliver (#19, #21)", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault(`test_declutter_${Math.random()}`);
    const historyEntries = [5, 4, 3, 2, 1].map((stars, index) =>
      StarAdjustmentCodec.encode({
        timestampEpochMillis: 1_700_000_000_000 + (5 - index) * 60_000,
        deltaStars: 1,
        resultingStars: stars,
        reasonKey: StarAdjustmentReason.BONUS_EFFORT,
        actorName: "Parent"
      })
    );

    await seedVault(vaultInstance, [
      {
        id: "child_zero",
        householdId: "local_household",
        name: "Zero",
        avatarIconKey: "star",
        colorKey: "mint",
        sortOrder: 0,
        onTimeCompletions: 0,
        totalCompletions: 0,
        progressRevision: 0,
        starAdjustmentHistory: historyEntries
      },
      {
        id: "child_stage",
        householdId: "local_household",
        name: "Sprout",
        avatarIconKey: "sun",
        colorKey: "sky",
        sortOrder: 1,
        onTimeCompletions: 3,
        totalCompletions: 3,
        progressRevision: 0,
        starAdjustmentHistory: []
      }
    ]);

    const { container } = renderParentsCorner({ vaultInstance });
    await screen.findByRole("heading", { level: 1, name: "Parents Corner" });

    // Recent Adjustments collapses to 3 items by default with Show all (5) / Show fewer toggle (#19)
    const historySection = screen.getByRole("heading", { name: /recent adjustments/i }).closest("section")!;
    expect(within(historySection).getAllByRole("listitem")).toHaveLength(3);
    const toggleBtn = within(historySection).getByRole("button", { name: "Show all (5)" });
    expect(toggleBtn).toHaveAttribute("aria-expanded", "false");

    await user.click(toggleBtn);
    expect(within(historySection).getAllByRole("listitem")).toHaveLength(5);
    const fewerBtn = within(historySection).getByRole("button", { name: "Show fewer" });
    expect(fewerBtn).toHaveAttribute("aria-expanded", "true");

    await user.click(fewerBtn);
    expect(within(historySection).getAllByRole("listitem")).toHaveLength(3);

    // Tree progress bar shows 4% sliver at 0 stars and 8% sliver at stage boundary (>0 stars, 0% progress) (#21)
    const zeroProgress = screen.getByRole("progressbar", { name: /progress to next tree stage for zero/i });
    const zeroFill = zeroProgress.querySelector(".tree-progress-fill") as HTMLElement;
    expect(zeroFill.style.width).toBe("4%");

    await user.click(screen.getByRole("button", { name: /Sprout.*3 ★/i }));
    const sproutProgress = screen.getByRole("progressbar", { name: /progress to next tree stage for sprout/i });
    const sproutFill = sproutProgress.querySelector(".tree-progress-fill") as HTMLElement;
    expect(sproutFill.style.width).toBe("8%");

    // Redundant 10-icon quick avatar grids are removed in Add Child and Edit Child forms (#19)
    await user.click(screen.getByRole("button", { name: /\+ add child/i }));
    expect(screen.getByRole("button", { name: /choose avatar icon/i })).toBeInTheDocument();
    expect(screen.queryByRole("group", { name: /new child avatar/i })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Edit Zero" }));
    expect(screen.getByRole("button", { name: /choose avatar icon/i })).toBeInTheDocument();
    expect(screen.queryByRole("group", { name: /avatar for zero/i })).not.toBeInTheDocument();

    // Hidden file inputs have aria-hidden="true" and tabIndex={-1} (#21)
    const backupInput = container.querySelector('input[data-testid="backup-file-input"]') as HTMLInputElement;
    const iconsInput = container.querySelector('input[data-testid="icons-file-input"]') as HTMLInputElement;
    expect(backupInput).toHaveAttribute("aria-hidden", "true");
    expect(backupInput).toHaveAttribute("tabindex", "-1");
    expect(iconsInput).toHaveAttribute("aria-hidden", "true");
    expect(iconsInput).toHaveAttribute("tabindex", "-1");
  });

  it("AC-DR10: toggles Show Move Up / Down Buttons accessibility flag (default false) and persists in ParentSettings", async () => {
    const user = userEvent.setup();
    const vaultInstance = new IndexedDbVault("parents_reorder_flag_test");
    await vaultInstance.markInitialized();

    renderParentsCorner({ vaultInstance });

    const toggle = await screen.findByRole("switch", {
      name: /Show Move Up \/ Down Buttons/i
    });
    expect(toggle).toHaveAttribute("aria-checked", "false");

    await user.click(toggle);
    expect(toggle).toHaveAttribute("aria-checked", "true");

    await waitFor(async () => {
      const settings = await vaultInstance.loadParentSettings();
      expect(settings.showReorderButtons).toBe(true);
    });
  });
});

