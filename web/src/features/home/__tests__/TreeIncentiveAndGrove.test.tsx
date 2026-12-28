import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { TreeGroveCodec, createDefaultChild, type ChildProfile } from "@rootines/domain";
import { TreeGardenProgressSheet } from "../TreeGardenProgressSheet";

function makeChild(overrides: Partial<ChildProfile> = {}): ChildProfile {
  return {
    ...createDefaultChild("hh_test"),
    id: "child_1",
    name: "Leo",
    onTimeCompletions: 20,
    totalCompletions: 22,
    treeIncentiveTitle: "Ice cream trip",
    treeIncentiveTargetStars: 20,
    treeGroveHistory: [],
    ...overrides
  };
}

describe("TreeGardenProgressSheet — Tree Incentive & Grove (AC-TG3, AC-TG5)", () => {
  it("shows accessible incentive progressbar and Claim Reward button when goal is reached", async () => {
    const user = userEvent.setup();
    const onClaimIncentive = vi.fn();
    const child = makeChild({ onTimeCompletions: 22, treeIncentiveTargetStars: 20 });

    render(
      <TreeGardenProgressSheet
        isOpen={true}
        child={child}
        isChristmas={false}
        onClose={vi.fn()}
        onOpenParentsCorner={vi.fn()}
        onRequestClaimIncentive={onClaimIncentive}
      />
    );

    const progressbar = screen.getByRole("progressbar", { name: /tree incentive progress/i });
    expect(progressbar).toHaveAttribute("aria-valuenow", "20");
    expect(progressbar).toHaveAttribute("aria-valuemax", "20");
    expect(progressbar).toHaveAttribute("aria-valuetext", "22 of 20 stars, goal reached");

    const claimBtn = screen.getByRole("button", { name: /claim reward & plant new tree/i });
    await user.click(claimBtn);
    expect(onClaimIncentive).toHaveBeenCalledTimes(1);
  });

  it("caps Grove trophy log to 3 entries with a Show all toggle", async () => {
    const user = userEvent.setup();
    const grove = [1, 2, 3, 4].map((n) =>
      TreeGroveCodec.encode({
        id: `grv_${n}`,
        completedAtEpochMillis: 1_735_000_000_000 + n * 86_400_000,
        starsEarned: 20,
        targetStars: 20,
        stageId: "starlight_tree",
        rewardTitle: `Reward #${n}`
      })
    );

    render(
      <TreeGardenProgressSheet
        isOpen={true}
        child={makeChild({ treeGroveHistory: grove })}
        isChristmas={false}
        onClose={vi.fn()}
        onOpenParentsCorner={vi.fn()}
      />
    );

    expect(screen.getByRole("heading", { name: /leo's grove/i })).toBeInTheDocument();
    expect(screen.getByText(/Reward #1/)).toBeInTheDocument();
    expect(screen.getByText(/Reward #3/)).toBeInTheDocument();
    expect(screen.queryByText(/Reward #4/)).not.toBeInTheDocument();

    const showAllBtn = screen.getByRole("button", { name: /show all 4 grown trees/i });
    await user.click(showAllBtn);
    expect(screen.getByText(/Reward #4/)).toBeInTheDocument();
  });
});
