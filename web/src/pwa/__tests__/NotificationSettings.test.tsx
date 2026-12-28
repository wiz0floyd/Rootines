import "fake-indexeddb/auto";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { App } from "../../App";
import { resetVaultForTests, vault } from "../../data/indexedDbVault";

describe("Notification & Chime Settings + Deep-Link Launch (AC-SSR6, AC-SSR7)", () => {
  beforeEach(async () => {
    window.localStorage.clear();
    window.history.replaceState({}, "", "/");
    await resetVaultForTests();
  });

  it("renders local-only Background Reminders prompt with Open Family Sync and At start lead option", async () => {
    const user = userEvent.setup();
    render(<App />);

    const bellBtn = await screen.findByRole("button", {
      name: /Notification settings/i
    });
    await user.click(bellBtn);

    const sheet = await screen.findByTestId("quick-notification-settings-sheet");
    expect(sheet).toBeInTheDocument();
    expect(screen.getByTestId("push-state-local-only")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Open Family Sync/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /At start/i })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /At start/i }));
    await waitFor(() => {
      expect(screen.getByRole("button", { name: /At start/i })).toHaveAttribute(
        "aria-pressed",
        "true"
      );
    });
  });

  it("launches matching routine from ?startRoutine=<id> deep-link and cleans URL", async () => {
    // Hydrate once to seed default routines, then read the first routine ID
    const { unmount } = render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    const snapshot = await vault.loadVaultSnapshot();
    const morning = snapshot!.routines[0]!;
    unmount();

    window.history.replaceState({}, "", `/?startRoutine=${encodeURIComponent(morning.id)}`);
    render(<App />);

    await waitFor(() => {
      expect(screen.getByRole("heading", { name: morning.title })).toBeInTheDocument();
      expect(screen.getByRole("button", { name: /Done/i })).toBeInTheDocument();
    });
    expect(window.location.search).toBe("");
  });

  it("cleans ?openTimer=<childId> and stays on Home without starting a routine when nothing is live (AC-RSA7)", async () => {
    window.history.replaceState({}, "", "/?openTimer=child_primary");
    render(<App />);
    await screen.findByRole("heading", { name: /morning preschool/i });
    await waitFor(() => expect(window.location.search).toBe(""));
    expect(screen.queryByRole("button", { name: /Done Step/i })).toBeNull();
    expect(await vault.loadActiveTimerState()).toBeNull();
  });
});
