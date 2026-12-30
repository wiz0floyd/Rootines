import { test as base, expect, type Browser, type BrowserContext, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { createClient, type SupabaseClient } from "@supabase/supabase-js";

const url = process.env.SUPABASE_URL ?? "";
const anonKey = process.env.SUPABASE_ANON_KEY ?? "";
if (!/^http:\/\/(127\.0\.0\.1|localhost)[:/]/.test(url)) {
  throw new Error("These tests create accounts and data. Point SUPABASE_URL at a local stack.");
}

const PASSWORD = "correct-horse-battery";

interface Phone {
  context: BrowserContext;
  page: Page;
  errors: string[];
}

interface Family {
  mom: Phone;
  dad: Phone;
  /** The database as Mom sees it, through the same row security as the app. */
  db: SupabaseClient;
  householdId: string;
}

const stars = (page: Page, count: number) =>
  page.locator(".home-tree-star-pill", { hasText: new RegExp(`\\b${count} stars?\\b`) });

async function passParentGate(page: Page) {
  const question = (await page.getByTestId("parent-gate-question").textContent()) ?? "";
  const [a, b] = question.match(/\d+/g)!.map(Number);
  await page
    .getByTestId("parent-gate-modal")
    .getByRole("button", { name: String(a! + b!), exact: true })
    .click();
}

async function openParentsCorner(page: Page) {
  await page.getByTestId("home-tree-progress-button").click();
  await page.getByRole("button", { name: /parents: adjust stars & tools/i }).click();
  await passParentGate(page);
  await expect(page.getByRole("heading", { level: 1, name: "Parents Corner" })).toBeVisible();
}

/** Every theme at 360px, normal and double text: axe, 48px targets, nothing cut off sideways. */
async function auditEverywhere(page: Page, selector: string) {
  await page.setViewportSize({ width: 360, height: 800 });
  const original = await page.evaluate(() => document.documentElement.dataset.theme);
  for (const theme of ["daylight", "bedtime-dark", "christmas-daylight", "christmas-dark"]) {
    for (const scale of ["100%", "200%"]) {
      await page.evaluate(
        ([t, s]) => {
          document.documentElement.dataset.theme = t!;
          document.documentElement.style.fontSize = s!;
        },
        [theme, scale]
      );
      const where = `${selector} / ${theme} / ${scale}`;
      const { violations } = await new AxeBuilder({ page })
        .include(selector)
        .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
        .analyze();
      expect(violations.map((v) => [v.id, v.nodes.map((n) => n.failureSummary)]), where).toEqual([]);
      const problems = await page.locator(selector).evaluate((root) => {
        const small = [...root.querySelectorAll("button")]
          .filter((b) => b.getBoundingClientRect().width < 47.5 || b.getBoundingClientRect().height < 47.5)
          .map((b) => `small: ${b.textContent}`);
        const wide = [root, ...root.querySelectorAll("*:not(.visually-hidden)")]
          .filter((e) => e.scrollWidth > e.clientWidth + 1 && e.clientWidth > 1 && getComputedStyle(e).display !== "inline")
          .map((e) => `cut off by ${e.scrollWidth - e.clientWidth}px: ${e.className}`);
        const page = document.documentElement;
        return [...small, ...wide, ...(page.scrollWidth > window.innerWidth ? ["page overflows"] : [])];
      });
      expect(problems, where).toEqual([]);
    }
  }
  await page.evaluate((t) => {
    document.documentElement.dataset.theme = t!;
    document.documentElement.style.fontSize = "";
  }, original);
}
const goHome = (page: Page) => page.getByRole("button", { name: "Back to Home" }).click();

async function newPhone(browser: Browser, email: string, name: string): Promise<Phone> {
  const context = await browser.newContext({ viewport: { width: 375, height: 812 } });
  const page = await context.newPage();
  const errors: string[] = [];
  page.on("pageerror", (err) => errors.push(err.message));
  await page.goto("/");
  await openParentsCorner(page);
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByLabel(/display name/i).fill(name);
  await page.getByRole("button", { name: "Sign Up", exact: true }).click();
  await expect(page.getByRole("button", { name: "Leave Household" })).toBeVisible();
  return { context, page, errors };
}

const test = base.extend<{ family: Family }>({
  family: async ({ browser }, use, info) => {
    const id = `${Date.now()}-${info.workerIndex}-${Math.random().toString(36).slice(2, 7)}`;
    const mom = await newPhone(browser, `mom-${id}@example.com`, "Mom");
    const db = createClient(url, anonKey, { auth: { persistSession: false } });
    await db.auth.signInWithPassword({ email: `mom-${id}@example.com`, password: PASSWORD });
    const { data: household } = await db.from("households").select("id, join_code").single();
    await goHome(mom.page);

    const dad = await newPhone(browser, `dad-${id}@example.com`, "Dad");
    await dad.page.getByPlaceholder("ABC234").fill(household!.join_code);
    await dad.page.getByRole("button", { name: "Join Household" }).click();
    await expect
      .poll(async () => (await db.from("household_members").select("user_id").eq("household_id", household!.id)).data?.length)
      .toBe(2);
    await goHome(dad.page);
    await expect(dad.page.getByRole("button", { name: "Start Morning Preschool" })).toBeVisible();

    await use({ mom, dad, db, householdId: household!.id });

    expect([...mom.errors, ...dad.errors], "uncaught page errors").toEqual([]);
    await Promise.all([mom.context.close(), dad.context.close()]);
  }
});

const ledger = async ({ db, householdId }: Family) =>
  (await db.from("star_ledger").select("kind, state, on_time, hold_reason, on_time_delta, recorded_by_name").eq("household_id", householdId).order("created_at")).data!;
const child = async ({ db, householdId }: Family) =>
  (await db.from("children").select("*").eq("household_id", householdId).single()).data!;

/** AC-RL18, checked against the real tables after every scenario. */
async function expectCountersMatchLedger(family: Family) {
  const [entries, row] = [await ledger(family), await child(family)];
  const counted = entries.filter((e) => e.state === "counted").reduce((n, e) => n + e.on_time_delta, 0);
  expect(row.on_time_completions).toBe(row.opening_on_time + counted);
}

async function startRun(page: Page, title = "Morning Preschool") {
  await page.getByRole("button", { name: `Start ${title}` }).click();
  const prompt = page.getByTestId("start-deadline-prompt-sheet");
  const clock = page.getByTestId("timer-clock");
  await expect(prompt.or(clock).first()).toBeVisible();
  if (await prompt.isVisible()) {
    await prompt.getByRole("button", { name: /run without clock goal/i }).click();
  }
  await expect(clock).toBeVisible();
}

async function finishRun(page: Page) {
  const done = page.getByRole("button", { name: "Done Step", exact: true });
  const headline = page.locator(".celebration-headline");
  while (!(await headline.isVisible())) {
    await done.click({ timeout: 3_000 }).catch(() => {});
  }
  await expect(headline).toContainText("Golden Star");
}

async function runRoutine(page: Page, title?: string) {
  await startRun(page, title);
  await finishRun(page);
  await goHome(page);
}

test("a watched finish counts once and both phones agree (AC-RL1, AC-RL4, AC-RL17)", async ({ family }) => {
  const { mom, dad } = family;
  await startRun(mom.page);
  await dad.page.getByRole("button", { name: "Resume Morning Preschool" }).click();
  await expect(dad.page.getByTestId("timer-clock")).toBeVisible();

  await finishRun(mom.page);
  await expect(dad.page.locator(".celebration-headline")).toContainText("Golden Star");
  await goHome(dad.page);
  await goHome(mom.page);

  for (const { page } of [mom, dad]) await expect(stars(page, 1)).toBeVisible();
  await expect.poll(() => ledger(family)).toHaveLength(1);
  expect(await ledger(family)).toMatchObject([{ kind: "run", state: "counted", on_time: true }]);
  expect(await child(family)).toMatchObject({ on_time_completions: 1, total_completions: 1 });
  await expectCountersMatchLedger(family);
});

test("offline finishes at the same time are held until one parent decides (AC-RL2, AC-RL3, AC-RL5, AC-RL6)", async ({ family }) => {
  test.slow();
  const { mom, dad } = family;
  await mom.context.setOffline(true);
  await dad.context.setOffline(true);
  await Promise.all([startRun(mom.page), startRun(dad.page)]);
  await Promise.all([finishRun(mom.page), finishRun(dad.page)]);
  await Promise.all([goHome(mom.page), goHome(dad.page)]);
  await runRoutine(dad.page, "Bedtime Routine");
  await expect(stars(mom.page, 1)).toBeVisible();
  await expect(stars(dad.page, 2)).toBeVisible();

  await mom.context.setOffline(false);
  await expect.poll(async () => (await ledger(family)).length).toBe(1);
  await dad.context.setOffline(false);

  // Morning Preschool overlapped on two phones: one counts, one waits for a parent
  await expect.poll(async () => (await ledger(family)).length).toBe(3);
  expect((await ledger(family)).map((e) => [e.state, e.hold_reason]).sort()).toEqual([
    ["counted", null],
    ["counted", null],
    ["held", "overlap"]
  ]);
  for (const { page } of [mom, dad]) {
    await expect(stars(page, 2)).toBeVisible();
    await expect(page.getByRole("heading", { name: "1 finish needs a grown-up" })).toBeVisible();
  }
  await expectCountersMatchLedger(family);

  await auditEverywhere(mom.page, '[data-testid="star-check-card"]');
  await mom.page.getByRole("button", { name: "Check stars" }).click();
  await passParentGate(mom.page);
  const sheet = mom.page.getByTestId("star-check-sheet");
  await expect(sheet).toContainText("Another Morning Preschool was already counted for the same time.");
  await expect(sheet).toContainText("from Dad’s phone");
  await auditEverywhere(mom.page, '[data-testid="star-check-sheet"]');
  await sheet.getByRole("button", { name: /^Count it/ }).click();
  await expect(sheet).toContainText("All checked. Kiddo has 3 ★.");
  await auditEverywhere(mom.page, '[data-testid="star-check-sheet"]');

  // Dad did nothing: his alert clears and his stars follow
  await expect(dad.page.getByTestId("star-check-card")).toBeHidden();
  await expect(stars(dad.page, 3)).toBeVisible();
  await expectCountersMatchLedger(family);
});

test("a second offline claim of one tree is dropped with a notice (AC-RL9)", async ({ family }) => {
  const { mom, dad } = family;
  await runRoutine(mom.page);
  await expect(stars(dad.page, 1)).toBeVisible();
  await openParentsCorner(mom.page);
  await mom.page.getByLabel("Incentive / Reward").fill("Zoo trip");
  await mom.page.getByLabel("Custom star goal").fill("1");
  await mom.page.getByRole("button", { name: "Save Incentive" }).click();
  await expect.poll(async () => (await child(family)).tree_incentive_title).toBe("Zoo trip");
  await goHome(mom.page);

  const phones = [mom, dad];
  for (const { page } of phones) await expect(page.getByText("Zoo trip").first()).toBeVisible();
  for (const { context } of phones) await context.setOffline(true);
  for (const { page } of phones) {
    await page.getByTestId("home-tree-progress-button").click();
    await page.getByRole("button", { name: /claim/i }).first().click();
    await passParentGate(page);
    await page.getByRole("dialog").getByRole("button", { name: /plant/i }).first().click();
    await expect(page.getByText(/Fresh Tiny Sprout planted/)).toBeVisible();
    await page.getByRole("button", { name: "Close dialog" }).click();
    await expect(stars(page, 0)).toBeVisible();
  }
  await mom.context.setOffline(false);
  await expect.poll(async () => (await child(family)).tree_number).toBe(2);
  await dad.context.setOffline(false);

  await dad.page.getByRole("button", { name: "Check stars" }).click();
  await passParentGate(dad.page);
  const sheet = dad.page.getByTestId("star-check-sheet");
  await expect(sheet).toContainText("Kiddo’s tree was claimed on another phone first.");
  await sheet.getByRole("button", { name: /^OK, got it/ }).click();
  await sheet.getByRole("button", { name: "Back to Home" }).click();
  await expect(mom.page.getByTestId("star-check-card")).toBeHidden();
  const row = await child(family);
  expect(row).toMatchObject({ on_time_completions: 0, tree_number: 2 });
  expect(row.tree_grove_history).toHaveLength(1);
  await expectCountersMatchLedger(family);
});

test("leaving with an unsent star warns first (AC-RL7)", async ({ family }) => {
  const { mom, dad } = family;
  await dad.context.setOffline(true);
  await runRoutine(dad.page);
  await openParentsCorner(dad.page);
  await dad.page.getByRole("button", { name: "Leave Household" }).click();
  await dad.page.getByRole("button", { name: "Confirm Leave Household" }).click();
  const warning = dad.page.getByRole("alertdialog", { name: "Unsent changes" });
  await expect(warning).toContainText("1 change hasn’t been sent");
  await expect(warning).toContainText("This phone is offline.");
  await auditEverywhere(dad.page, '[role="alertdialog"]');
  await warning.getByRole("button", { name: "Stay and try again" }).click();

  await dad.context.setOffline(false);
  await expect.poll(async () => (await child(family)).on_time_completions).toBe(1);
  await dad.page.getByRole("button", { name: "Leave Household" }).click();
  await dad.page.getByRole("button", { name: "Confirm Leave Household" }).click();
  await expect(dad.page.getByText(/^Left household/)).toBeVisible();
  await expect(stars(mom.page, 1)).toBeVisible();
  await expectCountersMatchLedger(family);
});

test("an unsent star survives closing the app offline (AC-RL13, AC-RL19)", async ({ family }) => {
  const { mom, dad } = family;
  await mom.page.evaluate(() => navigator.serviceWorker.ready.then(() => true));
  await mom.page.reload();
  await expect(mom.page.getByRole("button", { name: "Start Morning Preschool" })).toBeVisible();

  await mom.context.setOffline(true);
  await runRoutine(mom.page);
  await expect(stars(mom.page, 1)).toBeVisible();

  await mom.page.close();
  mom.page = await mom.context.newPage();
  await mom.page.goto("/");
  await expect(stars(mom.page, 1)).toBeVisible();
  await runRoutine(mom.page, "Bedtime Routine");
  await expect(stars(mom.page, 2)).toBeVisible();
  expect(await ledger(family)).toEqual([]);

  await mom.context.setOffline(false);
  for (const { page } of [mom, dad]) await expect(stars(page, 2)).toBeVisible();
  expect(await child(family)).toMatchObject({ on_time_completions: 2, total_completions: 2 });
  await expectCountersMatchLedger(family);
});

test("an offline correction keeps the other phone's star (AC-RL9)", async ({ family }) => {
  const { mom, dad } = family;
  await openParentsCorner(mom.page);
  await mom.context.setOffline(true);
  const add = mom.page.getByRole("button", { name: "Add 1 star" });
  await add.click();
  await add.click();
  await mom.page.getByRole("group", { name: "Adjust earned stars" }).waitFor();
  await mom.page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(mom.page.getByText(/Saved 2 ★ for/)).toBeVisible();

  await runRoutine(dad.page);
  await expect.poll(async () => (await child(family)).on_time_completions).toBe(1);

  await mom.context.setOffline(false);
  await expect.poll(async () => (await child(family)).on_time_completions).toBe(3);
  await goHome(mom.page);
  for (const { page } of [mom, dad]) await expect(stars(page, 3)).toBeVisible();
  await expectCountersMatchLedger(family);
});

test("a name edit sends no stars, and members cannot write the ledger (AC-RL9, AC-RL20)", async ({ family }) => {
  const { mom, dad, db, householdId } = family;
  const uploads: string[] = [];
  mom.page.on("request", (r) => {
    if (r.method() !== "GET" && /rest\/v1\/(children|routines)/.test(r.url())) uploads.push(r.postData() ?? "");
  });
  await runRoutine(dad.page);
  await expect(stars(mom.page, 1)).toBeVisible();
  await mom.page.getByRole("button", { name: /selected — tap to edit profile/ }).click();
  await mom.page.getByRole("dialog").getByLabel(/name/i).first().fill("Maya");
  await mom.page.getByRole("dialog").getByRole("button", { name: /save/i }).click();
  await expect.poll(async () => (await child(family)).name).toBe("Maya");
  await expect(dad.page.getByRole("button", { name: /^Maya\s*, selected/ })).toBeVisible();
  expect(uploads.length).toBeGreaterThan(0);
  expect(uploads.join()).not.toMatch(/completions|progress_revision|counts|history/);
  expect(await child(family)).toMatchObject({ on_time_completions: 1 });

  const { error } = await db
    .from("star_ledger")
    .update({ on_time_delta: 50 })
    .eq("household_id", householdId);
  expect(error?.code).toBe("42501");
  await expectCountersMatchLedger(family);
});
