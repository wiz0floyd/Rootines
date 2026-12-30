import { expect, test } from "@playwright/test";

// The default headless shell cannot show notifications; full Chromium can.
test.use({ channel: "chromium" });

test("AC-RRN2, AC-RRN3, AC-RRN4: leaving mid-routine shows one step notification, and returning clears it", async ({
  page,
  context
}) => {
  await context.grantPermissions(["notifications"]);
  await page.goto("/");
  await page.evaluate(() => {
    window.localStorage.setItem("rootines.showCurrentStep", "true");
    return navigator.serviceWorker.ready.then(() => undefined);
  });
  await page.reload();

  const setVisibility = (state: "hidden" | "visible") =>
    page.evaluate((value) => {
      Object.defineProperty(document, "visibilityState", { configurable: true, get: () => value });
      document.dispatchEvent(new Event("visibilitychange"));
    }, state);
  // Chromium drops a notification that is still being shown when the page lists notifications,
  // so give the service worker time to finish first.
  const shown = () =>
    page.waitForTimeout(400).then(() => page.evaluate(async () => {
      const registration = await navigator.serviceWorker.ready;
      return (await registration.getNotifications()).map((n) => `${n.title} | ${n.body}`);
    }));

  await page.getByRole("button", { name: "Start Bedtime Routine" }).click();
  const withoutGoal = page.getByRole("button", { name: "Run Without Clock Goal" });
  const done = page.getByRole("button", { name: /done/i }).first();
  await expect(withoutGoal.or(done).first()).toBeVisible();
  if (await withoutGoal.isVisible()) await withoutGoal.click();
  await expect(done).toBeVisible();

  await setVisibility("hidden");
  await expect.poll(shown).toEqual([expect.stringMatching(/ until \d+:\d\d [AP]M \| Step 1 of \d+ · Bedtime Routine$/)]);
  await setVisibility("visible");
  await expect.poll(shown).toEqual([]);

  await done.click();
  await expect(page.getByText(/Step 2 of/).first()).toBeVisible();
  await setVisibility("hidden");
  await expect.poll(shown).toEqual([expect.stringMatching(/Step 2 of/)]);
  await setVisibility("visible");
  await expect.poll(shown).toEqual([]);
});
