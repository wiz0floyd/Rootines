import "fake-indexeddb/auto";
import { beforeEach, describe, expect, it } from "vitest";
import { render, screen, within } from "@testing-library/react";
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
    expect(screen.getByRole("banner")).toBeInTheDocument();
    expect(screen.getByRole("main")).toBeInTheDocument();

    const h1Headings = screen.getAllByRole("heading", { level: 1 });
    expect(h1Headings).toHaveLength(1);
    expect(h1Headings[0]).toHaveAccessibleName(/rootines/i);

    expect(await screen.findByText(/tiny sprout/i)).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: /morning preschool/i })).toBeInTheDocument();
  });

  it("navigates Home -> Tree Progress -> Parent Gate -> Parents Corner, toggles all 4 WCAG themes via switches and pills, and persists rootines.theme", async () => {
    const user = userEvent.setup();
    render(<App />);

    expect(document.documentElement.dataset.theme).toBe("daylight");

    await openParentsCornerFromHome(user);
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);

    const darkSwitch = screen.getByRole("switch", { name: /bedtime dark/i });
    const xmasSwitch = screen.getByRole("switch", { name: /christmas storybook/i });

    expect(darkSwitch).toHaveAttribute("aria-checked", "false");
    expect(xmasSwitch).toHaveAttribute("aria-checked", "false");

    await user.click(darkSwitch);
    expect(darkSwitch).toHaveAttribute("aria-checked", "true");
    expect(document.documentElement.dataset.theme).toBe("bedtime-dark");

    await user.click(xmasSwitch);
    expect(xmasSwitch).toHaveAttribute("aria-checked", "true");
    expect(document.documentElement.dataset.theme).toBe("christmas-dark");

    await user.click(darkSwitch);
    expect(document.documentElement.dataset.theme).toBe("christmas-daylight");
    expect(window.localStorage.getItem("rootines.theme")).toBe("christmas-daylight");

    // Direct theme choice pills carry non-color cues (aria-pressed + Active badge)
    const bedtimePill = screen.getByRole("button", { name: /bedtime dark/i });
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
  });
});
