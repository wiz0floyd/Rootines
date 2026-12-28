import {
  DEFAULT_CHILD_ID,
  ScheduleDays,
  USE_DEFAULT_REMINDER_MINUTES,
  effectivePlannedSeconds,
  type ChildProfile,
  type Routine
} from "./models.js";

export type BuiltinIconCategory =
  | "hygiene"
  | "sleep"
  | "meals"
  | "baking_crafts"
  | "ready"
  | "books_play"
  | "love_outings";

export interface BuiltinIconCategoryDef {
  readonly id: BuiltinIconCategory;
  readonly label: string;
}

export const BUILTIN_ICON_CATEGORIES: readonly BuiltinIconCategoryDef[] = [
  { id: "hygiene", label: "Hygiene & Bath" },
  { id: "sleep", label: "Sleep & Cozy" },
  { id: "meals", label: "Food & Drinks" },
  { id: "baking_crafts", label: "Baking & Crafts" },
  { id: "ready", label: "Ready & Chores" },
  { id: "books_play", label: "Books & Play" },
  { id: "love_outings", label: "Outings & Fun" }
] as const;

export interface BuiltinIconDef {
  readonly key: string;
  readonly label: string;
  readonly glyph: string;
  readonly category: BuiltinIconCategory;
  readonly defaultColorKey: string;
}

/**
 * Full 101-icon catalog matching Android POC `MaterialIconCatalog.kt` plus
 * Android child avatar keys (`heart`, `rainbow`, `paint`, `music`).
 * Legacy/US spelling `"pajamas"` resolves cleanly to `"pyjamas"` via `resolveBuiltinIcon`.
 */
export const BUILTIN_ICONS: readonly BuiltinIconDef[] = [
  // Hygiene & Bath (12)
  { key: "potty", label: "Potty", glyph: "🚽", category: "hygiene", defaultColorKey: "sky" },
  { key: "brush_teeth", label: "Brush Teeth", glyph: "🪥", category: "hygiene", defaultColorKey: "mint" },
  { key: "bath", label: "Bath", glyph: "🛁", category: "hygiene", defaultColorKey: "sky" },
  { key: "shower", label: "Shower", glyph: "🚿", category: "hygiene", defaultColorKey: "sky" },
  { key: "hairdryer", label: "Hairdryer", glyph: "💨", category: "hygiene", defaultColorKey: "tangerine" },
  { key: "wash_hands", label: "Wash Hands", glyph: "🧼", category: "hygiene", defaultColorKey: "mint" },
  { key: "soap", label: "Soap", glyph: "🧴", category: "hygiene", defaultColorKey: "mint" },
  { key: "towel", label: "Dry Off", glyph: "🧖", category: "hygiene", defaultColorKey: "sky" },
  { key: "water", label: "Water", glyph: "💧", category: "hygiene", defaultColorKey: "sky" },
  { key: "medicine", label: "Medicine", glyph: "💊", category: "hygiene", defaultColorKey: "coral" },
  { key: "doctor", label: "Checkup", glyph: "🩺", category: "hygiene", defaultColorKey: "coral" },
  { key: "swim", label: "Swim", glyph: "🏊", category: "hygiene", defaultColorKey: "sky" },

  // Sleep & Cozy (11)
  { key: "sleep", label: "Sleep", glyph: "😴", category: "sleep", defaultColorKey: "periwinkle" },
  { key: "make_bed", label: "Make Bed", glyph: "🛏️", category: "sleep", defaultColorKey: "lavender" },
  { key: "crib", label: "Nap / Crib", glyph: "👶", category: "sleep", defaultColorKey: "lavender" },
  { key: "lullaby", label: "Lullaby", glyph: "🎶", category: "sleep", defaultColorKey: "lavender" },
  { key: "moon", label: "Goodnight", glyph: "🌙", category: "sleep", defaultColorKey: "periwinkle" },
  { key: "quiet", label: "Calm Time", glyph: "🧘", category: "sleep", defaultColorKey: "lavender" },
  { key: "sparkle", label: "Dream", glyph: "✨", category: "sleep", defaultColorKey: "gold" },
  { key: "star", label: "Star", glyph: "⭐", category: "sleep", defaultColorKey: "gold" },
  { key: "cuddle_bunny", label: "Stuffie", glyph: "🐰", category: "sleep", defaultColorKey: "lavender" },
  { key: "nightlight", label: "Nightlight", glyph: "💡", category: "sleep", defaultColorKey: "gold" },
  { key: "cloud", label: "Cozy Cloud", glyph: "☁️", category: "sleep", defaultColorKey: "sky" },

  // Food & Drinks (13)
  { key: "breakfast", label: "Breakfast", glyph: "🥣", category: "meals", defaultColorKey: "gold" },
  { key: "meal", label: "Mealtime", glyph: "🍽️", category: "meals", defaultColorKey: "tangerine" },
  { key: "snack", label: "Snack", glyph: "🥨", category: "meals", defaultColorKey: "gold" },
  { key: "lunch", label: "Lunch", glyph: "🥪", category: "meals", defaultColorKey: "tangerine" },
  { key: "warm_milk", label: "Milk / Cup", glyph: "🥛", category: "meals", defaultColorKey: "sky" },
  { key: "water_cup", label: "Drink Water", glyph: "🥤", category: "meals", defaultColorKey: "sky" },
  { key: "treat", label: "Ice Cream", glyph: "🍦", category: "meals", defaultColorKey: "berry" },
  { key: "cake", label: "Cake", glyph: "🎂", category: "meals", defaultColorKey: "berry" },
  { key: "pizza", label: "Pizza", glyph: "🍕", category: "meals", defaultColorKey: "coral" },
  { key: "noodles", label: "Noodles", glyph: "🍜", category: "meals", defaultColorKey: "tangerine" },
  { key: "eggs", label: "Eggs", glyph: "🍳", category: "meals", defaultColorKey: "gold" },
  { key: "smoothie", label: "Smoothie", glyph: "🧃", category: "meals", defaultColorKey: "berry" },
  { key: "picnic_grill", label: "Cookout", glyph: "🧺", category: "meals", defaultColorKey: "coral" },

  // Baking & Crafts (12)
  { key: "cookie", label: "Cookies", glyph: "🍪", category: "baking_crafts", defaultColorKey: "tangerine" },
  { key: "mixing_bowl", label: "Mix Dough", glyph: "🥣", category: "baking_crafts", defaultColorKey: "gold" },
  { key: "oven", label: "Bake", glyph: "🧁", category: "baking_crafts", defaultColorKey: "tangerine" },
  { key: "kitchen", label: "Kitchen", glyph: "👩‍🍳", category: "baking_crafts", defaultColorKey: "gold" },
  { key: "timer_bake", label: "Timer", glyph: "⏱️", category: "baking_crafts", defaultColorKey: "coral" },
  { key: "cool_down", label: "Cool Down", glyph: "❄️", category: "baking_crafts", defaultColorKey: "sky" },
  { key: "hourglass", label: "Wait Time", glyph: "⏳", category: "baking_crafts", defaultColorKey: "gold" },
  { key: "scissors", label: "Cut Paper", glyph: "✂️", category: "baking_crafts", defaultColorKey: "coral" },
  { key: "paint_brush", label: "Paint", glyph: "🖌️", category: "baking_crafts", defaultColorKey: "berry" },
  { key: "craft_magic", label: "Craft Magic", glyph: "🪄", category: "baking_crafts", defaultColorKey: "lavender" },
  { key: "science", label: "Experiment", glyph: "🧪", category: "baking_crafts", defaultColorKey: "mint" },
  { key: "camera", label: "Take Photo", glyph: "📷", category: "baking_crafts", defaultColorKey: "periwinkle" },

  // Ready & Chores (14)
  { key: "get_dressed", label: "Get Dressed", glyph: "👕", category: "ready", defaultColorKey: "tangerine" },
  { key: "pyjamas", label: "Pyjamas", glyph: "🩳", category: "ready", defaultColorKey: "lavender" },
  { key: "shoes", label: "Put on Shoes", glyph: "👟", category: "ready", defaultColorKey: "mint" },
  { key: "backpack", label: "Backpack", glyph: "🎒", category: "ready", defaultColorKey: "sky" },
  { key: "school", label: "Preschool", glyph: "🏫", category: "ready", defaultColorKey: "gold" },
  { key: "tidy_up", label: "Tidy Up", glyph: "🧹", category: "ready", defaultColorKey: "mint" },
  { key: "laundry", label: "Laundry", glyph: "🧺", category: "ready", defaultColorKey: "sky" },
  { key: "trash", label: "Throw Away", glyph: "🗑️", category: "ready", defaultColorKey: "mint" },
  { key: "sun", label: "Morning Sun", glyph: "☀️", category: "ready", defaultColorKey: "tangerine" },
  { key: "alarm", label: "Wake Up", glyph: "⏰", category: "ready", defaultColorKey: "coral" },
  { key: "umbrella", label: "Rain Gear", glyph: "☂️", category: "ready", defaultColorKey: "sky" },
  { key: "shopping", label: "Errands", glyph: "🛍️", category: "ready", defaultColorKey: "berry" },
  { key: "home", label: "At Home", glyph: "🏡", category: "ready", defaultColorKey: "mint" },
  { key: "garden", label: "Water Plants", glyph: "🪴", category: "ready", defaultColorKey: "mint" },

  // Books & Play (18)
  { key: "book", label: "Book", glyph: "📖", category: "books_play", defaultColorKey: "gold" },
  { key: "story", label: "Storytime", glyph: "📚", category: "books_play", defaultColorKey: "gold" },
  { key: "toys", label: "Toys", glyph: "🧸", category: "books_play", defaultColorKey: "coral" },
  { key: "robot", label: "Playtime", glyph: "🤖", category: "books_play", defaultColorKey: "periwinkle" },
  { key: "puzzle", label: "Puzzle", glyph: "🧩", category: "books_play", defaultColorKey: "mint" },
  { key: "art", label: "Art / Draw", glyph: "🎨", category: "books_play", defaultColorKey: "berry" },
  { key: "write", label: "Homework", glyph: "✏️", category: "books_play", defaultColorKey: "tangerine" },
  { key: "piano", label: "Piano", glyph: "🎹", category: "books_play", defaultColorKey: "periwinkle" },
  { key: "music", label: "Music", glyph: "🎵", category: "books_play", defaultColorKey: "lavender" },
  { key: "headphones", label: "Audiobook", glyph: "🎧", category: "books_play", defaultColorKey: "periwinkle" },
  { key: "soccer", label: "Soccer", glyph: "⚽", category: "books_play", defaultColorKey: "mint" },
  { key: "basketball", label: "Ball Play", glyph: "🏀", category: "books_play", defaultColorKey: "tangerine" },
  { key: "bike", label: "Bike Ride", glyph: "🚲", category: "books_play", defaultColorKey: "sky" },
  { key: "screen", label: "Show Time", glyph: "📺", category: "books_play", defaultColorKey: "periwinkle" },
  { key: "game", label: "Game Time", glyph: "🎮", category: "books_play", defaultColorKey: "periwinkle" },
  { key: "rocket", label: "Blast Off", glyph: "🚀", category: "books_play", defaultColorKey: "coral" },
  { key: "trophy", label: "Big Win", glyph: "🏆", category: "books_play", defaultColorKey: "gold" },
  { key: "gift", label: "Surprise", glyph: "🎁", category: "books_play", defaultColorKey: "berry" },

  // Love & Outings (24)
  { key: "besitos", label: "Besitos", glyph: "😘", category: "love_outings", defaultColorKey: "berry" },
  { key: "heart", label: "Heart", glyph: "❤️", category: "love_outings", defaultColorKey: "berry" },
  { key: "rainbow", label: "Rainbow", glyph: "🌈", category: "love_outings", defaultColorKey: "sky" },
  { key: "family", label: "Family Hug", glyph: "👨‍👩‍👧", category: "love_outings", defaultColorKey: "berry" },
  { key: "wave", label: "Say Goodbye", glyph: "👋", category: "love_outings", defaultColorKey: "tangerine" },
  { key: "smile", label: "Happy Face", glyph: "😊", category: "love_outings", defaultColorKey: "gold" },
  { key: "kid_face", label: "Little Helper", glyph: "🧒", category: "love_outings", defaultColorKey: "tangerine" },
  { key: "pet", label: "Feed Pet", glyph: "🐶", category: "love_outings", defaultColorKey: "tangerine" },
  { key: "park", label: "Park", glyph: "🌳", category: "love_outings", defaultColorKey: "mint" },
  { key: "forest", label: "Nature Walk", glyph: "🌲", category: "love_outings", defaultColorKey: "mint" },
  { key: "grass", label: "Backyard", glyph: "🌿", category: "love_outings", defaultColorKey: "mint" },
  { key: "flower", label: "Flowers", glyph: "🌸", category: "love_outings", defaultColorKey: "berry" },
  { key: "bug", label: "Critters", glyph: "🐞", category: "love_outings", defaultColorKey: "coral" },
  { key: "spa", label: "Gentle Stretch", glyph: "🪷", category: "love_outings", defaultColorKey: "lavender" },
  { key: "beach", label: "Beach Day", glyph: "🏖️", category: "love_outings", defaultColorKey: "sky" },
  { key: "hike", label: "Adventure", glyph: "🥾", category: "love_outings", defaultColorKey: "mint" },
  { key: "cabin", label: "Camp / Cabin", glyph: "🏕️", category: "love_outings", defaultColorKey: "mint" },
  { key: "party", label: "Celebrate", glyph: "🎉", category: "love_outings", defaultColorKey: "berry" },
  { key: "car", label: "Car Ride", glyph: "🚗", category: "love_outings", defaultColorKey: "coral" },
  { key: "bus", label: "School Bus", glyph: "🚌", category: "love_outings", defaultColorKey: "gold" },
  { key: "train", label: "Train Ride", glyph: "🚂", category: "love_outings", defaultColorKey: "coral" },
  { key: "boat", label: "Boat Ride", glyph: "⛵", category: "love_outings", defaultColorKey: "sky" },
  { key: "plane", label: "Trip", glyph: "✈️", category: "love_outings", defaultColorKey: "sky" },
  { key: "stroller", label: "Stroller Walk", glyph: "🚼", category: "love_outings", defaultColorKey: "lavender" }
] as const;

const BUILTIN_ICON_ALIASES: Readonly<Record<string, string>> = {
  pajamas: "pyjamas",
  paint: "paint_brush"
};

const BUILTIN_ICONS_BY_KEY: ReadonlyMap<string, BuiltinIconDef> = new Map(
  BUILTIN_ICONS.map((item) => [item.key, item])
);

export function resolveBuiltinIcon(iconKey: string): BuiltinIconDef | undefined {
  const trimmed = iconKey.trim();
  const canonical = BUILTIN_ICON_ALIASES[trimmed] ?? trimmed;
  return BUILTIN_ICONS_BY_KEY.get(canonical);
}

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
    starAdjustmentHistory: [],
    treeIncentiveTitle: "",
    treeIncentiveTargetStars: 20,
    treeGroveHistory: []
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
