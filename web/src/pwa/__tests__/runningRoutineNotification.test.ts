import fs from "node:fs";
import path from "node:path";
import { DefaultRoutines } from "@rootines/domain";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  buildRoutineStartAlertPayload,
  buildRunningRoutinePayload,
  buildStepOvertimePayload,
  pushTopicForChild,
  type RunningRoutineUpdateRow
} from "../../../../supabase/functions/_shared/reminderPayload";
import { completeCurrentStep, startRoutineRun, togglePause } from "../../timer/timerEngine";
import {
  buildCurrentStepNotification,
  readShowCurrentStep,
  writeShowCurrentStep
} from "../runningRoutineNotification";

const NOW = Date.UTC(2026, 11, 31, 0, 40, 0); // 7:40 PM in New York
const ROW: RunningRoutineUpdateRow = {
  subscription_id: "sub-1",
  endpoint: "https://push.example.test/1",
  p256dh: "p",
  auth: "a",
  timezone: "America/New_York",
  child_id: "child 1",
  kind: "step",
  child_name: "Ava",
  routine_title: "Bedtime",
  step_title: "Brush Teeth",
  step_number: 3,
  step_count: 6,
  status: "running",
  segment_end_epoch_millis: NOW + 120_000,
  seq: 50
};

function startRun(childName = "Ava") {
  const routine = DefaultRoutines.morningPreschool("hh", "user");
  return startRoutineRun({
    routine,
    childId: "child 1",
    childName,
    deviceId: "dev",
    updatedByName: "Parent",
    nowEpochMillis: NOW
  });
}

describe("Running routine push text (AC-RRN2, AC-RRN6, AC-RRN11)", () => {
  it("shows the step and its end time silently, and opens the timer without starting a routine", () => {
    expect(buildRunningRoutinePayload(ROW, NOW)).toEqual({
      title: "Ava · Brush Teeth until 7:42 PM",
      body: "Step 3 of 6 · Bedtime",
      routineId: null,
      childId: "child 1",
      url: "/?openTimer=child%201",
      tag: "rootines-run-child 1",
      isTest: false,
      silent: true,
      hideWhenOpen: true,
      seq: 50
    });
  });

  it("words paused, past-time, finished, and ended runs", () => {
    const title = (patch: Partial<RunningRoutineUpdateRow>) =>
      buildRunningRoutinePayload({ ...ROW, ...patch }, NOW).title;
    expect(title({ status: "paused" })).toBe("Ava · Brush Teeth paused");
    expect(title({ segment_end_epoch_millis: NOW - 1 })).toBe("Ava · Brush Teeth is taking extra time");
    expect(title({ kind: "finished", status: "finished" })).toBe("Ava finished Bedtime");
    expect(title({ kind: "ended" })).toBe("Ava's Bedtime ended");
  });

  it("makes the overtime alert audible", () => {
    const payload = buildStepOvertimePayload({ ...ROW, run_id: "r", segment_id: "s3" });
    expect(payload.title).toBe("Ava · Brush Teeth is taking extra time");
    expect(payload.silent).toBe(false);
    expect(payload.tag).toBe("rootines-run-child 1");
  });

  it("gives the start alert a sequence so it never replaces a newer step (AC-RRN9)", () => {
    const payload = buildRoutineStartAlertPayload({
      ...ROW,
      run_id: "r",
      started_by_name: "Sam",
      expected_finish_at: "2026-12-31T01:05:00Z",
      queued_at: "2026-12-31T00:40:00.000Z"
    });
    expect(payload.seq).toBe(NOW);
  });

  it("uses a push topic that is valid for any child id", () => {
    const topics = ["child 1", "c".repeat(128), "child_2"].map(pushTopicForChild);
    for (const topic of topics) expect(topic).toMatch(/^[A-Za-z0-9_-]{1,32}$/);
    expect(new Set(topics).size).toBe(3);
  });
});

describe("Current step notification on this device (AC-RRN2, AC-RRN4)", () => {
  it("matches the wording of the pushed update", () => {
    const state = startRun();
    const step = state.routineSnapshot.segments[0]!;
    const local = buildCurrentStepNotification(state, NOW, "America/New_York")!;
    const pushed = buildRunningRoutinePayload(
      {
        ...ROW,
        routine_title: state.routineSnapshot.title,
        step_title: step.title,
        step_number: 1,
        step_count: state.routineSnapshot.segments.length,
        segment_end_epoch_millis: state.segmentEndEpochMillis
      },
      NOW
    );
    expect(local).toEqual({ title: pushed.title, body: pushed.body, tag: pushed.tag, childId: "child 1", url: pushed.url });
  });

  it("follows the step, pause, and extra time", () => {
    const state = startRun();
    const second = completeCurrentStep(state, NOW + 1000);
    expect(buildCurrentStepNotification(second, NOW + 1000)!.body).toMatch(/^Step 2 of /);
    expect(buildCurrentStepNotification(togglePause(state, NOW + 1000), NOW + 1000)!.title).toMatch(/ paused$/);
    expect(buildCurrentStepNotification(state, state.segmentEndEpochMillis + 1)!.title).toMatch(
      / is taking extra time$/
    );
  });

  it("leaves out the placeholder child name", () => {
    const state = startRun("Kiddo");
    expect(buildCurrentStepNotification(state, NOW)!.title.startsWith(state.routineSnapshot.segments[0]!.title)).toBe(true);
  });

  it("shows nothing without an unfinished run", () => {
    expect(buildCurrentStepNotification(null, NOW)).toBeNull();
    expect(buildCurrentStepNotification({ ...startRun(), status: "finished" }, NOW)).toBeNull();
  });
});

describe("Show Current Step preference (AC-RRN1)", () => {
  beforeEach(() => window.localStorage.clear());
  it("is off until turned on, and is kept on this device", () => {
    expect(readShowCurrentStep()).toBe(false);
    writeShowCurrentStep(true);
    expect(readShowCurrentStep()).toBe(true);
    writeShowCurrentStep(false);
    expect(readShowCurrentStep()).toBe(false);
  });
});

interface FakeNote {
  title: string;
  tag: string;
  data: { seq?: number };
  silent?: boolean;
  renotify?: boolean;
  close(): void;
}

/** Loads push-sw.js. `stacks` mimics a device that ignores the tag and never replaces. */
function loadWorker({ stacks = false, visible = false } = {}) {
  const code = fs.readFileSync(path.resolve(process.cwd(), "public/push-sw.js"), "utf-8");
  const handlers: Record<string, (event: unknown) => void> = {};
  let notes: FakeNote[] = [];
  const fakeSelf = {
    addEventListener: (type: string, fn: (event: unknown) => void) => (handlers[type] = fn),
    registration: {
      scope: "https://rootines.example.test/",
      showNotification: vi.fn(async (title: string, options: Omit<FakeNote, "title" | "close">) => {
        if (!stacks) notes = notes.filter((n) => n.tag !== options.tag);
        const note: FakeNote = { ...options, title, close: () => (notes = notes.filter((n) => n !== note)) };
        notes.push(note);
      }),
      getNotifications: async ({ tag }: { tag: string }) => notes.filter((n) => n.tag === tag)
    },
    clients: {
      matchAll: async () => [{ url: "https://rootines.example.test/", visibilityState: visible ? "visible" : "hidden" }]
    }
  };
  new Function("self", code)(fakeSelf);
  const send = async (type: string, event: object) => {
    const pending: Promise<unknown>[] = [];
    handlers[type]!({ ...event, waitUntil: (p: Promise<unknown>) => pending.push(p) });
    await Promise.all(pending);
  };
  return {
    push: (payload: object) => send("push", { data: { json: () => payload } }),
    message: (data: unknown) => send("message", { data }),
    titles: () => notes.map((n) => n.title),
    notes: () => notes
  };
}

describe("Service worker (AC-RRN2, AC-RRN3, AC-RRN9)", () => {
  const show = (title: string, seq: number) => ({
    type: "ROOTINES_SHOW_STEP",
    notification: { title, body: "b", tag: "rootines-run-c", childId: "c", url: "/?openTimer=c", seq }
  });
  const step = (title: string, seq: number) => ({
    title, body: "b", tag: "rootines-run-c", childId: "c", url: "/", silent: true, hideWhenOpen: true, seq
  });

  it("shows the step silently and clears it on return, even when both happen at once", async () => {
    const sw = loadWorker();
    await sw.message(show("one", 1));
    expect(sw.notes()[0]).toMatchObject({ silent: true, renotify: false });
    await Promise.all([sw.message(show("two", 2)), sw.message({ type: "ROOTINES_CLEAR_STEP", childId: "c" })]);
    expect(sw.titles()).toEqual([]);
  });

  it("keeps one notification on a device that stacks them", async () => {
    const sw = loadWorker({ stacks: true });
    await sw.message(show("one", 1));
    await sw.message(show("two", 2));
    expect(sw.titles()).toEqual(["two"]);
  });

  it("replaces a step notification that was left showing with an audible overtime alert (AC-RRN12)", async () => {
    const sw = loadWorker();
    await sw.message(show("Brush Teeth until 7:42 PM", 100));
    await sw.push({ ...step("Brush Teeth is taking extra time", 200), silent: false });
    expect(sw.titles()).toEqual(["Brush Teeth is taking extra time"]);
    expect(sw.notes()[0]).toMatchObject({ silent: false, renotify: true });
  });

  it("ignores an update older than the one showing", async () => {
    const sw = loadWorker();
    await sw.push(step("newer", 20));
    await sw.push(step("older", 10));
    expect(sw.titles()).toEqual(["newer"]);
  });

  it("stays quiet while the app is open, except on Apple devices, which must show every push", async () => {
    const sw = loadWorker({ visible: true });
    await sw.push(step("hidden", 1));
    expect(sw.titles()).toEqual([]);
    await sw.push({ ...step("apple", 2), hideWhenOpen: false });
    expect(sw.titles()).toEqual(["apple"]);
  });

  it("still alerts with sound for reminders", async () => {
    const sw = loadWorker({ visible: true });
    await sw.push({ title: "Time to start", body: "b", tag: "t" });
    expect(sw.notes()[0]).toMatchObject({ silent: false, renotify: true });
  });

  it("ignores unrelated messages", async () => {
    const sw = loadWorker();
    await sw.message({ type: "SKIP_WAITING" });
    await sw.message(null);
    expect(sw.titles()).toEqual([]);
  });
});
