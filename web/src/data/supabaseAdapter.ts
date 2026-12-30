import {
  createClient,
  isAuthRetryableFetchError,
  type Session,
  type SupabaseClient,
  type User
} from "@supabase/supabase-js";
import {
  DEFAULT_TREE_INCENTIVE_TARGET_STARS,
  LiveTimerSyncPolicy,
  ScheduleDays,
  StarAdjustmentCodec,
  StarAdjustmentMath,
  TreeGroveCodec,
  USE_DEFAULT_REMINDER_MINUTES,
  type ChildProfile,
  type CloudDeleteEntityType,
  type CloudDeleteEntry,
  type CustomSketchIcon,
  type HeldLedgerEntry,
  type Household,
  type LiveRoutineSession,
  type LiveSavedStepProgress,
  type LiveSessionStatus,
  type OutboxEntry,
  type Routine,
  type RoutineSegment,
  type RoutineThemeKey
} from "@rootines/domain";

export const JOIN_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export const ALL_SOCIAL_AUTH_PROVIDERS = ["google", "apple", "facebook"] as const;
export type SocialAuthProvider = (typeof ALL_SOCIAL_AUTH_PROVIDERS)[number];
export const DEFAULT_SOCIAL_AUTH_PROVIDERS: readonly SocialAuthProvider[] = [
  "google",
  "facebook"
] as const;

export const SOCIAL_AUTH_PROVIDER_LABELS: Record<SocialAuthProvider, string> = {
  google: "Google",
  apple: "Apple",
  facebook: "Facebook"
};

const VALID_SOCIAL_PROVIDERS: ReadonlySet<string> = new Set(ALL_SOCIAL_AUTH_PROVIDERS);

export function parseConfiguredOAuthProviders(raw: string | undefined): SocialAuthProvider[] {
  const trimmed = (raw ?? "").trim();
  if (trimmed.length === 0) {
    return [...DEFAULT_SOCIAL_AUTH_PROVIDERS];
  }
  if (trimmed.toLowerCase() === "none") {
    return [];
  }
  const seen = new Set<SocialAuthProvider>();
  const out: SocialAuthProvider[] = [];
  for (const part of trimmed.split(",")) {
    const normalized = part.trim().toLowerCase();
    if (VALID_SOCIAL_PROVIDERS.has(normalized)) {
      const provider = normalized as SocialAuthProvider;
      if (!seen.has(provider)) {
        seen.add(provider);
        out.push(provider);
      }
    }
  }
  return out;
}

const ALLOWED_THEMES: ReadonlySet<string> = new Set([
  "sunrise",
  "twilight",
  "meadow",
  "ocean",
  "berry",
  "sunshine"
]);

const SYNC_TABLES = [
  "children",
  "routines",
  "custom_icons",
  "delete_register",
  "active_sessions",
  "star_ledger"
] as const;

export type SyncTableName = (typeof SYNC_TABLES)[number];

export interface AuthUser {
  id: string;
  email: string | null;
  displayName: string;
}

export interface SyncProbeStep {
  id: string;
  title: string;
  status: "pass" | "warn" | "fail";
  summary: string;
}

export interface SyncCheckReport {
  checkedAtMillis: number;
  overallStatus: "pass" | "warn" | "fail";
  mode: string;
  steps: SyncProbeStep[];
}

export interface LiveSessionPublishResult {
  applied: boolean;
  serverSession: LiveRoutineSession | null;
  error?: string;
}

export interface HouseholdSnapshotPayload {
  children: ChildProfile[];
  routines: Routine[];
  customIcons: CustomSketchIcon[];
  deleteRegister: CloudDeleteEntry[];
  liveSessions: LiveRoutineSession[];
  /** Star changes waiting for a parent's decision. */
  held?: HeldLedgerEntry[];
}

/** The server said no for good (for example, the child was deleted). Sending again cannot help. */
export class LedgerRefusedError extends Error {}

export type LedgerEntryState = "counted" | "held" | "discarded";

export interface ServerClock {
  /** Server time minus this phone's time. */
  offsetMillis: number;
  calibrated: boolean;
}

interface LedgerRow {
  id: string;
  kind: "run" | "legacy";
  hold_reason: HeldLedgerEntry["reason"];
  child_id: string;
  routine_id: string | null;
  run_id: string | null;
  on_time: boolean | null;
  on_time_delta: number;
  total_delta: number;
  grove_entries: string[];
  started_at: string | null;
  finished_at: string | null;
  recorded_by_name: string | null;
  created_at: string;
}

export interface HouseholdRow {
  id: string;
  owner_id: string;
  name: string;
  join_code: string;
  pro_live_sync: boolean;
}

export interface HouseholdMemberSummary {
  userId: string;
  displayName: string;
  role: "owner" | "member";
}

export interface ChildRow {
  id: string;
  household_id: string;
  name: string;
  avatar_icon_key: string;
  color_key: string;
  sort_order: number;
  on_time_completions: number;
  total_completions: number;
  progress_revision: number;
  star_adjustment_history: string[];
  tree_incentive_title?: string;
  tree_incentive_target_stars?: number;
  tree_grove_history?: string[];
  tree_number?: number;
}

export interface RoutineRow {
  id: string;
  household_id: string;
  created_by_user_id: string;
  title: string;
  icon_key: string;
  theme_key: RoutineThemeKey;
  target_time_enabled: boolean;
  target_hour: number;
  target_minute: number;
  target_days: number[];
  start_reminder_enabled: boolean;
  start_reminder_minutes_before: number;
  sort_order: number;
  one_time: boolean;
  assigned_child_ids: string[];
  on_time_completions: number;
  total_completions: number;
  last_completed_on_time: boolean;
  child_on_time_counts: Record<string, number>;
  child_total_counts: Record<string, number>;
  segments: RoutineSegment[];
}

export interface CustomIconRow {
  id: string;
  household_id: string;
  created_by_user_id: string;
  label: string;
  icon_type: "vector" | "photo";
  strokes_data: string | null;
  storage_path: string | null;
}

export interface DeleteRegisterRow {
  household_id: string;
  entity_type: string;
  entity_id: string;
  deleted_by_uid: string;
  deleted_at_epoch_millis: number;
}

export interface ActiveSessionRow {
  household_id: string;
  child_id: string;
  child_name: string;
  routine_snapshot: Routine;
  status: LiveSessionStatus;
  current_segment_index: number;
  current_segment_active_items: number;
  total_millis_in_segment: number;
  segment_end_epoch_millis: number;
  paused_remaining_millis: number;
  paused_overtime_millis: number;
  routine_start_epoch_millis: number;
  total_paused_millis: number;
  effective_target_epoch_millis: number;
  completed_segment_ids: string[];
  skipped_segment_ids: string[];
  saved_progress_by_segment: Record<string, LiveSavedStepProgress>;
  segment_overtime_millis_by_id: Record<string, number>;
  finished_on_time: boolean;
  has_live_routine_changes: boolean;
  updated_by_device_id: string;
  updated_by_name: string;
  revision: number;
  run_id: string;
  watermark_epoch_millis: number;
  server_clock_calibrated: boolean;
  published_at_client_epoch_millis: number;
  updated_at?: string | number | null;
}

function clampInt(value: number, minVal: number, maxVal: number): number {
  const num = Number(value);
  const truncated = Number.isFinite(num) ? Math.trunc(num) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function toCountRecord(raw: unknown): Record<string, number> {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) return {};
  const out: Record<string, number> = {};
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    const n = Number(v);
    if (Number.isFinite(n)) {
      out[k] = clampInt(n, 0, StarAdjustmentMath.MAX_STARS);
    }
  }
  return out;
}

function toSavedProgressRecord(raw: unknown): Record<string, LiveSavedStepProgress> {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) return {};
  const out: Record<string, LiveSavedStepProgress> = {};
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    if (typeof v !== "object" || v === null || Array.isArray(v)) continue;
    const item = v as Record<string, unknown>;
    out[k] = {
      remainingMillis: clampInt(Number(item.remainingMillis ?? 0), 0, 14_400_000),
      overtimeMillis: clampInt(Number(item.overtimeMillis ?? 0), 0, 14_400_000),
      totalMillis: clampInt(Number(item.totalMillis ?? 0), 0, 14_400_000)
    };
  }
  return out;
}

function toOvertimeRecord(raw: unknown): Record<string, number> {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) return {};
  const out: Record<string, number> = {};
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    const n = Number(v);
    if (Number.isFinite(n)) {
      out[k] = Math.max(0, Math.trunc(n));
    }
  }
  return out;
}

function parseTimestampMillis(raw: string | number | null | undefined): number | undefined {
  if (typeof raw === "number" && Number.isFinite(raw) && raw > 0) {
    return Math.trunc(raw);
  }
  if (typeof raw === "string" && raw.trim().length > 0) {
    const parsed = Date.parse(raw);
    if (Number.isFinite(parsed) && parsed > 0) {
      return parsed;
    }
  }
  return undefined;
}

function sanitizeTheme(raw: string): RoutineThemeKey {
  return (ALLOWED_THEMES.has(raw) ? raw : "meadow") as RoutineThemeKey;
}

function generateId(prefix: string): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return `${prefix}_${cryptoObj.randomUUID().replace(/-/g, "").slice(0, 16)}`;
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(8);
    cryptoObj.getRandomValues(bytes);
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `${prefix}_${hex}`;
  }
  return `${prefix}_${Math.random().toString(16).slice(2, 18)}`;
}

/**
 * Generates a 6-character household join code strictly from the unambiguous
 * alphabet matching PostgreSQL CHECK `join_code ~ '^[A-HJ-NP-Z2-9]{6}$'`.
 */
export function generateJoinCode(rng?: () => number): string {
  const len = JOIN_CODE_ALPHABET.length; // 32 (divides 256 evenly)
  if (!rng && globalThis.crypto && typeof globalThis.crypto.getRandomValues === "function") {
    const bytes = new Uint8Array(6);
    globalThis.crypto.getRandomValues(bytes);
    return Array.from(bytes, (b) => JOIN_CODE_ALPHABET[b % len] ?? "A").join("");
  }
  const sample = rng ?? Math.random;
  let code = "";
  for (let i = 0; i < 6; i++) {
    const raw = sample();
    const clamped = Number.isFinite(raw) ? Math.min(Math.max(raw, 0), 0.999999999999) : 0;
    const idx = Math.floor(clamped * len);
    code += JOIN_CODE_ALPHABET[idx] ?? "A";
  }
  return code;
}

function mapSupabaseUser(user: User | null | undefined): AuthUser | null {
  if (!user) return null;
  const meta = user.user_metadata as Record<string, unknown> | undefined;
  const rawDisplay =
    typeof meta?.display_name === "string" && meta.display_name.trim().length > 0
      ? meta.display_name.trim()
      : typeof meta?.full_name === "string" && meta.full_name.trim().length > 0
        ? meta.full_name.trim()
        : typeof meta?.name === "string" && meta.name.trim().length > 0
          ? meta.name.trim()
          : user.email?.split("@")[0] ?? "Parent";
  return {
    id: user.id,
    email: user.email ?? null,
    displayName: rawDisplay.slice(0, 40)
  };
}

// ============================================================================
// Pure SQL Row Mappers (1:1 parity with 20261224000001 + 20261224000002)
// ============================================================================

export function rowToHousehold(row: HouseholdRow): Household {
  return {
    id: row.id,
    ownerId: row.owner_id,
    name: row.name,
    joinCode: row.join_code,
    proLiveSync: Boolean(row.pro_live_sync)
  };
}

export function childToRow(child: ChildProfile): ChildRow {
  const safeOnTime = clampInt(child.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
  const safeTotal = clampInt(child.totalCompletions, safeOnTime, StarAdjustmentMath.MAX_STARS);
  return {
    id: child.id,
    household_id: child.householdId,
    name: child.name.trim().slice(0, 30) || "Kiddo",
    avatar_icon_key: (child.avatarIconKey.trim() || "star").slice(0, 80),
    color_key: (child.colorKey.trim() || "mint").slice(0, 30),
    sort_order: clampInt(child.sortOrder, 0, 20),
    on_time_completions: safeOnTime,
    total_completions: safeTotal,
    progress_revision: clampInt(child.progressRevision, 0, 100_000_000),
    star_adjustment_history: StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory),
    tree_incentive_title: TreeGroveCodec.sanitizeIncentiveTitle(child.treeIncentiveTitle),
    tree_incentive_target_stars: TreeGroveCodec.clampTargetStars(child.treeIncentiveTargetStars),
    tree_grove_history: TreeGroveCodec.sanitizeHistoryList(child.treeGroveHistory)
  };
}

export function rowToChild(row: ChildRow): ChildProfile {
  const safeOnTime = clampInt(row.on_time_completions, 0, StarAdjustmentMath.MAX_STARS);
  const safeTotal = clampInt(row.total_completions, safeOnTime, StarAdjustmentMath.MAX_STARS);
  const rawHistory = Array.isArray(row.star_adjustment_history)
    ? row.star_adjustment_history.filter((entry): entry is string => typeof entry === "string")
    : [];
  const rawGrove = Array.isArray(row.tree_grove_history)
    ? row.tree_grove_history.filter((entry): entry is string => typeof entry === "string")
    : [];
  return {
    id: row.id,
    householdId: row.household_id,
    name: row.name,
    avatarIconKey: row.avatar_icon_key || "star",
    colorKey: row.color_key || "mint",
    sortOrder: clampInt(row.sort_order, 0, 20),
    onTimeCompletions: safeOnTime,
    totalCompletions: safeTotal,
    progressRevision: clampInt(row.progress_revision, 0, 100_000_000),
    starAdjustmentHistory: StarAdjustmentCodec.sanitizeHistoryList(rawHistory),
    treeIncentiveTitle: TreeGroveCodec.sanitizeIncentiveTitle(row.tree_incentive_title),
    treeIncentiveTargetStars: TreeGroveCodec.clampTargetStars(
      row.tree_incentive_target_stars ?? DEFAULT_TREE_INCENTIVE_TARGET_STARS
    ),
    treeGroveHistory: TreeGroveCodec.sanitizeHistoryList(rawGrove),
    ...(typeof row.tree_number === "number" ? { treeNumber: row.tree_number } : {})
  };
}

/** Everything but the stars, which only the server's ledger functions may change. */
function childDetailsToRow(child: ChildProfile): Partial<ChildRow> {
  const {
    on_time_completions: _onTime,
    total_completions: _total,
    progress_revision: _revision,
    star_adjustment_history: _adjustments,
    tree_grove_history: _grove,
    ...details
  } = childToRow(child);
  return details;
}

function routineDetailsToRow(routine: Routine): Partial<RoutineRow> {
  const {
    on_time_completions: _onTime,
    total_completions: _total,
    last_completed_on_time: _last,
    child_on_time_counts: _childOnTime,
    child_total_counts: _childTotal,
    ...details
  } = routineToRow(routine);
  return details;
}

function rowToHeldEntry(row: LedgerRow): HeldLedgerEntry {
  return {
    id: row.id,
    kind: row.kind,
    reason: row.hold_reason,
    childId: row.child_id,
    routineId: row.routine_id,
    runId: row.run_id,
    onTime: Boolean(row.on_time),
    onTimeDelta: row.on_time_delta,
    totalDelta: row.total_delta,
    groveEntries: row.grove_entries,
    startedAtMillis: parseTimestampMillis(row.started_at) ?? null,
    finishedAtMillis: parseTimestampMillis(row.finished_at) ?? null,
    recordedByName: row.recorded_by_name,
    createdAtMillis: parseTimestampMillis(row.created_at) ?? 0
  };
}

function toLedgerCall(
  householdId: string,
  entry: OutboxEntry,
  clock: ServerClock
): [name: string, args: Record<string, unknown>] {
  const toServerTime = (deviceMillis: number) =>
    new Date(deviceMillis + clock.offsetMillis).toISOString();
  const target = { p_household_id: householdId, p_child_id: entry.childId };
  switch (entry.kind) {
    case "run":
      return [
        "record_run",
        {
          ...target,
          p_run_id: entry.runId,
          p_routine_id: entry.routineId,
          p_on_time: entry.onTime,
          p_started_at: toServerTime(entry.startedAtMillis),
          p_finished_at: toServerTime(entry.finishedAtMillis),
          p_clock_calibrated: clock.calibrated
        }
      ];
    case "excuse":
      return [
        "set_run_excused",
        { p_household_id: householdId, p_run_id: entry.runId, p_excused: entry.excused }
      ];
    case "adjust":
      return [
        "adjust_stars",
        {
          ...target,
          p_entry_id: entry.id,
          p_on_time_delta: entry.onTimeDelta,
          p_total_delta: entry.totalDelta,
          p_history_entry: entry.historyEntry
        }
      ];
    case "redeem":
      return [
        "redeem_tree",
        {
          ...target,
          p_entry_id: entry.id,
          p_tree_number: entry.treeNumber,
          p_seen_on_time: entry.seenOnTime,
          p_seen_total: entry.seenTotal,
          p_grove_entry: entry.groveEntry,
          p_keep_incentive: entry.keepIncentive,
          p_history_entry: entry.historyEntry
        }
      ];
    case "legacy":
      return [
        "record_legacy",
        {
          ...target,
          p_entry_id: entry.id,
          p_on_time_delta: entry.onTimeDelta,
          p_total_delta: entry.totalDelta,
          p_grove_entries: entry.groveEntries
        }
      ];
  }
}

/**
 * Raised exceptions (P0), bad data (22) and broken constraints (23) are final. Anything else, such
 * as a lost connection, an expired session or a busy database, may work next time.
 */
function toLedgerError(error: { code?: string; message: string }): Error {
  return /^(P0|22|23)/.test(error.code ?? "")
    ? new LedgerRefusedError(error.message)
    : new Error(error.message);
}

export function routineToRow(routine: Routine): RoutineRow {
  const safeOnTime = clampInt(routine.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
  const safeTotal = clampInt(routine.totalCompletions, safeOnTime, StarAdjustmentMath.MAX_STARS);
  return {
    id: routine.id,
    household_id: routine.householdId,
    created_by_user_id: routine.createdByUserId,
    title: routine.title.trim().slice(0, 60) || "Routine",
    icon_key: routine.iconKey.trim().slice(0, 80),
    theme_key: sanitizeTheme(routine.themeKey),
    target_time_enabled: Boolean(routine.targetTimeEnabled),
    target_hour: clampInt(routine.targetHour, 0, 23),
    target_minute: clampInt(routine.targetMinute, 0, 59),
    target_days: ScheduleDays.normalize(routine.targetDays),
    start_reminder_enabled: Boolean(routine.startReminderEnabled),
    start_reminder_minutes_before: clampInt(
      routine.startReminderMinutesBefore,
      USE_DEFAULT_REMINDER_MINUTES,
      120
    ),
    sort_order: clampInt(routine.sortOrder, 0, 1000),
    one_time: Boolean(routine.oneTime),
    assigned_child_ids: routine.assignedChildIds.slice(0, 20),
    on_time_completions: safeOnTime,
    total_completions: safeTotal,
    last_completed_on_time: Boolean(routine.lastCompletedOnTime),
    child_on_time_counts: toCountRecord(routine.childOnTimeCounts),
    child_total_counts: toCountRecord(routine.childTotalCounts),
    segments: routine.segments.slice(0, 25)
  };
}

export function rowToRoutine(row: RoutineRow): Routine {
  const safeOnTime = clampInt(row.on_time_completions, 0, StarAdjustmentMath.MAX_STARS);
  const safeTotal = clampInt(row.total_completions, safeOnTime, StarAdjustmentMath.MAX_STARS);
  return {
    id: row.id,
    householdId: row.household_id,
    createdByUserId: row.created_by_user_id,
    title: row.title,
    iconKey: row.icon_key ?? "",
    themeKey: sanitizeTheme(row.theme_key),
    targetTimeEnabled: Boolean(row.target_time_enabled),
    targetHour: clampInt(row.target_hour, 0, 23),
    targetMinute: clampInt(row.target_minute, 0, 59),
    targetDays: ScheduleDays.normalize(Array.isArray(row.target_days) ? row.target_days : []),
    startReminderEnabled: Boolean(row.start_reminder_enabled),
    startReminderMinutesBefore: clampInt(
      row.start_reminder_minutes_before,
      USE_DEFAULT_REMINDER_MINUTES,
      120
    ),
    sortOrder: clampInt(row.sort_order, 0, 1000),
    oneTime: Boolean(row.one_time),
    assignedChildIds: Array.isArray(row.assigned_child_ids) ? row.assigned_child_ids : [],
    onTimeCompletions: safeOnTime,
    totalCompletions: safeTotal,
    lastCompletedOnTime: Boolean(row.last_completed_on_time),
    childOnTimeCounts: toCountRecord(row.child_on_time_counts),
    childTotalCounts: toCountRecord(row.child_total_counts),
    segments: Array.isArray(row.segments) ? row.segments : []
  };
}

export function iconToRow(icon: CustomSketchIcon): CustomIconRow {
  const trimmedStrokes = (icon.strokesData ?? "").trim().slice(0, 16_000);
  const trimmedStoragePath = (icon.storagePath ?? "").trim().slice(0, 512);
  return {
    id: icon.id,
    household_id: icon.householdId,
    created_by_user_id: icon.createdByUserId,
    label: icon.label.trim().slice(0, 30) || "My Drawing",
    icon_type: icon.iconType === "photo" ? "photo" : "vector",
    strokes_data: trimmedStrokes.length > 0 ? trimmedStrokes : null,
    storage_path: trimmedStoragePath.length > 0 ? trimmedStoragePath : null
  };
}

export function rowToIcon(row: CustomIconRow): CustomSketchIcon {
  const icon: CustomSketchIcon = {
    id: row.id,
    householdId: row.household_id,
    createdByUserId: row.created_by_user_id,
    label: row.label,
    iconType: row.icon_type === "photo" ? "photo" : "vector"
  };
  if (typeof row.strokes_data === "string" && row.strokes_data.trim().length > 0) {
    icon.strokesData = row.strokes_data;
  }
  if (typeof row.storage_path === "string" && row.storage_path.trim().length > 0) {
    icon.storagePath = row.storage_path;
  }
  return icon;
}

export function deleteEntryToRow(householdId: string, entry: CloudDeleteEntry): DeleteRegisterRow {
  return {
    household_id: householdId,
    entity_type: entry.entityType,
    entity_id: entry.entityId,
    deleted_by_uid: entry.deletedByUid ?? "",
    deleted_at_epoch_millis: Math.max(0, Math.trunc(entry.deletedAtEpochMillis))
  };
}

export function rowToDeleteEntry(row: DeleteRegisterRow): CloudDeleteEntry {
  return {
    entityType: row.entity_type,
    entityId: row.entity_id,
    deletedAtEpochMillis: Math.max(0, Math.trunc(Number(row.deleted_at_epoch_millis))),
    deletedByUid: row.deleted_by_uid || undefined
  };
}

export function liveSessionToRow(session: LiveRoutineSession): Omit<ActiveSessionRow, "updated_at"> {
  return {
    household_id: session.householdId,
    child_id: session.childId,
    child_name: session.childName.trim().slice(0, 30) || "Kiddo",
    routine_snapshot: session.routineSnapshot,
    status: session.status,
    current_segment_index: clampInt(session.currentSegmentIndex, 0, 24),
    current_segment_active_items: clampInt(session.currentSegmentActiveItems, 1, 12),
    total_millis_in_segment: clampInt(session.totalMillisInSegment, 1_000, 14_400_000),
    segment_end_epoch_millis: Math.max(0, Math.trunc(session.segmentEndEpochMillis)),
    paused_remaining_millis: Math.max(0, Math.trunc(session.pausedRemainingMillis)),
    paused_overtime_millis: Math.max(0, Math.trunc(session.pausedOvertimeMillis)),
    routine_start_epoch_millis: Math.max(0, Math.trunc(session.routineStartEpochMillis)),
    total_paused_millis: Math.max(0, Math.trunc(session.totalPausedMillis)),
    effective_target_epoch_millis: Math.max(0, Math.trunc(session.effectiveTargetEpochMillis)),
    completed_segment_ids: session.completedSegmentIds.slice(0, 25),
    skipped_segment_ids: session.skippedSegmentIds.slice(0, 25),
    saved_progress_by_segment: session.savedProgressBySegment,
    segment_overtime_millis_by_id: session.segmentOvertimeMillisById,
    finished_on_time: Boolean(session.finishedOnTime),
    has_live_routine_changes: Boolean(session.hasLiveRoutineChanges),
    updated_by_device_id: (session.updatedByDeviceId.trim() || "web_device").slice(0, 64),
    updated_by_name: (session.updatedByName.trim() || "Parent").slice(0, 40),
    revision: clampInt(session.revision, 1, 100_000_000),
    run_id: (session.runId.trim() || LiveTimerSyncPolicy.createRunId()).slice(0, 64),
    watermark_epoch_millis: Math.max(0, Math.trunc(session.watermarkEpochMillis)),
    server_clock_calibrated: Boolean(session.serverClockCalibrated),
    published_at_client_epoch_millis: Math.max(
      0,
      Math.trunc(session.publishedAtClientEpochMillis ?? 0)
    )
  };
}

export function rowToLiveSession(row: ActiveSessionRow): LiveRoutineSession {
  const status: LiveSessionStatus =
    row.status === "paused" || row.status === "finished" ? row.status : "running";
  return {
    householdId: row.household_id,
    childId: row.child_id,
    childName: row.child_name,
    routineSnapshot: row.routine_snapshot,
    status,
    currentSegmentIndex: clampInt(row.current_segment_index, 0, 24),
    currentSegmentActiveItems: clampInt(row.current_segment_active_items, 1, 12),
    totalMillisInSegment: clampInt(row.total_millis_in_segment, 1_000, 14_400_000),
    segmentEndEpochMillis: Math.max(0, Math.trunc(Number(row.segment_end_epoch_millis))),
    pausedRemainingMillis: Math.max(0, Math.trunc(Number(row.paused_remaining_millis))),
    pausedOvertimeMillis: Math.max(0, Math.trunc(Number(row.paused_overtime_millis))),
    routineStartEpochMillis: Math.max(0, Math.trunc(Number(row.routine_start_epoch_millis))),
    totalPausedMillis: Math.max(0, Math.trunc(Number(row.total_paused_millis))),
    effectiveTargetEpochMillis: Math.max(0, Math.trunc(Number(row.effective_target_epoch_millis))),
    completedSegmentIds: Array.isArray(row.completed_segment_ids) ? row.completed_segment_ids : [],
    skippedSegmentIds: Array.isArray(row.skipped_segment_ids) ? row.skipped_segment_ids : [],
    savedProgressBySegment: toSavedProgressRecord(row.saved_progress_by_segment),
    segmentOvertimeMillisById: toOvertimeRecord(row.segment_overtime_millis_by_id),
    finishedOnTime: Boolean(row.finished_on_time),
    hasLiveRoutineChanges: Boolean(row.has_live_routine_changes),
    updatedByDeviceId: row.updated_by_device_id,
    updatedByName: row.updated_by_name,
    revision: clampInt(row.revision, 1, 100_000_000),
    runId: row.run_id,
    watermarkEpochMillis: Math.max(0, Math.trunc(Number(row.watermark_epoch_millis))),
    serverClockCalibrated: Boolean(row.server_clock_calibrated),
    publishedAtClientEpochMillis: Math.max(
      0,
      Math.trunc(Number(row.published_at_client_epoch_millis ?? 0))
    ),
    serverUpdatedAtMillis: parseTimestampMillis(row.updated_at)
  };
}

// ============================================================================
// Adapter Interface & Factory
// ============================================================================

export interface SupabaseAdapterOptions {
  client?: SupabaseClient;
  oauthProviders?: readonly SocialAuthProvider[];
}

export interface PushSubscriptionRecord {
  userId: string;
  householdId: string;
  deviceId: string;
  endpoint: string;
  p256dh: string;
  auth: string;
  timezone: string;
  startRemindersEnabled: boolean;
  routineStartAlertsEnabled: boolean;
  showCurrentStepEnabled: boolean;
  stepOvertimeEnabled: boolean;
  defaultReminderLeadMinutes: number;
  deviceLabel?: string;
}

export interface PushSubscriptionSummary {
  startRemindersEnabled: boolean;
  routineStartAlertsEnabled: boolean;
  showCurrentStepEnabled: boolean;
  stepOvertimeEnabled: boolean;
  timezone: string;
  defaultReminderLeadMinutes: number;
}

export interface TestReminderResult {
  sent: boolean;
  pruned?: boolean;
  error?: string;
}

export interface SupabaseAdapter {
  readonly isConfigured: boolean;
  readonly oauthProviders: readonly SocialAuthProvider[];
  getSession(): Promise<{ user: AuthUser; session: Session } | null>;
  signInWithPassword(email: string, password: string): Promise<AuthUser>;
  signUpWithPassword(email: string, password: string, displayName?: string): Promise<AuthUser | null>;
  signInWithMagicLink(email: string): Promise<void>;
  signInWithOAuth(provider: SocialAuthProvider): Promise<void>;
  signOut(): Promise<void>;
  onAuthStateChange(cb: (user: AuthUser | null) => void): () => void;

  ensureHousehold(user: AuthUser): Promise<Household>;
  createHousehold(user: AuthUser, name: string): Promise<Household>;
  joinHouseholdByCode(user: AuthUser, joinCode: string, displayName?: string): Promise<Household>;
  regenerateJoinCode(householdId: string): Promise<string>;
  leaveHousehold(householdId: string): Promise<void>;
  listHouseholdMembers?(householdId: string): Promise<HouseholdMemberSummary[]>;
  deleteMyAccountData(): Promise<void>;
  calibrateServerClockOffset(): Promise<number | null>;

  pullHouseholdSnapshot(householdId: string): Promise<HouseholdSnapshotPayload>;
  /** Saves names and settings. Stars are sent only for an item that is new to the server. */
  upsertChild(child: ChildProfile, options?: { isNew: boolean }): Promise<unknown>;
  upsertRoutine(routine: Routine, options?: { isNew: boolean }): Promise<unknown>;
  /** Sends one star change. Safe to repeat. Throws `LedgerRefusedError` on a final refusal. */
  submitOutboxEntry(
    householdId: string,
    entry: OutboxEntry,
    clock: ServerClock
  ): Promise<LedgerEntryState>;
  resolveHeldEntry(householdId: string, entryId: string, accept: boolean): Promise<void>;
  upsertCustomIcon(icon: CustomSketchIcon): Promise<CustomSketchIcon>;
  deleteEntityWithTombstone(
    householdId: string,
    entityType: CloudDeleteEntityType,
    entityId: string
  ): Promise<void>;
  clearEntityTombstone(
    householdId: string,
    entityType: CloudDeleteEntityType,
    entityId: string
  ): Promise<void>;
  publishLiveSessionConflictAware(session: LiveRoutineSession): Promise<LiveSessionPublishResult>;
  clearLiveSession(householdId: string, childId: string): Promise<void>;
  subscribeHouseholdRealtime(
    householdId: string,
    onChange: (table: SyncTableName) => void
  ): () => void;
  runDiagnostics(user: AuthUser | null, householdId: string | null): Promise<SyncCheckReport>;
  getPushSubscription?(deviceId: string): Promise<PushSubscriptionSummary | null>;
  upsertPushSubscription?(record: PushSubscriptionRecord): Promise<void>;
  updatePushSubscriptionPreferences?(
    deviceId: string,
    patch: {
      timezone?: string;
      defaultReminderLeadMinutes?: number;
      startRemindersEnabled?: boolean;
      routineStartAlertsEnabled?: boolean;
      showCurrentStepEnabled?: boolean;
      stepOvertimeEnabled?: boolean;
    }
  ): Promise<void>;
  deletePushSubscription?(deviceId: string): Promise<void>;
  sendTestReminder?(deviceId: string): Promise<TestReminderResult>;
}

const DEFAULT_SUPABASE_URL = (import.meta.env?.VITE_SUPABASE_URL ?? "").trim();
const DEFAULT_SUPABASE_ANON_KEY = (import.meta.env?.VITE_SUPABASE_ANON_KEY ?? "").trim();
const DEFAULT_OAUTH_PROVIDERS = parseConfiguredOAuthProviders(
  import.meta.env?.VITE_SUPABASE_OAUTH_PROVIDERS
);

function getSubpathRedirectUrl(): string | undefined {
  if (typeof window !== "undefined" && window.location?.origin) {
    return `${window.location.origin}${window.location.pathname || "/"}`;
  }
  return undefined;
}

export function createSupabaseAdapter(
  url: string = DEFAULT_SUPABASE_URL,
  anonKey: string = DEFAULT_SUPABASE_ANON_KEY,
  options: SupabaseAdapterOptions = {}
): SupabaseAdapter {
  const cleanUrl = url.trim();
  const cleanKey = anonKey.trim();
  const isConfigured = options.client ? true : cleanUrl.length > 0 && cleanKey.length > 0;
  const oauthProviders: readonly SocialAuthProvider[] = options.oauthProviders
    ? [...options.oauthProviders]
    : [...DEFAULT_OAUTH_PROVIDERS];
  const client: SupabaseClient | null = !isConfigured
    ? null
    : options.client ??
      createClient(cleanUrl, cleanKey, {
        auth: {
          persistSession: true,
          autoRefreshToken: true,
          detectSessionInUrl: true,
          flowType: "pkce"
        }
      });

  const ensureHouseholdInFlight = new Map<string, Promise<Household>>();

  const requireClient = (): SupabaseClient => {
    if (!client) {
      throw new Error("Cloud sync is not configured for this build.");
    }
    return client;
  };

  async function fetchHouseholdById(householdId: string): Promise<Household | null> {
    const c = requireClient();
    const { data, error } = await c
      .from("households")
      .select("id,owner_id,name,join_code,pro_live_sync")
      .eq("id", householdId)
      .maybeSingle();
    if (error) throw new Error(error.message);
    return data ? rowToHousehold(data as HouseholdRow) : null;
  }

  async function createHousehold(user: AuthUser, name: string): Promise<Household> {
    const c = requireClient();
    const cleanName = name.trim().slice(0, 40) || "Our Family";
    const displayName = user.displayName.trim().slice(0, 40) || "Parent";
    const householdId = generateId("hh");

    let lastError: string | null = null;
    for (let attempt = 0; attempt < 3; attempt++) {
      const joinCode = generateJoinCode();
      const { data, error } = await c.rpc("create_household", {
        p_household_id: householdId,
        p_name: cleanName,
        p_join_code: joinCode,
        p_display_name: displayName
      });
      if (!error && data) {
        const row = Array.isArray(data) ? data[0] : data;
        if (row) return rowToHousehold(row as HouseholdRow);
      }
      lastError = error?.message ?? "Could not create household.";
      if (error?.code !== "23505") {
        break;
      }
    }
    throw new Error(lastError ?? "Could not create household.");
  }

  async function saveRow(
    table: "children" | "routines",
    fullRow: { household_id: string; id: string },
    details: object,
    isNew: boolean
  ): Promise<void> {
    const c = requireClient();
    if (isNew) {
      const { data, error } = await c
        .from(table)
        .upsert(fullRow, { onConflict: "household_id,id", ignoreDuplicates: true })
        .select("id");
      if (error) throw new Error(error.message);
      if (data.length > 0) return;
      // Another phone created it first: keep its stars and save only our details
    }
    const { error } = await c
      .from(table)
      .update(details)
      .eq("household_id", fullRow.household_id)
      .eq("id", fullRow.id);
    if (error) throw new Error(error.message);
  }

  async function calibrateServerClockOffset(): Promise<number | null> {
    if (!client) return null;
    try {
      const before = Date.now();
      const { data, error } = await client.rpc("server_now_epoch_millis");
      const after = Date.now();
      if (error || data === null || data === undefined) return null;
      const serverMs = Number(data);
      if (!Number.isFinite(serverMs)) return null;
      return LiveTimerSyncPolicy.computeClockOffsetFromRtt(before, after, serverMs, after - before);
    } catch {
      return null;
    }
  }

  return {
    isConfigured,
    oauthProviders,

    async getSession() {
      if (!client) return null;
      const { data, error } = await client.auth.getSession();
      // An expired session that could not be refreshed offline is not a sign-out
      if (error && isAuthRetryableFetchError(error)) throw new Error(error.message);
      if (error || !data.session) return null;
      const user = mapSupabaseUser(data.session.user);
      if (!user) return null;
      return { user, session: data.session };
    },

    async signInWithPassword(email, password) {
      const c = requireClient();
      const { data, error } = await c.auth.signInWithPassword({ email: email.trim(), password });
      if (error) throw new Error(error.message);
      const user = mapSupabaseUser(data.user);
      if (!user) throw new Error("Sign-in succeeded but no user profile was returned.");
      return user;
    },

    async signUpWithPassword(email, password, displayName) {
      const c = requireClient();
      const redirectTo = getSubpathRedirectUrl();
      const trimmedDisplayName = displayName?.trim().slice(0, 40);
      const signUpOptions: {
        emailRedirectTo?: string;
        data?: { display_name: string };
      } = {};
      if (redirectTo) {
        signUpOptions.emailRedirectTo = redirectTo;
      }
      if (trimmedDisplayName) {
        signUpOptions.data = { display_name: trimmedDisplayName };
      }
      const { data, error } = await c.auth.signUp({
        email: email.trim(),
        password,
        options: Object.keys(signUpOptions).length > 0 ? signUpOptions : undefined
      });
      if (error) throw new Error(error.message);
      // When email confirmation is required, Supabase returns data.user with data.session === null.
      if (!data.session) return null;
      return mapSupabaseUser(data.user);
    },

    async signInWithMagicLink(email) {
      const c = requireClient();
      const redirectTo = getSubpathRedirectUrl();
      const { error } = await c.auth.signInWithOtp({
        email: email.trim(),
        options: redirectTo ? { emailRedirectTo: redirectTo } : undefined
      });
      if (error) throw new Error(error.message);
    },

    async signInWithOAuth(provider) {
      const c = requireClient();
      const redirectTo = getSubpathRedirectUrl();
      const { error } = await c.auth.signInWithOAuth({
        provider,
        options: redirectTo ? { redirectTo } : undefined
      });
      if (error) {
        if (/unsupported provider|not enabled/i.test(error.message)) {
          const label = SOCIAL_AUTH_PROVIDER_LABELS[provider];
          throw new Error(
            `${label} sign-in isn't enabled on this server yet. Try another option or sign in with email.`
          );
        }
        throw new Error(error.message);
      }
    },

    async signOut() {
      if (!client) return;
      const { error } = await client.auth.signOut();
      if (error) throw new Error(error.message);
    },

    onAuthStateChange(cb) {
      if (!client) {
        return () => {};
      }
      const { data } = client.auth.onAuthStateChange((event, session) => {
        // Also sent when offline with an expired session; getSession() tells the two apart
        if (event === "INITIAL_SESSION" && !session) return;
        cb(mapSupabaseUser(session?.user));
      });
      return () => {
        data.subscription.unsubscribe();
      };
    },

    ensureHousehold(user) {
      const existingPromise = ensureHouseholdInFlight.get(user.id);
      if (existingPromise) return existingPromise;

      const task = (async () => {
        const c = requireClient();
        const { data: profile, error: profileErr } = await c
          .from("user_profiles")
          .select("active_household_id")
          .eq("user_id", user.id)
          .maybeSingle();
        if (profileErr) throw new Error(profileErr.message);

        const activeId =
          typeof profile?.active_household_id === "string"
            ? profile.active_household_id.trim()
            : "";
        if (activeId.length > 0) {
          const existing = await fetchHouseholdById(activeId);
          if (existing) return existing;
        }

        // Check existing household_members before creating a duplicate household
        const { data: memberships, error: memErr } = await c
          .from("household_members")
          .select("household_id")
          .eq("user_id", user.id)
          .order("joined_at", { ascending: true })
          .limit(1);
        if (!memErr && Array.isArray(memberships) && memberships.length > 0) {
          const fallbackId = String((memberships[0] as { household_id?: string }).household_id ?? "").trim();
          if (fallbackId.length > 0) {
            const existing = await fetchHouseholdById(fallbackId);
            if (existing) return existing;
          }
        }

        return createHousehold(user, "Our Family");
      })().finally(() => {
        ensureHouseholdInFlight.delete(user.id);
      });

      ensureHouseholdInFlight.set(user.id, task);
      return task;
    },

    createHousehold,

    async joinHouseholdByCode(user, joinCode, displayName) {
      const c = requireClient();
      const cleanCode = joinCode.trim().toUpperCase();
      const safeName = (displayName ?? user.displayName).trim().slice(0, 40) || "Parent";
      const { data, error } = await c.rpc("join_household_by_code", {
        p_join_code: cleanCode,
        p_display_name: safeName
      });
      if (error || typeof data !== "string") {
        throw new Error(error?.message ?? "Could not join household.");
      }
      const hh = await fetchHouseholdById(data);
      if (!hh) throw new Error("Joined household could not be loaded.");
      return hh;
    },

    async regenerateJoinCode(householdId) {
      const c = requireClient();
      let lastError: string | null = null;
      for (let attempt = 0; attempt < 3; attempt++) {
        const nextCode = generateJoinCode();
        const { data, error } = await c.rpc("regenerate_household_join_code", {
          p_household_id: householdId,
          p_new_join_code: nextCode
        });
        if (!error) {
          return typeof data === "string" && data.trim().length > 0 ? data.trim() : nextCode;
        }
        lastError = error.message;
        if (error.code !== "23505") {
          break;
        }
      }
      throw new Error(lastError ?? "Could not regenerate join code.");
    },

    async leaveHousehold(householdId) {
      const c = requireClient();
      const { error } = await c.rpc("leave_household", { p_household_id: householdId });
      if (error) throw new Error(error.message);
    },

    async listHouseholdMembers(householdId) {
      const c = requireClient();
      const { data, error } = await c
        .from("household_members")
        .select("user_id, display_name, role")
        .eq("household_id", householdId)
        .order("joined_at", { ascending: true });
      if (error) throw new Error(error.message);
      return ((data ?? []) as Array<{ user_id: string; display_name: string; role: string }>).map(
        (row) => ({
          userId: row.user_id,
          displayName: row.display_name || "Caregiver",
          role: row.role === "owner" ? "owner" : "member"
        })
      );
    },

    async deleteMyAccountData() {
      const c = requireClient();
      const { error } = await c.rpc("delete_my_account_data");
      if (error) throw new Error(error.message);
    },

    calibrateServerClockOffset,

    async pullHouseholdSnapshot(householdId) {
      const c = requireClient();
      const { data, error } = await c.rpc("get_household_snapshot", {
        p_household_id: householdId
      });
      if (error) throw new Error(error.message);
      const snapshot = data as {
        children: ChildRow[];
        routines: RoutineRow[];
        custom_icons: CustomIconRow[];
        delete_register: DeleteRegisterRow[];
        active_sessions: ActiveSessionRow[];
        held: LedgerRow[];
      };
      return {
        children: snapshot.children.map(rowToChild),
        routines: snapshot.routines.map(rowToRoutine),
        customIcons: snapshot.custom_icons.map(rowToIcon),
        deleteRegister: snapshot.delete_register.map(rowToDeleteEntry),
        liveSessions: snapshot.active_sessions.map(rowToLiveSession),
        held: snapshot.held.map(rowToHeldEntry)
      };
    },

    async submitOutboxEntry(householdId, entry, clock) {
      const { data, error } = await requireClient().rpc(...toLedgerCall(householdId, entry, clock));
      if (error) throw toLedgerError(error);
      return (data as { state: LedgerEntryState } | null)?.state ?? "counted";
    },

    async resolveHeldEntry(householdId, entryId, accept) {
      const { error } = await requireClient().rpc("resolve_entry", {
        p_household_id: householdId,
        p_entry_id: entryId,
        p_accept: accept
      });
      if (error) throw toLedgerError(error);
    },

    async upsertChild(child, options) {
      await saveRow("children", childToRow(child), childDetailsToRow(child), options?.isNew ?? false);
    },

    async upsertRoutine(routine, options) {
      await saveRow(
        "routines",
        routineToRow(routine),
        routineDetailsToRow(routine),
        options?.isNew ?? false
      );
    },

    async upsertCustomIcon(icon) {
      const c = requireClient();
      const { data, error } = await c
        .from("custom_icons")
        .upsert(iconToRow(icon), { onConflict: "household_id,id" })
        .select("*")
        .single();
      if (error) throw new Error(error.message);
      return rowToIcon(data as CustomIconRow);
    },

    async deleteEntityWithTombstone(householdId, entityType, entityId) {
      const c = requireClient();
      const { error } = await c.rpc("delete_entity_with_tombstone", {
        p_household_id: householdId,
        p_entity_type: entityType,
        p_entity_id: entityId
      });
      if (error) throw new Error(error.message);
    },

    async clearEntityTombstone(householdId, entityType, entityId) {
      const c = requireClient();
      const { error } = await c.rpc("clear_entity_tombstone", {
        p_household_id: householdId,
        p_entity_type: entityType,
        p_entity_id: entityId
      });
      if (error) throw new Error(error.message);
    },

    async publishLiveSessionConflictAware(session) {
      if (!client) {
        return {
          applied: false,
          serverSession: null,
          error: "Cloud sync is not configured."
        };
      }

      let upsertErrorMessage: string | undefined;
      try {
        const payload = liveSessionToRow(session);
        const { data, error } = await client
          .from("active_sessions")
          .upsert(payload, { onConflict: "household_id,child_id" })
          .select("*")
          .single();

        if (!error && data) {
          return {
            applied: true,
            serverSession: rowToLiveSession(data as ActiveSessionRow)
          };
        }
        upsertErrorMessage = error?.message;
      } catch (err) {
        return {
          applied: false,
          serverSession: null,
          error: err instanceof Error ? err.message : "Network error publishing live session."
        };
      }

      // Fetch authoritative row on conflict/watermark rejection instead of clobbering
      try {
        const { data: authoritative, error: fetchError } = await client
          .from("active_sessions")
          .select("*")
          .eq("household_id", session.householdId)
          .eq("child_id", session.childId)
          .maybeSingle();

        if (!fetchError && authoritative) {
          return {
            applied: false,
            serverSession: rowToLiveSession(authoritative as ActiveSessionRow),
            error: upsertErrorMessage
          };
        }
      } catch {
        // Ignore secondary fetch error and surface original conflict message
      }

      return {
        applied: false,
        serverSession: null,
        error: upsertErrorMessage ?? "Could not publish live session."
      };
    },

    async clearLiveSession(householdId, childId) {
      if (!client) return;
      const { error } = await client
        .from("active_sessions")
        .delete()
        .eq("household_id", householdId)
        .eq("child_id", childId);
      if (error) throw new Error(error.message);
    },

    subscribeHouseholdRealtime(householdId, onChange) {
      if (!client || !householdId.trim()) {
        return () => {};
      }
      const channel = client.channel(`household:${householdId}`);
      for (const table of SYNC_TABLES) {
        channel.on(
          "postgres_changes",
          {
            event: "*",
            schema: "public",
            table,
            filter: `household_id=eq.${householdId}`
          },
          () => onChange(table)
        );
      }
      // Supabase cannot filter DELETE events, so a cleared run needs its own listener
      channel.on(
        "postgres_changes",
        { event: "DELETE", schema: "public", table: "active_sessions" },
        () => onChange("active_sessions")
      );
      // Changes made while the socket was down are not replayed; re-pull on (re)join
      channel.subscribe((status) => {
        if (status === "SUBSCRIBED") onChange("active_sessions");
      });

      return () => {
        void client.removeChannel(channel);
      };
    },

    async runDiagnostics(user, householdId) {
      const checkedAtMillis = Date.now();
      const steps: SyncProbeStep[] = [];

      if (!isConfigured || !client) {
        steps.push({
          id: "config",
          title: "Cloud configuration",
          status: "warn",
          summary: "Running in local-only mode (VITE_SUPABASE_URL / ANON_KEY not set)."
        });
        return {
          checkedAtMillis,
          overallStatus: "warn",
          mode: "local",
          steps
        };
      }

      steps.push({
        id: "config",
        title: "Cloud configuration",
        status: "pass",
        summary: "Supabase connection is configured."
      });

      if (!user) {
        steps.push({
          id: "auth",
          title: "Caregiver sign-in",
          status: "warn",
          summary: "Not signed in. Routines remain safely stored on this device."
        });
        return {
          checkedAtMillis,
          overallStatus: "warn",
          mode: "local",
          steps
        };
      }

      steps.push({
        id: "auth",
        title: "Caregiver sign-in",
        status: "pass",
        summary: `Signed in as ${user.displayName}.`
      });

      const offset = await calibrateServerClockOffset();
      steps.push(
        offset !== null
          ? {
              id: "clock",
              title: "Server clock calibration",
              status: "pass",
              summary: `Calibrated offset ${offset >= 0 ? "+" : ""}${offset} ms.`
            }
          : {
              id: "clock",
              title: "Server clock calibration",
              status: "warn",
              summary: "Could not measure server clock offset within acceptable RTT."
            }
      );

      if (!householdId) {
        steps.push({
          id: "household",
          title: "Household access",
          status: "warn",
          summary: "No active household selected."
        });
      } else {
        try {
          const { error } = await client
            .from("routines")
            .select("id")
            .eq("household_id", householdId)
            .limit(1);
          if (error) {
            steps.push({
              id: "household",
              title: "Household access",
              status: "fail",
              summary: error.message
            });
          } else {
            steps.push({
              id: "household",
              title: "Household access",
              status: "pass",
              summary: "Household read probe succeeded."
            });
          }
        } catch (err) {
          steps.push({
            id: "household",
            title: "Household access",
            status: "fail",
            summary: err instanceof Error ? err.message : "Household probe failed."
          });
        }
      }

      const overallStatus = steps.some((s) => s.status === "fail")
        ? "fail"
        : steps.some((s) => s.status === "warn")
          ? "warn"
          : "pass";

      return {
        checkedAtMillis,
        overallStatus,
        mode: "cloud",
        steps
      };
    },

    async getPushSubscription(deviceId: string): Promise<PushSubscriptionSummary | null> {
      if (!client) return null;
      const { data, error } = await client
        .from("push_subscriptions")
        .select(
          "start_reminders_enabled, routine_start_alerts_enabled, show_current_step_enabled, step_overtime_enabled, timezone, default_reminder_lead_minutes"
        )
        .eq("device_id", deviceId)
        .maybeSingle();
      if (error || !data) return null;
      return {
        startRemindersEnabled: Boolean(data.start_reminders_enabled),
        routineStartAlertsEnabled: Boolean(data.routine_start_alerts_enabled),
        showCurrentStepEnabled: Boolean(data.show_current_step_enabled),
        stepOvertimeEnabled: Boolean(data.step_overtime_enabled),
        timezone: typeof data.timezone === "string" ? data.timezone : "UTC",
        defaultReminderLeadMinutes: clampInt(Number(data.default_reminder_lead_minutes ?? 5), 0, 120)
      };
    },

    async upsertPushSubscription(record: PushSubscriptionRecord): Promise<void> {
      const c = requireClient();
      const { error } = await c.from("push_subscriptions").upsert(
        {
          user_id: record.userId,
          household_id: record.householdId,
          device_id: record.deviceId.slice(0, 64),
          endpoint: record.endpoint,
          p256dh: record.p256dh,
          auth: record.auth,
          timezone: (record.timezone || "UTC").slice(0, 64),
          start_reminders_enabled: Boolean(record.startRemindersEnabled),
          routine_start_alerts_enabled: Boolean(record.routineStartAlertsEnabled),
          show_current_step_enabled: Boolean(record.showCurrentStepEnabled),
          step_overtime_enabled: Boolean(record.stepOvertimeEnabled),
          default_reminder_lead_minutes: clampInt(record.defaultReminderLeadMinutes, 0, 120),
          device_label: (record.deviceLabel ?? "").slice(0, 80),
          failure_count: 0,
          last_seen_at: new Date().toISOString()
        },
        { onConflict: "user_id,device_id" }
      );
      if (error) {
        throw new Error(error.message);
      }
    },

    async updatePushSubscriptionPreferences(
      deviceId: string,
      patch: {
        timezone?: string;
        defaultReminderLeadMinutes?: number;
        startRemindersEnabled?: boolean;
        routineStartAlertsEnabled?: boolean;
        showCurrentStepEnabled?: boolean;
        stepOvertimeEnabled?: boolean;
      }
    ): Promise<void> {
      if (!client) return;
      const updatePayload: Record<string, unknown> = {
        last_seen_at: new Date().toISOString()
      };
      if (typeof patch.timezone === "string" && patch.timezone.trim().length > 0) {
        updatePayload.timezone = patch.timezone.trim().slice(0, 64);
      }
      if (typeof patch.defaultReminderLeadMinutes === "number") {
        updatePayload.default_reminder_lead_minutes = clampInt(
          patch.defaultReminderLeadMinutes,
          0,
          120
        );
      }
      if (typeof patch.startRemindersEnabled === "boolean") {
        updatePayload.start_reminders_enabled = patch.startRemindersEnabled;
      }
      if (typeof patch.routineStartAlertsEnabled === "boolean") {
        updatePayload.routine_start_alerts_enabled = patch.routineStartAlertsEnabled;
      }
      if (typeof patch.showCurrentStepEnabled === "boolean") {
        updatePayload.show_current_step_enabled = patch.showCurrentStepEnabled;
      }
      if (typeof patch.stepOvertimeEnabled === "boolean") {
        updatePayload.step_overtime_enabled = patch.stepOvertimeEnabled;
      }
      const { error } = await client
        .from("push_subscriptions")
        .update(updatePayload)
        .eq("device_id", deviceId);
      if (error) {
        throw new Error(error.message);
      }
    },

    async deletePushSubscription(deviceId: string): Promise<void> {
      if (!client) return;
      const { error } = await client
        .from("push_subscriptions")
        .delete()
        .eq("device_id", deviceId);
      if (error) {
        throw new Error(error.message);
      }
    },

    async sendTestReminder(deviceId: string): Promise<TestReminderResult> {
      if (!client) {
        return { sent: false, error: "Family Sync is not configured on this build." };
      }
      const { data, error } = await client.functions.invoke("send-test-reminder", {
        body: { deviceId }
      });
      if (error) {
        return { sent: false, error: error.message || "Could not send test reminder." };
      }
      const payload = (data ?? {}) as { sent?: boolean; pruned?: boolean; error?: string };
      return {
        sent: Boolean(payload.sent),
        pruned: Boolean(payload.pruned),
        error: payload.error
      };
    }
  };
}

export const supabaseAdapter = createSupabaseAdapter();
