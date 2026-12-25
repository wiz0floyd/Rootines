import { test, expect, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { readFile } from "node:fs/promises";

const INTERACTIVE_SELECTOR =
  'button, a[href], [role="switch"], [role="checkbox"], input:not([type="hidden"]), select, textarea';

const SAMPLE_TINY_WEBP_DATA =
  "img_webp:UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=";

async function assertWcagAndTargets(page: Page, scopeLabel: string) {
  const axeResults = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();

  const compactViolations = axeResults.violations.map((v) => ({
    id: v.id,
    impact: v.impact,
    help: v.help,
    nodes: v.nodes.map((n) => ({ target: n.target, failureSummary: n.failureSummary }))
  }));
  expect(compactViolations, `[${scopeLabel}] axe-core WCAG 2.1 AA violations`).toEqual([]);

  const results = await page.evaluate((selector) => {
    const openDialogs = Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"]'));
    const scope: ParentNode =
      openDialogs.length > 0 ? openDialogs[openDialogs.length - 1]! : document;

    const interactive = Array.from(scope.querySelectorAll<HTMLElement>(selector)).filter((el) => {
      const style = window.getComputedStyle(el);
      if (style.display === "none" || style.visibility === "hidden") return false;
      if (el.classList.contains("skip-link")) return false;
      const rect = el.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    });

    const tooSmall: Array<{ label: string; width: number; height: number }> = [];
    const rects = interactive.map((el) => {
      const r = el.getBoundingClientRect();
      const label =
        el.getAttribute("aria-label") ||
        el.textContent?.trim().slice(0, 48) ||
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
  }, INTERACTIVE_SELECTOR);

  expect(results.count, `[${scopeLabel}] expected interactive controls`).toBeGreaterThan(0);
  expect(results.tooSmall, `[${scopeLabel}] all interactive controls must be >= 48x48px`).toEqual(
    []
  );
  expect(results.overlaps, `[${scopeLabel}] no interactive controls may overlap`).toEqual([]);
  expect(results.overflowX, `[${scopeLabel}] no horizontal overflow allowed`).toBeLessThanOrEqual(
    0
  );
}

async function waitForHomeHydrated(page: Page) {
  await expect(page.getByRole("button", { name: /tiny sprout|\d+ ★ earned/i })).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: /daily routines/i })).toBeVisible();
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

test.describe("Phase 1 End-to-End User Flows", () => {
  test("Flow 1 (Home, Schedule & Persistence): creates scheduled flexible routine, reorders, and survives reload", async ({
    page
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    await page.getByRole("button", { name: /\+ new routine/i }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await expect(editor).toBeVisible();

    await editor.getByLabel(/routine title/i).fill("Weekday School Prep");
    await editor.getByRole("switch", { name: /target finish time/i }).click();
    await editor.getByLabel(/finish by/i).fill("08:00");
    await editor.getByRole("button", { name: "Weekdays", exact: true }).click();
    await editor.getByRole("switch", { name: /remind when to start/i }).click();

    // Configure step 1 as a flexible counted step
    await editor.getByLabel(/step title/i).first().fill("Read Books");
    await editor.getByRole("switch", { name: /flexible step/i }).first().click();
    await editor.getByRole("button", { name: /increase counted items for read books/i }).click();
    await editor.getByRole("button", { name: "2m", exact: true }).click();

    await editor.getByRole("button", { name: /save routine/i }).click();
    await expect(editor).toBeHidden();

    // Schedule summary pill appears on Home
    await expect(page.getByText("By 8:00 AM · Weekdays")).toBeVisible();

    // Reorder Daily Routines using Move Down button on Morning Preschool
    const dailyList = page.getByRole("list", { name: "Daily Routines" });
    await dailyList.getByRole("button", { name: "Move Morning Preschool down" }).click();

    const afterButtonOrder = ["Bedtime Routine", "Morning Preschool", "Weekday School Prep"];
    await expect(dailyList.locator("h3")).toHaveText(afterButtonOrder);

    // Real browser pointer drag-to-reorder: drag Bedtime Routine below Morning Preschool
    const dragHandle = dailyList.getByRole("button", { name: "Drag Bedtime Routine to reorder" });
    const handleBox = await dragHandle.boundingBox();
    const secondCardBox = await dailyList.locator("li.sortable-item").nth(1).boundingBox();
    expect(handleBox).not.toBeNull();
    expect(secondCardBox).not.toBeNull();
    const startX = handleBox!.x + handleBox!.width / 2;
    const startY = handleBox!.y + handleBox!.height / 2;
    const dropY = secondCardBox!.y + secondCardBox!.height * 0.7;
    await page.mouse.move(startX, startY);
    await page.mouse.down();
    await page.mouse.move(startX, dropY, { steps: 10 });
    await page.mouse.up();

    const expectedOrder = ["Morning Preschool", "Bedtime Routine", "Weekday School Prep"];
    await expect(dailyList.locator("h3")).toHaveText(expectedOrder);

    // Reload and confirm IndexedDB persisted routine, schedule pill, and pointer-dragged order
    await page.reload();
    await waitForHomeHydrated(page);

    const reloadedList = page.getByRole("list", { name: "Daily Routines" });
    await expect(reloadedList.locator("h3")).toHaveText(expectedOrder);
    await expect(page.getByText("By 8:00 AM · Weekdays")).toBeVisible();
  });

  test("Flow 2 (Active Timer & Flexible Golden Star): deadline prompt, ticks, pauses/resumes, +1 Min, late finish excused star, and WCAG audit on Celebration", async ({
    page
  }) => {
    await page.clock.install();
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // First verify StartDeadlinePromptSheet opens when starting a routine outside 1m..3h
    const outOfWindowTarget = await page.evaluate(() => {
      const d = new Date(Date.now() + 6 * 3_600_000);
      return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
    });

    await page.getByRole("button", { name: /\+ new routine/i }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await editor.getByLabel(/routine title/i).fill("Quick Late Check");
    await editor.getByRole("switch", { name: /target finish time/i }).click();
    await editor.getByLabel(/finish by/i).fill(outOfWindowTarget);
    await editor.getByLabel(/step title/i).first().fill("Put On Shoes");
    await editor.getByLabel("Minutes").first().fill("1");
    await editor.getByLabel("Seconds").first().fill("0");
    await editor.getByRole("button", { name: /save routine/i }).click();
    await expect(editor).toBeHidden();

    // Start outside 1m..3h -> StartDeadlinePromptSheet appears & passes WCAG 2.1 AA
    await page.getByRole("button", { name: "Start Quick Late Check" }).click();
    const deadlinePrompt = page.getByTestId("start-deadline-prompt-sheet");
    await expect(deadlinePrompt).toBeVisible();
    await assertWcagAndTargets(page, "compact-360px / daylight / StartDeadlinePromptSheet");
    await deadlinePrompt.getByRole("button", { name: /finish by .* \(on-time\)/i }).click();
    await expect(deadlinePrompt).toBeHidden();

    const clock = page.getByTestId("timer-clock");
    await expect(clock).toBeVisible();
    const initialClock = (await clock.textContent())?.trim() ?? "";

    // Wait for timer clock to tick down
    await page.clock.fastForward(2_000);
    await expect(clock).not.toHaveText(initialClock);

    // Pause / Resume
    await page.getByRole("button", { name: "Pause", exact: true }).click();
    const resumeBtn = page.getByRole("button", { name: "Resume", exact: true });
    await expect(resumeBtn).toBeVisible();
    await expect(resumeBtn).toHaveAttribute("aria-pressed", "true");
    await resumeBtn.click();
    await expect(page.getByRole("button", { name: "Pause", exact: true })).toHaveAttribute(
      "aria-pressed",
      "false"
    );

    // +1 Min increases remaining time above 01:00
    await page.getByRole("button", { name: "+1 Min", exact: true }).click();
    await expect
      .poll(async () => {
        const text = ((await clock.textContent()) ?? "").trim();
        const [mm, ss] = text.split(":").map((part) => Number.parseInt(part, 10));
        return (mm ?? 0) * 60 + (ss ?? 0);
      })
      .toBeGreaterThan(60);

    // Open Edit Steps (LiveRoutineEditSheet), audit WCAG/targets, toggle Flexible, and close
    await page.getByRole("button", { name: "Edit Steps" }).click();
    const liveEditSheet = page.getByTestId("live-edit-sheet");
    await expect(liveEditSheet).toBeVisible();
    await assertWcagAndTargets(page, "compact-360px / daylight / LiveRoutineEditSheet");
    const flexToggle = liveEditSheet.getByRole("button", { name: "Flexible for Put On Shoes" });
    await flexToggle.click();
    await expect(flexToggle).toHaveAttribute("aria-pressed", "true");
    await liveEditSheet.getByRole("button", { name: "Done", exact: true }).click();
    await expect(liveEditSheet).toBeHidden();

    // Advance past the 1-minute finish goal + 59s grace so finishing is deterministically late
    await page.clock.fastForward(180_000);

    // Complete all steps -> Celebration screen appears
    await page.getByRole("button", { name: "Done Step", exact: true }).click();
    const awardCheckbox = page.getByRole("checkbox", { name: /award golden star anyway/i });
    await expect(awardCheckbox).toBeVisible();
    await expect(
      page.getByRole("checkbox", { name: /save changes to routine/i })
    ).toBeVisible();
    await assertWcagAndTargets(page, "compact-360px / daylight / RoutineCompleteCelebration");

    // Toggle excused Golden Star on -> verify level-up badge to Little Sprout
    await awardCheckbox.click();
    await expect(awardCheckbox).toHaveAttribute("aria-checked", "true");
    await expect(
      page.getByRole("heading", { level: 1, name: "Flexible & Focused! Golden Star!" })
    ).toBeVisible();
    await expect(page.getByTestId("celebration-level-up")).toContainText("Little Sprout");

    // Return Home and confirm star count increased from 0 to 1
    await page.getByRole("button", { name: "Back to Home" }).click();
    await waitForHomeHydrated(page);
    await expect(page.getByRole("button", { name: /1 ★ earned/i })).toBeVisible();
  });

  test("Flow 3 (Drawing Space Canvas & Paired Dock): draws real strokes, Undo/Redo/Clear/Undo, saves, edits copy, deletes, and WCAG audits SketchCanvasModal", async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    await page.getByRole("button", { name: /drawing space/i }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Drawing Space" })).toBeVisible();

    // Empty state has Upload Photo + New Drawing and NO duplicate bottom dock
    await expect(page.getByText(/no drawings or photos yet/i)).toBeVisible();
    await expect(page.getByRole("button", { name: "Upload Photo" })).toHaveCount(1);
    await expect(page.getByRole("button", { name: "New Drawing" })).toHaveCount(1);
    await expect(page.getByTestId("drawing-creation-dock")).toHaveCount(0);

    // Open New Drawing modal and audit WCAG + touch targets
    await page.getByRole("button", { name: "New Drawing" }).click();
    const modal = page.getByTestId("sketch-canvas-modal");
    await expect(modal).toBeVisible();
    await assertWcagAndTargets(page, "compact-360px / daylight / SketchCanvasModal");

    // Assert canvas has non-zero backing dimensions
    const canvas = modal.getByLabel("Drawing canvas");
    const canvasDims = await canvas.evaluate((el) => {
      const c = el as HTMLCanvasElement;
      return { width: c.width, height: c.height };
    });
    expect(canvasDims.width).toBeGreaterThan(0);
    expect(canvasDims.height).toBeGreaterThan(0);

    const box = await canvas.boundingBox();
    expect(box).not.toBeNull();
    const b = box!;

    // Draw stroke 1 via real mouse events
    await page.mouse.move(b.x + b.width * 0.2, b.y + b.height * 0.25);
    await page.mouse.down();
    await page.mouse.move(b.x + b.width * 0.75, b.y + b.height * 0.75, { steps: 6 });
    await page.mouse.up();
    await expect(modal.getByText(/Strokes: 1 \//)).toBeVisible();

    // Draw stroke 2 via real mouse events
    await page.mouse.move(b.x + b.width * 0.8, b.y + b.height * 0.25);
    await page.mouse.down();
    await page.mouse.move(b.x + b.width * 0.25, b.y + b.height * 0.8, { steps: 6 });
    await page.mouse.up();
    await expect(modal.getByText(/Strokes: 2 \//)).toBeVisible();

    // Undo -> Redo -> Clear -> Undo (restores strokes!)
    const undoBtn = modal.getByRole("button", { name: "Undo", exact: true });
    const redoBtn = modal.getByRole("button", { name: "Redo", exact: true });
    const clearBtn = modal.getByRole("button", { name: "Clear", exact: true });

    await undoBtn.click();
    await expect(modal.getByText(/Strokes: 1 \//)).toBeVisible();
    await expect(redoBtn).toBeEnabled();

    await redoBtn.click();
    await expect(modal.getByText(/Strokes: 2 \//)).toBeVisible();

    await clearBtn.click();
    await expect(modal.getByText(/Strokes: 0 \//)).toBeVisible();

    await undoBtn.click();
    await expect(modal.getByText(/Strokes: 2 \//)).toBeVisible();

    // Label "Rocket" and Save
    await modal.getByLabel(/drawing name/i).fill("Rocket");
    await modal.getByRole("button", { name: "Save", exact: true }).click();
    await expect(modal).toBeHidden();

    // Card appears in gallery AND paired bottom dock now renders
    const gallery = page.getByRole("list", { name: "Saved drawings and photos" });
    await expect(gallery.getByRole("button", { name: /^Rocket/ })).toBeVisible();

    const dock = page.getByTestId("drawing-creation-dock");
    await expect(dock).toBeVisible();
    await expect(dock.getByRole("button", { name: "Upload Photo" })).toBeVisible();
    await expect(dock.getByRole("button", { name: "New Drawing" })).toBeVisible();

    // Click card to open in place -> Save as Copy
    await gallery.getByRole("button", { name: /^Rocket/ }).click();
    await expect(modal).toBeVisible();
    await expect(modal.getByRole("heading", { name: "Edit Drawing" })).toBeVisible();
    await expect(modal.getByLabel(/drawing name/i)).toHaveValue("Rocket");
    await modal.getByLabel(/drawing name/i).fill("Rocket Copy");
    await modal.getByRole("button", { name: "Save as Copy", exact: true }).click();
    await expect(modal).toBeHidden();

    await expect(gallery.getByRole("button", { name: /^Rocket Drawing/ })).toBeVisible();
    await expect(gallery.getByRole("button", { name: /^Rocket Copy/ })).toBeVisible();

    // Delete copy and verify delete confirmation modal
    await gallery.getByRole("button", { name: "More actions for Rocket Copy" }).click();
    await gallery.getByRole("menuitem", { name: "Delete", exact: true }).click();

    const deleteModal = page.getByTestId("delete-icon-modal");
    await expect(deleteModal).toBeVisible();
    await expect(deleteModal).toContainText(/Are you sure you want to delete Rocket Copy\?/i);
    await deleteModal.getByRole("button", { name: "Delete Icon" }).click();
    await expect(deleteModal).toBeHidden();

    await expect(gallery.getByRole("button", { name: /^Rocket Copy/ })).toHaveCount(0);
    await expect(gallery.getByRole("button", { name: /^Rocket Drawing/ })).toBeVisible();
  });

  test("Flow 4 (Parents Corner & Issue #6 Android v3 JSON Backup): adjusts stars, disables gate, imports v3 legacy IDs + img_webp, exports valid v3 JSON, rejects malformed JSON safely", async ({
    page
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // Dismissing the Install card persists across reload
    const installCard = page.getByRole("region", { name: "Install on Home Screen" });
    await expect(installCard).toBeVisible();
    await installCard.getByRole("button", { name: "Dismiss" }).click();
    await expect(installCard).toHaveCount(0);
    await page.reload();
    await waitForHomeHydrated(page);
    await expect(page.getByRole("region", { name: "Install on Home Screen" })).toHaveCount(0);

    // Enter Parents Corner via Tree Progress Sheet -> Parent Gate
    await page.getByRole("button", { name: /tiny sprout/i }).click();
    const progressSheet = page.getByTestId("tree-garden-progress-sheet");
    await expect(progressSheet).toBeVisible();
    await progressSheet.getByRole("button", { name: /parents: adjust stars & tools/i }).click();
    await solveParentGate(page);
    await expect(page.getByRole("heading", { level: 1, name: "Parents Corner" })).toBeVisible();

    // +1 ★ + Save -> verify Recent Adjustments records entry
    await page.getByRole("button", { name: "Add 1 star" }).click();
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(page.getByText(/Saved 1 ★ for Kiddo\./)).toBeVisible();

    const historySection = page.getByRole("region", { name: /recent adjustments/i });
    await expect(historySection.getByText("+1 ★")).toBeVisible();
    await expect(historySection.getByText("1 ★ total")).toBeVisible();

    // Toggle Require Parent Gate off
    const gateSwitch = page.getByRole("switch", { name: /require parent gate/i });
    await expect(gateSwitch).toHaveAttribute("aria-checked", "true");
    await gateSwitch.click();
    await expect(gateSwitch).toHaveAttribute("aria-checked", "false");

    // Import valid Android RoutineBackupCodec v3 JSON with legacy non-UUID IDs + img_webp photo icon
    const validV3Json = JSON.stringify({
      app: "Rootines",
      version: 3,
      exportedAtMillis: 1700000000000,
      children: [
        {
          id: "child_legacy",
          name: "Zoe",
          avatarIconKey: "custom:drw_rocket",
          colorKey: "lavender",
          sortOrder: 1,
          onTimeCompletions: 4,
          totalCompletions: 5
        }
      ],
      customIcons: [
        {
          id: "drw_rocket",
          label: "Rocket",
          strokesData: "coral|m|0.100,0.200;0.800,0.900"
        },
        {
          id: "drw_photo_legacy",
          label: "Mini Photo",
          strokesData: SAMPLE_TINY_WEBP_DATA
        }
      ],
      routines: [
        {
          id: "routine_legacy",
          title: "Space Bedtime",
          iconKey: "custom:drw_rocket",
          themeKey: "twilight",
          assignedChildIds: ["child_legacy"],
          childOnTimeCounts: { child_legacy: 4 },
          childTotalCounts: { child_legacy: 5 },
          onTimeCompletions: 4,
          totalCompletions: 5,
          segments: [
            {
              segmentId: "seg_rocket",
              title: "Blast off",
              iconKey: "custom:drw_rocket",
              durationSeconds: 180,
              colorKey: "coral",
              flexible: false,
              soundCue: "chime",
              flexUnitCount: 1,
              flexUnitSeconds: 0
            },
            {
              segmentId: "seg_photo",
              title: "Look at Photo",
              iconKey: "custom:drw_photo_legacy",
              durationSeconds: 60,
              colorKey: "sky",
              flexible: false,
              soundCue: "twinkle",
              flexUnitCount: 1,
              flexUnitSeconds: 0
            }
          ]
        }
      ]
    });

    const backupInput = page.getByTestId("backup-file-input");
    await backupInput.setInputFiles({
      name: "android-v3-backup.json",
      mimeType: "application/json",
      buffer: Buffer.from(validV3Json, "utf8")
    });

    const backupSection = page.getByRole("region", { name: /backup & restore/i });
    const statusMsg = backupSection.getByRole("status");
    await expect(statusMsg).toContainText(/1 child/i);
    await expect(statusMsg).toContainText(/1 routine/i);
    await expect(statusMsg).toContainText(/2 icons/i);
    await expect(statusMsg).toContainText(/legacy ids remapped/i);

    // Export Backup (.json) produces valid v3 JSON
    const [download] = await Promise.all([
      page.waitForEvent("download"),
      backupSection.getByRole("button", { name: /export backup/i }).click()
    ]);
    const downloadPath = await download.path();
    expect(downloadPath).not.toBeNull();
    const exportedRaw = await readFile(downloadPath!, "utf8");
    const exported = JSON.parse(exportedRaw) as {
      app: string;
      version: number;
      children: Array<{ name: string }>;
      routines: Array<{ title: string }>;
      customIcons: Array<{ label: string }>;
    };
    expect(exported.version).toBe(3);
    expect(exported.app).toBe("Rootines");
    expect(exported.children.some((c) => c.name === "Zoe")).toBe(true);
    expect(exported.routines.some((r) => r.title === "Space Bedtime")).toBe(true);
    expect(exported.customIcons.some((i) => i.label === "Rocket")).toBe(true);
    expect(exported.customIcons.some((i) => i.label === "Mini Photo")).toBe(true);

    // Import malformed JSON -> shows role="alert" WITHOUT wiping existing children/routines
    await backupInput.setInputFiles({
      name: "broken.json",
      mimeType: "application/json",
      buffer: Buffer.from("{ not valid json", "utf8")
    });
    const alertMsg = backupSection.getByRole("alert");
    await expect(alertMsg).toContainText(/valid json/i);

    // Select a custom drawing avatar for Kiddo via IconPickerModal in Parents Corner
    await page.getByRole("button", { name: "Edit Kiddo" }).click();
    await page.getByRole("button", { name: "Choose Avatar Icon" }).click();
    const iconPicker = page.getByTestId("icon-picker-modal");
    await expect(iconPicker).toBeVisible();
    await iconPicker.getByRole("tab", { name: /my icons/i }).click();
    await iconPicker.getByRole("button", { name: /^Rocket/ }).click();
    await expect(iconPicker).toBeHidden();
    await page.getByRole("button", { name: "Save Child" }).click();
    await expect(page.getByText(/Updated profile for Kiddo\./)).toBeVisible();

    // Navigate back to Home and verify existing + imported data and legacy cross-references render
    await page.getByRole("button", { name: "Back to Home" }).click();
    await waitForHomeHydrated(page);

    const childSwitcher = page.getByRole("group", { name: "Choose child profile" });
    const kiddoChip = childSwitcher.getByRole("button", { name: /Kiddo/ });
    await expect(kiddoChip).toBeVisible();
    await expect(kiddoChip.locator("svg.icon-preview-svg")).toBeVisible();
    const zoeChip = childSwitcher.getByRole("button", { name: /Zoe/ });
    await expect(zoeChip).toBeVisible();
    // Zoe's custom:drw_rocket avatar renders as a vector SVG preview (not fallback emoji)
    await expect(zoeChip.locator("svg.icon-preview-svg")).toBeVisible();

    const spaceRoutineCard = page.locator("article.home-routine-card", {
      hasText: "Space Bedtime"
    });
    await expect(spaceRoutineCard).toBeVisible();
    await expect(spaceRoutineCard.locator("svg.icon-preview-svg")).toBeVisible();

    // Verify Parent Gate stays bypassed after toggling it off
    await page.getByRole("button", { name: /1 ★ earned|4 ★ earned/i }).click();
    await expect(page.getByTestId("tree-garden-progress-sheet")).toBeVisible();
    await page.getByRole("button", { name: /parents: adjust stars & tools/i }).click();
    await expect(page.getByTestId("parent-gate-modal")).toHaveCount(0);
    await expect(page.getByRole("heading", { level: 1, name: "Parents Corner" })).toBeVisible();
    await page.getByRole("button", { name: "Back to Home" }).click();
    await waitForHomeHydrated(page);

    // Verify Drawing Space renders both Rocket vector drawing and Mini Photo (img_webp) cleanly
    await page.getByRole("button", { name: /drawing space/i }).click();
    const gallery = page.getByRole("list", { name: "Saved drawings and photos" });
    await expect(gallery.getByRole("button", { name: /^Rocket/ }).locator("svg.icon-preview-svg")).toBeVisible();

    const photoImg = gallery.getByRole("button", { name: /^Mini Photo/ }).locator("img.icon-preview-img");
    await expect(photoImg).toBeVisible();
    const imgLoaded = await photoImg.evaluate((el) => {
      const img = el as HTMLImageElement;
      return img.complete && img.naturalWidth > 0;
    });
    expect(imgLoaded).toBe(true);
  });
});
