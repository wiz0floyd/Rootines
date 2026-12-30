export type RoutineThemeKey =
  | "sunrise"
  | "twilight"
  | "meadow"
  | "ocean"
  | "berry"
  | "sunshine";

export type LiveSessionStatus = "running" | "paused" | "finished";

export interface Household {
  id: string;
  ownerId: string;
  name: string;
  joinCode: string;
  proLiveSync: boolean;
}

export interface ChildProfile {
  id: string;
  householdId: string;
  name: string;
  avatarIconKey: string;
  colorKey: string;
  sortOrder: number;
  onTimeCompletions: number;
  totalCompletions: number;
  progressRevision: number;
  starAdjustmentHistory: string[];
  treeIncentiveTitle?: string;
  treeIncentiveTargetStars?: number;
  treeGroveHistory?: string[];
  /** Which tree this is, counted by the server; a claim names the tree it claims. */
  treeNumber?: number;
}

export interface RoutineSegment {
  segmentId: string;
  title: string;
  iconKey: string;
  durationSeconds: number;
  colorKey: string;
  flexible: boolean;
  soundCue: string;
  flexUnitCount: number;
  flexUnitSeconds: number;
}

export interface Routine {
  id: string;
  householdId: string;
  createdByUserId: string;
  title: string;
  iconKey: string;
  themeKey: RoutineThemeKey;
  targetTimeEnabled: boolean;
  targetHour: number;
  targetMinute: number;
  targetDays: number[];
  startReminderEnabled: boolean;
  startReminderMinutesBefore: number;
  sortOrder: number;
  oneTime: boolean;
  assignedChildIds: string[];
  onTimeCompletions: number;
  totalCompletions: number;
  lastCompletedOnTime: boolean;
  childOnTimeCounts: Record<string, number>;
  childTotalCounts: Record<string, number>;
  segments: RoutineSegment[];
}

export interface CustomSketchIcon {
  id: string;
  householdId: string;
  createdByUserId: string;
  label: string;
  iconType: "vector" | "photo";
  strokesData?: string;
  storagePath?: string;
}

export interface LiveSavedStepProgress {
  remainingMillis: number;
  overtimeMillis: number;
  totalMillis: number;
}

export interface LiveRoutineSession {
  householdId: string;
  childId: string;
  childName: string;
  routineSnapshot: Routine;
  status: LiveSessionStatus;
  currentSegmentIndex: number;
  currentSegmentActiveItems: number;
  totalMillisInSegment: number;
  segmentEndEpochMillis: number;
  pausedRemainingMillis: number;
  pausedOvertimeMillis: number;
  routineStartEpochMillis: number;
  totalPausedMillis: number;
  effectiveTargetEpochMillis: number;
  completedSegmentIds: string[];
  skippedSegmentIds: string[];
  savedProgressBySegment: Record<string, LiveSavedStepProgress>;
  segmentOvertimeMillisById: Record<string, number>;
  finishedOnTime: boolean;
  hasLiveRoutineChanges: boolean;
  updatedByDeviceId: string;
  updatedByName: string;
  revision: number;
  runId: string;
  watermarkEpochMillis: number;
  serverClockCalibrated?: boolean;
  publishedAtClientEpochMillis?: number;
  serverUpdatedAtMillis?: number;
}

export const DEFAULT_CHILD_ID = "child_primary";
export const CUSTOM_ICON_KEY_PREFIX = "sketch_";
export const LEGACY_CUSTOM_ICON_PREFIX = "custom:";
export const USE_DEFAULT_REMINDER_MINUTES = -1;
export const IMAGE_ICON_PREFIXES = ["img_webp:", "img_png:", "img_jpeg:"] as const;

export function isPhotoIconData(data?: string | null): boolean {
  if (!data) return false;
  const trimmed = data.trim();
  return IMAGE_ICON_PREFIXES.some((prefix) => trimmed.startsWith(prefix));
}

export function extractCustomIconId(iconKey: string): string | null {
  const trimmed = iconKey.trim();
  if (trimmed.startsWith(CUSTOM_ICON_KEY_PREFIX)) {
    const id = trimmed.slice(CUSTOM_ICON_KEY_PREFIX.length).trim();
    return id.length > 0 ? id : null;
  }
  if (trimmed.startsWith(LEGACY_CUSTOM_ICON_PREFIX)) {
    const id = trimmed.slice(LEGACY_CUSTOM_ICON_PREFIX.length).trim();
    return id.length > 0 ? id : null;
  }
  return null;
}

export function formatCustomIconKey(iconId: string): string {
  return `${CUSTOM_ICON_KEY_PREFIX}${iconId.trim()}`;
}

export function resolvedRoutineIconKey(routine: Routine): string {
  const explicit = routine.iconKey.trim();
  if (explicit.length > 0) return explicit;
  const firstStepIcon = routine.segments[0]?.iconKey.trim() ?? "";
  return firstStepIcon.length > 0 ? firstStepIcon : "star";
}

export function isCountedFlexSegment(segment: RoutineSegment): boolean {
  return segment.flexible && segment.flexUnitCount > 1 && segment.flexUnitSeconds >= 30;
}

export function effectivePlannedSeconds(segment: RoutineSegment): number {
  const clamp = (value: number, minVal: number, maxVal: number) =>
    Math.min(Math.max(value, minVal), maxVal);
  if (isCountedFlexSegment(segment)) {
    return clamp(segment.flexUnitCount * segment.flexUnitSeconds, 30, 7200);
  }
  return clamp(segment.durationSeconds, 30, 7200);
}

/**
 * ISO-8601 days of the week (1 = Monday .. 7 = Sunday).
 * An empty array means "Daily" for 100% backwards compatibility.
 */
export const ScheduleDays = {
  MONDAY: 1,
  TUESDAY: 2,
  WEDNESDAY: 3,
  THURSDAY: 4,
  FRIDAY: 5,
  SATURDAY: 6,
  SUNDAY: 7,
  WEEKDAYS: [1, 2, 3, 4, 5] as readonly number[],
  WEEKENDS: [6, 7] as readonly number[],
  UI_ORDER: [7, 1, 2, 3, 4, 5, 6] as readonly number[],

  normalize(days: readonly number[]): number[] {
    const unique = Array.from(
      new Set(days.filter((d) => Number.isInteger(d) && d >= 1 && d <= 7))
    ).sort((a, b) => a - b);
    return unique.length === 7 ? [] : unique;
  },

  shortLabel(isoDay: number): string {
    switch (isoDay) {
      case 1:
        return "Mon";
      case 2:
        return "Tue";
      case 3:
        return "Wed";
      case 4:
        return "Thu";
      case 5:
        return "Fri";
      case 6:
        return "Sat";
      case 7:
        return "Sun";
      default:
        return "Mon";
    }
  },

  fullLabel(isoDay: number): string {
    switch (isoDay) {
      case 1:
        return "Monday";
      case 2:
        return "Tuesday";
      case 3:
        return "Wednesday";
      case 4:
        return "Thursday";
      case 5:
        return "Friday";
      case 6:
        return "Saturday";
      case 7:
        return "Sunday";
      default:
        return "Monday";
    }
  },

  formatSummary(days: readonly number[]): string {
    const normalized = ScheduleDays.normalize(days);
    if (normalized.length === 0) return "Daily";
    if (
      normalized.length === 5 &&
      normalized.every((day, idx) => day === ScheduleDays.WEEKDAYS[idx])
    ) {
      return "Weekdays";
    }
    if (
      normalized.length === 2 &&
      normalized.every((day, idx) => day === ScheduleDays.WEEKENDS[idx])
    ) {
      return "Weekends";
    }
    return normalized.map((d) => ScheduleDays.shortLabel(d)).join(", ");
  },

  isScheduledForDay(days: readonly number[], isoDay: number): boolean {
    const normalized = ScheduleDays.normalize(days);
    return normalized.length === 0 || normalized.includes(isoDay);
  }
} as const;

export type SketchStrokeWidthCode = "s" | "m" | "l";

export interface SketchPoint {
  x: number;
  y: number;
}

export interface CustomSketchStroke {
  colorKey: string;
  widthCode: SketchStrokeWidthCode;
  points: SketchPoint[];
}

const ALLOWED_SKETCH_COLORS = new Set([
  "coral",
  "tangerine",
  "gold",
  "mint",
  "sky",
  "periwinkle",
  "berry",
  "lavender",
  "ink",
  "eraser"
]);

const ALLOWED_WIDTH_CODES = new Set<SketchStrokeWidthCode>(["s", "m", "l"]);

function clamp01(value: number): number {
  return Math.min(Math.max(value, 0), 1);
}

function downsamplePoints(points: readonly SketchPoint[], maxCount: number): SketchPoint[] {
  if (points.length <= maxCount) return points.map((p) => ({ x: p.x, y: p.y }));
  const out: SketchPoint[] = [];
  const step = (points.length - 1) / (maxCount - 1);
  for (let i = 0; i < maxCount; i++) {
    const idx = Math.min(Math.max(Math.floor(i * step), 0), points.length - 1);
    const pt = points[idx];
    if (pt) out.push({ x: pt.x, y: pt.y });
  }
  return out;
}

export const SketchStrokeCodec = {
  MAX_ENCODED_LENGTH: 16_000,
  MAX_STROKES: 60,
  MAX_POINTS_PER_STROKE: 64,

  encode(strokes: readonly CustomSketchStroke[]): string {
    const parts: string[] = [];
    let currentLength = 0;

    for (const stroke of strokes.slice(0, SketchStrokeCodec.MAX_STROKES)) {
      if (stroke.points.length === 0) continue;
      const color = ALLOWED_SKETCH_COLORS.has(stroke.colorKey) ? stroke.colorKey : "ink";
      const width: SketchStrokeWidthCode = ALLOWED_WIDTH_CODES.has(stroke.widthCode)
        ? stroke.widthCode
        : "m";
      const pts = downsamplePoints(stroke.points, SketchStrokeCodec.MAX_POINTS_PER_STROKE);
      const serializedPoints = pts
        .map((pt) => `${clamp01(pt.x).toFixed(3)},${clamp01(pt.y).toFixed(3)}`)
        .join(";");
      const chunk = `${color}|${width}|${serializedPoints}`;
      const addedLen = parts.length > 0 ? chunk.length + 1 : chunk.length;
      if (parts.length > 0 && currentLength + addedLen > SketchStrokeCodec.MAX_ENCODED_LENGTH) {
        break;
      }
      parts.push(chunk);
      currentLength += addedLen;
    }

    return parts.join("#");
  },

  decode(raw: string): CustomSketchStroke[] {
    if (!raw.trim()) return [];
    const strokes: CustomSketchStroke[] = [];
    for (const chunk of raw.split("#")) {
      if (strokes.length >= SketchStrokeCodec.MAX_STROKES) break;
      const [colorRaw, widthRaw, pointsRaw] = chunk.split("|");
      if (!colorRaw || !widthRaw || !pointsRaw) continue;
      const colorKey = ALLOWED_SKETCH_COLORS.has(colorRaw) ? colorRaw : "ink";
      const widthCode: SketchStrokeWidthCode = ALLOWED_WIDTH_CODES.has(
        widthRaw as SketchStrokeWidthCode
      )
        ? (widthRaw as SketchStrokeWidthCode)
        : "m";
      const points: SketchPoint[] = [];
      for (const ptToken of pointsRaw.split(";")) {
        const [xStr, yStr] = ptToken.split(",");
        if (xStr === undefined || yStr === undefined) continue;
        const x = Number.parseFloat(xStr);
        const y = Number.parseFloat(yStr);
        if (Number.isNaN(x) || Number.isNaN(y)) continue;
        points.push({ x: clamp01(x), y: clamp01(y) });
      }
      if (points.length > 0) {
        strokes.push({ colorKey, widthCode, points });
      }
    }
    return strokes;
  }
} as const;
