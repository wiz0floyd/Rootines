import { test, expect, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { readFile } from "node:fs/promises";

const INTERACTIVE_SELECTOR =
  'button, a[href], [role="switch"], [role="checkbox"], input:not([type="hidden"]), select, textarea';

const SAMPLE_TINY_WEBP_DATA =
  "img_webp:UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=";

// CI runs these audits in their own job. A test that calls this needs an @a11y tag, or
// no CI job would run its audits.
async function assertWcagAndTargets(page: Page, scopeLabel: string) {
  expect(
    test.info().tags.some((tag) => tag.startsWith("@a11y")),
    `tag "${test.info().title}" with @a11y`
  ).toBe(true);
  if (process.env.E2E_AUDITS === "off") return;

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
  await expect(
    page.getByRole("button", { name: /tiny sprout|little sprout|happy sapling|leafy tree|blooming orchard|starlight tree|\d+ stars?/i })
  ).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: /daily routines|'s routines/i })).toBeVisible();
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

async function openParentsCornerFromHome(page: Page) {
  await page.getByRole("button", { name: /tiny sprout|\d+ ★ earned/i }).click();
  const progressSheet = page.getByTestId("tree-garden-progress-sheet");
  await expect(progressSheet).toBeVisible();
  await progressSheet.getByRole("button", { name: /parents: adjust stars & tools/i }).click();
  await solveParentGate(page);
  await expect(page.getByRole("heading", { level: 1, name: "Parents Corner" })).toBeVisible();
}

test.describe("Phase 1 End-to-End User Flows", () => {
  test("Flow 1 (Home, Schedule & Persistence): creates scheduled flexible routine, reorders, and survives reload", { tag: "@a11y" }, async ({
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

    // Configure step 1 as a flexible counted step inside SegmentEditorSheet
    await editor.getByRole("button", { name: /^Edit step: First Step/i }).click();
    const stepSheet = page.getByTestId("segment-editor-sheet");
    await expect(stepSheet).toBeVisible();
    await assertWcagAndTargets(page, "375px / daylight / SegmentEditorSheet");
    await stepSheet.getByLabel(/step title/i).fill("Read Books");
    await stepSheet.getByRole("switch", { name: /flexible step/i }).click();
    await stepSheet.getByRole("switch", { name: /combine repeats/i }).click();
    await stepSheet.getByRole("button", { name: /increase counted items for read books/i }).click();
    await stepSheet.getByRole("button", { name: "2m", exact: true }).click();
    await stepSheet.getByRole("button", { name: /^Done$/i }).click();
    await expect(stepSheet).toBeHidden();
    await expect(editor.getByText(/3 × 2m \(6m\) · Flex/i)).toBeVisible();

    await editor.getByRole("button", { name: /save routine/i }).click();
    await expect(editor).toBeHidden();

    // Schedule summary pill appears on Home
    await expect(page.getByText("By 8:00 AM · Weekdays")).toBeVisible();

    // Direct drag-and-drop on Home (no Reorder mode toggle, no default Move Up/Down clutter)
    await expect(page.getByRole("button", { name: /^reorder$/i })).toHaveCount(0);
    const dailyList = page.getByRole("list", { name: "Daily Routines" });
    await expect(
      dailyList.getByRole("button", { name: "Move Morning Preschool down" })
    ).toHaveCount(0);

    // Keyboard ArrowDown on the top-right grip reorders immediately
    const morningGrip = dailyList.getByRole("button", {
      name: "Drag Morning Preschool to reorder"
    });
    await morningGrip.focus();
    await page.keyboard.press("ArrowDown");

    const afterKeyboardOrder = ["Bedtime Routine", "Morning Preschool", "Weekday School Prep"];
    await expect(dailyList.locator("h3")).toHaveText(afterKeyboardOrder);

    // Real browser pointer drag-to-reorder: drag Bedtime Routine below Morning Preschool
    const dragHandle = dailyList.getByRole("button", { name: "Drag Bedtime Routine to reorder" });
    const handleBox = await dragHandle.boundingBox();
    const secondCardBox = await dailyList.locator("li.sortable-item").nth(1).boundingBox();
    expect(handleBox).not.toBeNull();
    expect(secondCardBox).not.toBeNull();
    expect(handleBox!.width).toBeGreaterThanOrEqual(48);
    expect(handleBox!.height).toBeGreaterThanOrEqual(48);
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

  test("Flow 2 (Active Timer & Flexible Golden Star): deadline prompt, ticks, pauses/resumes, +1 Min, late finish excused star, and WCAG audit on Celebration", { tag: "@a11y" }, async ({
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
    await editor.getByRole("button", { name: /^Edit step: First Step/i }).click();
    const stepSheet = page.getByTestId("segment-editor-sheet");
    await expect(stepSheet).toBeVisible();
    await stepSheet.getByLabel(/step title/i).fill("Put On Shoes");
    await stepSheet.getByRole("button", { name: "1m", exact: true }).click();
    await stepSheet.getByRole("button", { name: /^Done$/i }).click();
    await expect(stepSheet).toBeHidden();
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
    await expect(page.getByRole("button", { name: /1 star|1 ★ earned/i })).toBeVisible();
  });

  test("Flow 3 (Drawing Space Canvas & Paired Dock): draws real strokes, Undo/Redo/Clear/Undo, saves, edits copy, deletes, and WCAG audits SketchCanvasModal", { tag: "@a11y" }, async ({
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
    // Assigned only to Zoe: hidden until Zoe is selected
    await expect(spaceRoutineCard).toHaveCount(0);
    await zoeChip.click();
    await expect(spaceRoutineCard).toBeVisible();
    await expect(spaceRoutineCard.locator("svg.icon-preview-svg")).toBeVisible();

    // Verify Parent Gate stays bypassed after toggling it off
    await page.getByRole("button", { name: /1 star|4 stars|1 ★ earned|4 ★ earned/i }).click();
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

  test("Custom vector and photo icons render as seamless circular warm-paper medallions in dark mode without square insets (AC-P1UX2)", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // Import an Android v3 backup with custom vector (Rocket) and photo (Mini Photo) icons
    await openParentsCornerFromHome(page);
    const backupPayload = {
      app: "Rootines",
      version: 3,
      exportedAtMillis: 1700000000000,
      children: [],
      routines: [
        {
          id: "r_dark_vector",
          title: "Rocket Dark Test",
          iconKey: "sketch_drw_rocket",
          themeKey: "twilight",
          oneTime: false,
          sortOrder: 0,
          segments: [
            {
              segmentId: "s_1",
              title: "Brush",
              durationSeconds: 120,
              iconKey: "sketch_drw_rocket",
              colorKey: "sky"
            }
          ]
        },
        {
          id: "r_dark_photo",
          title: "Photo Dark Test",
          iconKey: "sketch_img_photo",
          themeKey: "meadow",
          oneTime: true,
          sortOrder: 1,
          segments: [
            {
              segmentId: "s_2",
              title: "Pack",
              durationSeconds: 120,
              iconKey: "sketch_img_photo",
              colorKey: "mint"
            }
          ]
        }
      ],
      customIcons: [
        {
          id: "drw_rocket",
          label: "Rocket",
          strokesData: "coral|m|0.200,0.800;0.500,0.200;0.800,0.800"
        },
        {
          id: "img_photo",
          label: "Mini Photo",
          strokesData: SAMPLE_TINY_WEBP_DATA
        }
      ]
    };

    const fileInput = page.getByTestId("backup-file-input");
    await fileInput.setInputFiles({
      name: "dark-mode-custom-icons.json",
      mimeType: "application/json",
      buffer: Buffer.from(JSON.stringify(backupPayload), "utf-8")
    });
    const backupSection = page.getByRole("region", { name: /backup & restore/i });
    await expect(backupSection.getByRole("status")).toContainText(/2 routines/i);

    // Switch to Bedtime Dark theme and return to Home
    await page.getByRole("button", { name: /bedtime dark/i }).click();
    await page.getByRole("button", { name: "Back to Home" }).click();
    await waitForHomeHydrated(page);
    await expect(page.locator("html")).toHaveAttribute("data-theme", "bedtime-dark");

    // Verify vector routine card medallion has circular #FFFDF7 paper, zero <rect>, and no square inset/inner border
    const vectorCard = page.locator("article.home-routine-card", { hasText: "Rocket Dark Test" });
    await expect(vectorCard).toBeVisible();
    const vectorMetrics = await vectorCard.evaluate((card) => {
      const frame = card.querySelector<HTMLElement>(".home-routine-icon-frame")!;
      const svg = frame.querySelector<SVGSVGElement>("svg.icon-preview-svg")!;
      const frameStyle = window.getComputedStyle(frame);
      const svgStyle = window.getComputedStyle(svg);
      const frameRect = frame.getBoundingClientRect();
      const svgRect = svg.getBoundingClientRect();
      const borderWidth = parseFloat(frameStyle.borderTopWidth) || 0;
      const innerDiameter = frameRect.width - borderWidth * 2;
      return {
        hasCustomClass: frame.classList.contains("home-routine-icon-frame--custom"),
        frameBg: frameStyle.backgroundColor,
        frameOverflow: frameStyle.overflow,
        frameRadius: frameStyle.borderTopLeftRadius,
        svgBorderWidth: svgStyle.borderTopWidth,
        svgRadius: svgStyle.borderTopLeftRadius,
        rectCount: svg.querySelectorAll("rect").length,
        fillRatio: svgRect.width / innerDiameter
      };
    });
    expect(vectorMetrics.hasCustomClass).toBe(true);
    expect(vectorMetrics.frameBg).toBe("rgb(255, 253, 247)");
    expect(vectorMetrics.frameOverflow).toBe("hidden");
    expect(vectorMetrics.svgBorderWidth).toBe("0px");
    expect(vectorMetrics.rectCount).toBe(0);
    expect(vectorMetrics.fillRatio).toBeGreaterThanOrEqual(0.95);

    // Verify photo routine card medallion fills the circle edge-to-edge with zero square inset
    const photoCard = page.locator("article.home-routine-card", { hasText: "Photo Dark Test" });
    await expect(photoCard).toBeVisible();
    const photoMetrics = await photoCard.evaluate((card) => {
      const frame = card.querySelector<HTMLElement>(".home-routine-icon-frame")!;
      const img = frame.querySelector<HTMLImageElement>("img.icon-preview-img")!;
      const frameStyle = window.getComputedStyle(frame);
      const imgStyle = window.getComputedStyle(img);
      const frameRect = frame.getBoundingClientRect();
      const imgRect = img.getBoundingClientRect();
      const borderWidth = parseFloat(frameStyle.borderTopWidth) || 0;
      const innerDiameter = frameRect.width - borderWidth * 2;
      return {
        hasCustomClass: frame.classList.contains("home-routine-icon-frame--custom"),
        frameBg: frameStyle.backgroundColor,
        imgBorderWidth: imgStyle.borderTopWidth,
        imgRadiusRaw: imgStyle.borderTopLeftRadius,
        imgWidth: imgRect.width,
        fillRatio: imgRect.width / innerDiameter
      };
    });
    expect(photoMetrics.hasCustomClass).toBe(true);
    expect(photoMetrics.frameBg).toBe("rgb(255, 253, 247)");
    expect(photoMetrics.imgBorderWidth).toBe("0px");
    expect(
      photoMetrics.imgRadiusRaw === "50%" ||
        parseFloat(photoMetrics.imgRadiusRaw) >= photoMetrics.imgWidth / 2 - 1
    ).toBe(true);
    expect(photoMetrics.fillRatio).toBeGreaterThanOrEqual(0.95);

    await assertWcagAndTargets(page, "Home Bedtime Dark with custom icons");

    // Verify Active Timer renders custom vector icon as a circular warm-paper medallion too
    await vectorCard.getByRole("button", { name: "Start Rocket Dark Test" }).click();
    await expect(page.getByTestId("timer-clock")).toBeVisible();
    const timerHeroSvgMetrics = await page
      .locator(".timer-hero-medallion svg.icon-preview-svg")
      .evaluate((svg) => {
        const style = window.getComputedStyle(svg);
        const rect = svg.getBoundingClientRect();
        return {
          rectCount: svg.querySelectorAll("rect").length,
          bg: style.backgroundColor,
          radiusRaw: style.borderTopLeftRadius,
          halfWidth: rect.width / 2
        };
      });
    expect(timerHeroSvgMetrics.rectCount).toBe(0);
    expect(timerHeroSvgMetrics.bg).toBe("rgb(255, 253, 247)");
    expect(
      timerHeroSvgMetrics.radiusRaw === "50%" ||
        parseFloat(timerHeroSvgMetrics.radiusRaw) >= timerHeroSvgMetrics.halfWidth - 1
    ).toBe(true);

    // AC-TIM-MED1: custom icon fills the hero medallion edge-to-edge (no inner ring gap)
    const timerHeroFill = await page.locator(".timer-hero-medallion").evaluate((frame) => {
      const svg = frame.querySelector<SVGSVGElement>("svg.icon-preview-svg")!;
      const frameStyle = window.getComputedStyle(frame);
      const borderWidth = parseFloat(frameStyle.borderTopWidth) || 0;
      const innerDiameter = frame.getBoundingClientRect().width - borderWidth * 2;
      return {
        hasCustomClass: frame.classList.contains("timer-hero-medallion--custom"),
        fillRatio: svg.getBoundingClientRect().width / innerDiameter
      };
    });
    expect(timerHeroFill.hasCustomClass).toBe(true);
    expect(timerHeroFill.fillRatio).toBeGreaterThanOrEqual(0.95);

    await assertWcagAndTargets(page, "Active Timer Bedtime Dark with custom icon");

    // Return to Home -> Drawing Space and verify circular gallery previews AND matching circular drawing canvas
    await page.getByRole("button", { name: /end early/i }).click();
    await page
      .getByTestId("timer-end-confirm-modal")
      .getByRole("button", { name: /back to home \(keep running\)/i })
      .click();
    await waitForHomeHydrated(page);
    await page.getByRole("button", { name: /drawing space/i }).click();

    const gallery = page.getByRole("list", { name: "Saved drawings and photos" });
    const galleryRocketSvg = gallery
      .getByRole("button", { name: /^Rocket/ })
      .locator("svg.icon-preview-svg");
    await expect(galleryRocketSvg).toBeVisible();
    const gallerySvgMetrics = await galleryRocketSvg.evaluate((svg) => {
      const style = window.getComputedStyle(svg);
      const rect = svg.getBoundingClientRect();
      return {
        rectCount: svg.querySelectorAll("rect").length,
        bg: style.backgroundColor,
        radiusRaw: style.borderTopLeftRadius,
        halfWidth: rect.width / 2
      };
    });
    expect(gallerySvgMetrics.rectCount).toBe(0);
    expect(gallerySvgMetrics.bg).toBe("rgb(255, 253, 247)");
    expect(
      gallerySvgMetrics.radiusRaw === "50%" ||
        parseFloat(gallerySvgMetrics.radiusRaw) >= gallerySvgMetrics.halfWidth - 1
    ).toBe(true);

    // Open Rocket in the drawing canvas and confirm the canvas itself is a warm-paper circle
    await gallery.getByRole("button", { name: /^Rocket/ }).click();
    const canvasModal = page.getByTestId("sketch-canvas-modal");
    await expect(canvasModal).toBeVisible();
    await expect(canvasModal.getByText(/draw inside the circle/i)).toBeVisible();

    const canvasMetrics = await canvasModal
      .locator(".sketch-canvas-wrap")
      .evaluate((wrap) => {
        const style = window.getComputedStyle(wrap);
        const rect = wrap.getBoundingClientRect();
        return {
          shapeAttr: wrap.getAttribute("data-canvas-shape"),
          bg: style.backgroundColor,
          overflow: style.overflow,
          radiusRaw: style.borderTopLeftRadius,
          width: rect.width,
          height: rect.height
        };
      });
    expect(canvasMetrics.shapeAttr).toBe("circle");
    expect(canvasMetrics.bg).toBe("rgb(255, 253, 247)");
    expect(canvasMetrics.overflow).toBe("hidden");
    expect(Math.abs(canvasMetrics.width - canvasMetrics.height)).toBeLessThanOrEqual(1);
    expect(
      canvasMetrics.radiusRaw === "50%" ||
        parseFloat(canvasMetrics.radiusRaw) >= canvasMetrics.width / 2 - 1
    ).toBe(true);

    await assertWcagAndTargets(page, "Circular Drawing Canvas in Bedtime Dark");

    // Verify Save button in SketchCanvasModal is immediately visible in viewport without scrolling (AC-P1UX3)
    const canvasSaveInViewport = await canvasModal
      .locator(".modal-footer")
      .getByRole("button", { name: /^save$/i })
      .evaluate((btn) => {
        const r = btn.getBoundingClientRect();
        return { top: r.top, bottom: r.bottom, viewportHeight: window.innerHeight };
      });
    expect(canvasSaveInViewport.top).toBeGreaterThanOrEqual(0);
    expect(canvasSaveInViewport.bottom).toBeLessThanOrEqual(canvasSaveInViewport.viewportHeight);
  });

  test("Pinned modal Save footer stays immediately visible without scrolling on long routines and New Drawing on 360x800 (AC-P1UX3)", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // Open Morning Preschool in Routine Editor and add extra steps so the task list is very long
    await page.getByRole("button", { name: "Edit Morning Preschool" }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await expect(editor).toBeVisible();

    const addStepBtn = editor.getByRole("button", { name: /\+ add step/i });
    const stepSheet = page.getByTestId("segment-editor-sheet");
    for (let i = 0; i < 4; i++) {
      await addStepBtn.click();
      await expect(stepSheet).toBeVisible();
      await stepSheet.getByRole("button", { name: /^Done$/i }).click();
      await expect(stepSheet).toBeHidden();
    }

    // Scroll modal body back to very top and confirm Save Routine is STILL visible inside viewport without scrolling
    const editorMetrics = await editor.evaluate((dialog) => {
      const body = dialog.querySelector<HTMLElement>(".modal-body")!;
      body.scrollTop = 0;
      const bodyStyle = window.getComputedStyle(body);
      const saveBtn = dialog.querySelector<HTMLElement>('.modal-footer button[type="submit"]')!;
      const saveRect = saveBtn.getBoundingClientRect();
      return {
        bodyOverflowY: bodyStyle.overflowY,
        bodyScrollable: body.scrollHeight > body.clientHeight,
        saveTop: saveRect.top,
        saveBottom: saveRect.bottom,
        viewportHeight: window.innerHeight
      };
    });
    expect(editorMetrics.bodyOverflowY).toBe("auto");
    expect(editorMetrics.bodyScrollable).toBe(true);
    expect(editorMetrics.saveTop).toBeGreaterThanOrEqual(0);
    expect(editorMetrics.saveBottom).toBeLessThanOrEqual(editorMetrics.viewportHeight);

    await assertWcagAndTargets(page, "Long Routine Editor with pinned Save footer on 360x800");
    await editor.getByRole("button", { name: "Cancel" }).click();
    await expect(editor).toBeHidden();

    // Also open New Drawing in Drawing Space and verify Save is immediately inside viewport without scrolling
    await page.getByRole("button", { name: /drawing space/i }).click();
    await page.getByRole("button", { name: /new drawing/i }).click();
    const sketchDialog = page.getByTestId("sketch-canvas-modal");
    await expect(sketchDialog).toBeVisible();

    const sketchSaveMetrics = await sketchDialog.evaluate((dialog) => {
      const saveBtn = dialog.querySelector<HTMLElement>(".modal-footer .primary-button")!;
      const saveRect = saveBtn.getBoundingClientRect();
      return {
        saveText: saveBtn.textContent?.trim(),
        saveTop: saveRect.top,
        saveBottom: saveRect.bottom,
        viewportHeight: window.innerHeight
      };
    });
    expect(sketchSaveMetrics.saveText).toBe("Save");
    expect(sketchSaveMetrics.saveTop).toBeGreaterThanOrEqual(0);
    expect(sketchSaveMetrics.saveBottom).toBeLessThanOrEqual(sketchSaveMetrics.viewportHeight);

    await assertWcagAndTargets(page, "New Drawing with pinned Save footer on 360x800");
  });

  test("Above-the-fold Home & Timer ergonomics, active-child Resume banner, pinned Tree Sheet Parents entry, and ModalSheet End Early on 360x800 (#12-#16)", async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // #13: First Daily Routine Start button is immediately above the fold on 360x800
    const startRect = await page
      .getByRole("button", { name: "Start Morning Preschool" })
      .evaluate((el) => {
        const r = el.getBoundingClientRect();
        return { top: r.top, bottom: r.bottom, viewportHeight: window.innerHeight };
      });
    expect(startRect.top).toBeGreaterThanOrEqual(0);
    expect(startRect.bottom).toBeLessThanOrEqual(startRect.viewportHeight);

    // #16: TreeGardenProgressSheet pins Parents: Adjust Stars & Tools in viewport without scrolling
    await page.getByRole("button", { name: /tiny sprout|\d+ ★ earned/i }).click();
    const progressSheet = page.getByTestId("tree-garden-progress-sheet");
    await expect(progressSheet).toBeVisible();
    const parentsEntryRect = await progressSheet
      .locator(".modal-footer")
      .getByRole("button", { name: /parents: adjust stars & tools/i })
      .evaluate((el) => {
        const r = el.getBoundingClientRect();
        return { top: r.top, bottom: r.bottom, viewportHeight: window.innerHeight };
      });
    expect(parentsEntryRect.top).toBeGreaterThanOrEqual(0);
    expect(parentsEntryRect.bottom).toBeLessThanOrEqual(parentsEntryRect.viewportHeight);
    await progressSheet.getByRole("button", { name: "Close dialog" }).click();
    await expect(progressSheet).toBeHidden();

    // #15: Active Timer hides global .app-header and fits Done Step above the fold on 360x800
    await page.getByRole("button", { name: "Start Morning Preschool" }).click();
    const deadlineSheet = page.getByTestId("start-deadline-prompt-sheet");
    if (await deadlineSheet.isVisible().catch(() => false)) {
      await deadlineSheet.getByRole("button", { name: /run without clock goal/i }).click();
    }
    await expect(page.getByTestId("timer-clock")).toBeVisible();
    expect(await page.locator(".app-header").count()).toBe(0);

    const doneStepRect = await page
      .getByRole("button", { name: /done step|finish routine/i })
      .evaluate((el) => {
        const r = el.getBoundingClientRect();
        return { top: r.top, bottom: r.bottom, viewportHeight: window.innerHeight };
      });
    expect(doneStepRect.top).toBeGreaterThanOrEqual(0);
    expect(doneStepRect.bottom).toBeLessThanOrEqual(doneStepRect.viewportHeight);

    // #12: End Early opens accessible ModalSheet with Keep Going / End Routine pinned
    await page.getByRole("button", { name: /end early/i }).click();
    const endModal = page.getByTestId("timer-end-confirm-modal");
    await expect(endModal).toBeVisible();
    await expect(endModal.locator(".modal-footer").getByRole("button", { name: /end routine/i })).toBeVisible();
    await endModal.getByRole("button", { name: /keep going/i }).click();
    await expect(endModal).toBeHidden();

    // #14: Returning to Home (Keep Running) via 3-way exit dialog shows top-of-Home ActiveRoutineResumeBanner for activeChild
    await page.getByRole("button", { name: /end early/i }).click();
    await page
      .getByTestId("timer-end-confirm-modal")
      .getByRole("button", { name: /back to home \(keep running\)/i })
      .click();
    await waitForHomeHydrated(page);
    const resumeBanner = page.getByTestId("active-routine-resume-banner");
    await expect(resumeBanner).toBeVisible();
    const bannerRect = await resumeBanner.evaluate((el) => {
      const r = el.getBoundingClientRect();
      return { top: r.top, bottom: r.bottom, viewportHeight: window.innerHeight };
    });
    expect(bannerRect.top).toBeGreaterThanOrEqual(0);
    expect(bannerRect.bottom).toBeLessThanOrEqual(bannerRect.viewportHeight);
  });

  test("Android POC UI/UX Parity Flows: Top bar controls, inline Add Child, One-Time Starter, Timer Step Action & Look sheets", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // 1. Top bar Christmas toggle & Notification Settings quick sheet
    const xmasBtn = page.getByTestId("toggle-christmas-theme-button");
    await xmasBtn.click();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "christmas-daylight");
    await expect(page.getByTestId("sketchbook-snowfall")).toBeVisible();
    await xmasBtn.click();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "daylight");

    await page.getByTestId("notification-settings-button").click();
    const notifSheet = page.getByTestId("quick-notification-settings-sheet");
    await expect(notifSheet).toBeVisible();
    await assertWcagAndTargets(page, "Notification Settings quick sheet");
    await notifSheet.getByRole("button", { name: /^done$/i }).click();

    // 2. Always-visible Child Switcher -> + Add Child inline sheet
    await page.getByRole("button", { name: /add child/i }).click();
    const childSheet = page.getByTestId("child-profile-sheet");
    await expect(childSheet).toBeVisible();
    await childSheet.getByLabel(/child name/i).fill("Sam");
    await childSheet.getByRole("button", { name: /sky blue/i }).click();
    await childSheet.getByRole("button", { name: /^add child$/i }).click();
    await expect(page.getByRole("button", { name: /sam.*selected/i })).toBeVisible();

    // 3. One-Time Starter Sheet -> Baking Cookies -> Start Now
    await page.getByRole("button", { name: /one-time/i }).click();
    const starterSheet = page.getByTestId("one-time-starter-sheet");
    await expect(starterSheet).toBeVisible();
    await assertWcagAndTargets(page, "One-Time Starter Sheet");
    await starterSheet.getByRole("button", { name: /baking cookies/i }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await expect(editor).toBeVisible();
    await editor.getByRole("button", { name: /start now/i }).click();

    // 4. Active Timer: Climbing Vine + Step Action Sheet + Live Look Customize Sheet
    await expect(page.getByTestId("climbing-vine-progress")).toBeVisible();
    await page.getByRole("button", { name: /mix dough/i }).click();
    const stepActionSheet = page.getByTestId("timer-step-action-sheet");
    await expect(stepActionSheet).toBeVisible();
    await assertWcagAndTargets(page, "TimerStepActionSheet");
    await stepActionSheet.getByRole("button", { name: /customize look/i }).click();

    const lookSheet = page.getByTestId("live-card-customize-sheet");
    await expect(lookSheet).toBeVisible();
    await lookSheet.getByRole("button", { name: /wildberry/i }).click();
    await lookSheet.getByRole("button", { name: /apply look/i }).click();
    await expect(lookSheet).toBeHidden();
  });

  test("AC-DR11: Routine Editor step cards expose direct top-right drag grips, single-line icon-only Copy/Delete, and comfortable height on 360x800", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    await page.getByRole("button", { name: "Edit Morning Preschool" }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await expect(editor).toBeVisible();

    // No 3-dot overflow accordion button exists
    await expect(editor.getByRole("button", { name: /more actions for/i })).toHaveCount(0);

    // Direct drag grip, icon-only Copy, and icon-only Remove are immediately visible and >= 48x48
    const firstCard = editor.locator(".editor-step-summary-card").first();
    const metrics = await firstCard.evaluate((card) => {
      const cardRect = card.getBoundingClientRect();
      const grip = card.querySelector<HTMLButtonElement>(".sortable-handle")!;
      const copyBtn = card.querySelector<HTMLButtonElement>('button[aria-label^="Duplicate "]')!;
      const removeBtn = card.querySelector<HTMLButtonElement>('button[aria-label^="Remove "]')!;
      return {
        cardHeight: cardRect.height,
        gripWidth: grip.getBoundingClientRect().width,
        gripHeight: grip.getBoundingClientRect().height,
        copyText: copyBtn.textContent?.trim() ?? "",
        copyWidth: copyBtn.getBoundingClientRect().width,
        copyHeight: copyBtn.getBoundingClientRect().height,
        removeText: removeBtn.textContent?.trim() ?? "",
        removeWidth: removeBtn.getBoundingClientRect().width,
        removeHeight: removeBtn.getBoundingClientRect().height
      };
    });

    expect(metrics.cardHeight).toBeGreaterThanOrEqual(115);
    expect(metrics.gripWidth).toBeGreaterThanOrEqual(48);
    expect(metrics.gripHeight).toBeGreaterThanOrEqual(48);
    expect(metrics.copyText).toBe("");
    expect(metrics.copyWidth).toBeGreaterThanOrEqual(48);
    expect(metrics.copyHeight).toBeGreaterThanOrEqual(48);
    expect(metrics.removeText).toBe("");
    expect(metrics.removeWidth).toBeGreaterThanOrEqual(48);
    expect(metrics.removeHeight).toBeGreaterThanOrEqual(48);

    await assertWcagAndTargets(page, "Routine Editor direct drag grip & icon actions on 360x800");
  });

  test("AC-P1HOME6: Routine Editor task list timing quick edits (-1m/+1m) fit on one row at 360x800, update totals live, and pass WCAG 2.1 AA at 200% scale", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    await page.getByRole("button", { name: "Edit Morning Preschool" }).click();
    const editor = page.getByTestId("routine-editor-sheet");
    await expect(editor).toBeVisible();

    const firstCard = editor.locator(".editor-step-summary-card").first();
    const firstTitle =
      (await firstCard.locator(".editor-step-summary-title").textContent())?.trim() ?? "";
    const initialTotalText =
      (await editor.locator(".editor-steps-header .badge-pill").textContent())?.trim() ?? "";

    const minusBtn = firstCard.getByRole("button", { name: `−1m for ${firstTitle}` });
    const plusBtn = firstCard.getByRole("button", { name: `+1m for ${firstTitle}` });
    await expect(minusBtn).toBeVisible();
    await expect(plusBtn).toBeVisible();

    // Verify all 4 action-row buttons (-1m, +1m, Copy, Remove) are >= 48x48 and fit on a single row at 360px
    const rowMetrics = await firstCard.evaluate((card) => {
      const minus = card.querySelector<HTMLButtonElement>(".editor-step-timing-btn--minus")!;
      const plus = card.querySelector<HTMLButtonElement>(".editor-step-timing-btn--plus")!;
      const copy = card.querySelector<HTMLButtonElement>('button[aria-label^="Duplicate "]')!;
      const del = card.querySelector<HTMLButtonElement>('button[aria-label^="Remove "]')!;
      const mr = minus.getBoundingClientRect();
      const pr = plus.getBoundingClientRect();
      const cr = copy.getBoundingClientRect();
      const dr = del.getBoundingClientRect();
      return {
        minusW: mr.width,
        minusH: mr.height,
        plusW: pr.width,
        plusH: pr.height,
        sameRow:
          Math.abs(mr.top - pr.top) <= 2 &&
          Math.abs(mr.top - cr.top) <= 2 &&
          Math.abs(mr.top - dr.top) <= 2
      };
    });
    expect(rowMetrics.minusW).toBeGreaterThanOrEqual(48);
    expect(rowMetrics.minusH).toBeGreaterThanOrEqual(48);
    expect(rowMetrics.plusW).toBeGreaterThanOrEqual(48);
    expect(rowMetrics.plusH).toBeGreaterThanOrEqual(48);
    expect(rowMetrics.sameRow).toBe(true);

    // Tap +1m and verify Total updates live
    await plusBtn.click();
    await expect(editor.locator(".editor-steps-header .badge-pill")).not.toHaveText(
      initialTotalText
    );
    await assertWcagAndTargets(page, "Routine Editor timing quick edits 360x800 daylight");

    // Verify 200% text scaling produces zero horizontal overflow and zero WCAG violations
    await page.addStyleTag({ content: "html { font-size: 200% !important; }" });
    await assertWcagAndTargets(page, "Routine Editor timing quick edits 360x800 @ 200% scale");
  });

  test("AC-P1HOME7: Full-Screen Zoomable Growing Tree opens in 1 tap from Home portrait, zooms 100%-250%, transitions to Tree Details, and passes WCAG 2.1 AA at 360x800 & 200% scale", { tag: "@a11y" }, async ({
    page
  }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/");
    await waitForHomeHydrated(page);

    // 1-tap from Home tree portrait
    const zoomButton = page.getByTestId("home-tree-zoom-button");
    await expect(zoomButton).toBeVisible();
    await zoomButton.click();

    const viewer = page.getByTestId("tree-fullscreen-viewer");
    await expect(viewer).toBeVisible();

    const zoomOut = viewer.getByRole("button", { name: "Zoom out" });
    const zoomReset = viewer.getByTestId("tree-zoom-reset-button");
    const zoomIn = viewer.getByRole("button", { name: "Zoom in" });

    await expect(zoomOut).toBeDisabled();
    await expect(zoomReset).toContainText("100%");
    await zoomIn.click();
    await expect(zoomReset).toContainText("150%");
    await zoomIn.click();
    await expect(zoomReset).toContainText("200%");
    await zoomIn.click();
    await expect(zoomReset).toContainText("250%");
    await expect(zoomIn).toBeDisabled();

    // Verify >= 48x48 targets and zero WCAG 2.1 AA violations at 360x800
    await assertWcagAndTargets(page, "Full-Screen Growing Tree 360x800 daylight");

    // Verify 200% text scaling produces zero horizontal overflow and zero WCAG violations
    await page.addStyleTag({ content: "html { font-size: 200% !important; }" });
    await assertWcagAndTargets(page, "Full-Screen Growing Tree 360x800 @ 200% scale");

    // Reset zoom and transition to Tree Progress Sheet
    await zoomReset.click();
    await expect(zoomReset).toContainText("100%");
    await viewer.getByRole("button", { name: /Tree Details/i }).click();
    await expect(page.getByTestId("tree-garden-progress-sheet")).toBeVisible();
  });

  for (const theme of ["daylight", "bedtime-dark", "christmas-daylight", "christmas-dark"]) {
    test(`AC-SSR7, AC-RRN5, AC-RRN16: ${theme}: signed-out notification settings pass WCAG 2.1 AA at 360x800 and 200% scale`, { tag: "@a11y-only" }, async ({
      page
    }) => {
      // Playwright's headless shell always reports notifications as denied
      await page.addInitScript(() => {
        Object.defineProperty(window.Notification, "permission", { get: () => "granted" });
      });
      await page.setViewportSize({ width: 360, height: 800 });
      await page.goto("/");
      await waitForHomeHydrated(page);
      if (theme.startsWith("christmas")) await page.getByTestId("toggle-christmas-theme-button").click();
      if (theme.endsWith("dark")) await page.getByTestId("toggle-theme-button").click();
      await expect(page.locator("html")).toHaveAttribute("data-theme", theme);

      await page.getByRole("button", { name: /Notification settings/i }).click();
      const sheet = page.getByTestId("quick-notification-settings-sheet");
      await expect(sheet.getByTestId("push-state-local-only")).toBeVisible();
      await expect(sheet.getByRole("button", { name: /Open Family Sync/i })).toBeVisible();
      // AC-MPT1..3: one radio group, so the step is shown one way or not at all
      const choices = sheet.getByRole("radiogroup", { name: "Show Current Step" });
      const off = choices.getByRole("radio", { name: /^Off/ });
      const notification = choices.getByRole("radio", { name: /^Notification/ });
      const media = choices.getByRole("radio", { name: /^Media Player/ });
      await expect(off).toHaveAttribute("aria-checked", "true");
      await notification.click();
      await expect(notification).toHaveAttribute("aria-checked", "true");
      await media.click();
      await expect(media).toHaveAttribute("aria-checked", "true");
      await expect(notification).toHaveAttribute("aria-checked", "false");
      const tick = sheet.getByRole("slider", { name: "Tick Volume" });
      await expect(tick).toHaveValue("5");
      expect((await tick.boundingBox())!.height).toBeGreaterThanOrEqual(48);
      await assertWcagAndTargets(page, `Notification settings ${theme} 360x800`);

      await page.addStyleTag({ content: "html { font-size: 200% !important; }" });
      await assertWcagAndTargets(page, `Notification settings ${theme} 360x800 @ 200% scale`);
    });
  }

  test("AC-MPT8, AC-MPT10: Media Player shows the running step on the media tile", async ({ page }) => {
    await page.addInitScript(() => {
      window.localStorage.setItem("rootines.mediaPlayer", "true");
    });
    await page.goto("/");
    await waitForHomeHydrated(page);
    await page.getByRole("button", { name: "Start Morning Preschool" }).click();
    await page.getByRole("button", { name: /Run Without Clock Goal/i }).click();

    const title = () => page.evaluate(() => navigator.mediaSession.metadata?.title ?? "");
    await expect.poll(title).not.toBe("");
    const first = await title();
    expect(await page.evaluate(() => navigator.mediaSession.playbackState)).toBe("playing");
    await page.getByRole("button", { name: /Done Step/i }).click();
    await expect.poll(title).not.toBe(first);
  });

  for (const theme of ["daylight", "bedtime-dark", "christmas-daylight", "christmas-dark"]) {
    test(`AC-TG1..TG5, AC-TG7: ${theme}: parent sets a tree reward, child claims it through the Parent Gate, Grove survives reload, WCAG 2.1 AA at 360x800 & 200% scale`, { tag: "@a11y" }, async ({
      page
    }) => {
      const reward = "Ice cream trip with Grandma and Grandpa";
      const auditBothScales = async (label: string) => {
        await assertWcagAndTargets(page, `${label} (${theme}) 360x800`);
        const scale = await page.addStyleTag({ content: "html { font-size: 200% !important; }" });
        await assertWcagAndTargets(page, `${label} (${theme}) 360x800 @ 200% scale`);
        await scale.evaluate((node) => (node as Element).remove());
      };

      await page.setViewportSize({ width: 360, height: 800 });
      await page.addInitScript((key) => {
        window.localStorage.setItem("rootines.theme", key);
      }, theme);
      await page.goto("/");
      await waitForHomeHydrated(page);
      await expect(page.locator("html")).toHaveAttribute("data-theme", theme);

      // Parent: 0-star guard, then award 1 star and save a 1-star reward goal
      await openParentsCornerFromHome(page);
      const incentive = page.getByRole("region", { name: /tree incentive & grove goal/i });
      const awardNow = incentive.getByRole("button", { name: /award & plant new tree now/i });
      await expect(awardNow).toBeDisabled();
      await page.getByRole("button", { name: "Add 1 star" }).click();
      await page.getByRole("button", { name: "Save", exact: true }).click();
      await expect(awardNow).toBeEnabled();

      await incentive.getByRole("button", { name: "Save Incentive" }).click();
      await expect(incentive.getByRole("alert")).toContainText(/enter an incentive/i);
      await incentive.getByLabel("Incentive / Reward").fill(reward);
      await incentive.getByLabel("Custom star goal").fill("1");
      await incentive.getByRole("button", { name: "Save Incentive" }).click();
      await expect(incentive.getByRole("status")).toContainText(reward);
      await auditBothScales("Parents Corner tree incentive");

      // Child: Home shows Ready, claim passes through the Parent Gate
      await page.goto("/");
      await waitForHomeHydrated(page);
      const heroBody = page.getByTestId("home-tree-progress-button");
      await expect(heroBody).toContainText(`Ready! ${reward}`);
      await auditBothScales("Home reward ready");

      await heroBody.click();
      const sheet = page.getByTestId("tree-garden-progress-sheet");
      await expect(sheet.getByTestId("tree-incentive-section")).toBeVisible();
      await auditBothScales("Tree sheet reward ready");

      await sheet.getByRole("button", { name: /claim reward & plant new tree/i }).click();
      await expect(page.getByTestId("plant-new-tree-modal")).toHaveCount(0);
      await solveParentGate(page);
      const plantModal = page.getByTestId("plant-new-tree-modal");
      await expect(plantModal).toBeVisible();
      await auditBothScales("Plant a New Tree");

      await plantModal.getByRole("button", { name: /confirm & plant new tree/i }).click();
      await expect(sheet.getByTestId("tree-grove-section")).toContainText(reward);
      await expect(sheet.getByTestId("tree-incentive-section")).toHaveCount(0);
      await auditBothScales("Tree sheet Grove");

      // The Grove and the fresh sprout persist
      await page.reload();
      await waitForHomeHydrated(page);
      await expect(heroBody).toContainText("0 stars");
      await expect(heroBody).toContainText("tree grown in Grove");
    });
  }

  for (const theme of ["daylight", "bedtime-dark", "christmas-daylight", "christmas-dark"] as const) {
    test(`AC-ICC1..ICC6: ${theme}: built-in icons use card colors at >= 3:1 on Home, Editor, Picker, and Timer (360x800 & 200% scale)`, { tag: "@a11y" }, async ({
      page
    }) => {
      const assertIcons = async (scope: string, minCount: number) => {
        const icons = await page.evaluate(() => {
          const luminance = (rgb: number[]) => {
            const [r, g, b] = rgb.map((v) => {
              const c = v / 255;
              return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
            });
            return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!;
          };
          const parse = (css: string) => (css.match(/[\d.]+/g) ?? []).slice(0, 3).map(Number);
          const dialogs = document.querySelectorAll('[role="dialog"]');
          const root: ParentNode = dialogs[dialogs.length - 1] ?? document;
          return Array.from(root.querySelectorAll<HTMLElement>(".icon-preview-tinted")).map((el) => {
            const color = getComputedStyle(el).color;
            let host: HTMLElement | null = el;
            let bg = "rgb(255, 255, 255)";
            while (host) {
              const candidate = getComputedStyle(host).backgroundColor;
              if (!/rgba\(.*, 0\)|transparent/.test(candidate)) {
                bg = candidate;
                break;
              }
              host = host.parentElement;
            }
            const card = el.closest<HTMLElement>("[data-pencil-color], [data-routine-theme]");
            const token = card
              ? getComputedStyle(card)
                  .getPropertyValue(card.dataset.pencilColor ? "--swatch-border" : "--routine-border")
                  .trim()
              : null;
            const probe = document.createElement("span");
            if (token) probe.style.color = token;
            const [a, b] = [luminance(parse(color)), luminance(parse(bg))];
            return {
              color,
              expected: token ? probe.style.color : null,
              ratio: (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05),
              hasShape: el.querySelector("svg path") !== null
            };
          });
        });
        expect(icons.length, `[${scope}] tinted icons`).toBeGreaterThanOrEqual(minCount);
        for (const icon of icons) {
          expect(icon.hasShape, `[${scope}] vector shape`).toBe(true);
          if (icon.expected) expect(icon.color, `[${scope}] card color`).toBe(icon.expected);
          expect(icon.ratio, `[${scope}] ${icon.color} contrast`).toBeGreaterThanOrEqual(3);
        }
      };
      const audit = async (label: string, minCount: number) => {
        await assertIcons(`${label} (${theme})`, minCount);
        await assertWcagAndTargets(page, `${label} (${theme}) 360x800`);
        const scale = await page.addStyleTag({ content: "html { font-size: 200% !important; }" });
        await assertWcagAndTargets(page, `${label} (${theme}) 360x800 @ 200% scale`);
        await scale.evaluate((node) => (node as Element).remove());
      };

      await page.setViewportSize({ width: 360, height: 800 });
      await page.addInitScript((key) => {
        window.localStorage.setItem("rootines.theme", key);
      }, theme);
      await page.goto("/");
      await waitForHomeHydrated(page);
      await audit("Home", 2);

      await page.getByRole("button", { name: "Edit Morning Preschool" }).click();
      const editor = page.getByTestId("routine-editor-sheet");
      await expect(editor).toBeVisible();
      await audit("Routine Editor", 4);
      await editor.getByRole("button", { name: "Choose routine icon" }).click();
      const picker = page.getByTestId("icon-picker-modal");
      await expect(picker).toBeVisible();
      await audit("Icon Picker", 101);
      await page.keyboard.press("Escape");
      await expect(picker).toBeHidden();
      await page.keyboard.press("Escape");
      await expect(editor).toBeHidden();

      await page.getByRole("button", { name: "Start Morning Preschool" }).click();
      const prompt = page.getByTestId("start-deadline-prompt-sheet");
      const medallion = page.locator(".timer-hero-medallion");
      await expect(prompt.or(medallion).first()).toBeVisible();
      if (await prompt.isVisible()) {
        await prompt.getByRole("button", { name: /finish by .* \(on-time\)/i }).click();
      }
      await expect(medallion).toBeVisible();
      await audit("Active Timer", 4);
    });
  }
});

test("AC-P1BACK2/5: device Back after on-screen Back or a reload leaves no extra Home entry", async ({ page }) => {
  await page.goto("about:blank");
  await page.goto("./");

  await page.getByTestId("home-drawing-button").click();
  await page.getByTestId("drawing-back-button").click();
  await expect(page.getByTestId("home-drawing-button")).toBeVisible();

  await page.getByTestId("home-drawing-button").click();
  await page.reload();
  await expect(page.getByTestId("home-drawing-button")).toBeVisible();
  await expect.poll(() => page.evaluate(() => window.history.state?.rootinesView)).toBe("home");

  // One Back from Home leaves the app.
  await page.goBack();
  expect(page.url()).toBe("about:blank");
});

test("AC-P1BACK1: device Back closes the full-screen tree and sheets, then leaves from Home", async ({ page }) => {
  await page.goto("about:blank");
  await page.goto("./");
  const viewer = page.getByTestId("tree-fullscreen-viewer");
  const sheet = page.getByTestId("tree-garden-progress-sheet");

  await page.getByTestId("home-tree-zoom-button").click();
  await expect(viewer).toBeVisible();
  await page.goBack();
  await expect(viewer).toBeHidden();

  // One overlay replacing another keeps a single entry.
  await page.getByTestId("home-tree-progress-button").click();
  await expect(sheet).toBeVisible();
  await page.goBack();
  await expect(sheet).toBeHidden();

  await page.goBack();
  expect(page.url()).toBe("about:blank");
});

test("AC-P1BACK1: Back on an unsaved drawing keeps it open until discarded", async ({ page }) => {
  await page.goto("./");
  await page.getByTestId("home-drawing-button").click();
  await page.getByTestId("new-drawing-button").first().click();
  const modal = page.getByTestId("sketch-canvas-modal");
  const box = (await modal.locator("canvas").boundingBox())!;
  await page.mouse.move(box.x + box.width * 0.2, box.y + box.height * 0.2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width * 0.8, box.y + box.height * 0.8, { steps: 6 });
  await page.mouse.up();

  const discardPrompt = modal.getByRole("alertdialog");
  await page.goBack();
  await expect(discardPrompt).toBeVisible();
  await page.goBack();
  await expect(discardPrompt).toBeVisible();

  await discardPrompt.locator(".danger-button").click();
  await expect(modal).toBeHidden();
  await page.goBack();
  await expect(page.getByTestId("home-drawing-button")).toBeVisible();
});
