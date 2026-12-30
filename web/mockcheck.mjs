import { chromium } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
import { pathToFileURL } from "node:url";
const b = await chromium.launch();
const p = await (await b.newContext({ viewport: { width: 360, height: 800 } })).newPage();
await p.goto(pathToFileURL("../.mockup/index.html").href);
for (const t of ["daylight","bedtime-dark","christmas-daylight","christmas-dark"]) for (const s of ["new","out","blocked"]) for (const z of ["100","200"]) {
  for (const v of [t,s,z]) await p.click(`[data-v="${v}"]`);
  const m = await p.evaluate(() => ({ over: document.documentElement.scrollWidth - innerWidth, h: Math.round(document.querySelector(".modal-sheet").getBoundingClientRect().height), small: [...document.querySelectorAll(".phone button")].filter(e => { const r = e.getBoundingClientRect(); return r.height < 48 || r.width < 48; }).length, clip: [...document.querySelectorAll(".phone *")].filter(e => e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).display !== "inline").map(e=>e.className) }));
  const a = await new AxeBuilder({ page: p }).withTags(["wcag2a","wcag2aa","wcag21a","wcag21aa"]).include(".phone").analyze();
  console.log(t, s, z, JSON.stringify(m), "axe:", a.violations.map(v => v.id + ":" + v.nodes[0].target).join(",") || 0);
}
for (const v of ["daylight","new","100"]) await p.click(`[data-v="${v}"]`);
const H = () => p.evaluate(() => Math.round(document.querySelector(".modal-sheet").getBoundingClientRect().height));
console.log("same switches on: compact", await H()); await p.locator(".modal-sheet").screenshot({ path: "../.mockup/light.png" });
await p.click('[data-v="first"]'); console.log("first", await H());
await p.click('[data-v="compact"]'); await p.click('[data-v="bedtime-dark"]'); await p.locator(".modal-sheet").screenshot({ path: "../.mockup/dark.png" });
await p.click('[data-k="remind"]'); console.log("compact, reminders off", await H());
await b.close();
