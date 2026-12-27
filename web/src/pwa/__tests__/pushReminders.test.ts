import { describe, expect, it } from "vitest";
import {
  buildStartReminderPayload,
  buildTestReminderPayload,
  classifyPushStatusCode,
  formatClockTime,
  formatIsoTimeInTimezone,
  type DueStartReminderRow
} from "../../../../supabase/functions/_shared/reminderPayload";
import {
  detectDeviceTimezone,
  detectPushReminderState,
  extractStartRoutineParam,
  urlBase64ToUint8Array
} from "../pushReminders";

describe("Server-side reminder payload & status classification (AC-SSR3, AC-SSR5)", () => {
  it("formats 12-hour clock times and timezone-aware ISO timestamps cleanly", () => {
    expect(formatClockTime(0, 15)).toBe("12:15 AM");
    expect(formatClockTime(8, 0)).toBe("8:00 AM");
    expect(formatClockTime(19, 30)).toBe("7:30 PM");

    // 2026-12-28 12:30:00Z is 7:30 AM in America/New_York (EST, UTC-5)
    expect(formatIsoTimeInTimezone("2026-12-28T12:30:00Z", "America/New_York")).toBe("7:30 AM");
    // Invalid timezone falls back gracefully to UTC instead of throwing
    expect(formatIsoTimeInTimezone("2026-12-28T12:30:00Z", "Invalid/Zone")).toBe("12:30 PM");
  });

  it("builds a start-time push payload with deep-link URL and non-stacking tag", () => {
    const row: DueStartReminderRow = {
      subscription_id: "sub-1",
      user_id: "u-1",
      household_id: "hh-1",
      device_id: "dev-1",
      endpoint: "https://push.example.test/1",
      p256dh: "p256dh-key",
      auth: "auth-key",
      timezone: "America/New_York",
      routine_id: "routine_morning",
      routine_title: "Morning Preschool",
      target_hour: 8,
      target_minute: 0,
      planned_minutes: 32,
      effective_lead_minutes: 5,
      scheduled_for_date: "2026-12-28",
      recommended_start_at: "2026-12-28T12:28:00Z",
      scheduled_fire_at: "2026-12-28T12:23:00Z"
    };

    expect(buildStartReminderPayload(row)).toEqual({
      title: "Time to start Morning Preschool",
      body: "Start by 7:28 AM to finish by 8:00 AM.",
      routineId: "routine_morning",
      url: "/?startRoutine=routine_morning",
      tag: "rootines-start-routine_morning",
      isTest: false
    });

    const testPayload = buildTestReminderPayload();
    expect(testPayload.isTest).toBe(true);
    expect(testPayload.routineId).toBeNull();
    expect(testPayload.url).toBe("/");
  });

  it("classifies HTTP status codes for delivered, stale 404/410 pruning, and transient retry", () => {
    expect(classifyPushStatusCode(201)).toBe("delivered");
    expect(classifyPushStatusCode(200)).toBe("delivered");
    expect(classifyPushStatusCode(404)).toBe("gone");
    expect(classifyPushStatusCode(410)).toBe("gone");
    expect(classifyPushStatusCode(429)).toBe("retry");
    expect(classifyPushStatusCode(503)).toBe("retry");
    expect(classifyPushStatusCode(undefined)).toBe("retry");
  });
});

describe("PWA push reminder state detection & deep-link parsing (AC-SSR6, AC-SSR7)", () => {
  it("resolves all 6 device and permission states accurately", () => {
    const base = {
      isSignedIn: true,
      hasHousehold: true,
      isIosSafariBrowser: false,
      isPushSupported: true,
      vapidPublicKey: "BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8U",
      notificationPermission: "default" as NotificationPermission,
      isSubscribed: false
    };

    expect(detectPushReminderState({ ...base, isSignedIn: false })).toBe("local-only");
    expect(detectPushReminderState({ ...base, hasHousehold: false })).toBe("local-only");
    expect(detectPushReminderState({ ...base, isIosSafariBrowser: true })).toBe("ios-browser");
    expect(detectPushReminderState({ ...base, isPushSupported: false })).toBe("unsupported");
    expect(detectPushReminderState({ ...base, vapidPublicKey: "" })).toBe("unsupported");
    expect(detectPushReminderState({ ...base, notificationPermission: "denied" })).toBe("blocked");
    expect(detectPushReminderState({ ...base, isSubscribed: false })).toBe("ready-off");
    expect(
      detectPushReminderState({
        ...base,
        notificationPermission: "granted",
        isSubscribed: true
      })
    ).toBe("enabled");
  });

  it("decodes URL-safe base64 VAPID keys to Uint8Array and parses startRoutine query params", () => {
    const bytes = urlBase64ToUint8Array("AQIDBA");
    expect(Array.from(bytes)).toEqual([1, 2, 3, 4]);

    expect(extractStartRoutineParam("?startRoutine=morning_1")).toBe("morning_1");
    expect(extractStartRoutineParam("?foo=bar&startRoutine=bedtime-2")).toBe("bedtime-2");
    expect(extractStartRoutineParam("?startRoutine=   ")).toBeNull();
    expect(extractStartRoutineParam("")).toBeNull();

    expect(detectDeviceTimezone().length).toBeGreaterThan(0);
  });
});
