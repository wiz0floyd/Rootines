import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TREE_STAGES } from "@rootines/domain";
import { GrowingTreeIllustration } from "../GrowingTreeIllustration";

describe("GrowingTreeIllustration", () => {
  it("renders distinct stage visuals and data attributes for all 6 TreeGrowthEngine stages", () => {
    const renderedMarkupByStage = new Map<string, string>();

    for (const stage of TREE_STAGES) {
      const { unmount } = render(
        <GrowingTreeIllustration onTimeCompletions={stage.minOnTimeCompletions} />
      );
      const svg = screen.getByRole("img");
      expect(svg).toHaveAttribute("data-stage", stage.id);
      expect(svg).toHaveAttribute("data-christmas", "false");
      expect(svg).toHaveAttribute("data-stars", String(stage.minOnTimeCompletions));
      expect(svg.getAttribute("aria-label")).toContain(stage.title);
      expect(svg.getAttribute("aria-label")).toContain(String(stage.minOnTimeCompletions));
      renderedMarkupByStage.set(stage.id, svg.innerHTML);
      unmount();
    }

    expect(new Set(renderedMarkupByStage.values()).size).toBe(TREE_STAGES.length);
  });

  it("updates reactively when star count, total completions, or Christmas mode changes (AC-PC9)", () => {
    const { rerender } = render(
      <GrowingTreeIllustration onTimeCompletions={0} totalCompletions={0} isChristmas={false} />
    );

    let svg = screen.getByRole("img");
    expect(svg).toHaveAttribute("data-stage", "tiny_seed");
    expect(svg).toHaveAttribute("data-christmas", "false");
    expect(svg).toHaveAttribute("data-stars", "0");
    expect(svg.querySelector("[data-christmas-decor='true']")).toBeNull();

    rerender(
      <GrowingTreeIllustration onTimeCompletions={6} totalCompletions={8} isChristmas={false} />
    );
    svg = screen.getByRole("img");
    expect(svg).toHaveAttribute("data-stage", "leafy_tree");
    expect(svg).toHaveAttribute("data-stars", "6");
    expect(svg.getAttribute("aria-label")).toContain("Leafy Tree");
    expect(svg.querySelector("[data-testid='tree-star-badge']")).toHaveTextContent("6");

    rerender(
      <GrowingTreeIllustration onTimeCompletions={20} totalCompletions={22} isChristmas={true} />
    );
    svg = screen.getByRole("img");
    expect(svg).toHaveAttribute("data-stage", "starlight_tree");
    expect(svg).toHaveAttribute("data-christmas", "true");
    expect(svg).toHaveAttribute("data-stars", "20");
    expect(svg.querySelector("[data-christmas-decor='true']")).not.toBeNull();
  });

  it("supports hero, thumb, custom numeric sizes, and custom aria-label", () => {
    const { rerender } = render(
      <GrowingTreeIllustration onTimeCompletions={3} size="hero" label="Maya's happy sapling" />
    );
    let svg = screen.getByRole("img", { name: "Maya's happy sapling" });
    expect(svg.classList.contains("growing-tree--hero")).toBe(true);

    rerender(<GrowingTreeIllustration onTimeCompletions={3} size="thumb" />);
    svg = screen.getByRole("img");
    expect(svg.classList.contains("growing-tree--thumb")).toBe(true);

    rerender(<GrowingTreeIllustration onTimeCompletions={3} size={120} />);
    svg = screen.getByRole("img");
    expect(svg).toHaveAttribute("width", "120");
    expect(svg).toHaveAttribute("height", "120");
  });

  it("uses theme CSS custom properties rather than hardcoded colors for theme reactivity", () => {
    render(<GrowingTreeIllustration onTimeCompletions={12} isChristmas={true} />);
    const svg = screen.getByRole("img");
    expect(svg.innerHTML).toContain("var(--color-primary-fill)");
    expect(svg.innerHTML).toContain("var(--color-tree-bark)");
    expect(svg.innerHTML).toContain("var(--color-tree-star)");
    expect(svg.innerHTML).toContain("var(--color-paper-warm)");
    expect(svg.innerHTML).toContain("var(--color-card)");
    expect(svg.innerHTML).toContain("var(--color-ink)");
  });

  it("uses a div wrapper (valid inside button) and widens the star pill for 4-digit counts", () => {
    const { container } = render(<GrowingTreeIllustration onTimeCompletions={1234} />);
    expect(container.querySelector("figure")).toBeNull();
    expect(container.querySelector("div.growing-tree-figure")).not.toBeNull();
    const badge = container.querySelector("[data-testid='tree-star-badge']");
    expect(badge).toHaveTextContent("1234");
    const badgeRect = badge?.querySelector("rect");
    expect(badgeRect).toHaveAttribute("width", "72");
  });
});
