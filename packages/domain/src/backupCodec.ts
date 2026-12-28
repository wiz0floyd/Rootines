import {
  DEFAULT_CHILD_ID,
  ScheduleDays,
  SketchStrokeCodec,
  USE_DEFAULT_REMINDER_MINUTES,
  extractCustomIconId,
  formatCustomIconKey,
  isPhotoIconData,
  resolvedRoutineIconKey,
  type ChildProfile,
  type CustomSketchIcon,
  type Routine,
  type RoutineSegment,
  type RoutineThemeKey
} from "./models.js";
import { StarAdjustmentCodec, StarAdjustmentMath } from "./starAdjustment.js";
import { DEFAULT_TREE_INCENTIVE_TARGET_STARS, TreeGroveCodec } from "./treeGrove.js";

export const BACKUP_VERSION = 3;
export const MAX_BACKUP_BYTES = 5 * 1024 * 1024;

const ALLOWED_THEMES: ReadonlySet<string> = new Set([
  "sunrise",
  "twilight",
  "meadow",
  "ocean",
  "berry",
  "sunshine"
]);

const UUID_REGEX =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const SAFE_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;
const SAFE_CHILD_ID_REGEX = /^[a-zA-Z0-9_-]{1,64}$/;
const MAX_ICON_KEY_LENGTH = 80;
const MAX_PROGRESS_REVISION = 100_000_000;

export interface RoutineBackupBundle {
  routines: Routine[];
  customIcons: CustomSketchIcon[];
  children: ChildProfile[];
}

export interface BackupImportIdRemap {
  children: Record<string, string>;
  routines: Record<string, string>;
  icons: Record<string, string>;
}

export interface BackupImportResult {
  bundle: RoutineBackupBundle;
  idRemap: BackupImportIdRemap;
}

export interface DecodeBackupOptions {
  householdId: string;
  userId: string;
  remapLegacyIds?: boolean;
  preserveExistingIds?: {
    children?: ReadonlySet<string>;
    routines?: ReadonlySet<string>;
    icons?: ReadonlySet<string>;
  };
}

export interface BackupChildMergePlan {
  mergedChildren: ChildProfile[];
  childrenToCreate: ChildProfile[];
  childrenToUpdate: ChildProfile[];
  childIdsToDelete: string[];
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isValidUuid(value: string): boolean {
  return UUID_REGEX.test(value);
}

const ROOTINES_UUID_NAMESPACE = [
  0x6b, 0xa7, 0xb8, 0x10, 0x9d, 0xad, 0x11, 0xd1, 0x80, 0xb4, 0x00, 0xc0, 0x4f, 0xd4, 0x30, 0xc8
] as const;

function sha1Bytes(input: Uint8Array): Uint8Array {
  const bitLen = input.length * 8;
  const paddedLen = Math.ceil((input.length + 9) / 64) * 64;
  const msg = new Uint8Array(paddedLen);
  msg.set(input);
  msg[input.length] = 0x80;
  const view = new DataView(msg.buffer);
  const highBits = Math.floor(bitLen / 0x100000000);
  const lowBits = bitLen >>> 0;
  view.setUint32(paddedLen - 8, highBits, false);
  view.setUint32(paddedLen - 4, lowBits, false);

  let h0 = 0x67452301;
  let h1 = 0xefcdab89;
  let h2 = 0x98badcfe;
  let h3 = 0x10325476;
  let h4 = 0xc3d2e1f0;
  const w = new Uint32Array(80);
  const rotl = (n: number, b: number) => ((n << b) | (n >>> (32 - b))) >>> 0;

  for (let offset = 0; offset < paddedLen; offset += 64) {
    for (let i = 0; i < 16; i++) {
      w[i] = view.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 80; i++) {
      w[i] = rotl(w[i - 3]! ^ w[i - 8]! ^ w[i - 14]! ^ w[i - 16]!, 1);
    }
    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;
    for (let i = 0; i < 80; i++) {
      let f = 0;
      let k = 0;
      if (i < 20) {
        f = (b & c) | (~b & d);
        k = 0x5a827999;
      } else if (i < 40) {
        f = b ^ c ^ d;
        k = 0x6ed9eba1;
      } else if (i < 60) {
        f = (b & c) | (b & d) | (c & d);
        k = 0x8f1bbcdc;
      } else {
        f = b ^ c ^ d;
        k = 0xca62c1d6;
      }
      const temp = (rotl(a, 5) + f + e + k + w[i]!) >>> 0;
      e = d;
      d = c;
      c = rotl(b, 30);
      b = a;
      a = temp;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
  }

  const out = new Uint8Array(20);
  const outView = new DataView(out.buffer);
  outView.setUint32(0, h0, false);
  outView.setUint32(4, h1, false);
  outView.setUint32(8, h2, false);
  outView.setUint32(12, h3, false);
  outView.setUint32(16, h4, false);
  return out;
}

function generateDeterministicUuidV5(name: string): string {
  const nameBytes = new TextEncoder().encode(name);
  const combined = new Uint8Array(ROOTINES_UUID_NAMESPACE.length + nameBytes.length);
  combined.set(ROOTINES_UUID_NAMESPACE, 0);
  combined.set(nameBytes, ROOTINES_UUID_NAMESPACE.length);
  const hash = sha1Bytes(combined).slice(0, 16);
  hash[6] = ((hash[6] ?? 0) & 0x0f) | 0x50; // RFC 4122 version 5
  hash[8] = ((hash[8] ?? 0) & 0x3f) | 0x80; // RFC 4122 variant 10xx
  const hex = Array.from(hash, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function generateUuidV4(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return cryptoObj.randomUUID();
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(16);
    cryptoObj.getRandomValues(bytes);
    bytes[6] = ((bytes[6] ?? 0) & 0x0f) | 0x40;
    bytes[8] = ((bytes[8] ?? 0) & 0x3f) | 0x80;
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  }
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = Math.floor(Math.random() * 16);
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function optString(obj: Record<string, unknown>, key: string, fallback = ""): string {
  const value = obj[key];
  if (typeof value === "string") return value;
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  return fallback;
}

function optInt(obj: Record<string, unknown>, key: string, fallback: number): number {
  const value = obj[key];
  if (typeof value === "number" && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === "string" && value.trim().length > 0) {
    const parsed = Number(value);
    if (Number.isFinite(parsed)) return Math.trunc(parsed);
  }
  return fallback;
}

function optBool(obj: Record<string, unknown>, key: string, fallback: boolean): boolean {
  const value = obj[key];
  if (typeof value === "boolean") return value;
  if (value === "true") return true;
  if (value === "false") return false;
  return fallback;
}

function sanitizeTheme(raw: string): RoutineThemeKey {
  return (ALLOWED_THEMES.has(raw) ? raw : "meadow") as RoutineThemeKey;
}

function assertSizeAndNonEmpty(jsonString: string, emptyMessage: string): string {
  const byteLength = new TextEncoder().encode(jsonString).byteLength;
  if (byteLength > MAX_BACKUP_BYTES) {
    throw new Error("Backup file exceeds the 5 MB maximum size limit.");
  }
  const trimmed = jsonString.trim();
  if (trimmed.length === 0) {
    throw new Error(emptyMessage);
  }
  return trimmed;
}

function parseJsonOrThrow(raw: string): unknown {
  try {
    return JSON.parse(raw);
  } catch {
    throw new Error("Backup file is not valid JSON.");
  }
}

function resolveEntityId(
  rawId: string,
  remapLegacyIds: boolean,
  idMap: Map<string, string>,
  remapRecord: Record<string, string>,
  fallbackPrefix: string,
  preserveIds?: ReadonlySet<string>
): string {
  const clean = rawId.trim();
  if (clean.length > 0 && idMap.has(clean)) {
    return idMap.get(clean)!;
  }

  if (clean.length > 0 && preserveIds?.has(clean)) {
    idMap.set(clean, clean);
    return clean;
  }

  if (remapLegacyIds) {
    if (clean.length > 0 && isValidUuid(clean)) {
      idMap.set(clean, clean);
      return clean;
    }
    const nextId =
      clean.length > 0
        ? generateDeterministicUuidV5(`${fallbackPrefix}:${clean}`)
        : generateUuidV4();
    if (clean.length > 0) {
      idMap.set(clean, nextId);
      remapRecord[clean] = nextId;
    }
    return nextId;
  }

  if (clean.length > 0 && SAFE_ID_REGEX.test(clean)) {
    idMap.set(clean, clean);
    return clean;
  }
  const generated = `${fallbackPrefix}_${generateUuidV4().replace(/-/g, "").slice(0, 12)}`;
  if (clean.length > 0) {
    idMap.set(clean, generated);
    remapRecord[clean] = generated;
  }
  return generated;
}

function resolveIconKeyReference(
  rawIconKey: string,
  fallback: string,
  remapLegacyIds: boolean,
  iconIdMap: Map<string, string>,
  iconRemapRecord: Record<string, string>,
  preserveIconIds?: ReadonlySet<string>
): string {
  const trimmed = rawIconKey.trim();
  if (trimmed.length === 0) return fallback;
  const customId = extractCustomIconId(trimmed);
  if (customId === null) {
    return trimmed.slice(0, MAX_ICON_KEY_LENGTH);
  }
  const mappedId = resolveEntityId(
    customId,
    remapLegacyIds,
    iconIdMap,
    iconRemapRecord,
    "drw",
    preserveIconIds
  );
  return formatCustomIconKey(mappedId).slice(0, MAX_ICON_KEY_LENGTH);
}

function encodeChild(child: ChildProfile): Record<string, unknown> {
  const id =
    child.id.trim().length > 0
      ? child.id.trim()
      : `child_${generateUuidV4().replace(/-/g, "").slice(0, 10)}`;
  const safeOnTime = Math.max(0, Math.trunc(child.onTimeCompletions));
  const safeTotal = Math.max(safeOnTime, Math.trunc(child.totalCompletions));
  const out: Record<string, unknown> = {
    id,
    name: child.name.trim().slice(0, 30) || "Kiddo",
    avatarIconKey: (child.avatarIconKey.trim() || "star").slice(0, MAX_ICON_KEY_LENGTH),
    colorKey: (child.colorKey.trim() || "mint").slice(0, 30),
    sortOrder: clampInt(child.sortOrder, 0, 20),
    onTimeCompletions: safeOnTime,
    totalCompletions: safeTotal
  };
  if (child.progressRevision > 0) {
    out.progressRevision = clampInt(child.progressRevision, 0, MAX_PROGRESS_REVISION);
  }
  const sanitizedHistory = StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory);
  if (sanitizedHistory.length > 0) {
    out.starAdjustmentHistory = sanitizedHistory;
  }
  const incentiveTitle = TreeGroveCodec.sanitizeIncentiveTitle(child.treeIncentiveTitle);
  if (incentiveTitle.length > 0) {
    out.treeIncentiveTitle = incentiveTitle;
  }
  const incentiveTarget = TreeGroveCodec.clampTargetStars(child.treeIncentiveTargetStars);
  if (incentiveTarget !== DEFAULT_TREE_INCENTIVE_TARGET_STARS || incentiveTitle.length > 0) {
    out.treeIncentiveTargetStars = incentiveTarget;
  }
  const sanitizedGrove = TreeGroveCodec.sanitizeHistoryList(child.treeGroveHistory);
  if (sanitizedGrove.length > 0) {
    out.treeGroveHistory = sanitizedGrove;
  }
  return out;
}

function encodeSegment(segment: RoutineSegment): Record<string, unknown> {
  const safeUnitCount = segment.flexible ? clampInt(segment.flexUnitCount, 1, 12) : 1;
  const safeUnitSeconds = safeUnitCount > 1 ? clampInt(segment.flexUnitSeconds, 30, 3600) : 0;
  const safeDuration =
    safeUnitCount > 1 && safeUnitSeconds >= 30
      ? clampInt(safeUnitCount * safeUnitSeconds, 30, 7200)
      : clampInt(segment.durationSeconds, 30, 7200);
  return {
    segmentId:
      segment.segmentId.trim() || `seg_${generateUuidV4().replace(/-/g, "").slice(0, 12)}`,
    title: segment.title.trim().slice(0, 40) || "Step",
    iconKey: (segment.iconKey.trim() || "star").slice(0, MAX_ICON_KEY_LENGTH),
    durationSeconds: safeDuration,
    colorKey: (segment.colorKey.trim() || "mint").slice(0, 30),
    flexible: Boolean(segment.flexible),
    soundCue: (segment.soundCue.trim() || "chime").slice(0, 30),
    flexUnitCount: safeUnitCount,
    flexUnitSeconds: safeUnitSeconds
  };
}

function encodeRoutine(routine: Routine): Record<string, unknown> {
  const normalizedDays = ScheduleDays.normalize(routine.targetDays);
  const safeOnTime = Math.max(0, Math.trunc(routine.onTimeCompletions));
  const safeTotal = Math.max(safeOnTime, Math.trunc(routine.totalCompletions));
  const out: Record<string, unknown> = {
    id: routine.id,
    title: routine.title.trim().slice(0, 60),
    iconKey: resolvedRoutineIconKey(routine).slice(0, MAX_ICON_KEY_LENGTH),
    themeKey: sanitizeTheme(routine.themeKey),
    targetTimeEnabled: Boolean(routine.targetTimeEnabled),
    targetHour: clampInt(routine.targetHour, 0, 23),
    targetMinute: clampInt(routine.targetMinute, 0, 59),
    startReminderEnabled: Boolean(routine.startReminderEnabled),
    startReminderMinutesBefore: clampInt(
      routine.startReminderMinutesBefore,
      USE_DEFAULT_REMINDER_MINUTES,
      120
    ),
    sortOrder: clampInt(routine.sortOrder, 0, 1000),
    oneTime: Boolean(routine.oneTime),
    assignedChildIds: routine.assignedChildIds.slice(0, 20),
    onTimeCompletions: safeOnTime,
    totalCompletions: safeTotal,
    lastCompletedOnTime: Boolean(routine.lastCompletedOnTime),
    segments: routine.segments.slice(0, 25).map(encodeSegment)
  };
  if (normalizedDays.length > 0) {
    out.targetDays = normalizedDays;
  }
  const onTimeEntries = Object.entries(routine.childOnTimeCounts);
  if (onTimeEntries.length > 0) {
    out.childOnTimeCounts = Object.fromEntries(
      onTimeEntries.map(([k, v]) => [k, Math.max(0, Math.trunc(v))])
    );
  }
  const totalEntries = Object.entries(routine.childTotalCounts);
  if (totalEntries.length > 0) {
    out.childTotalCounts = Object.fromEntries(
      totalEntries.map(([k, v]) => [k, Math.max(0, Math.trunc(v))])
    );
  }
  return out;
}

function encodeCustomIcon(icon: CustomSketchIcon): Record<string, unknown> {
  const out: Record<string, unknown> = {
    id: icon.id.trim() || `drw_${generateUuidV4().replace(/-/g, "").slice(0, 10)}`,
    label: icon.label.trim().slice(0, 30) || "My Drawing",
    strokesData: (icon.strokesData ?? "").slice(0, SketchStrokeCodec.MAX_ENCODED_LENGTH)
  };
  if (typeof icon.storagePath === "string" && icon.storagePath.trim().length > 0) {
    out.storagePath = icon.storagePath.trim().slice(0, 512);
  }
  return out;
}

function decodeCustomIconObject(
  obj: Record<string, unknown>,
  options: DecodeBackupOptions,
  remapLegacyIds: boolean,
  iconIdMap: Map<string, string>,
  iconRemapRecord: Record<string, string>
): CustomSketchIcon | null {
  const strokesData = optString(obj, "strokesData", "")
    .trim()
    .slice(0, SketchStrokeCodec.MAX_ENCODED_LENGTH);
  const storagePath = optString(obj, "storagePath", "").trim().slice(0, 512);
  if (strokesData.length === 0 && storagePath.length === 0) return null;

  const rawId = optString(obj, "id", "").trim();
  const id = resolveEntityId(
    rawId,
    remapLegacyIds,
    iconIdMap,
    iconRemapRecord,
    "drw",
    options.preserveExistingIds?.icons
  );
  const label = optString(obj, "label", "My Drawing").trim().slice(0, 30) || "My Drawing";
  const decoded: CustomSketchIcon = {
    id,
    householdId: options.householdId,
    createdByUserId: options.userId,
    label,
    iconType: isPhotoIconData(strokesData) || storagePath.length > 0 ? "photo" : "vector",
    ...(strokesData.length > 0 ? { strokesData } : {}),
    ...(storagePath.length > 0 ? { storagePath } : {})
  };
  return decoded;
}

export const RoutineBackupCodec = {
  encode(
    routines: readonly Routine[],
    customIcons: readonly CustomSketchIcon[] = [],
    children: readonly ChildProfile[] = []
  ): string {
    const root: Record<string, unknown> = {
      app: "Rootines",
      version: BACKUP_VERSION,
      exportedAtMillis: Date.now()
    };
    if (children.length > 0) {
      root.children = children.map(encodeChild);
    }
    root.routines = routines.map(encodeRoutine);
    if (customIcons.length > 0) {
      root.customIcons = customIcons.map(encodeCustomIcon);
    }
    return JSON.stringify(root, null, 2);
  },

  encodeCustomIconsOnly(customIcons: readonly CustomSketchIcon[]): string {
    return JSON.stringify(
      {
        app: "Rootines",
        type: "custom_icons",
        version: BACKUP_VERSION,
        exportedAtMillis: Date.now(),
        customIcons: customIcons.map(encodeCustomIcon)
      },
      null,
      2
    );
  },

  decodeCustomIconsOnly(jsonString: string, options: DecodeBackupOptions): CustomSketchIcon[] {
    const trimmed = assertSizeAndNonEmpty(jsonString, "Icon file is empty.");
    const parsed = parseJsonOrThrow(trimmed);
    const remapLegacyIds = options.remapLegacyIds ?? true;
    const iconIdMap = new Map<string, string>();
    const iconRemapRecord: Record<string, string> = {};
    const decodedIcons: CustomSketchIcon[] = [];

    const pushIcon = (candidate: unknown) => {
      if (!isPlainObject(candidate)) return;
      const icon = decodeCustomIconObject(
        candidate,
        options,
        remapLegacyIds,
        iconIdMap,
        iconRemapRecord
      );
      if (icon) decodedIcons.push(icon);
    };

    if (Array.isArray(parsed)) {
      for (const item of parsed.slice(0, 100)) {
        pushIcon(item);
      }
    } else if (isPlainObject(parsed)) {
      if (Array.isArray(parsed.customIcons)) {
        for (const item of parsed.customIcons.slice(0, 100)) {
          pushIcon(item);
        }
      } else if ("strokesData" in parsed) {
        pushIcon(parsed);
      }
    }

    if (decodedIcons.length === 0) {
      throw new Error("No valid custom icons were found in that file.");
    }
    return decodedIcons;
  },

  decodeBundle(jsonString: string, options: DecodeBackupOptions): BackupImportResult {
    const trimmed = assertSizeAndNonEmpty(jsonString, "Backup file is empty.");
    const parsed = parseJsonOrThrow(trimmed);
    if (!isPlainObject(parsed) || !Array.isArray(parsed.routines)) {
      throw new Error("Backup file is missing routines list.");
    }

    const remapLegacyIds = options.remapLegacyIds ?? true;
    const childIdMap = new Map<string, string>();
    const routineIdMap = new Map<string, string>();
    const iconIdMap = new Map<string, string>();
    const idRemap: BackupImportIdRemap = {
      children: {},
      routines: {},
      icons: {}
    };

    // 1. Decode custom icons first so icon ID mappings are registered upfront
    const decodedIcons: CustomSketchIcon[] = [];
    if (Array.isArray(parsed.customIcons)) {
      for (const item of parsed.customIcons.slice(0, 100)) {
        if (!isPlainObject(item)) continue;
        const icon = decodeCustomIconObject(
          item,
          options,
          remapLegacyIds,
          iconIdMap,
          idRemap.icons
        );
        if (icon) decodedIcons.push(icon);
      }
    }

    // 2. Decode children and rewrite avatarIconKey references
    const decodedChildren: ChildProfile[] = [];
    if (Array.isArray(parsed.children)) {
      const slice = parsed.children.slice(0, 20);
      for (let i = 0; i < slice.length; i++) {
        const obj = slice[i];
        if (!isPlainObject(obj)) continue;
        const name = optString(obj, "name", "").trim().slice(0, 30);
        if (name.length === 0) continue;

        const rawId = optString(obj, "id", "").trim();
        const id = resolveEntityId(
          rawId,
          remapLegacyIds,
          childIdMap,
          idRemap.children,
          "child",
          options.preserveExistingIds?.children
        );
        const onTime = clampInt(
          optInt(obj, "onTimeCompletions", 0),
          0,
          StarAdjustmentMath.MAX_STARS
        );
        const total = clampInt(
          optInt(obj, "totalCompletions", onTime),
          onTime,
          StarAdjustmentMath.MAX_STARS
        );
        const progressRevision = clampInt(
          optInt(obj, "progressRevision", 0),
          0,
          MAX_PROGRESS_REVISION
        );
        const rawHistory = Array.isArray(obj.starAdjustmentHistory)
          ? obj.starAdjustmentHistory
              .slice(0, StarAdjustmentCodec.MAX_HISTORY_ENTRIES)
              .map((entry) => (typeof entry === "string" ? entry.trim() : ""))
              .filter((entry) => entry.length > 0)
          : [];
        const rawGrove = Array.isArray(obj.treeGroveHistory)
          ? obj.treeGroveHistory
              .slice(0, TreeGroveCodec.MAX_GROVE_ENTRIES)
              .map((entry) => (typeof entry === "string" ? entry.trim() : ""))
              .filter((entry) => entry.length > 0)
          : [];
        const treeIncentiveTitle = TreeGroveCodec.sanitizeIncentiveTitle(
          optString(obj, "treeIncentiveTitle", "")
        );
        const treeIncentiveTargetStars = TreeGroveCodec.clampTargetStars(
          optInt(obj, "treeIncentiveTargetStars", DEFAULT_TREE_INCENTIVE_TARGET_STARS)
        );
        const avatarIconKey = resolveIconKeyReference(
          optString(obj, "avatarIconKey", "star"),
          "star",
          remapLegacyIds,
          iconIdMap,
          idRemap.icons,
          options.preserveExistingIds?.icons
        );

        decodedChildren.push({
          id,
          householdId: options.householdId,
          name,
          avatarIconKey,
          colorKey: optString(obj, "colorKey", "mint").trim().slice(0, 30) || "mint",
          sortOrder: clampInt(optInt(obj, "sortOrder", i), 0, 20),
          onTimeCompletions: onTime,
          totalCompletions: total,
          progressRevision,
          starAdjustmentHistory: StarAdjustmentCodec.sanitizeHistoryList(rawHistory),
          treeIncentiveTitle,
          treeIncentiveTargetStars,
          treeGroveHistory: TreeGroveCodec.sanitizeHistoryList(rawGrove)
        });
      }
    }

    if (decodedChildren.length === 0) {
      childIdMap.set(DEFAULT_CHILD_ID, DEFAULT_CHILD_ID);
    }

    // 3. Decode routines and rewrite all child and icon cross-references
    const decodedRoutines: Routine[] = [];
    for (let i = 0; i < parsed.routines.length; i++) {
      const obj = parsed.routines[i];
      if (!isPlainObject(obj)) continue;

      const title = optString(obj, "title", "").trim().slice(0, 60);
      const rawSegments = Array.isArray(obj.segments) ? obj.segments.slice(0, 25) : [];
      const segments: RoutineSegment[] = [];
      for (let j = 0; j < rawSegments.length; j++) {
        const sObj = rawSegments[j];
        if (!isPlainObject(sObj)) continue;
        const segTitle = optString(sObj, "title", "").trim().slice(0, 40) || `Step ${j + 1}`;
        const segId =
          optString(sObj, "segmentId", "").trim().slice(0, 64) ||
          `seg_${generateUuidV4().replace(/-/g, "").slice(0, 12)}`;
        const flexible = optBool(sObj, "flexible", false);
        const flexUnitCount = flexible ? clampInt(optInt(sObj, "flexUnitCount", 1), 1, 12) : 1;
        const flexUnitSeconds =
          flexUnitCount > 1 ? clampInt(optInt(sObj, "flexUnitSeconds", 300), 30, 3600) : 0;
        const rawDur = clampInt(optInt(sObj, "durationSeconds", 180), 30, 7200);
        const durationSeconds =
          flexUnitCount > 1 && flexUnitSeconds >= 30
            ? clampInt(flexUnitCount * flexUnitSeconds, 30, 7200)
            : rawDur;
        const segIconKey = resolveIconKeyReference(
          optString(sObj, "iconKey", "star"),
          "star",
          remapLegacyIds,
          iconIdMap,
          idRemap.icons,
          options.preserveExistingIds?.icons
        );

        segments.push({
          segmentId: segId,
          title: segTitle,
          iconKey: segIconKey,
          durationSeconds,
          colorKey: optString(sObj, "colorKey", "mint").trim().slice(0, 30) || "mint",
          flexible,
          soundCue: optString(sObj, "soundCue", "chime").trim().slice(0, 30) || "chime",
          flexUnitCount,
          flexUnitSeconds
        });
      }

      if (title.length === 0 || segments.length === 0) continue;

      const rawId = optString(obj, "id", "").trim();
      const id = resolveEntityId(
        rawId,
        remapLegacyIds,
        routineIdMap,
        idRemap.routines,
        "routine",
        options.preserveExistingIds?.routines
      );

      const rawTargetDays = Array.isArray(obj.targetDays)
        ? obj.targetDays
            .slice(0, 7)
            .map((d) => (typeof d === "number" ? Math.trunc(d) : Number(d)))
            .filter((d) => Number.isInteger(d) && d >= ScheduleDays.MONDAY && d <= ScheduleDays.SUNDAY)
        : [];
      const targetDays = ScheduleDays.normalize(rawTargetDays);

      const assignedChildIds: string[] = [];
      const seenAssigned = new Set<string>();
      if (Array.isArray(obj.assignedChildIds)) {
        for (const item of obj.assignedChildIds.slice(0, 20)) {
          const cid = typeof item === "string" ? item.trim() : "";
          if (!SAFE_ID_REGEX.test(cid)) continue;
          const mappedCid = resolveEntityId(
            cid,
            remapLegacyIds,
            childIdMap,
            idRemap.children,
            "child",
            options.preserveExistingIds?.children
          );
          if (!seenAssigned.has(mappedCid)) {
            seenAssigned.add(mappedCid);
            assignedChildIds.push(mappedCid);
          }
        }
      }

      const childOnTimeCounts: Record<string, number> = {};
      if (isPlainObject(obj.childOnTimeCounts)) {
        for (const [rawKey, rawVal] of Object.entries(obj.childOnTimeCounts)) {
          const cleanKey = rawKey.trim();
          if (!SAFE_ID_REGEX.test(cleanKey)) continue;
          const mappedKey = resolveEntityId(
            cleanKey,
            remapLegacyIds,
            childIdMap,
            idRemap.children,
            "child",
            options.preserveExistingIds?.children
          );
          const count = clampInt(
            typeof rawVal === "number" ? rawVal : Number(rawVal),
            0,
            StarAdjustmentMath.MAX_STARS
          );
          childOnTimeCounts[mappedKey] = Math.max(childOnTimeCounts[mappedKey] ?? 0, count);
        }
      }

      const childTotalCounts: Record<string, number> = {};
      if (isPlainObject(obj.childTotalCounts)) {
        for (const [rawKey, rawVal] of Object.entries(obj.childTotalCounts)) {
          const cleanKey = rawKey.trim();
          if (!SAFE_ID_REGEX.test(cleanKey)) continue;
          const mappedKey = resolveEntityId(
            cleanKey,
            remapLegacyIds,
            childIdMap,
            idRemap.children,
            "child",
            options.preserveExistingIds?.children
          );
          const minForChild = childOnTimeCounts[mappedKey] ?? 0;
          const count = clampInt(
            typeof rawVal === "number" ? rawVal : Number(rawVal),
            minForChild,
            StarAdjustmentMath.MAX_STARS
          );
          childTotalCounts[mappedKey] = Math.max(childTotalCounts[mappedKey] ?? 0, count);
        }
      }

      const onTime = clampInt(
        optInt(obj, "onTimeCompletions", 0),
        0,
        StarAdjustmentMath.MAX_STARS
      );
      const total = clampInt(
        optInt(obj, "totalCompletions", onTime),
        onTime,
        StarAdjustmentMath.MAX_STARS
      );

      const iconKey = resolveIconKeyReference(
        optString(obj, "iconKey", ""),
        "",
        remapLegacyIds,
        iconIdMap,
        idRemap.icons,
        options.preserveExistingIds?.icons
      );

      decodedRoutines.push({
        id,
        householdId: options.householdId,
        createdByUserId: options.userId,
        title,
        iconKey,
        themeKey: sanitizeTheme(optString(obj, "themeKey", "meadow")),
        targetTimeEnabled: optBool(obj, "targetTimeEnabled", false),
        targetHour: clampInt(optInt(obj, "targetHour", 8), 0, 23),
        targetMinute: clampInt(optInt(obj, "targetMinute", 0), 0, 59),
        targetDays,
        startReminderEnabled: optBool(obj, "startReminderEnabled", false),
        startReminderMinutesBefore: clampInt(
          optInt(obj, "startReminderMinutesBefore", USE_DEFAULT_REMINDER_MINUTES),
          USE_DEFAULT_REMINDER_MINUTES,
          120
        ),
        sortOrder: clampInt(optInt(obj, "sortOrder", i), 0, 1000),
        oneTime: optBool(obj, "oneTime", false),
        assignedChildIds,
        onTimeCompletions: onTime,
        totalCompletions: total,
        lastCompletedOnTime: optBool(obj, "lastCompletedOnTime", false),
        childOnTimeCounts,
        childTotalCounts,
        segments
      });
    }

    if (
      decodedRoutines.length === 0 &&
      decodedIcons.length === 0 &&
      decodedChildren.length === 0
    ) {
      throw new Error("No valid routines were found in the backup file.");
    }

    return {
      bundle: {
        routines: decodedRoutines,
        customIcons: decodedIcons,
        children: decodedChildren
      },
      idRemap
    };
  }
} as const;

export const BackupMergePlanner = {
  isUntouchedDefaultChild(child: ChildProfile): boolean {
    return (
      child.id === DEFAULT_CHILD_ID &&
      child.name.trim().toLowerCase() === "kiddo" &&
      child.onTimeCompletions === 0 &&
      child.totalCompletions === 0
    );
  },

  mergeProgressMonotonically(
    existing: ChildProfile,
    restoredOnTime: number,
    restoredTotal: number,
    baselineOnTime: number = existing.onTimeCompletions,
    baselineTotal: number = existing.totalCompletions
  ): ChildProfile {
    const baseOn = clampInt(baselineOnTime, 0, StarAdjustmentMath.MAX_STARS);
    const baseTot = clampInt(baselineTotal, baseOn, StarAdjustmentMath.MAX_STARS);
    const targetOn = Math.max(baseOn, clampInt(restoredOnTime, 0, StarAdjustmentMath.MAX_STARS));
    const onDelta = Math.max(0, targetOn - baseOn);
    const targetTot = clampInt(
      Math.max(baseTot + onDelta, clampInt(restoredTotal, targetOn, StarAdjustmentMath.MAX_STARS)),
      targetOn,
      StarAdjustmentMath.MAX_STARS
    );
    return {
      ...existing,
      onTimeCompletions: targetOn,
      totalCompletions: targetTot
    };
  },

  recoverZeroStarChildrenFromRoutines(
    importedChildren: readonly ChildProfile[],
    routines: readonly Routine[],
    routineSumOnTime?: number,
    routineSumTotal?: number
  ): ChildProfile[] {
    if (importedChildren.length === 0) return [];
    const computedOn =
      routineSumOnTime ??
      clampInt(
        routines.reduce((sum, r) => sum + Math.max(0, r.onTimeCompletions), 0),
        0,
        StarAdjustmentMath.MAX_STARS
      );
    const computedTot =
      routineSumTotal ??
      clampInt(
        routines.reduce((sum, r) => sum + Math.max(0, r.totalCompletions), 0),
        computedOn,
        StarAdjustmentMath.MAX_STARS
      );

    const allZero = importedChildren.every(
      (c) => c.onTimeCompletions === 0 && c.totalCompletions === 0
    );
    const hasExplicitRevision = importedChildren.some((c) => c.progressRevision > 0);
    if (!allZero || computedTot <= 0 || hasExplicitRevision) return [...importedChildren];

    const hasPerChildCounts = routines.some(
      (r) =>
        Object.values(r.childOnTimeCounts).some((c) => c > 0) ||
        Object.values(r.childTotalCounts).some((c) => c > 0)
    );
    if (hasPerChildCounts) {
      return importedChildren.map((child) => {
        const cOn = clampInt(
          routines.reduce((sum, r) => sum + Math.max(0, r.childOnTimeCounts[child.id] ?? 0), 0),
          0,
          StarAdjustmentMath.MAX_STARS
        );
        const cTot = clampInt(
          routines.reduce((sum, r) => sum + Math.max(0, r.childTotalCounts[child.id] ?? 0), 0),
          cOn,
          StarAdjustmentMath.MAX_STARS
        );
        return { ...child, onTimeCompletions: cOn, totalCompletions: cTot };
      });
    }

    const defaultIdx = importedChildren.findIndex((c) => c.id === DEFAULT_CHILD_ID);
    const primaryIdx = defaultIdx >= 0 ? defaultIdx : 0;
    return importedChildren.map((child, idx) =>
      idx === primaryIdx
        ? { ...child, onTimeCompletions: computedOn, totalCompletions: computedTot }
        : child
    );
  },

  planChildMerge(
    existingChildren: readonly ChildProfile[],
    bundle: RoutineBackupBundle
  ): BackupChildMergePlan {
    const routineSumOnTime = clampInt(
      bundle.routines.reduce((sum, r) => sum + Math.max(0, r.onTimeCompletions), 0),
      0,
      StarAdjustmentMath.MAX_STARS
    );
    const routineSumTotal = clampInt(
      bundle.routines.reduce((sum, r) => sum + Math.max(0, r.totalCompletions), 0),
      routineSumOnTime,
      StarAdjustmentMath.MAX_STARS
    );
    const fallbackHouseholdId =
      existingChildren[0]?.householdId ??
      bundle.children[0]?.householdId ??
      bundle.routines[0]?.householdId ??
      "";

    const seenImportedIds = new Set<string>();
    const normalizedPreRecovery: ChildProfile[] = [];
    for (const child of bundle.children) {
      const trimmedId = child.id.trim();
      const safeId = SAFE_CHILD_ID_REGEX.test(trimmedId)
        ? trimmedId
        : `child_${generateUuidV4().replace(/-/g, "").slice(0, 12)}`;
      if (seenImportedIds.has(safeId)) continue;
      seenImportedIds.add(safeId);
      const safeOnTime = clampInt(child.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
      const safeTotal = clampInt(
        child.totalCompletions,
        safeOnTime,
        StarAdjustmentMath.MAX_STARS
      );
      normalizedPreRecovery.push({
        ...child,
        id: safeId,
        householdId: child.householdId || fallbackHouseholdId,
        name: child.name.trim().slice(0, 30) || "Kiddo",
        avatarIconKey: (child.avatarIconKey.trim() || "star").slice(0, MAX_ICON_KEY_LENGTH),
        colorKey: (child.colorKey.trim() || "mint").slice(0, 30),
        sortOrder: clampInt(child.sortOrder, 0, 20),
        onTimeCompletions: safeOnTime,
        totalCompletions: safeTotal,
        progressRevision: clampInt(child.progressRevision, 0, MAX_PROGRESS_REVISION),
        starAdjustmentHistory: StarAdjustmentCodec.sanitizeHistoryList(child.starAdjustmentHistory)
      });
    }

    const normalizedImportedChildren = BackupMergePlanner.recoverZeroStarChildrenFromRoutines(
      normalizedPreRecovery,
      bundle.routines,
      routineSumOnTime,
      routineSumTotal
    );

    // Case 1: Legacy v1/v2 backup (no children array) — roll up routine totals onto primary child
    if (normalizedImportedChildren.length === 0) {
      if (existingChildren.length === 0) {
        const created: ChildProfile = {
          id: DEFAULT_CHILD_ID,
          householdId: fallbackHouseholdId,
          name: "Kiddo",
          avatarIconKey: "star",
          colorKey: "mint",
          sortOrder: 0,
          onTimeCompletions: routineSumOnTime,
          totalCompletions: routineSumTotal,
          progressRevision: 0,
          starAdjustmentHistory: []
        };
        return {
          mergedChildren: [created],
          childrenToCreate: [created],
          childrenToUpdate: [],
          childIdsToDelete: []
        };
      }

      const sortedExisting = [...existingChildren].sort((a, b) => a.sortOrder - b.sortOrder);
      const target =
        sortedExisting.find((c) => c.id === DEFAULT_CHILD_ID) ?? sortedExisting[0]!;
      const mergedTarget = BackupMergePlanner.mergeProgressMonotonically(
        target,
        routineSumOnTime,
        routineSumTotal
      );
      const mergedChildren = sortedExisting.map((c) =>
        c.id === target.id ? mergedTarget : c
      );
      const changed =
        mergedTarget.onTimeCompletions !== target.onTimeCompletions ||
        mergedTarget.totalCompletions !== target.totalCompletions;
      return {
        mergedChildren,
        childrenToCreate: [],
        childrenToUpdate: changed ? [mergedTarget] : [],
        childIdsToDelete: []
      };
    }

    // Case 2: v3 backup with children array
    const existingById = new Map(existingChildren.map((c) => [c.id, c]));
    const importedIds = new Set(normalizedImportedChildren.map((c) => c.id));
    const replaceUntouchedDefault =
      existingChildren.length === 1 &&
      BackupMergePlanner.isUntouchedDefaultChild(existingChildren[0]!) &&
      !importedIds.has(DEFAULT_CHILD_ID);

    const childIdsToDelete = replaceUntouchedDefault ? [existingChildren[0]!.id] : [];
    const deletedSet = new Set(childIdsToDelete);

    const toCreate: ChildProfile[] = [];
    const toUpdate: ChildProfile[] = [];
    const resultById = new Map<string, ChildProfile>();

    for (const existing of existingChildren) {
      if (!deletedSet.has(existing.id)) {
        resultById.set(existing.id, existing);
      }
    }

    for (const imported of normalizedImportedChildren) {
      const existing = existingById.get(imported.id);
      if (existing && !deletedSet.has(existing.id)) {
        const mergedMeta: ChildProfile = {
          ...existing,
          name: imported.name,
          avatarIconKey: imported.avatarIconKey,
          colorKey: imported.colorKey,
          sortOrder: imported.sortOrder,
          treeIncentiveTitle: TreeGroveCodec.sanitizeIncentiveTitle(
            imported.treeIncentiveTitle ?? existing.treeIncentiveTitle
          ),
          treeIncentiveTargetStars: TreeGroveCodec.clampTargetStars(
            imported.treeIncentiveTargetStars ?? existing.treeIncentiveTargetStars
          ),
          treeGroveHistory: TreeGroveCodec.mergeHistories(
            imported.treeGroveHistory,
            existing.treeGroveHistory
          )
        };
        let merged: ChildProfile;
        if (imported.progressRevision > existing.progressRevision) {
          merged = {
            ...mergedMeta,
            onTimeCompletions: imported.onTimeCompletions,
            totalCompletions: imported.totalCompletions,
            progressRevision: imported.progressRevision,
            starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
              imported.starAdjustmentHistory,
              existing.starAdjustmentHistory
            )
          };
        } else if (existing.progressRevision > imported.progressRevision) {
          merged = {
            ...mergedMeta,
            onTimeCompletions: existing.onTimeCompletions,
            totalCompletions: existing.totalCompletions,
            progressRevision: existing.progressRevision,
            starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
              existing.starAdjustmentHistory,
              imported.starAdjustmentHistory
            )
          };
        } else {
          const monotonic = BackupMergePlanner.mergeProgressMonotonically(
            mergedMeta,
            imported.onTimeCompletions,
            imported.totalCompletions,
            existing.onTimeCompletions,
            existing.totalCompletions
          );
          merged = {
            ...monotonic,
            progressRevision: existing.progressRevision,
            starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
              existing.starAdjustmentHistory,
              imported.starAdjustmentHistory
            )
          };
        }
        resultById.set(merged.id, merged);
        toUpdate.push(merged);
      } else {
        resultById.set(imported.id, imported);
        toCreate.push(imported);
      }
    }

    const mergedSorted = Array.from(resultById.values())
      .sort((a, b) => a.sortOrder - b.sortOrder)
      .slice(0, 20)
      .map((child, idx) => ({ ...child, sortOrder: idx }));
    const finalOrderById = new Map(mergedSorted.map((c) => [c.id, c.sortOrder]));

    return {
      mergedChildren: mergedSorted,
      childrenToCreate: toCreate
        .filter((c) => finalOrderById.has(c.id))
        .map((c) => ({ ...c, sortOrder: finalOrderById.get(c.id)! })),
      childrenToUpdate: toUpdate
        .filter((c) => finalOrderById.has(c.id))
        .map((c) => ({ ...c, sortOrder: finalOrderById.get(c.id)! })),
      childIdsToDelete
    };
  }
} as const;
