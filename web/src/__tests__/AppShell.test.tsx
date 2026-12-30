import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { resetVaultForTests } from "../data/indexedDbVault";
import { App } from "../App";

async function passParentGate(user: ReturnType<typeof userEvent.setup>) {
  const gateDialog = await screen.findByTestId("parent-gate-modal");
  const questionText =
    within(gateDialog).getByTestId("parent-gate-question").textContent?.trim() ?? "";
  const match = /^What is (\d+) \+ (\d+)\?$/.exec(questionText);
  if (!match) {
    throw new Error(`Unexpected Parent Gate question: "${questionText}"`);
  }
  const answer = Number(match[1]) + Number(match[2]);
  await user.click(within(gateDialog).getByRole("button", { name: String(answer) }));
}

async function openParentsCornerFromHome(user: ReturnType<typeof userEvent.setup>) {
  const treeHero = await screen.findByRole("button", { name: /tiny sprout/i });
  await user.click(treeHero);

  const progressSheet = await screen.findByTestId("tree-garden-progress-sheet");
  await user.click(
    within(progressSheet).getByRole("button", { name: /parents: adjust stars & tools/i })
  );

  await passParentGate(user);
  return screen.findByRole("heading", { level: 1, name: /parents corner/i });
}

describe("AC-P1S4: Accessible Phase 1 Multi-View PWA Shell & 4-Theme Switching", () => {
  beforeEach(async () => {
    window.localStorage.clear();
    document.documentElement.removeAttribute("data-theme");
    await resetVaultForTests();
  });

  it("renders semantic landmarks, skip link, single h1, and Growing Tree stage summary after vault hydration", async () => {
    render(<App />);

    expect(screen.getByRole("link", { name: /skip to main content/i })).toBeInTheDocument();
    const banner = screen.getByRole("banner");
    expect(banner).toBeInTheDocument();
    expect(screen.getByRole("main")).toBeInTheDocument();

    // No redundant theme status-pill beside the Bedtime Dark toggle (#15/#21)
    expect(banner.querySelector(".status-pill")).toBeNull();

    const h1Headings = screen.getAllByRole("heading", { level: 1 });
    expect(h1Headings).toHaveLength(1);
    expect(h1Headings[0]).toHaveAccessibleName(/rootines/i);

    expect(await screen.findByText(/tiny sprout/i)).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: /morning preschool/i })).toBeInTheDocument();
  });

  it("renders Android-parity Top App Bar with mint brand badge and 4 circular SketchIconButtons on Home, and hides app-header on sub-views (#15, #21)", async () => {
    const user = userEvent.setup();
    render(<App />);

    await screen.findByText(/tiny sprout/i);
    const banner = screen.getByRole("banner");
    expect(banner.querySelector(".app-brand-badge")).not.toBeNull();

    const christmasToggle = within(banner).getByRole("button", { name: /christmas mode/i });
    const darkToggle = within(banner).getByRole("button", { name: /bedtime dark mode/i });
    const notifBtn = within(banner).getByRole("button", { name: /notification settings/i });
    const syncBtn = within(banner).getByRole("button", { name: /sync and backup/i });

    expect(christmasToggle).toHaveAttribute("aria-pressed", "false");
    expect(darkToggle).toHaveAttribute("aria-pressed", "false");
    expect(document.documentElement.dataset.theme).toBe("daylight");

    await user.click(darkToggle);
    expect(document.documentElement.dataset.theme).toBe("bedtime-dark");
    expect(darkToggle).toHaveAttribute("aria-pressed", "true");
    expect(darkToggle).toHaveAccessibleName(/bedtime dark mode/i);

    await user.click(christmasToggle);
    expect(document.documentElement.dataset.theme).toBe("christmas-dark");
    expect(christmasToggle).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByTestId("sketchbook-snowfall")).toBeInTheDocument();

    await user.click(christmasToggle);
    await user.click(darkToggle);
    expect(document.documentElement.dataset.theme).toBe("daylight");
    expect(darkToggle).toHaveAttribute("aria-pressed", "false");

    // Notification settings & Sync/Backup quick sheets open from header
    await user.click(notifBtn);
    const notifSheet = await screen.findByTestId("quick-notification-settings-sheet");
    await user.click(within(notifSheet).getByRole("button", { name: /^done$/i }));

    await user.click(syncBtn);
    const syncSheet = await screen.findByTestId("quick-sync-backup-sheet");
    await user.click(within(syncSheet).getByRole("button", { name: /^done$/i }));

    // Drawing Space hides .app-header (uses its own top bar)
    await user.click(screen.getByRole("button", { name: /drawing space/i }));
    await screen.findByRole("heading", { level: 1, name: /drawing space/i });
    expect(document.querySelector("header.app-header")).toBeNull();
    await user.click(screen.getByRole("button", { name: /^back$/i }));
    await screen.findByRole("heading", { level: 1, name: /rootines/i });
    expect(document.querySelector("header.app-header")).not.toBeNull();

    // Parents Corner hides .app-header (uses its own top bar)
    await openParentsCornerFromHome(user);
    expect(document.querySelector("header.app-header")).toBeNull();
    await user.click(screen.getByRole("button", { name: /back to home/i }));
    await screen.findByRole("heading", { level: 1, name: /rootines/i });
    expect(document.querySelector("header.app-header")).not.toBeNull();

    // Active Timer hides .app-header (uses its own top bar)
    await user.click(screen.getByRole("button", { name: /start morning preschool/i }));
    const deadlinePrompt = screen.queryByTestId("start-deadline-prompt-sheet");
    if (deadlinePrompt) {
      await user.click(within(deadlinePrompt).getByRole("button", { name: /run without clock goal/i }));
    }
    await screen.findByTestId("timer-clock");
    expect(document.querySelector("header.app-header")).toBeNull();
  });

  it("defines shared layout utilities, safe-area insets, active-row badge, and deduplicated button/pill rules in CSS (#7, #10, #21)", async () => {
    const fs = await import("node:fs");
    const path = await import("node:path");
    const tokensCss = fs.readFileSync(
      path.resolve(process.cwd(), "src/styles/tokens.css"),
      "utf-8"
    );
    const sharedCss = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/shared.css"),
      "utf-8"
    );

    // #7: missing layout utility classes
    expect(sharedCss).toMatch(/\.action-row\s*\{[\s\S]*display:\s*flex;[\s\S]*flex-wrap:\s*wrap;/);
    expect(sharedCss).toMatch(/\.form-stack\s*\{[\s\S]*display:\s*flex;[\s\S]*flex-direction:\s*column;/);
    expect(sharedCss).toMatch(/\.stack-md\s*\{[\s\S]*display:\s*flex;[\s\S]*flex-direction:\s*column;/);
    expect(sharedCss).toMatch(/\.stack-md\s*>\s*button\s*\{[\s\S]*width:\s*100%;/);

    // #10: safe-area insets
    expect(tokensCss).toMatch(/\.app-shell\s*\{[\s\S]*padding-top:\s*max\(1rem,\s*env\(safe-area-inset-top\)\);/);
    expect(tokensCss).toMatch(/\.app-shell\s*\{[\s\S]*padding-bottom:\s*max\(1rem,\s*env\(safe-area-inset-bottom\)\);/);
    expect(sharedCss).toMatch(/\.modal-footer\s*\{[\s\S]*padding-bottom:\s*max\(0\.875rem,\s*env\(safe-area-inset-bottom\)\);/);

    // #21: deduplicated .choice-pill / .secondary-button & sketchbook styling preserved in shared.css + active-row badge
    expect(tokensCss).not.toMatch(/^\.choice-pill\s*\{/m);
    expect(tokensCss).not.toMatch(/^\.secondary-button\s*\{/m);
    expect(sharedCss).toMatch(/\.choice-pill\s*\{[\s\S]*border-radius:\s*var\(--sketch-radius-pill\);[\s\S]*font-weight:\s*700;/);
    expect(sharedCss).toMatch(/\.badge-pill--active-row\s*\{[\s\S]*background-color:\s*var\(--color-primary-fill\);[\s\S]*color:\s*var\(--color-on-primary\);/);
  });

  it("AC-DS3/AC-DS6: installs app-wide crayon tap wiggle and stacks routine cards by step count", async () => {
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });

    const cards = Array.from(document.querySelectorAll<HTMLElement>("article.home-routine-card"));
    expect(cards.length).toBeGreaterThan(0);
    for (const card of cards) {
      const meta = card.querySelector(".home-routine-meta")?.textContent ?? "";
      const steps = Number(/(\d+)\s+steps?/.exec(meta)?.[1] ?? NaN);
      expect(Number.isFinite(steps)).toBe(true);
      const expected = steps >= 8 ? "3" : steps >= 4 ? "2" : "1";
      expect(card).toHaveAttribute("data-paper-stack", expected);
    }

    const startBtn = screen.getByRole("button", { name: /start morning preschool/i });
    fireEvent.pointerDown(startBtn);
    expect(startBtn).toHaveAttribute("data-crayon-tap");
  });

  it("navigates Home -> Tree Progress -> Parent Gate -> Parents Corner, toggles all 4 WCAG themes via direct theme pills, and persists rootines.theme", async () => {
    const user = userEvent.setup();
    render(<App />);

    expect(document.documentElement.dataset.theme).toBe("daylight");

    await openParentsCornerFromHome(user);
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);

    const bedtimePill = screen.getByRole("button", { name: /^bedtime dark$/i });
    const xmasDarkPill = screen.getByRole("button", { name: /^christmas dark$/i });
    const xmasDaylightPill = screen.getByRole("button", { name: /^christmas daylight$/i });

    await user.click(bedtimePill);
    expect(bedtimePill).toHaveAttribute("aria-pressed", "true");
    expect(bedtimePill).toHaveTextContent(/active/i);
    expect(document.documentElement.dataset.theme).toBe("bedtime-dark");

    await user.click(xmasDarkPill);
    expect(xmasDarkPill).toHaveAttribute("aria-pressed", "true");
    expect(document.documentElement.dataset.theme).toBe("christmas-dark");

    await user.click(xmasDaylightPill);
    expect(xmasDaylightPill).toHaveAttribute("aria-pressed", "true");
    expect(document.documentElement.dataset.theme).toBe("christmas-daylight");
    expect(window.localStorage.getItem("rootines.theme")).toBe("christmas-daylight");

    await user.click(bedtimePill);
    expect(bedtimePill).toHaveAttribute("aria-pressed", "true");
    expect(bedtimePill).toHaveTextContent(/active/i);
    expect(document.documentElement.dataset.theme).toBe("bedtime-dark");
    expect(window.localStorage.getItem("rootines.theme")).toBe("bedtime-dark");

    // Return cleanly to Home
    await user.click(screen.getByRole("button", { name: /back to home/i }));
    const homeH1 = await screen.findByRole("heading", { level: 1, name: /rootines/i });
    expect(homeH1).toBeInTheDocument();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  });

  it("hydrates persisted theme choice from localStorage (rootines.theme)", async () => {
    window.localStorage.setItem("rootines.theme", "christmas-dark");
    render(<App />);

    expect(await screen.findByText(/tiny sprout/i)).toBeInTheDocument();
    expect(document.documentElement.dataset.theme).toBe("christmas-dark");
  });

  it("renders the cold-press SketchbookBackdrop across themes and snowfall only in Christmas themes (AC-P1UX1)", async () => {
    const user = userEvent.setup();
    render(<App />);

    expect(await screen.findByText(/tiny sprout/i)).toBeInTheDocument();
    const backdrop = screen.getByTestId("sketchbook-backdrop");
    expect(backdrop).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryByTestId("sketchbook-snowfall")).not.toBeInTheDocument();

    await openParentsCornerFromHome(user);
    await user.click(screen.getByRole("button", { name: /^christmas daylight$/i }));
    expect(screen.getByTestId("sketchbook-snowfall")).toBeInTheDocument();
  });

  it("navigates Home -> Drawing Space and back with a single h1 per view", async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.click(await screen.findByRole("button", { name: /drawing space/i }));

    const drawingH1 = await screen.findByRole("heading", { level: 1, name: /drawing space/i });
    expect(drawingH1).toBeInTheDocument();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.getByRole("button", { name: /upload photo/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /new drawing/i })).toBeInTheDocument();
    expect(screen.queryByTestId("drawing-creation-dock")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /^back$/i }));
    expect(await screen.findByRole("heading", { level: 1, name: /rootines/i })).toBeInTheDocument();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  });

  it("navigates Home -> Start Routine -> Active Timer with a single h1 and visible clock", async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.click(await screen.findByRole("button", { name: /start morning preschool/i }));
    const deadlinePrompt = screen.queryByTestId("start-deadline-prompt-sheet");
    if (deadlinePrompt) {
      await user.click(within(deadlinePrompt).getByRole("button", { name: /run without clock goal/i }));
    }

    const timerH1 = await screen.findByRole("heading", { level: 1, name: /morning preschool/i });
    expect(timerH1).toBeInTheDocument();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.getByTestId("timer-clock")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^pause$/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /done step/i })).toBeInTheDocument();
  });

  it("shows a dismissible Home Screen install guidance card passing SC 2.5.3 Label-in-Name", async () => {
    const user = userEvent.setup();
    render(<App />);

    const installRegion = await screen.findByRole("region", { name: /install on home screen/i });
    const dismissButton = within(installRegion).getByRole("button", { name: /dismiss/i });

    // Regression guard (WCAG 2.1 SC 2.5.3 Label in Name): visible text must appear in aria-label (if set) and accessible name
    const visibleText = dismissButton.textContent?.trim().toLowerCase() ?? "";
    const ariaLabel = dismissButton.getAttribute("aria-label");
    expect(visibleText.length).toBeGreaterThan(0);
    if (ariaLabel !== null) {
      expect(ariaLabel.toLowerCase()).toContain(visibleText);
    }
    expect(dismissButton).toHaveAccessibleName(new RegExp(visibleText, "i"));

    await user.click(dismissButton);
    expect(screen.queryByRole("region", { name: /install on home screen/i })).not.toBeInTheDocument();
    expect(window.localStorage.getItem("rootines.installDismissed")).toBe("true");
  });

  it("persists install dismissal across remount and supports beforeinstallprompt Install App button", async () => {
    const user = userEvent.setup();
    window.localStorage.setItem("rootines.installDismissed", "true");
    const first = render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    expect(screen.queryByRole("region", { name: /install on home screen/i })).not.toBeInTheDocument();
    first.unmount();

    window.localStorage.removeItem("rootines.installDismissed");
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });

    const promptMock = vi.fn().mockResolvedValue(undefined);
    const installEvent = new Event("beforeinstallprompt") as Event & {
      preventDefault: () => void;
      prompt: () => Promise<void>;
      userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
    };
    installEvent.preventDefault = vi.fn();
    installEvent.prompt = promptMock;
    installEvent.userChoice = Promise.resolve({ outcome: "accepted" });
    window.dispatchEvent(installEvent);

    const installBtn = await screen.findByRole("button", { name: /install app/i });
    await user.click(installBtn);
    expect(promptMock).toHaveBeenCalledTimes(1);
  });

  it("supports browser Back (popstate) from Drawing Space to Home without altering pathname", async () => {
    const user = userEvent.setup();
    const initialPath = window.location.pathname;
    render(<App />);

    await user.click(await screen.findByRole("button", { name: /drawing space/i }));
    expect(await screen.findByRole("heading", { level: 1, name: /drawing space/i })).toBeInTheDocument();
    expect(window.location.pathname).toBe(initialPath);

    window.dispatchEvent(new PopStateEvent("popstate", { state: { rootinesView: "home" } }));
    expect(await screen.findByRole("heading", { level: 1, name: /rootines/i })).toBeInTheDocument();
    expect(window.location.pathname).toBe(initialPath);
  });

  it("opens SketchCanvasModal in place over RoutineEditorSheet preserving unsaved draft title", async () => {
    const user = userEvent.setup();
    const { vault } = await import("../data/indexedDbVault");
    const { DefaultRoutines, createDefaultChild, SketchStrokeCodec } = await import("@rootines/domain");
    await vault.markInitialized();
    await vault.saveVaultSnapshot({
      householdId: "local_household",
      children: [createDefaultChild("local_household")],
      routines: [DefaultRoutines.morningPreschool("local_household", "local_user")],
      customIcons: [
        {
          id: "drw_inplace_star",
          householdId: "local_household",
          createdByUserId: "local_user",
          label: "InPlaceStar",
          iconType: "vector",
          strokesData: SketchStrokeCodec.encode([
            {
              colorKey: "coral",
              widthCode: "m",
              points: [
                { x: 0.2, y: 0.2 },
                { x: 0.8, y: 0.8 }
              ]
            }
          ])
        }
      ],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });

    render(<App />);
    await user.click(await screen.findByRole("button", { name: "Edit Morning Preschool" }));
    const editor = await screen.findByTestId("routine-editor-sheet");
    const titleInput = within(editor).getByLabelText(/routine title/i);
    await user.clear(titleInput);
    await user.type(titleInput, "Draft Unsaved Title");

    await user.click(within(editor).getByRole("button", { name: /choose routine icon/i }));
    const picker = await screen.findByTestId("icon-picker-modal");
    await user.click(within(picker).getByRole("tab", { name: /my icons/i }));
    await user.click(within(picker).getByRole("button", { name: "Edit InPlaceStar" }));

    const sketchModal = await screen.findByTestId("sketch-canvas-modal");
    expect(sketchModal).toBeVisible();
    expect(screen.getByTestId("routine-editor-sheet")).toBeInTheDocument();

    await user.click(within(sketchModal).getByRole("button", { name: /close dialog/i }));
    await screen.findByTestId("routine-editor-sheet");
    expect(within(screen.getByTestId("routine-editor-sheet")).getByLabelText(/routine title/i)).toHaveValue(
      "Draft Unsaved Title"
    );
  });

  it("plays the first step chime when starting a routine from Home", async () => {
    const user = userEvent.setup();
    const audio = await import("../audio/chimeAudioEngine");
    const playCueSpy = vi.spyOn(audio, "playCue").mockResolvedValue(true);

    render(<App />);
    await user.click(await screen.findByRole("button", { name: /start morning preschool/i }));
    const deadlinePrompt = screen.queryByTestId("start-deadline-prompt-sheet");
    if (deadlinePrompt) {
      await user.click(within(deadlinePrompt).getByRole("button", { name: /run without clock goal/i }));
    }
    await screen.findByTestId("timer-clock");

    expect(playCueSpy).toHaveBeenCalledWith(
      expect.any(String),
      expect.objectContaining({ enabled: true })
    );
  });

  it("re-enforces Parent Gate on browser Forward popstate to parents view when requireParentGate is true", async () => {
    const user = userEvent.setup();
    render(<App />);

    await openParentsCornerFromHome(user);
    await user.click(screen.getByRole("button", { name: /back to home/i }));
    await screen.findByRole("heading", { level: 1, name: /rootines/i });

    // Simulated browser Forward navigation back into Parents Corner history entry
    window.dispatchEvent(new PopStateEvent("popstate", { state: { rootinesView: "parents" } }));

    expect(await screen.findByTestId("parent-gate-modal")).toBeVisible();
    expect(screen.queryByRole("heading", { level: 1, name: /parents corner/i })).not.toBeInTheDocument();
  });

  it("shows only the selected child's and All Kids routines, keeping hidden ones in place on reorder", async () => {
    const user = userEvent.setup();
    const { vault } = await import("../data/indexedDbVault");
    const { DefaultRoutines } = await import("@rootines/domain");
    await vault.markInitialized();
    await vault.saveVaultSnapshot({
      householdId: "local_household",
      children: [
        {
          id: "child_maya",
          householdId: "local_household",
          name: "Maya",
          avatarIconKey: "star",
          colorKey: "mint",
          sortOrder: 0,
          onTimeCompletions: 0,
          totalCompletions: 0,
          progressRevision: 0,
          starAdjustmentHistory: []
        },
        {
          id: "child_leo",
          householdId: "local_household",
          name: "Leo",
          avatarIconKey: "sun",
          colorKey: "sky",
          sortOrder: 1,
          onTimeCompletions: 0,
          totalCompletions: 0,
          progressRevision: 0,
          starAdjustmentHistory: []
        }
      ],
      routines: [
        {
          ...DefaultRoutines.morningPreschool("local_household", "local_user"),
          id: "r_maya_only",
          title: "Maya Morning",
          sortOrder: 0,
          assignedChildIds: ["child_maya"]
        },
        {
          ...DefaultRoutines.morningPreschool("local_household", "local_user"),
          id: "r_leo_only",
          title: "Leo Morning",
          targetTimeEnabled: false,
          sortOrder: 1,
          assignedChildIds: ["child_leo"]
        },
        {
          ...DefaultRoutines.morningPreschool("local_household", "local_user"),
          id: "r_shared",
          title: "Shared Tidy",
          sortOrder: 2,
          assignedChildIds: []
        }
      ],
      customIcons: [],
      tombstones: {},
      pendingChildUpserts: new Set(),
      pendingRoutineUpserts: new Set(),
      pendingIconUpserts: new Set(),
      updatedAtMillis: Date.now()
    });
    await vault.saveParentSettings({
      requireParentGate: true,
      chimesEnabled: true,
      defaultReminderLeadMinutes: 10,
      selectedChildId: "child_maya",
      showReorderButtons: true
    });

    render(<App />);
    await screen.findByRole("button", { name: "Start Maya Morning" });
    expect(screen.getByRole("button", { name: "Start Shared Tidy" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Start Leo Morning" })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Move Shared Tidy up" }));
    await waitFor(async () => {
      const snapshot = await vault.loadVaultSnapshot();
      const ids = [...(snapshot?.routines ?? [])]
        .sort((a, b) => a.sortOrder - b.sortOrder)
        .map((r) => r.id);
      expect(ids).toEqual(["r_shared", "r_leo_only", "r_maya_only"]);
    });

    await user.click(screen.getByRole("button", { name: /^Leo/ }));
    await user.click(await screen.findByRole("button", { name: "Start Leo Morning" }));
    await screen.findByTestId("timer-clock");

    const saved = await vault.loadActiveTimerState<{ childId: string; childName: string }>();
    expect(saved?.childId).toBe("child_leo");
    expect(saved?.childName).toBe("Leo");
  });
});

