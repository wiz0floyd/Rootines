import { describe, expect, it, beforeEach } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App } from "../App";

describe("AC-P1S4: Accessible PWA Shell & 4-Theme Switching", () => {
  beforeEach(() => {
    window.localStorage.clear();
    document.documentElement.removeAttribute("data-theme");
  });

  it("renders semantic landmarks, skip link, and Growing Tree stage summary", () => {
    render(<App />);

    expect(screen.getByRole("link", { name: /skip to main content/i })).toBeInTheDocument();
    expect(screen.getByRole("banner")).toBeInTheDocument();
    expect(screen.getByRole("main")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: /rootines/i })).toBeInTheDocument();
    expect(screen.getByText(/tiny sprout/i)).toBeInTheDocument();
  });

  it("toggles all four WCAG themes via accessible full-row switches and persists choice", async () => {
    const user = userEvent.setup();
    render(<App />);

    expect(document.documentElement.dataset.theme).toBe("daylight");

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
  });

  it("provides direct theme choice pills with non-color selection cues (aria-pressed + Active badge)", async () => {
    const user = userEvent.setup();
    render(<App />);

    const bedtimePill = screen.getByRole("button", { name: /bedtime dark/i });
    await user.click(bedtimePill);

    expect(bedtimePill).toHaveAttribute("aria-pressed", "true");
    expect(bedtimePill).toHaveTextContent(/active/i);
    expect(document.documentElement.dataset.theme).toBe("bedtime-dark");
  });

  it("shows a dismissible Home Screen install guidance card in browser mode", async () => {
    const user = userEvent.setup();
    render(<App />);

    expect(screen.getByRole("region", { name: /install rootines/i })).toBeInTheDocument();
    const dismissButton = screen.getByRole("button", { name: /dismiss install guidance/i });
    // Regression guard (WCAG 2.1 SC 2.5.3 Label in Name): visible text must appear in aria-label
    const visibleText = dismissButton.textContent?.trim().toLowerCase() ?? "";
    const ariaLabel = (dismissButton.getAttribute("aria-label") ?? "").toLowerCase();
    expect(visibleText.length).toBeGreaterThan(0);
    expect(ariaLabel).toContain(visibleText);

    await user.click(dismissButton);
    expect(screen.queryByRole("region", { name: /install rootines/i })).not.toBeInTheDocument();
  });
});
