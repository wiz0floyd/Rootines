import {
  DEFAULT_CHILD_ID,
  ScheduleDays,
  USE_DEFAULT_REMINDER_MINUTES,
  effectivePlannedSeconds,
  type ChildProfile,
  type Routine
} from "./models.js";

export interface BuiltinIconDef {
  readonly key: string;
  readonly label: string;
  readonly glyph: string;
  readonly category: "daily" | "bedtime" | "play" | "nature" | "care";
  readonly defaultColorKey: string;
}

export const BUILTIN_ICONS: readonly BuiltinIconDef[] = [
  { key: "star", label: "Star", glyph: "⭐", category: "nature", defaultColorKey: "gold" },
  { key: "sun", label: "Sun", glyph: "☀️", category: "nature", defaultColorKey: "tangerine" },
  { key: "moon", label: "Moon", glyph: "🌙", category: "bedtime", defaultColorKey: "periwinkle" },
  { key: "sleep", label: "Sleep", glyph: "😴", category: "bedtime", defaultColorKey: "periwinkle" },
  { key: "potty", label: "Potty", glyph: "🚽", category: "daily", defaultColorKey: "sky" },
  { key: "brush_teeth", label: "Brush Teeth", glyph: "🪥", category: "daily", defaultColorKey: "mint" },
  { key: "get_dressed", label: "Get Dressed", glyph: "👕", category: "daily", defaultColorKey: "tangerine" },
  { key: "make_bed", label: "Make Bed", glyph: "🛏️", category: "daily", defaultColorKey: "lavender" },
  { key: "breakfast", label: "Breakfast", glyph: "🥣", category: "daily", defaultColorKey: "gold" },
  { key: "besitos", label: "Besitos", glyph: "😘", category: "care", defaultColorKey: "berry" },
  { key: "car", label: "Car", glyph: "🚗", category: "daily", defaultColorKey: "coral" },
  { key: "bath", label: "Bath", glyph: "🛁", category: "bedtime", defaultColorKey: "sky" },
  { key: "book", label: "Book", glyph: "📖", category: "bedtime", defaultColorKey: "gold" },
  { key: "pajamas", label: "Pajamas", glyph: "🩳", category: "bedtime", defaultColorKey: "lavender" },
  { key: "toys", label: "Toys", glyph: "🧸", category: "play", defaultColorKey: "coral" },
  { key: "shoes", label: "Shoes", glyph: "👟", category: "daily", defaultColorKey: "mint" },
  { key: "backpack", label: "Backpack", glyph: "🎒", category: "daily", defaultColorKey: "sky" },
  { key: "music", label: "Music", glyph: "🎵", category: "play", defaultColorKey: "lavender" },
  { key: "hairdryer", label: "Hairdryer", glyph: "💨", category: "bedtime", defaultColorKey: "tangerine" },
  { key: "lullaby", label: "Lullaby", glyph: "🎶", category: "bedtime", defaultColorKey: "lavender" }
] as const;

export function createDefaultChild(householdId: string): ChildProfile {
  return {
    id: DEFAULT_CHILD_ID,
    householdId,
    name: "Kiddo",
    avatarIconKey: "star",
    colorKey: "mint",
    sortOrder: 0,
    onTimeCompletions: 0,
    totalCompletions: 0,
    progressRevision: 0,
    starAdjustmentHistory: []
  };
}

export const DefaultRoutines = {
  morningPreschool(householdId: string, userId: string): Routine {
    return {
      id: "default_morning_preschool",
      householdId,
      createdByUserId: userId,
      title: "Morning Preschool",
      iconKey: "car",
      themeKey: "sunrise",
      targetTimeEnabled: true,
      targetHour: 8,
      targetMinute: 0,
      targetDays: [],
      startReminderEnabled: false,
      startReminderMinutesBefore: USE_DEFAULT_REMINDER_MINUTES,
      sortOrder: 0,
      oneTime: false,
      assignedChildIds: [],
      onTimeCompletions: 0,
      totalCompletions: 0,
      lastCompletedOnTime: false,
      childOnTimeCounts: {},
      childTotalCounts: {},
      segments: [
        {
          segmentId: "m_potty",
          title: "Potty",
          iconKey: "potty",
          durationSeconds: 180,
          colorKey: "sky",
          flexible: false,
          soundCue: "bubbles",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_brush_teeth",
          title: "Brush Teeth",
          iconKey: "brush_teeth",
          durationSeconds: 120,
          colorKey: "mint",
          flexible: false,
          soundCue: "bubbles",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_get_dressed",
          title: "Get Dressed",
          iconKey: "get_dressed",
          durationSeconds: 300,
          colorKey: "tangerine",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_make_bed",
          title: "Make Bed",
          iconKey: "make_bed",
          durationSeconds: 120,
          colorKey: "lavender",
          flexible: false,
          soundCue: "twinkle",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_breakfast",
          title: "Eat Breakfast",
          iconKey: "breakfast",
          durationSeconds: 900,
          colorKey: "gold",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_besitos",
          title: "Besitos",
          iconKey: "besitos",
          durationSeconds: 120,
          colorKey: "berry",
          flexible: false,
          soundCue: "twinkle",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "m_car",
          title: "Get in the Car",
          iconKey: "car",
          durationSeconds: 180,
          colorKey: "coral",
          flexible: false,
          soundCue: "fanfare",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    };
  },

  bedtimeRoutine(householdId: string, userId: string): Routine {
    return {
      id: "default_bedtime_routine",
      householdId,
      createdByUserId: userId,
      title: "Bedtime Routine",
      iconKey: "sleep",
      themeKey: "twilight",
      targetTimeEnabled: true,
      targetHour: 19,
      targetMinute: 30,
      targetDays: [],
      startReminderEnabled: false,
      startReminderMinutesBefore: USE_DEFAULT_REMINDER_MINUTES,
      sortOrder: 1,
      oneTime: false,
      assignedChildIds: [],
      onTimeCompletions: 0,
      totalCompletions: 0,
      lastCompletedOnTime: false,
      childOnTimeCounts: {},
      childTotalCounts: {},
      segments: [
        {
          segmentId: "b_potty",
          title: "Potty",
          iconKey: "potty",
          durationSeconds: 180,
          colorKey: "sky",
          flexible: false,
          soundCue: "bubbles",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_brush_teeth",
          title: "Brush Teeth",
          iconKey: "brush_teeth",
          durationSeconds: 180,
          colorKey: "mint",
          flexible: false,
          soundCue: "bubbles",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_bath",
          title: "Bath",
          iconKey: "bath",
          durationSeconds: 720,
          colorKey: "sky",
          flexible: false,
          soundCue: "bubbles",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_hairdryer",
          title: "Hairdryer",
          iconKey: "hairdryer",
          durationSeconds: 240,
          colorKey: "tangerine",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_pyjamas",
          title: "Pajamas",
          iconKey: "pajamas",
          durationSeconds: 240,
          colorKey: "lavender",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_books",
          title: "Books",
          iconKey: "book",
          durationSeconds: 1200,
          colorKey: "gold",
          flexible: true,
          soundCue: "twinkle",
          flexUnitCount: 4,
          flexUnitSeconds: 300
        },
        {
          segmentId: "b_lullaby",
          title: "Lullaby",
          iconKey: "lullaby",
          durationSeconds: 180,
          colorKey: "lavender",
          flexible: false,
          soundCue: "lullaby",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_besitos",
          title: "Besitos",
          iconKey: "besitos",
          durationSeconds: 120,
          colorKey: "berry",
          flexible: false,
          soundCue: "lullaby",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "b_sleep",
          title: "Sleep",
          iconKey: "sleep",
          durationSeconds: 120,
          colorKey: "periwinkle",
          flexible: false,
          soundCue: "lullaby",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        }
      ]
    };
  }
} as const;

const MIN_FUTURE_MARGIN_MILLIS = 1_000;
const MINUTES_PER_DAY = 24 * 60;

function clamp(value: number, minVal: number, maxVal: number): number {
  return Math.min(Math.max(Math.trunc(value), minVal), maxVal);
}

function totalRoutineDurationSeconds(routine: Routine): number {
  return routine.segments.reduce((sum, seg) => sum + effectivePlannedSeconds(seg), 0);
}

function isoDayFromJsDay(jsDay: number): number {
  return jsDay === 0 ? 7 : jsDay;
}

export const RoutineReminderCalculator = {
  computeRecommendedStartMinutes(routine: Routine): {
    hour: number;
    minute: number;
    totalMinutesOfDay: number;
  } {
    const targetTotalMinutes =
      clamp(routine.targetHour, 0, 23) * 60 + clamp(routine.targetMinute, 0, 59);
    const durationMinutes = Math.ceil(Math.max(0, totalRoutineDurationSeconds(routine)) / 60);
    const totalMinutesOfDay =
      (((targetTotalMinutes - durationMinutes) % MINUTES_PER_DAY) + MINUTES_PER_DAY) %
      MINUTES_PER_DAY;
    return {
      hour: Math.floor(totalMinutesOfDay / 60),
      minute: totalMinutesOfDay % 60,
      totalMinutesOfDay
    };
  },

  computeTriggerTime(
    routine: Routine,
    defaultLeadMinutes: number,
    nowDate?: Date
  ): Date | null {
    if (
      !routine.targetTimeEnabled ||
      !routine.startReminderEnabled ||
      routine.segments.length === 0
    ) {
      return null;
    }

    const rawLead =
      routine.startReminderMinutesBefore < 0
        ? defaultLeadMinutes
        : routine.startReminderMinutesBefore;
    const leadMinutes = clamp(rawLead, 0, 120);
    const durationMillis = Math.max(0, totalRoutineDurationSeconds(routine)) * 1_000;
    const leadMillis = leadMinutes * 60_000;
    const now = nowDate ?? new Date();
    const nowMillis = now.getTime();
    const maxDayOffset = routine.oneTime ? 1 : 8;
    const targetHour = clamp(routine.targetHour, 0, 23);
    const targetMinute = clamp(routine.targetMinute, 0, 59);

    for (let dayOffset = 0; dayOffset <= maxDayOffset; dayOffset++) {
      const candidateFinish = new Date(
        now.getFullYear(),
        now.getMonth(),
        now.getDate() + dayOffset,
        targetHour,
        targetMinute,
        0,
        0
      );
      if (!routine.oneTime) {
        const isoDay = isoDayFromJsDay(candidateFinish.getDay());
        if (!ScheduleDays.isScheduledForDay(routine.targetDays, isoDay)) {
          continue;
        }
      }
      const triggerMillis = candidateFinish.getTime() - durationMillis - leadMillis;
      if (triggerMillis > nowMillis + MIN_FUTURE_MARGIN_MILLIS) {
        return new Date(triggerMillis);
      }
    }

    return null;
  },

  formatClockTime(hour: number, minute: number): string {
    const safeHour = clamp(hour, 0, 23);
    const safeMinute = clamp(minute, 0, 59);
    const hour12 = safeHour === 0 ? 12 : safeHour > 12 ? safeHour - 12 : safeHour;
    const amPm = safeHour < 12 ? "AM" : "PM";
    return `${hour12}:${String(safeMinute).padStart(2, "0")} ${amPm}`;
  },

  formatScheduleSummary(routine: Routine): string | null {
    if (!routine.targetTimeEnabled) return null;
    const time = RoutineReminderCalculator.formatClockTime(routine.targetHour, routine.targetMinute);
    if (routine.oneTime) return `By ${time}`;
    return `By ${time} · ${ScheduleDays.formatSummary(routine.targetDays)}`;
  }
} as const;
