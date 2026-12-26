import { test, expect, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ALL_THEME_KEYS, APP_IDENTITY, type ThemeKey } from "@rootines/domain";

const INTERACTIVE_SELECTOR =
  'button, a[href], [role="switch"], [role="checkbox"], input:not([type="hidden"]), select, textarea';

async function assertTouchTargetsAndNoOverlap(page: Page, scopeLabel: string) {
  const results = await page.evaluate((selector) => {
    // When a modal dialog (e.g., Routine Editor) is open, inspect controls inside
    // the topmost dialog rather than inert elements rendered behind its backdrop.
    const openDialogs = Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"]'));
    const scope: ParentNode =
      openDialogs.length > 0 ? openDialogs[openDialogs.length - 1]! : document;

    const interactive = Array.from(scope.querySelectorAll<HTMLElement>(selector)).filter((el) => {
      const style = window.getComputedStyle(el);
      if (style.display === "none" || style.visibility === "hidden") return false;
      // Skip sr-only skip links when unfocused
      if (el.classList.contains("skip-link")) return false;
      const rect = el.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    });

    const getVisibleRect = (el: HTMLElement) => {
      const r = el.getBoundingClientRect();
      let left = r.left;
      let top = r.top;
      let right = r.right;
      let bottom = r.bottom;
      let parent = el.parentElement;
      while (parent && parent !== document.documentElement) {
        const ps = window.getComputedStyle(parent);
        const clips =
          ps.overflowY === "auto" ||
          ps.overflowY === "scroll" ||
          ps.overflowY === "hidden" ||
          ps.overflowY === "clip" ||
          ps.overflowX === "auto" ||
          ps.overflowX === "scroll" ||
          ps.overflowX === "hidden" ||
          ps.overflowX === "clip";
        if (clips) {
          const pr = parent.getBoundingClientRect();
          left = Math.max(left, pr.left);
          top = Math.max(top, pr.top);
          right = Math.min(right, pr.right);
          bottom = Math.min(bottom, pr.bottom);
        }
        parent = parent.parentElement;
      }
      return { left, top, right, bottom };
    };

    const tooSmall: Array<{ label: string; width: number; height: number }> = [];
    const rects = interactive.map((el) => {
      const r = el.getBoundingClientRect();
      const vis = getVisibleRect(el);
      const label =
        el.getAttribute("aria-label") ||
        el.textContent?.trim().slice(0, 48) ||
        el.getAttribute("name") ||
        el.tagName;
      if (r.width < 47.5 || r.height < 47.5) {
        tooSmall.push({
          label,
          width: Math.round(r.width * 10) / 10,
          height: Math.round(r.height * 10) / 10
        });
      }
      return { el, label, vis };
    });

    const overlaps: Array<{ a: string; b: string }> = [];
    for (let i = 0; i < rects.length; i++) {
      for (let j = i + 1; j < rects.length; j++) {
        const a = rects[i]!;
        const b = rects[j]!;
        if (a.el.contains(b.el) || b.el.contains(a.el)) continue;
        if (a.vis.right <= a.vis.left || a.vis.bottom <= a.vis.top) continue;
        if (b.vis.right <= b.vis.left || b.vis.bottom <= b.vis.top) continue;
        const xOverlap = Math.min(a.vis.right, b.vis.right) - Math.max(a.vis.left, b.vis.left);
        const yOverlap = Math.min(a.vis.bottom, b.vis.bottom) - Math.max(a.vis.top, b.vis.top);
        if (xOverlap > 1 && yOverlap > 1) {
          overlaps.push({ a: a.label, b: b.label });
        }
      }
    }

    const overflowX = document.documentElement.scrollWidth - window.innerWidth;
    return {
      count: rects.length,
      tooSmall,
      overlaps,
      overflowX,
      scrollWidth: document.documentElement.scrollWidth,
      innerWidth: window.innerWidth
    };
  }, INTERACTIVE_SELECTOR);

  expect.soft(results.count, `[${scopeLabel}] expected interactive controls`).toBeGreaterThan(0);
  expect.soft(results.tooSmall, `[${scopeLabel}] all interactive controls must be >= 48x48px`).toEqual(
    []
  );
  expect.soft(results.overlaps, `[${scopeLabel}] no interactive controls may overlap`).toEqual([]);
  expect.soft(
    results.overflowX,
    `[${scopeLabel}] no horizontal overflow allowed (scrollWidth=${results.scrollWidth}, innerWidth=${results.innerWidth})`
  ).toBeLessThanOrEqual(0);
}

async function assertWcagAndTargets(page: Page, contextLabel: string) {
  const axeResults = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();

  const compactViolations = axeResults.violations.map((v) => ({
    id: v.id,
    impact: v.impact,
    help: v.help,
    nodes: v.nodes.map((n) => ({
      target: n.target,
      failureSummary: n.failureSummary
    }))
  }));

  expect.soft(compactViolations, `[${contextLabel}] axe-core WCAG 2.1 AA violations`).toEqual([]);
  await assertTouchTargetsAndNoOverlap(page, contextLabel);
}

async function waitForHomeHydrated(page: Page) {
  await expect(page.getByRole("button", { name: /tiny sprout/i })).toBeVisible();
  await expect(page.getByRole("button", { name: /start morning preschool/i })).toBeVisible();
}

async function selectTheme(page: Page, theme: ThemeKey, fontScalePercent: number) {
  await waitForHomeHydrated(page);
  await page.evaluate((t) => {
    window.localStorage.setItem("rootines.theme", t);
  }, theme);
  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", theme);
  if (fontScalePercent !== 100) {
    await page.evaluate((pct) => {
      document.documentElement.style.fontSize = `${pct}%`;
    }, fontScalePercent);
  }
  await waitForHomeHydrated(page);
}

async function solveParentGate(page: Page) {
  const modal = page.getByTestId("parent-gate-modal");
  await expect(modal).toBeVisible();
  const questionText = (await page.getByTestId("parent-gate-question").textContent())?.trim() ?? "";
  const match = /^What is (\d+) \+ (\d+)\?$/.exec(questionText);
  if (!match) {
    throw new Error(`Unexpected Parent Gate question: "${questionText}"`);
  }
  const answer = Number(match[1]) + Number(match[2]);
  await modal.getByRole("button", { name: String(answer), exact: true }).click();
}

type SurfaceId = "home" | "routine-editor" | "active-timer" | "drawing-space" | "parents-corner";

const SURFACES: readonly { id: SurfaceId; label: string; open: (page: Page) => Promise<void> }[] = [
  {
    id: "home",
    label: "Home",
    async open() {
      // Already on hydrated Home view.
    }
  },
  {
    id: "routine-editor",
    label: "Routine Editor",
    async open(page) {
      await page.getByRole("button", { name: /\+ new routine/i }).click();
      await expect(page.getByTestId("routine-editor-sheet")).toBeVisible();
    }
  },
  {
    id: "active-timer",
    label: "Active Timer",
    async open(page) {
      await page.getByRole("button", { name: /start morning preschool/i }).click();
      const deadlineSheet = page.getByTestId("start-deadline-prompt-sheet");
      if (await deadlineSheet.isVisible().catch(() => false)) {
        await deadlineSheet.getByRole("button", { name: /run without clock goal/i }).click();
      }
      await expect(page.getByTestId("timer-clock")).toBeVisible();
    }
  },
  {
    id: "drawing-space",
    label: "Drawing Space",
    async open(page) {
      await page.getByRole("button", { name: /drawing space/i }).click();
      await expect(page.getByRole("heading", { level: 1, name: /drawing space/i })).toBeVisible();
    }
  },
  {
    id: "parents-corner",
    label: "Parents Corner",
    async open(page) {
      await page.getByRole("button", { name: /tiny sprout/i }).click();
      const progressSheet = page.getByTestId("tree-garden-progress-sheet");
      await expect(progressSheet).toBeVisible();
      await progressSheet.getByRole("button", { name: /parents: adjust stars & tools/i }).click();
      await solveParentGate(page);
      await expect(page.getByRole("heading", { level: 1, name: /parents corner/i })).toBeVisible();
    }
  }
];

test.describe("Phase 1 PWA Manifest & Offline Build (AC-P1S1, AC-P1S6)", () => {
  test("serves valid Web App Manifest for do.wiz0floyd.rootines and Workbox sw.js", async ({
    request
  }) => {
    const manifestResp = await request.get("/manifest.webmanifest");
    expect(manifestResp.status()).toBe(200);
    const manifest = await manifestResp.json();
    expect(manifest.id).toBe(APP_IDENTITY.reverseDnsId);
    expect(manifest.display).toBe("standalone");
    expect(manifest.start_url).toBe("/");
    expect(manifest.icons.length).toBeGreaterThanOrEqual(2);

    const swResp = await request.get("/sw.js");
    expect(swResp.status()).toBe(200);
  });

  test("renders high-resolution POC tree artwork, Fredoka display typography, and SketchbookBackdrop across themes (AC-P1HOME1, AC-P1UX1)", async ({
    page
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    const regularArt = await page.evaluate(() => {
      const img = document.querySelector<HTMLImageElement>("img.growing-tree-artwork");
      const rect = img?.getBoundingClientRect();
      const title = document.querySelector<HTMLElement>(".app-title");
      const backdrop = document.querySelector<HTMLElement>('[data-testid="sketchbook-backdrop"]');
      const snow = document.querySelector<HTMLElement>('[data-testid="sketchbook-snowfall"]');
      return {
        src: img?.getAttribute("src") ?? "",
        complete: img?.complete ?? false,
        naturalWidth: img?.naturalWidth ?? 0,
        renderedWidth: rect?.width ?? 0,
        renderedHeight: rect?.height ?? 0,
        titleFont: title ? window.getComputedStyle(title).fontFamily : "",
        hasBackdrop: Boolean(backdrop),
        hasSnow: Boolean(snow)
      };
    });

    expect(regularArt.complete).toBe(true);
    expect(regularArt.naturalWidth).toBeGreaterThan(200);
    expect(regularArt.renderedWidth).toBeGreaterThanOrEqual(104);
    expect(regularArt.renderedHeight).toBeGreaterThanOrEqual(104);
    expect(regularArt.src).toContain("tree-sprout");
    expect(regularArt.titleFont).toContain("Fredoka");
    expect(regularArt.hasBackdrop).toBe(true);
    expect(regularArt.hasSnow).toBe(false);

    // Switch to Christmas Daylight and verify Christmas WebP tree art + snowfall
    await selectTheme(page, "christmas-daylight", 100);
    const xmasArt = await page.evaluate(() => {
      const img = document.querySelector<HTMLImageElement>("img.growing-tree-artwork");
      const rect = img?.getBoundingClientRect();
      const snow = document.querySelector<HTMLElement>('[data-testid="sketchbook-snowfall"]');
      return {
        src: img?.getAttribute("src") ?? "",
        complete: img?.complete ?? false,
        naturalWidth: img?.naturalWidth ?? 0,
        renderedWidth: rect?.width ?? 0,
        renderedHeight: rect?.height ?? 0,
        hasSnow: Boolean(snow)
      };
    });

    expect(xmasArt.complete).toBe(true);
    expect(xmasArt.naturalWidth).toBeGreaterThan(200);
    expect(xmasArt.renderedWidth).toBeGreaterThanOrEqual(104);
    expect(xmasArt.renderedHeight).toBeGreaterThanOrEqual(104);
    expect(xmasArt.src).toContain("xmas-tree-sprout");
    expect(xmasArt.hasSnow).toBe(true);
  });
});

test.describe("Storybook Drawn Style: flat crayon buttons, tap wiggle & paper-stack cards (AC-DS1..DS7)", () => {
  for (const theme of ALL_THEME_KEYS) {
    test(`${theme}: buttons are flat, cards are paper stacks sized by step count, taps wiggle`, async ({ page }) => {
      await page.setViewportSize({ width: 360, height: 800 });
      await page.goto("/");
      await selectTheme(page, theme, 100);

      const report = await page.evaluate(() => {
        const splitLayers = (value: string) => {
          if (!value || value === "none") return [] as string[];
          const layers: string[] = [];
          let depth = 0;
          let current = "";
          for (const ch of value) {
            if (ch === "(") depth++;
            if (ch === ")") depth--;
            if (ch === "," && depth === 0) {
              layers.push(current.trim());
              current = "";
            } else {
              current += ch;
            }
          }
          if (current.trim()) layers.push(current.trim());
          return layers;
        };
        const blurOf = (layer: string) => {
          const lengths = layer.replace(/rgba?\([^)]*\)/g, "").match(/-?[\d.]+px/g) ?? [];
          return lengths.length >= 3 ? parseFloat(lengths[2]!) : 0;
        };

        const controls = Array.from(
          document.querySelectorAll<HTMLElement>(
            ".primary-button, .secondary-button, .danger-button, .icon-button, .sketch-icon-button, .choice-pill, .switch-row"
          )
        ).filter((el) => el.getBoundingClientRect().width > 0);
        const raisedControls = controls
          .map((el) => {
            const cs = getComputedStyle(el);
            return {
              label: el.getAttribute("aria-label") || el.textContent?.trim().slice(0, 32) || el.className,
              boxShadow: cs.boxShadow,
              backgroundImage: cs.backgroundImage
            };
          })
          .filter(
            (c) =>
              c.boxShadow !== "none" ||
              /radial-gradient|linear-gradient\(rgba\(255, 255, 255/.test(c.backgroundImage)
          );

        const routineCards = Array.from(document.querySelectorAll<HTMLElement>("article.home-routine-card")).map(
          (card) => {
            const meta = card.querySelector(".home-routine-meta")?.textContent ?? "";
            const steps = Number(/(\d+)\s+steps?/.exec(meta)?.[1] ?? NaN);
            const outer = splitLayers(getComputedStyle(card).boxShadow).filter((l) => !l.includes("inset"));
            return {
              steps,
              attr: card.getAttribute("data-paper-stack"),
              sheets: outer.length / 2,
              maxBlur: Math.max(0, ...outer.map(blurOf))
            };
          }
        );

        const cardSurfaces = Array.from(
          document.querySelectorAll<HTMLElement>(".story-card, .home-tree-hero, .home-drawing-card")
        ).map((el) => {
          const outer = splitLayers(getComputedStyle(el).boxShadow).filter((l) => !l.includes("inset"));
          return { cls: el.className, sheets: outer.length / 2, maxBlur: Math.max(0, ...outer.map(blurOf)) };
        });

        return { controlCount: controls.length, raisedControls, routineCards, cardSurfaces };
      });

      expect(report.controlCount).toBeGreaterThan(3);
      expect(report.raisedControls, "AC-DS1: controls must be flat crayon shapes").toEqual([]);
      expect(report.routineCards.length).toBeGreaterThan(0);
      for (const card of report.routineCards) {
        const expected = card.steps >= 8 ? 3 : card.steps >= 4 ? 2 : 1;
        expect(card.attr, "AC-DS6 data-paper-stack").toBe(String(expected));
        expect(card.sheets, "AC-DS6 drawn sheet count").toBe(expected);
        expect(card.maxBlur, "AC-DS7 zero-blur paper sheets").toBe(0);
      }
      for (const surface of report.cardSurfaces) {
        expect(surface.sheets, `AC-DS7 ${surface.cls} sits on a paper sheet`).toBeGreaterThanOrEqual(1);
        expect(surface.maxBlur, `AC-DS7 ${surface.cls} zero blur`).toBe(0);
      }

      // AC-DS3: pointerdown triggers the crayon wiggle (without activating the button)
      const startBtn = page.getByRole("button", { name: /start morning preschool/i });
      await startBtn.dispatchEvent("pointerdown");
      await expect(startBtn).toHaveAttribute("data-crayon-tap", "small");
      expect(await startBtn.evaluate((el) => getComputedStyle(el).animationName)).toBe("crayon-wiggle");
      const treeHero = page.getByRole("button", { name: /tiny sprout/i });
      await treeHero.dispatchEvent("pointerdown");
      await expect(treeHero).toHaveAttribute("data-crayon-tap", "big");
      expect(await treeHero.evaluate((el) => getComputedStyle(el).animationName)).toBe("crayon-wiggle-soft");
    });
  }

  test("AC-DS5: Reduce Motion replaces the wiggle with a motionless halo", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);
    const startBtn = page.getByRole("button", { name: /start morning preschool/i });
    await startBtn.dispatchEvent("pointerdown");
    await expect(startBtn).toHaveAttribute("data-crayon-tap", "small");
    const style = await startBtn.evaluate((el) => {
      const cs = getComputedStyle(el);
      return { animationName: cs.animationName, boxShadow: cs.boxShadow };
    });
    expect(style.animationName).toBe("none");
    expect(style.boxShadow).not.toBe("none");
  });
});

test.describe("Phase 1 WCAG 2.1 Level AA 5-Surface Audits (AC-P1S4, AC-P1S5)", () => {
  const viewports = [
    { name: "compact-360px", width: 360, height: 800, fontScalePercent: 100 },
    { name: "iphone-375px", width: 375, height: 812, fontScalePercent: 100 },
    { name: "compact-360px-200pct-text", width: 360, height: 800, fontScalePercent: 200 }
  ] as const;

  for (const vp of viewports) {
    for (const theme of ALL_THEME_KEYS) {
      for (const surface of SURFACES) {
        test(`${vp.name} / ${theme} / ${surface.label}: zero axe-core WCAG 2.1 AA violations, >=48px targets, zero overflow`, async ({
          page
        }) => {
          await page.setViewportSize({ width: vp.width, height: vp.height });
          await page.goto("/");
          await selectTheme(page, theme, vp.fontScalePercent);
          await surface.open(page);
          await assertWcagAndTargets(page, `${vp.name} / ${theme} / ${surface.label}`);
        });
      }
    }
  }
});
