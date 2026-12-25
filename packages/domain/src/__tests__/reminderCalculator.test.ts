import { describe, expect, it } from "vitest";
import {
  BUILTIN_ICONS,
  DEFAULT_CHILD_ID,
  DefaultRoutines,
  RoutineReminderCalculator,
  USE_DEFAULT_REMINDER_MINUTES,
  createDefaultChild,
  resolveBuiltinIcon,
  type Routine
} from "../index.js";

describe("defaults and RoutineReminderCalculator", () => {
  it("provides at least 18 built-in storybook icons including all DefaultRoutines step icons", () => {
    expect(BUILTIN_ICONS.length).toBeGreaterThanOrEqual(18);
    for (const required of [
      "star",
      "sun",
      "moon",
      "sleep",
      "potty",
      "brush_teeth",
      "get_dressed",
      "make_bed",
      "breakfast",
      "besitos",
      "car",
      "bath",
      "book",
      "pajamas",
      "pyjamas",
      "toys",
      "shoes",
      "backpack",
      "music"
    ]) {
      expect(resolveBuiltinIcon(required)).toBeDefined();
    }

    const child = createDefaultChild("hh_test");
    expect(child.id).toBe(DEFAULT_CHILD_ID);
    expect(child.name).toBe("Kiddo");
    expect(child.avatarIconKey).toBe("star");
    expect(child.colorKey).toBe("mint");

    const morning = DefaultRoutines.morningPreschool("hh_test", "u_test");
    const bedtime = DefaultRoutines.bedtimeRoutine("hh_test", "u_test");

    expect(morning.segments.length).toBe(7);
    expect(bedtime.segments.length).toBe(9);
    expect(resolveBuiltinIcon(morning.iconKey)).toBeDefined();
    expect(resolveBuiltinIcon(bedtime.iconKey)).toBeDefined();
    for (const seg of [...morning.segments, ...bedtime.segments]) {
      expect(resolveBuiltinIcon(seg.iconKey)).toBeDefined();
    }
  });

  it("formats 12-hour clock times cleanly including midnight and noon", () => {
    expect(RoutineReminderCalculator.formatClockTime(0, 0)).toBe("12:00 AM");
    expect(RoutineReminderCalculator.formatClockTime(0, 5)).toBe("12:05 AM");
    expect(RoutineReminderCalculator.formatClockTime(8, 0)).toBe("8:00 AM");
    expect(RoutineReminderCalculator.formatClockTime(12, 30)).toBe("12:30 PM");
    expect(RoutineReminderCalculator.formatClockTime(19, 30)).toBe("7:30 PM");
    expect(RoutineReminderCalculator.formatClockTime(23, 59)).toBe("11:59 PM");
  });

  it("computes recommended start minutes including midnight rollover and rounding up partial minutes", () => {
    const base = DefaultRoutines.morningPreschool("hh", "u");
    // 180 + 120 + 300 + 120 + 900 + 120 + 180 = 1920s = 32m before 8:00 AM -> 7:28 AM
    expect(RoutineReminderCalculator.computeRecommendedStartMinutes(base)).toEqual({
      hour: 7,
      minute: 28,
      totalMinutesOfDay: 7 * 60 + 28
    });

    // Midnight rollover: target 00:15, duration 30m 1s (rounds up to 31m) -> 23:44
    const lateRoutine: Routine = {
      ...base,
      targetHour: 0,
      targetMinute: 15,
      segments: [
        {
          segmentId: "s1",
          title: "Wind down",
          iconKey: "moon",
          durationSeconds: 1801,
          colorKey: "lavender",
          flexible: false,
          soundCue: "lullaby",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    };
    expect(RoutineReminderCalculator.computeRecommendedStartMinutes(lateRoutine)).toEqual({
      hour: 23,
      minute: 44,
      totalMinutesOfDay: 23 * 60 + 44
    });
  });

  it("computes next trigger time honoring default vs explicit lead minutes and skipping unscheduled days", () => {
    // 2026-12-25 is Friday (ISO day 5)
    const fridayMorning = new Date(2026, 11, 25, 7, 30, 0, 0);
    const weekdayRoutine: Routine = {
      ...DefaultRoutines.morningPreschool("hh", "u"), // 32 min total, target 8:00 AM (start 7:28 AM)
      targetTimeEnabled: true,
      targetHour: 8,
      targetMinute: 0,
      targetDays: [1, 2, 3, 4, 5],
      startReminderEnabled: true,
      startReminderMinutesBefore: USE_DEFAULT_REMINDER_MINUTES
    };

    // At Fri 7:30 AM, Friday's 7:18 AM trigger (10m default lead) has passed -> skip Sat & Sun -> Mon Dec 28 at 7:18 AM
    const nextDefault = RoutineReminderCalculator.computeTriggerTime(
      weekdayRoutine,
      10,
      fridayMorning
    );
    expect(nextDefault).not.toBeNull();
    expect(nextDefault?.getFullYear()).toBe(2026);
    expect(nextDefault?.getMonth()).toBe(11);
    expect(nextDefault?.getDate()).toBe(28);
    expect(nextDefault?.getHours()).toBe(7);
    expect(nextDefault?.getMinutes()).toBe(18);

    // Explicit lead time overrides default lead (e.g., 5m before 7:28 AM -> 7:23 AM)
    const fridayEarly = new Date(2026, 11, 25, 6, 0, 0, 0);
    const nextExplicit = RoutineReminderCalculator.computeTriggerTime(
      { ...weekdayRoutine, startReminderMinutesBefore: 5 },
      30,
      fridayEarly
    );
    expect(nextExplicit?.getDate()).toBe(25);
    expect(nextExplicit?.getHours()).toBe(7);
    expect(nextExplicit?.getMinutes()).toBe(23);

    // Disabled targetTime or startReminder returns null
    expect(
      RoutineReminderCalculator.computeTriggerTime(
        { ...weekdayRoutine, targetTimeEnabled: false },
        10,
        fridayEarly
      )
    ).toBeNull();
    expect(
      RoutineReminderCalculator.computeTriggerTime(
        { ...weekdayRoutine, startReminderEnabled: false },
        10,
        fridayEarly
      )
    ).toBeNull();
  });

  it("formats schedule summaries accurately and returns null when target time is disabled", () => {
    const morning = DefaultRoutines.morningPreschool("hh", "u");
    expect(RoutineReminderCalculator.formatScheduleSummary(morning)).toBe("By 8:00 AM · Daily");
    expect(
      RoutineReminderCalculator.formatScheduleSummary({ ...morning, targetDays: [1, 2, 3, 4, 5] })
    ).toBe("By 8:00 AM · Weekdays");
    expect(
      RoutineReminderCalculator.formatScheduleSummary({
        ...DefaultRoutines.bedtimeRoutine("hh", "u")
      })
    ).toBe("By 7:30 PM · Daily");
    expect(
      RoutineReminderCalculator.formatScheduleSummary({ ...morning, targetTimeEnabled: false })
    ).toBeNull();
  });
});
