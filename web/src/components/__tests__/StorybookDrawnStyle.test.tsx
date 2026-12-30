import fs from "node:fs";
import path from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { installCrayonTapFeedback, CRAYON_TAP_BIG_WIDTH_PX } from "../crayonTapFeedback";
import { paperStackDepth, PAPER_STACK_MAX } from "../paperStack";

const CSS_FILES = [
  "src/styles/tokens.css",
  "src/components/shared.css",
  "src/features/home/home.css",
  "src/features/timer/timer.css",
  "src/features/drawing/drawing.css",
  "src/features/parents/parents.css"
] as const;

function readCss(relative: string): string {
  return fs.readFileSync(path.resolve(process.cwd(), relative), "utf-8");
}

/** Returns the declaration body of every top-level rule whose selector list matches `selectorPattern`. */
function ruleBodies(css: string, selectorPattern: RegExp): string[] {
  const bodies: string[] = [];
  const ruleRe = /([^{}]+)\{([^{}]*)\}/g;
  let match: RegExpExecArray | null;
  while ((match = ruleRe.exec(css))) {
    const selector = match[1]!.trim();
    if (selectorPattern.test(selector)) bodies.push(match[2]!);
  }
  return bodies;
}

describe("AC-DS6: paperStackDepth maps routine step count to a tidy 1–3 sheet stack", () => {
  it.each([
    [0, 1],
    [1, 1],
    [3, 1],
    [4, 2],
    [7, 2],
    [8, 3],
    [20, 3],
    [500, 3]
  ])("%i steps -> %i sheets", (steps, sheets) => {
    expect(paperStackDepth(steps)).toBe(sheets);
  });

  it("caps at PAPER_STACK_MAX and tolerates invalid input", () => {
    expect(PAPER_STACK_MAX).toBe(3);
    expect(paperStackDepth(Number.NaN)).toBe(1);
    expect(paperStackDepth(-4)).toBe(1);
    expect(paperStackDepth(5.9)).toBe(2);
  });
});

describe("AC-DS3/AC-DS4: crayon tap wiggle feedback", () => {
  let uninstall: (() => void) | undefined;

  afterEach(() => {
    uninstall?.();
    uninstall = undefined;
    vi.useRealTimers();
  });

  it("marks a small button with data-crayon-tap=\"small\" on pointerdown (even from an inner span) and clears it on animationend", () => {
    render(
      <button type="button">
        <span>Start</span>
      </button>
    );
    uninstall = installCrayonTapFeedback(document);
    const button = screen.getByRole("button", { name: "Start" });

    fireEvent.pointerDown(screen.getByText("Start"));
    expect(button).toHaveAttribute("data-crayon-tap", "small");

    fireEvent.animationEnd(button);
    expect(button).not.toHaveAttribute("data-crayon-tap");
  });

  it("uses the gentle \"big\" wiggle for wide controls", () => {
    render(<button type="button">Tiny Sprout tree card</button>);
    uninstall = installCrayonTapFeedback(document);
    const button = screen.getByRole("button");
    vi.spyOn(button, "getBoundingClientRect").mockReturnValue({
      width: CRAYON_TAP_BIG_WIDTH_PX + 40,
      height: 120
    } as DOMRect);

    fireEvent.pointerDown(button);
    expect(button).toHaveAttribute("data-crayon-tap", "big");
  });

  it("also wiggles full-row switches and on keyboard Enter/Space activation", () => {
    render(
      <>
        <button type="button" role="switch" aria-checked="false">
          Show Move Buttons
        </button>
        <button type="button">Save</button>
      </>
    );
    uninstall = installCrayonTapFeedback(document);

    const sw = screen.getByRole("switch");
    fireEvent.pointerDown(sw);
    expect(sw).toHaveAttribute("data-crayon-tap");

    const save = screen.getByRole("button", { name: "Save" });
    fireEvent.keyDown(save, { key: "Enter" });
    expect(save).toHaveAttribute("data-crayon-tap");
    fireEvent.animationEnd(save);
    fireEvent.keyDown(save, { key: " " });
    expect(save).toHaveAttribute("data-crayon-tap");
    fireEvent.animationEnd(save);
    fireEvent.keyDown(save, { key: "a" });
    expect(save).not.toHaveAttribute("data-crayon-tap");
  });

  it("never wiggles disabled or aria-disabled buttons", () => {
    render(
      <>
        <button type="button" disabled>
          Disabled
        </button>
        <button type="button" aria-disabled="true">
          Aria disabled
        </button>
      </>
    );
    uninstall = installCrayonTapFeedback(document);

    fireEvent.pointerDown(screen.getByRole("button", { name: "Disabled" }));
    fireEvent.pointerDown(screen.getByRole("button", { name: "Aria disabled" }));
    expect(document.querySelector("[data-crayon-tap]")).toBeNull();
  });

  it("clears the marker via fallback timer when no animation runs (Reduce Motion), and stops listening after uninstall", () => {
    vi.useFakeTimers();
    render(<button type="button">Done</button>);
    uninstall = installCrayonTapFeedback(document);
    const button = screen.getByRole("button", { name: "Done" });

    fireEvent.pointerDown(button);
    expect(button).toHaveAttribute("data-crayon-tap");
    vi.advanceTimersByTime(800);
    expect(button).not.toHaveAttribute("data-crayon-tap");

    uninstall();
    uninstall = undefined;
    fireEvent.pointerDown(button);
    expect(button).not.toHaveAttribute("data-crayon-tap");
  });
});

describe("AC-DS1/AC-DS2/AC-DS5/AC-DS7: flat crayon CSS regression guards", () => {
  const allCss = CSS_FILES.map(readCss).join("\n");
  const sharedCss = readCss("src/components/shared.css");
  const tokensCss = readCss("src/styles/tokens.css");

  it("removes every technical offset drop shadow token and usage", () => {
    expect(allCss).not.toMatch(/var\(--sketch-shadow/);
    expect(tokensCss).not.toMatch(/--sketch-shadow(-sm)?\s*:/);
  });

  it("defines theme-aware paper-sheet tokens and 1–3 sheet zero-blur paper stacks in all 4 themes", () => {
    expect((tokensCss.match(/--paper-sheet:\s*#[0-9a-f]{6};/gi) ?? []).length).toBe(4);
    expect((tokensCss.match(/--paper-sheet-line:/g) ?? []).length).toBe(4);
    for (const depth of [1, 2, 3]) {
      expect(tokensCss).toMatch(new RegExp(`--paper-stack-${depth}:`));
    }
    expect(tokensCss).toMatch(/--crayon-radius-btn:/);
    expect(tokensCss).toMatch(/--crayon-radius-btn-alt:/);
    expect(tokensCss).toMatch(/--crayon-radius-circle:/);
  });

  it("keeps buttons flat: no box-shadow, gloss, or shine on primary/secondary/danger/icon/sketch-icon buttons and pills", () => {
    const controlBodies = ruleBodies(
      sharedCss,
      /^(\.primary-button|\.secondary-button|\.danger-button|\.icon-button|\.sketch-icon-button|\.choice-pill)(\[aria-pressed="true"\])?$/
    );
    expect(controlBodies.length).toBeGreaterThanOrEqual(6);
    for (const body of controlBodies) {
      for (const m of body.matchAll(/box-shadow:\s*([^;]+);/g)) {
        expect(m[1]!.trim()).toBe("none");
      }
      expect(body).not.toMatch(/180deg|radial-gradient/);
    }
  });

  it("never translates or scales controls/cards to look pushed in on :active", () => {
    const activeBodies = ruleBodies(allCss, /:active/);
    for (const body of activeBodies) {
      expect(body).not.toMatch(/transform:\s*(translate|scale)/);
    }
  });

  it("ships crayon-wiggle keyframes, data-crayon-tap hooks, and a motionless reduced-motion halo", () => {
    expect(sharedCss).toMatch(/@keyframes crayon-wiggle\s*\{/);
    expect(sharedCss).toMatch(/@keyframes crayon-wiggle-soft\s*\{/);
    expect(sharedCss).toMatch(/\[data-crayon-tap="small"\][\s\S]*animation:\s*crayon-wiggle\s/);
    expect(sharedCss).toMatch(/\[data-crayon-tap="big"\][\s\S]*animation:\s*crayon-wiggle-soft\s/);
    expect(sharedCss).toMatch(
      /@media \(prefers-reduced-motion: reduce\)\s*\{[\s\S]*\[data-crayon-tap\][\s\S]*animation:\s*none/
    );
  });

  it("draws routine cards with data-paper-stack sheet depth selectors", () => {
    const homeCss = readCss("src/features/home/home.css");
    for (const depth of [1, 2, 3]) {
      expect(homeCss).toMatch(
        new RegExp(
          `\\.home-routine-card\\[data-paper-stack="${depth}"\\]\\s*\\{[\\s\\S]*?var\\(--paper-stack-${depth}\\)`
        )
      );
    }
  });
});

describe("AC-DS9..DS12: paper surfaces come from theme tokens", () => {
  const tokensCss = readCss("src/styles/tokens.css");
  const sharedCss = readCss("src/components/shared.css");
  const homeCss = readCss("src/features/home/home.css");
  const darkBlock =
    ruleBodies(tokensCss, /:root\[data-theme="bedtime-dark"\],\s*:root\[data-theme="christmas-dark"\]$/)[0] ?? "";

  const LAYER_TOKENS = [
    "--page-gradient",
    "--page-wash-top",
    "--page-wash-bottom",
    "--card-sheen",
    "--tree-wash",
    "--tree-wash-christmas",
    "--drawing-wash"
  ];

  it.each(LAYER_TOKENS)("%s is a gradient layer in the light themes and none in the dark themes", (token) => {
    expect(tokensCss).toMatch(new RegExp(`${token}:\\s*(linear|radial)-gradient\\(`));
    expect(darkBlock).toMatch(new RegExp(`${token}:\\s*none;`));
  });

  it("applies the paper texture tile only in the dark themes", () => {
    expect(tokensCss).toMatch(/--paper-tooth:\s*none;/);
    expect(darkBlock).toMatch(/--paper-tooth:\s*url\("\.\.\/assets\/textures\/paper-tooth\.webp"\);/);
    expect(fs.existsSync(path.resolve(process.cwd(), "src/assets/textures/paper-tooth.webp"))).toBe(true);
  });

  it("removes the hard-coded white spotlight and hard-wired washes from the component styles", () => {
    expect(homeCss).not.toMatch(/radial-gradient\([^;]*rgb\(255 255 255/);
    expect(homeCss).not.toMatch(/var\(--sketch-wash-(top|bottom)\)/);
    expect(homeCss).not.toMatch(/radial-gradient\([^;]*var\(--color-holly-wash\)/);
    expect(sharedCss).not.toMatch(/var\(--sketch-wash-(top|bottom)\)/);
    expect(homeCss).toMatch(/var\(--card-sheen\)/);
    expect(sharedCss).toMatch(/var\(--page-gradient\)/);
  });

  it("layers the texture token on every card surface named by the spec", () => {
    const surfaces: Array<[string, RegExp]> = [
      [homeCss, /\.home-routine-card$/],
      [homeCss, /\.home-tree-hero$/],
      [homeCss, /\.home-tree-hero--christmas$/],
      [homeCss, /\.home-drawing-card$/],
      [tokensCss, /\.story-card$/],
      [tokensCss, /\.install-card$/]
    ];
    for (const [css, selector] of surfaces) {
      expect(ruleBodies(css, selector).join("\n"), String(selector)).toMatch(/var\(--paper-tooth\)/);
    }
  });
});
