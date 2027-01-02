// Saves a local copy of the built app and makes a mock-up from its real HTML.
// Run from the repo root after `pnpm build`:
//   node .agents/skills/rootines-ddd-wcag/capture-mockup.mjs [change.mjs] [extra output folder]
// Without a change file it only saves the build. The copy goes to
// Rootines-local-build/ beside the main checkout, outside git.
// A change file exports:
//   open(page)        Playwright steps to reach the screen
//   change()          runs in the page; edits the DOM to add the new elements
//   states            [[value, label], ...] for the State switch
//   apply(state)      runs in the mock-up; shows that state
import { createServer } from "node:http";
import { cpSync, existsSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { execFileSync } from "node:child_process";
import { dirname, extname, join, resolve } from "node:path";
import { pathToFileURL } from "node:url";

const repo = process.cwd();
const changeFile = process.argv[2] && resolve(process.argv[2]);
const gitDir = resolve(repo, execFileSync("git", ["rev-parse", "--git-common-dir"], { cwd: repo, encoding: "utf8" }).trim());
const extra = process.argv[3] && resolve(process.argv[3]);
const dist = join(repo, "web", "dist");
if (!existsSync(dist)) throw new Error(`No build at ${dist}. Run pnpm build first.`);

const app = join(dirname(dirname(gitDir)), "Rootines-local-build", "app");
rmSync(app, { recursive: true, force: true });
cpSync(dist, app, { recursive: true });

const types = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".webp": "image/webp", ".png": "image/png", ".woff2": "font/woff2" };
if (!changeFile) {
  console.log(`Saved build to ${app}`);
  process.exit(0);
}
const feature = await import(pathToFileURL(changeFile));

const server = createServer((request, response) => {
  let file = join(app, decodeURIComponent(new URL(request.url, "http://x").pathname));
  if (!file.startsWith(app) || !existsSync(file) || statSync(file).isDirectory()) file = join(app, "index.html");
  response.writeHead(200, { "content-type": types[extname(file)] ?? "application/octet-stream" });
  response.end(readFileSync(file));
});
await new Promise((done) => server.listen(0, "127.0.0.1", done));

const { chromium } = createRequire(join(repo, "web", "package.json"))("@playwright/test");
const browser = await chromium.launch({ channel: "chromium" });
const page = await (await browser.newContext({ viewport: { width: 360, height: 800 }, permissions: ["notifications"], serviceWorkers: "block" })).newPage();
await page.goto(`http://127.0.0.1:${server.address().port}/`);
await feature.open(page);
await page.waitForTimeout(800);
await page.evaluate(feature.change);

const html = await page.evaluate(({ states, apply }) => {
  document.querySelectorAll("script").forEach((script) => script.remove());
  const select = (id, label, options) => `<label>${label} <select id="${id}">${options.map(([value, text]) => `<option value="${value}">${text}</option>`).join("")}</select></label>`;
  document.body.insertAdjacentHTML("afterbegin", `
    <details id="mock-controls"><summary>Mock-up controls</summary>
      ${select("mock-theme", "Theme", [["daylight", "Daylight"], ["bedtime-dark", "Bedtime Dark"], ["christmas-daylight", "Christmas Daylight"], ["christmas-dark", "Christmas Dark"]])}
      ${select("mock-state", "State", states)}
      ${select("mock-text", "Text size", [["100", "100%"], ["200", "200%"]])}
    </details>`);
  document.head.insertAdjacentHTML("beforeend", `<style>
    #mock-controls { position: fixed; z-index: 100000; right: 4px; bottom: 4px; max-width: calc(100% - 8px); padding: 0 8px; font: 14px system-ui, sans-serif; background: #fff; color: #222; border: 2px solid #222; border-radius: 8px; }
    #mock-controls summary { min-height: 48px; display: flex; align-items: center; }
    #mock-controls label { display: block; margin-bottom: 8px; }
    #mock-controls select { max-width: 100%; min-height: 48px; }
  </style>`);
  document.body.insertAdjacentHTML("beforeend", `<script>
    const apply = ${apply};
    const $ = (id) => document.getElementById(id);
    const update = () => {
      document.documentElement.dataset.theme = $("mock-theme").value;
      document.documentElement.style.fontSize = $("mock-text").value + "%";
      apply($("mock-state").value);
    };
    $("mock-controls").addEventListener("change", update);
    update();
    // On a desktop, show the page in a 360px frame so the app's own media queries apply.
    if (self === top && innerWidth >= 600) {
      document.body.innerHTML = '<iframe title="Mock-up at 360px" width="360" height="800" style="display:block;margin:16px auto;border:2px solid #222"></iframe>';
      document.body.firstChild.src = location.href;
    }
  <\/script>`);
  return "<!doctype html>\n" + document.documentElement.outerHTML;
}, { states: feature.states, apply: feature.apply.toString() });

await browser.close();
server.close();
writeFileSync(join(app, "mockup.html"), html);
if (extra) {
  cpSync(join(app, "assets"), join(extra, "assets"), { recursive: true });
  writeFileSync(join(extra, "mockup.html"), html);
}
console.log(`Saved build and mock-up to ${app}`);
