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

type SurfaceId = "home" | "routine-editor" | "active-timer" | "drawing-space" | "parents-corner" | "routine-preview";

const SURFACES: readonly { id: SurfaceId; label: string; open: (page: Page) => Promise<void> }[] = [
  {
    id: "home",
    label: "Home",
    async open() {
      // Already on hydrated Home view.
    }
  },
  {
    id: "routine-preview",
    label: "Routine Preview",
    async open(page) {
      await page.getByRole("button", { name: /preview morning preschool/i }).click();
      await expect(page.getByTestId("routine-preview-start-btn")).toBeVisible();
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

test.describe("Phase 1 WCAG 2.1 Level AA 5-Surface Audits (AC-P1S4, AC-P1S5)", { tag: "@a11y-only" }, () => {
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

const DARK_THEMES = ["bedtime-dark", "christmas-dark"] as const;
const HOME_CARDS = ".home-tree-hero, .home-drawing-card, .home-routine-card";

/** Background layers of the Home surfaces, with empty (`none`) layers dropped. */
async function readBackgrounds(page: Page) {
  return page.evaluate(() => {
    const layers = (value: string) => {
      const out: string[] = [];
      let depth = 0;
      let current = "";
      for (const ch of value) {
        if (ch === "(") depth++;
        if (ch === ")") depth--;
        if (ch === "," && depth === 0) {
          out.push(current.trim());
          current = "";
        } else {
          current += ch;
        }
      }
      out.push(current.trim());
      return out.filter((l) => l && l !== "none");
    };
    const read = (selector: string) => {
      const cs = getComputedStyle(document.querySelector(selector)!);
      return { color: cs.backgroundColor, layers: layers(cs.backgroundImage), size: cs.backgroundSize };
    };
    return {
      backdrop: read(".sketchbook-backdrop"),
      grain: read(".sketchbook-paper-grain"),
      washTop: read(".sketchbook-wash--top"),
      washBottom: read(".sketchbook-wash--bottom"),
      routine: read(".home-routine-card"),
      tree: read(".home-tree-hero"),
      drawing: read(".home-drawing-card")
    };
  });
}

/** Freezes motion and hides decoration so that only the paper itself is painted. */
async function stillPaper(page: Page) {
  await page.addStyleTag({
    content:
      "*,*::before,*::after{animation:none!important;transition:none!important}" +
      ".sketchbook-snowfall,.sketchbook-doodle{display:none!important}"
  });
  await page.evaluate(() => document.fonts.ready);
}

/** Tone drift (CIE L* spread of `cell`px patch averages) and brightest pixel of a screenshot. */
async function paintStats(page: Page, png: Buffer, cell: number) {
  return page.evaluate(
    async ({ data, cell }) => {
      const image = new Image();
      image.src = `data:image/png;base64,${data}`;
      await image.decode();
      const canvas = document.createElement("canvas");
      canvas.width = image.width;
      canvas.height = image.height;
      const context = canvas.getContext("2d")!;
      context.drawImage(image, 0, 0);
      const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data;
      const linear = (v: number) => {
        const c = v / 255;
        return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
      };
      const luminance = (r: number, g: number, b: number) =>
        0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b);
      const lightness = (y: number) => (y > 0.008856 ? 116 * Math.cbrt(y) - 16 : 903.3 * y);

      let brightest = 0;
      for (let q = 0; q < pixels.length; q += 4) {
        brightest = Math.max(brightest, luminance(pixels[q]!, pixels[q + 1]!, pixels[q + 2]!));
      }
      let low = Infinity;
      let high = -Infinity;
      for (let y = 0; y + cell <= canvas.height; y += cell) {
        for (let x = 0; x + cell <= canvas.width; x += cell) {
          let r = 0;
          let g = 0;
          let b = 0;
          for (let j = 0; j < cell; j++) {
            for (let i = 0; i < cell; i++) {
              const q = ((y + j) * canvas.width + x + i) * 4;
              r += pixels[q]!;
              g += pixels[q + 1]!;
              b += pixels[q + 2]!;
            }
          }
          const area = cell * cell;
          const l = lightness(luminance(r / area, g / area, b / area));
          low = Math.min(low, l);
          high = Math.max(high, l);
        }
      }
      return { drift: high - low, brightest };
    },
    { data: png.toString("base64"), cell }
  );
}

function hexLuminance(hex: string) {
  const n = parseInt(hex.slice(1), 16);
  const linear = (v: number) => {
    const c = v / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * linear(n >> 16) + 0.7152 * linear((n >> 8) & 255) + 0.0722 * linear(n & 255);
}

const TRANSPARENT = "rgba(0, 0, 0, 0)";
const hatch = (angle: number, gap: number, width: number, color: string) =>
  `repeating-linear-gradient(${angle}deg, ${TRANSPARENT} 0px, ${TRANSPARENT} ${gap}px, ${color} ${gap}px, ${color} ${width}px)`;
const corner = (at: string, color: string, stop: number) =>
  `radial-gradient(circle${at}, ${color} 0%, ${TRANSPARENT} ${stop}%)`;
const grainLayers = (dot: string, line: string) => [
  `radial-gradient(${dot} 1px, ${TRANSPARENT} 1px)`,
  `radial-gradient(${dot} 0.85px, ${TRANSPARENT} 0.85px)`,
  hatch(-28, 28, 29, line),
  hatch(64, 46, 47, line)
];
const SHEEN = corner(" at 92% 14%", "rgba(255, 255, 255, 0.22)", 48);

// Light backgrounds as they were before the dark themes moved to flat paper (AC-DS12)
const LIGHT_BACKGROUNDS = {
  daylight: {
    backdrop: "linear-gradient(rgb(251, 246, 233) 0%, rgb(245, 236, 215) 52%, rgb(251, 246, 233) 100%)",
    dot: "rgba(139, 94, 60, 0.08)",
    line: "rgba(139, 94, 60, 0.043)",
    washTop: "rgba(87, 184, 107, 0.12)",
    washBottom: "rgba(242, 201, 76, 0.14)",
    treeWash: "rgba(87, 184, 107, 0.12)",
    treeHatch: "rgba(67, 142, 78, 0.067)",
    treeColor: "rgb(255, 253, 247)"
  },
  "christmas-daylight": {
    backdrop: "linear-gradient(rgb(249, 247, 241) 0%, rgb(242, 236, 224) 52%, rgb(249, 247, 241) 100%)",
    dot: "rgba(107, 98, 91, 0.08)",
    line: "rgba(107, 98, 91, 0.043)",
    washTop: "rgba(30, 107, 67, 0.11)",
    washBottom: "rgba(198, 58, 58, 0.1)",
    treeWash: "rgb(253, 226, 226)",
    treeHatch: "rgba(198, 58, 58, 0.06)",
    treeColor: "rgb(255, 253, 249)"
  }
} as const;

test.describe("Paper surfaces & compact Home layout (AC-DS9..DS13)", () => {
  test.beforeEach(async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
  });

  for (const theme of DARK_THEMES) {
    test(`AC-DS9 ${theme}: backdrop is flat textured paper`, async ({ page }) => {
      await selectTheme(page, theme, 100);
      const bg = await readBackgrounds(page);
      const paper = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);

      expect(bg.backdrop.layers).toEqual([]);
      expect(bg.backdrop.color).toBe(paper);
      expect(bg.washTop.layers).toEqual([]);
      expect(bg.washBottom.layers).toEqual([]);
      expect(bg.grain.layers).toHaveLength(1);
      expect(bg.grain.layers[0]).toMatch(/^url\(".*paper-tooth[^"]*\.webp"\)$/);
      expect(bg.grain.size).toBe("256px 256px");

      const tile = /url\("(.*)"\)/.exec(bg.grain.layers[0]!)![1]!;
      expect((await page.request.get(tile)).status()).toBe(200);
      expect(await (await page.request.get("/sw.js")).text()).toContain(tile.split("/").pop()!);
    });

    test(`AC-DS10 ${theme}: cards have no glow and every sheet has one even tone`, async ({ page }) => {
      await selectTheme(page, theme, 100);
      const images = await page
        .locator(HOME_CARDS)
        .evaluateAll((cards) => cards.map((card) => getComputedStyle(card).backgroundImage));
      expect(images.length).toBeGreaterThanOrEqual(4);
      for (const image of images) {
        expect.soft(image).not.toContain("radial-gradient");
        expect.soft(image).toContain("paper-tooth");
      }
      const buttonImages = await page
        .locator("button:not(.home-tree-hero):not(.home-drawing-card)")
        .evaluateAll((buttons) => buttons.map((b) => getComputedStyle(b).backgroundImage));
      expect(buttonImages.filter((image) => image.includes("url("))).toEqual([]);

      await stillPaper(page);
      const hideShell = await page.addStyleTag({ content: ".app-shell{visibility:hidden}" });
      const pageStats = await paintStats(page, await page.screenshot(), 50);
      await hideShell.evaluate((node) => (node as HTMLElement).remove());
      expect.soft(pageStats.drift, "page tone drift (L*)").toBeLessThanOrEqual(2);
    });

    test(`AC-DS10/DS11 ${theme}: painted card tone is even and muted text stays readable`, async ({ page }) => {
      await selectTheme(page, theme, 100);
      await stillPaper(page);
      const muted = await page.evaluate(() =>
        getComputedStyle(document.documentElement).getPropertyValue("--color-ink-muted").trim()
      );
      const cards = await page.locator(HOME_CARDS).all();
      expect(cards.length).toBeGreaterThanOrEqual(4);

      for (const [index, card] of cards.entries()) {
        await card.evaluate((el) => el.setAttribute("data-paint-probe", ""));
        const hideContents = await page.addStyleTag({
          content: "[data-paint-probe] *{visibility:hidden!important}"
        });
        await card.scrollIntoViewIfNeeded();
        const box = (await card.boundingBox())!;
        const stats = await paintStats(
          page,
          await page.screenshot({
            clip: { x: box.x + 10, y: box.y + 14, width: box.width - 20, height: box.height - 24 }
          }),
          24
        );
        await hideContents.evaluate((node) => (node as HTMLElement).remove());
        await card.evaluate((el) => el.removeAttribute("data-paint-probe"));

        const contrast = (hexLuminance(muted) + 0.05) / (stats.brightest + 0.05);
        expect.soft(stats.drift, `card ${index} tone drift (L*)`).toBeLessThanOrEqual(2);
        expect.soft(contrast, `card ${index} muted text contrast`).toBeGreaterThanOrEqual(4.5);
      }
    });
  }

  for (const theme of ["daylight", "christmas-daylight"] as const) {
    test(`AC-DS12 ${theme}: light backgrounds are unchanged`, async ({ page }) => {
      await selectTheme(page, theme, 100);
      const want = LIGHT_BACKGROUNDS[theme];
      const bg = await readBackgrounds(page);

      expect(bg.backdrop.layers).toEqual([want.backdrop]);
      expect(bg.grain.layers).toEqual(grainLayers(want.dot, want.line));
      expect(bg.grain.size).toBe("38px 38px, 54px 54px, 100% 100%, 100% 100%");
      expect(bg.washTop.layers).toEqual([corner("", want.washTop, 68)]);
      expect(bg.washBottom.layers).toEqual([corner("", want.washBottom, 68)]);
      expect(bg.routine.color).toBe("rgb(255, 242, 230)");
      expect(bg.routine.layers).toEqual([SHEEN, hatch(-32, 15, 17, want.line)]);
      expect(bg.tree.color).toBe(want.treeColor);
      expect(bg.tree.layers).toEqual([
        corner(" at 88% 12%", want.treeWash, 55),
        hatch(-32, 14, 16, want.treeHatch)
      ]);
      expect(bg.drawing.color).toBe("rgb(242, 235, 252)");
      expect(bg.drawing.layers).toEqual([
        corner(" at 12% 85%", want.washBottom, 55),
        hatch(-32, 14, 16, want.line)
      ]);
    });
  }

  for (const theme of ALL_THEME_KEYS) {
    test(`AC-DS13 ${theme}: one-line header and star pill beside the step count`, async ({ page }) => {
      await selectTheme(page, theme, 100);
      const layout = await page.evaluate(() => {
        const middle = (el: Element) => {
          const r = el.getBoundingClientRect();
          return r.top + r.height / 2;
        };
        const brand = document.querySelector(".app-brand")!;
        const actions = document.querySelector(".app-header-actions")!;
        return {
          headerOffset: Math.abs(middle(brand) - middle(actions)),
          actionRows: new Set(Array.from(actions.querySelectorAll("button"), (b) => Math.round(middle(b)))).size,
          pills: Array.from(document.querySelectorAll(".home-routine-card"), (card) => {
            const pill = card.querySelector(".home-routine-star-pill")!;
            const meta = card.querySelector(".home-routine-meta")!;
            const title = card.querySelector(".home-routine-title")!.getBoundingClientRect();
            return {
              offset: Math.abs(middle(pill) - middle(meta)),
              belowTitle: pill.getBoundingClientRect().top >= title.bottom - 1
            };
          })
        };
      });

      expect(layout.headerOffset, "brand and header buttons share one line").toBeLessThanOrEqual(2);
      expect(layout.actionRows).toBe(1);
      expect(layout.pills.length).toBe(2);
      for (const pill of layout.pills) {
        expect(pill.offset, "star pill shares the step-count line").toBeLessThanOrEqual(2);
        expect(pill.belowTitle).toBe(true);
      }
    });
  }
});

test("AC-RP2: Start stays on screen while the preview's steps scroll", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 640 });
  await page.goto("/");
  await page.getByRole("button", { name: /preview morning preschool/i }).click();
  await expect(page.getByTestId("routine-preview-start-btn")).toBeInViewport({ ratio: 1 });
});

for (const scale of [100, 200]) {
  test(`AC-RP5: choosing a finish time moves nothing at ${scale}% text`, async ({ page }) => {
    await page.clock.setFixedTime(new Date(2027, 0, 4, 12, 0, 0));
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await page.evaluate((pct) => {
      document.documentElement.style.fontSize = `${pct}%`;
    }, scale);
    await page.getByRole("button", { name: /preview morning preschool/i }).click();

    const layout = () =>
      page.evaluate(() =>
        Array.from(
          document.querySelectorAll<HTMLElement>(
            ".routine-preview-goal-btn, .routine-preview-step"
          )
        ).map((el) =>
          // Layout box, so the tap animation on the pressed button is not counted.
          [el.offsetLeft, el.offsetTop, el.offsetWidth, el.offsetHeight].join(",")
        )
      );

    const before = await layout();
    for (const choice of ["none", "onTime"]) {
      await page.getByTestId(`routine-preview-goal-${choice}`).click();
      expect(await layout(), `layout after choosing ${choice}`).toEqual(before);
    }
  });
}
