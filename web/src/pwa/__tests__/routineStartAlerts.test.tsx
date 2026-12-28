import fs from "node:fs";
import path from "node:path";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import {
  buildRoutineStartAlertPayload,
  buildTestReminderPayload,
  type RoutineStartAlertRow
} from "../../../../supabase/functions/_shared/reminderPayload";
import { PushAlertSettings } from "../../components/PushAlertSettings";
import { applyDevicePushToggle, type DevicePushDeps } from "../devicePushPreferences";
import { extractOpenTimerParam, resolveOpenTimerAction } from "../pushReminders";

const ROW: RoutineStartAlertRow = {
  subscription_id: "sub-1",
  run_id: "run-1",
  endpoint: "https://push.example.test/1",
  p256dh: "p",
  auth: "a",
  timezone: "America/New_York",
  child_id: "child 1",
  child_name: "Leo",
  routine_title: "Bedtime",
  started_by_name: "Sam",
  step_count: 6,
  expected_finish_at: "2026-12-29T01:05:00Z"
};

function makeDeps(overrides: Partial<DevicePushDeps> = {}): DevicePushDeps {
  return {
    subscribe: vi.fn(async () => ({
      keys: { endpoint: "https://push.example.test/1", p256dh: "p", auth: "a" },
      permission: "granted" as NotificationPermission
    })),
    unsubscribe: vi.fn(async () => undefined),
    save: vi.fn(async () => undefined),
    update: vi.fn(async () => undefined),
    remove: vi.fn(async () => undefined),
    ...overrides
  };
}

describe("Routine start alert payload (AC-RSA7, AC-RSA9)", () => {
  it("names the child, routine, starter, and finish time, and opens the live timer instead of starting a routine", () => {
    expect(buildRoutineStartAlertPayload(ROW)).toEqual({
      title: "Leo started Bedtime",
      body: "Started by Sam. 6 steps, done around 8:05 PM.",
      routineId: null,
      childId: "child 1",
      url: "/?openTimer=child%201",
      tag: "rootines-run-child 1",
      isTest: false
    });
    expect(buildRoutineStartAlertPayload({ ...ROW, step_count: 1 }).body).toContain("1 step,");
  });

  it("uses neutral wording for the test notification", () => {
    expect(buildTestReminderPayload().body).toBe("Notifications are working on this device!");
  });
});

describe("Per-device push switches (AC-RSA1, AC-RSA2)", () => {
  const OFF = { startReminders: false, routineStartAlerts: false };

  it("subscribes on the first switch and leaves the other off", async () => {
    const deps = makeDeps();
    const res = await applyDevicePushToggle(OFF, "routineStartAlerts", deps);
    expect(res).toEqual({ prefs: { startReminders: false, routineStartAlerts: true } });
    expect(deps.save).toHaveBeenCalledWith(
      expect.objectContaining({ endpoint: "https://push.example.test/1" }),
      { startReminders: false, routineStartAlerts: true }
    );
  });

  it("only updates preferences while the other switch stays on", async () => {
    const deps = makeDeps();
    const both = await applyDevicePushToggle(
      { startReminders: true, routineStartAlerts: false },
      "routineStartAlerts",
      deps
    );
    expect(both.prefs).toEqual({ startReminders: true, routineStartAlerts: true });
    const one = await applyDevicePushToggle(both.prefs, "startReminders", deps);
    expect(one.prefs).toEqual({ startReminders: false, routineStartAlerts: true });
    expect(deps.update).toHaveBeenCalledTimes(2);
    expect(deps.subscribe).not.toHaveBeenCalled();
    expect(deps.unsubscribe).not.toHaveBeenCalled();
  });

  it("unsubscribes when the last switch turns off", async () => {
    const deps = makeDeps();
    const res = await applyDevicePushToggle(
      { startReminders: true, routineStartAlerts: false },
      "startReminders",
      deps
    );
    expect(res.prefs).toEqual(OFF);
    expect(deps.unsubscribe).toHaveBeenCalledOnce();
    expect(deps.remove).toHaveBeenCalledOnce();
  });

  it("keeps the previous switches and reports why when permission is refused", async () => {
    const deps = makeDeps({
      subscribe: vi.fn(async () => ({
        keys: null,
        permission: "denied" as NotificationPermission,
        error: "Notifications are blocked in your browser settings."
      }))
    });
    const res = await applyDevicePushToggle(OFF, "routineStartAlerts", deps);
    expect(res.prefs).toEqual(OFF);
    expect(res.error).toMatch(/blocked/i);
    expect(deps.save).not.toHaveBeenCalled();
  });
});

describe("Notification settings switches (AC-RSA2, AC-RSA9)", () => {
  const base = {
    busy: false,
    timezone: "America/New_York",
    testStatus: null,
    error: null,
    onSendTest: vi.fn()
  };

  it("shows both switches with their own state and toggles the one tapped", async () => {
    const user = userEvent.setup();
    const onToggle = vi.fn();
    render(
      <PushAlertSettings
        {...base}
        prefs={{ startReminders: true, routineStartAlerts: false }}
        onToggle={onToggle}
      />
    );
    expect(screen.getByRole("switch", { name: /Background Start Reminders/ })).toBeChecked();
    const alerts = screen.getByRole("switch", { name: /When Someone Starts a Routine/ });
    expect(alerts).not.toBeChecked();
    expect(screen.getByRole("button", { name: "Send Test Notification" })).toBeEnabled();
    await user.click(alerts);
    expect(onToggle).toHaveBeenCalledExactlyOnceWith("routineStartAlerts");
  });

  it("hides the test button while both switches are off", () => {
    render(
      <PushAlertSettings
        {...base}
        prefs={{ startReminders: false, routineStartAlerts: false }}
        onToggle={vi.fn()}
      />
    );
    expect(screen.queryByRole("button", { name: /Send Test/ })).toBeNull();
    expect(screen.getByText("Off on this device")).toBeInTheDocument();
  });
});

describe("Opening the live timer from an alert (AC-RSA7)", () => {
  it("parses ?openTimer and decides whether to show, resume, or wait", () => {
    expect(extractOpenTimerParam("?openTimer=child%201")).toBe("child 1");
    expect(extractOpenTimerParam("?openTimer=%20")).toBeNull();
    expect(extractOpenTimerParam("?startRoutine=r1")).toBeNull();

    const live = { c1: { status: "running" as const }, c2: { status: "finished" as const } };
    expect(resolveOpenTimerAction("c1", "c1", live)).toBe("show");
    expect(resolveOpenTimerAction("c1", null, live)).toBe("resume");
    expect(resolveOpenTimerAction("c1", "other", live)).toBe("resume");
    expect(resolveOpenTimerAction("c2", null, live)).toBe("wait");
    expect(resolveOpenTimerAction("missing", null, live)).toBe("wait");
  });

  it("service worker shows no Start Now action and asks an open window to show the timer", async () => {
    const code = fs.readFileSync(path.resolve(process.cwd(), "public/push-sw.js"), "utf-8");
    const handlers: Record<string, (event: unknown) => void> = {};
    const showNotification = vi.fn(async (_title: string, _options: unknown) => undefined);
    const client = {
      url: "https://rootines.example.test/",
      focus: vi.fn(async () => undefined),
      postMessage: vi.fn()
    };
    const fakeSelf = {
      addEventListener: (type: string, fn: (event: unknown) => void) => {
        handlers[type] = fn;
      },
      registration: { scope: "https://rootines.example.test/", showNotification },
      clients: { matchAll: async () => [client], openWindow: vi.fn() }
    };
    new Function("self", code)(fakeSelf);

    const pending: Promise<unknown>[] = [];
    const waitUntil = (p: Promise<unknown>) => pending.push(p);
    handlers.push!({ data: { json: () => buildRoutineStartAlertPayload(ROW) }, waitUntil });
    const options = showNotification.mock.calls[0]![1] as { data: unknown; actions?: unknown };
    expect(options.actions).toBeUndefined();

    handlers.notificationclick!({
      notification: { close: vi.fn(), data: options.data },
      waitUntil
    });
    await Promise.all(pending);
    expect(client.postMessage).toHaveBeenCalledExactlyOnceWith({
      type: "ROOTINES_OPEN_TIMER",
      childId: "child 1"
    });
    expect(client.focus).toHaveBeenCalledOnce();
  });
});
