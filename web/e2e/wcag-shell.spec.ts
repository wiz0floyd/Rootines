import { test, expect, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ALL_THEME_KEYS, APP_IDENTITY, type ThemeKey } from "@rootines/domain";

async function assertTouchTargetsAndNoOverlap(page: Page) {
  const results = await page.evaluate(() => {
    const interactive = Array.from(
      document.querySelectorAll<HTMLElement>(
        'button, a[href], [role="switch"], input, select, textarea'
      )
    ).filter((el) => {
      const style = window.getComputedStyle(el);
      if (style.display === "none" || style.visibility === "hidden") return false;
      // Skip sr-only skip links when unfocused
      if (el.classList.contains("skip-link")) return false;
      const rect = el.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    });

    const tooSmall: Array<{ label: string; width: number; height: number }> = [];
    const rects = interactive.map((el) => {
      const r = el.getBoundingClientRect();
      const label =
        el.getAttribute("aria-label") ||
        el.textContent?.trim().slice(0, 40) ||
        el.tagName;
      if (r.width < 47.5 || r.height < 47.5) {
        tooSmall.push({
          label,
          width: Math.round(r.width * 10) / 10,
          height: Math.round(r.height * 10) / 10
        });
      }
      return { el, label, r };
    });

    const overlaps: Array<{ a: string; b: string }> = [];
    for (let i = 0; i < rects.length; i++) {
      for (let j = i + 1; j < rects.length; j++) {
        const a = rects[i]!;
        const b = rects[j]!;
        if (a.el.contains(b.el) || b.el.contains(a.el)) continue;
        const xOverlap = Math.min(a.r.right, b.r.right) - Math.max(a.r.left, b.r.left);
        const yOverlap = Math.min(a.r.bottom, b.r.bottom) - Math.max(a.r.top, b.r.top);
        if (xOverlap > 1 && yOverlap > 1) {
          overlaps.push({ a: a.label, b: b.label });
        }
      }
    }

    const overflowX = document.documentElement.scrollWidth - window.innerWidth;
    return { count: rects.length, tooSmall, overlaps, overflowX };
  });

  expect(results.count).toBeGreaterThan(0);
  expect(results.tooSmall, "All interactive controls must be >= 48x48px").toEqual([]);
  expect(results.overlaps, "No interactive controls may overlap").toEqual([]);
  expect(results.overflowX, "No horizontal overflow allowed").toBeLessThanOrEqual(0);
}

async function selectTheme(page: Page, theme: ThemeKey) {
  await page.evaluate((t) => {
    window.localStorage.setItem("rootines.theme", t);
  }, theme);
  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", theme);
}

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
});

test.describe("Phase 1 WCAG 2.1 Level AA Shell Audits (AC-P1S4, AC-P1S5)", () => {
  const viewports = [
    { name: "compact-360px", width: 360, height: 800, fontScalePercent: 100 },
    { name: "iphone-375px", width: 375, height: 812, fontScalePercent: 100 },
    { name: "compact-360px-200pct-text", width: 360, height: 800, fontScalePercent: 200 }
  ] as const;

  for (const vp of viewports) {
    for (const theme of ALL_THEME_KEYS) {
      test(`${vp.name} / ${theme}: zero axe-core WCAG 2.1 AA violations, >=48px targets, zero overflow`, async ({
        page
      }) => {
        await page.setViewportSize({ width: vp.width, height: vp.height });
        await page.goto("/");
        await selectTheme(page, theme);

        if (vp.fontScalePercent !== 100) {
          await page.evaluate((pct) => {
            document.documentElement.style.fontSize = `${pct}%`;
          }, vp.fontScalePercent);
        }

        const axeResults = await new AxeBuilder({ page })
          .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
          .analyze();

        expect(axeResults.violations).toEqual([]);
        await assertTouchTargetsAndNoOverlap(page);
      });
    }
  }
});
