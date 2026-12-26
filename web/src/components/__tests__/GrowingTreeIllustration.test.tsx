import fs from "node:fs";
import path from "node:path";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TREE_STAGES, contrastRatio } from "@rootines/domain";
import { GrowingTreeIllustration } from "../GrowingTreeIllustration";

describe("GrowingTreeIllustration", () => {
  it("renders high-resolution POC storybook artwork and distinct stage visuals for all 6 TreeGrowthEngine stages", () => {
    const renderedMarkupByStage = new Map<string, string>();

    for (const stage of TREE_STAGES) {
      const { unmount } = render(
        <GrowingTreeIllustration onTimeCompletions={stage.minOnTimeCompletions} />
      );
      const figure = screen.getByRole("img");
      expect(figure).toHaveAttribute("data-stage", stage.id);
      expect(figure).toHaveAttribute("data-christmas", "false");
      expect(figure).toHaveAttribute("data-stars", String(stage.minOnTimeCompletions));
      expect(figure.getAttribute("aria-label")).toContain(stage.title);
      expect(figure.getAttribute("aria-label")).toContain(String(stage.minOnTimeCompletions));

      const artworkImg = figure.querySelector("img.growing-tree-artwork");
      expect(artworkImg).not.toBeNull();
      expect(artworkImg?.getAttribute("src")).toMatch(/tree-(sprout|sapling|blooming)/);
      expect(artworkImg).toHaveAttribute("alt", "");

      expect(figure.querySelector("[data-testid='tree-pencil-frame']")).not.toBeNull();

      renderedMarkupByStage.set(stage.id, figure.innerHTML);
      unmount();
    }

    expect(new Set(renderedMarkupByStage.values()).size).toBe(TREE_STAGES.length);
  });

  it("maps regular and Christmas stages to the exact POC sprout, sapling, and blooming artwork tiers (AC-P1HOME1)", () => {
    const { rerender } = render(
      <GrowingTreeIllustration onTimeCompletions={0} totalCompletions={0} isChristmas={false} />
    );

    let figure = screen.getByRole("img");
    expect(figure).toHaveAttribute("data-stage", "tiny_seed");
    expect(figure).toHaveAttribute("data-christmas", "false");
    expect(figure).toHaveAttribute("data-stars", "0");
    expect(figure.querySelector("img.growing-tree-artwork")?.getAttribute("src")).toContain(
      "tree-sprout"
    );
    expect(figure.querySelector("[data-christmas-decor='true']")).toBeNull();

    rerender(
      <GrowingTreeIllustration onTimeCompletions={6} totalCompletions={8} isChristmas={false} />
    );
    figure = screen.getByRole("img");
    expect(figure).toHaveAttribute("data-stage", "leafy_tree");
    expect(figure).toHaveAttribute("data-stars", "6");
    expect(figure.getAttribute("aria-label")).toContain("Leafy Tree");
    expect(figure.querySelector("img.growing-tree-artwork")?.getAttribute("src")).toContain(
      "tree-sapling"
    );
    expect(figure.querySelector("[data-testid='tree-star-badge']")).toHaveTextContent("6");
    expect(figure.querySelector("[data-testid='tree-canopy-stars']")).not.toBeNull();

    rerender(
      <GrowingTreeIllustration onTimeCompletions={20} totalCompletions={22} isChristmas={true} />
    );
    figure = screen.getByRole("img");
    expect(figure).toHaveAttribute("data-stage", "starlight_tree");
    expect(figure).toHaveAttribute("data-christmas", "true");
    expect(figure).toHaveAttribute("data-stars", "20");
    expect(figure.querySelector("img.growing-tree-artwork")?.getAttribute("src")).toContain(
      "xmas-tree-blooming"
    );
    expect(figure.querySelector("[data-christmas-decor='true']")).not.toBeNull();
  });

  it("supports hero, thumb, custom numeric sizes, and custom aria-label", () => {
    const { rerender } = render(
      <GrowingTreeIllustration onTimeCompletions={3} size="hero" label="Maya's happy sapling" />
    );
    let figure = screen.getByRole("img", { name: "Maya's happy sapling" });
    expect(figure.classList.contains("growing-tree--hero")).toBe(true);

    rerender(<GrowingTreeIllustration onTimeCompletions={3} size="thumb" />);
    figure = screen.getByRole("img");
    expect(figure.classList.contains("growing-tree--thumb")).toBe(true);

    rerender(<GrowingTreeIllustration onTimeCompletions={3} size={120} />);
    figure = screen.getByRole("img");
    expect(figure).toHaveStyle({ width: "120px", height: "120px" });
  });

  it("uses warm-paper-safe high-contrast colors on SVG paper overlays across all 4 themes while keeping badge theme-reactive (#8)", () => {
    render(<GrowingTreeIllustration onTimeCompletions={12} isChristmas={true} />);
    const figure = screen.getByRole("img");
    const overlay = figure.querySelector("[data-testid='tree-pencil-frame']");
    const badge = figure.querySelector("[data-testid='tree-star-badge']");

    expect(overlay).not.toBeNull();
    expect(badge).not.toBeNull();

    // Overlay sits directly on top of the warm-paper illustration: must use warm-paper-safe
    // high-contrast hex colors instead of dark-mode pastel CSS vars.
    const overlayMarkup = overlay?.innerHTML ?? "";
    expect(overlayMarkup).toContain("#2d2926");
    expect(overlayMarkup).toContain("#b87600");
    expect(overlayMarkup).not.toContain("var(--color-primary-fill)");
    expect(overlayMarkup).not.toContain("var(--color-tree-star)");
    expect(overlayMarkup).not.toContain("var(--color-card)");
    expect(overlayMarkup).not.toContain("var(--color-card-border)");
    expect(overlayMarkup).not.toContain("var(--color-ink)");
    expect(overlayMarkup).not.toContain("var(--color-destructive-text)");

    // Verify warm-paper contrast >= 3.0:1 for outline & rich gold star fill
    expect(contrastRatio("#2d2926", "#fbf6e9")).toBeGreaterThanOrEqual(3.0);
    expect(contrastRatio("#b87600", "#fbf6e9")).toBeGreaterThanOrEqual(3.0);
    expect(contrastRatio("#2d2926", "#b87600")).toBeGreaterThanOrEqual(3.0);

    // Star badge sits on themed --color-card pill and remains theme-reactive
    const badgeMarkup = badge?.innerHTML ?? "";
    expect(badgeMarkup).toContain("var(--color-tree-star)");
    expect(badgeMarkup).toContain("var(--color-ink)");

    // CSS frame uses var(--color-paper-warm), full-bleed artwork, and tuned dark filter (no bright halo)
    const sharedCss = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/shared.css"),
      "utf-8"
    );
    expect(sharedCss).toMatch(/\.growing-tree-frame\s*\{[\s\S]*background-color:\s*var\(--color-paper-warm\);/);
    expect(sharedCss).toMatch(
      /\.growing-tree-artwork\s*\{[\s\S]*inset:\s*0;[\s\S]*width:\s*100%;[\s\S]*height:\s*100%;[\s\S]*border-radius:\s*inherit;/
    );
    expect(sharedCss).toContain("filter: brightness(0.84) contrast(1.04) saturate(0.92);");
  });

  it("uses a div wrapper (valid inside button), renders up to 12 glowing canopy stars, supports hiding star badge, and widens the star pill for 4-digit counts", () => {
    const { container, rerender } = render(<GrowingTreeIllustration onTimeCompletions={1234} />);
    expect(container.querySelector("figure")).toBeNull();
    expect(container.querySelector("div.growing-tree-figure")).not.toBeNull();
    const badge = container.querySelector("[data-testid='tree-star-badge']");
    expect(badge).toHaveTextContent("1234");
    expect(badge?.classList.contains("growing-tree-star-badge--wide")).toBe(true);
    expect(container.querySelectorAll(".growing-tree-twinkle-star")).toHaveLength(12);

    rerender(<GrowingTreeIllustration onTimeCompletions={12} showStarBadge={false} />);
    expect(container.querySelector("[data-testid='tree-star-badge']")).toBeNull();
  });
});
