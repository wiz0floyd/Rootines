import fs from "node:fs";
import path from "node:path";
import { ALL_THEME_KEYS } from "@rootines/domain";
import { describe, expect, it } from "vitest";

const read = (relative: string): string =>
  fs.readFileSync(path.resolve(process.cwd(), relative), "utf-8");

const readTemplate = (): string =>
  read("../.agents/skills/rootines-ddd-wcag/mockup-template.html");

/** `--color-*` declarations in the first rule whose selector contains `selector`. */
function colorTokens(css: string, selector: string): Record<string, string> {
  const start = css.indexOf(selector);
  expect(start, `Missing theme block ${selector}`).toBeGreaterThanOrEqual(0);
  const open = css.indexOf("{", start);
  const body = css.slice(open + 1, css.indexOf("}", open));
  return Object.fromEntries(
    [...body.matchAll(/(--color-[\w-]+):\s*([^;]+);/g)].map((m) => [m[1]!, m[2]!.trim()])
  );
}

describe("mock-up template", () => {
  it.each(ALL_THEME_KEYS)("uses the app's current colors in %s", (theme) => {
    const appCss = read("src/styles/tokens.css");
    const app = {
      ...colorTokens(appCss, ':root[data-theme="daylight"]'),
      ...colorTokens(appCss, `:root[data-theme="${theme}"]`)
    };
    const mock = colorTokens(readTemplate(), `:root[data-mock-theme="${theme}"]`);

    expect(Object.keys(mock).length).toBeGreaterThan(0);
    for (const [name, value] of Object.entries(mock)) {
      expect(value, `${theme} ${name}`).toBe(app[name]);
    }
  });

  it("fills the phone screen and frames the mock-up at 360px only on wide screens", () => {
    const html = readTemplate();
    expect(html).toContain('<meta name="viewport" content="width=device-width, initial-scale=1">');
    const [phoneCss, wideCss] = html.split("@media (min-width: 600px)");
    expect(phoneCss).toMatch(/\.screen\s*\{[^}]*width:\s*100%;/);
    expect(phoneCss).not.toMatch(/\.screen\s*\{[^}]*(max-width|border|margin)/);
    expect(wideCss).toMatch(/\.screen\s*\{[^}]*width:\s*360px;/);
  });
});
