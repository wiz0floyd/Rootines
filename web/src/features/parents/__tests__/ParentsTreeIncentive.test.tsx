import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { RoutineStoreProvider } from "../../../data/routineStore";
import { IndexedDbVault } from "../../../data/indexedDbVault";
import { ParentsCornerScreen } from "../ParentsCornerScreen";

function createTestVault() {
  return new IndexedDbVault("rootines_test_incentive_" + Math.random().toString(36).slice(2));
}

describe("ParentsCornerScreen — Tree Incentive & Grove Goal (AC-TG2, AC-TG4)", () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it("validates blank title, saves incentive + custom star goal, and guards 0-star Award button", async () => {
    const user = userEvent.setup();
    const vault = createTestVault();

    render(
      <RoutineStoreProvider vaultInstance={vault}>
        <ParentsCornerScreen
          themeKey="daylight"
          isDark={false}
          isChristmas={false}
          onSelectTheme={vi.fn()}
          onToggleDark={vi.fn()}
          onToggleChristmas={vi.fn()}
          onBack={vi.fn()}
        />
      </RoutineStoreProvider>
    );

    const heading = await screen.findByRole("heading", { name: /tree incentive & grove goal/i });
    expect(heading).toBeInTheDocument();

    // 0-star child disables Award & Plant New Tree Now
    const awardBtn = screen.getByRole("button", { name: /award & plant new tree now/i });
    expect(awardBtn).toBeDisabled();
    expect(screen.getByText(/earn at least 1 ★ before planting a new tree/i)).toBeInTheDocument();

    // Blank title shows validation error
    const saveBtn = screen.getByRole("button", { name: /save incentive/i });
    await user.click(saveBtn);
    expect(screen.getByRole("alert")).toHaveTextContent(/enter an incentive/i);

    // Fill title + select 11 ★ preset + save
    const titleInput = screen.getByLabelText(/incentive \/ reward/i);
    await user.type(titleInput, "Ice cream trip");
    await user.click(screen.getByRole("button", { name: /11/i }));
    await user.click(saveBtn);

    await waitFor(() => {
      expect(screen.getByText(/saved incentive goal/i)).toBeInTheDocument();
    });
  });
});
