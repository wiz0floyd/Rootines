import type { TreeStageId } from "./treeGrowth.js";

export const DEFAULT_TREE_INCENTIVE_TARGET_STARS = 20;
export const TREE_INCENTIVE_PRESETS = [6, 11, 20] as const;

const VALID_STAGE_IDS: ReadonlySet<string> = new Set<TreeStageId>([
  "tiny_seed",
  "little_sprout",
  "happy_sapling",
  "leafy_tree",
  "blooming_orchard",
  "starlight_tree"
]);

const SAFE_GROVE_ID_REGEX = /^[a-zA-Z0-9_-]{1,40}$/;
const INT_PATTERN = /^-?\d+$/;

export interface TreeGroveEntry {
  id: string;
  completedAtEpochMillis: number;
  starsEarned: number;
  targetStars: number;
  stageId: TreeStageId;
  rewardTitle: string;
}

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function parseStrictInt(raw: string): number | null {
  if (!INT_PATTERN.test(raw)) return null;
  const parsed = Number(raw);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

function generateGroveId(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return `grv_${cryptoObj.randomUUID().replace(/-/g, "").slice(0, 12)}`;
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(6);
    cryptoObj.getRandomValues(bytes);
    return `grv_${Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("")}`;
  }
  return `grv_${Math.random().toString(36).slice(2, 14)}`;
}

function sanitizeStageId(raw?: string | null): TreeStageId {
  if (raw && VALID_STAGE_IDS.has(raw)) {
    return raw as TreeStageId;
  }
  return "starlight_tree";
}

function sanitizeGroveId(raw?: string | null): string {
  const cleaned = (raw ?? "").replace(/\|/g, "").trim().slice(0, 40);
  if (SAFE_GROVE_ID_REGEX.test(cleaned)) {
    return cleaned;
  }
  return generateGroveId();
}

/**
 * Compact pipe-delimited codec for `ChildProfile.treeGroveHistory`.
 * Format: id|completedAtEpochMillis|starsEarned|targetStars|stageId|rewardTitle
 */
export const TreeGroveCodec = {
  MAX_GROVE_ENTRIES: 50,
  MAX_ENTRY_LENGTH: 160,
  MAX_INCENTIVE_TITLE_LENGTH: 60,
  MIN_TARGET_STARS: 1,
  MAX_TARGET_STARS: 999,

  createEntryId(): string {
    return generateGroveId();
  },

  sanitizeIncentiveTitle(raw?: string | null): string {
    if (typeof raw !== "string") return "";
    return raw
      .replace(/\|/g, " ")
      .replace(/\s+/g, " ")
      .trim()
      .slice(0, TreeGroveCodec.MAX_INCENTIVE_TITLE_LENGTH);
  },

  clampTargetStars(raw?: number | null): number {
    if (typeof raw !== "number" || !Number.isFinite(raw)) {
      return DEFAULT_TREE_INCENTIVE_TARGET_STARS;
    }
    return clampInt(raw, TreeGroveCodec.MIN_TARGET_STARS, TreeGroveCodec.MAX_TARGET_STARS);
  },

  encode(entry: TreeGroveEntry): string {
    const safeId = sanitizeGroveId(entry.id);
    const safeTs = Math.max(
      0,
      Number.isFinite(entry.completedAtEpochMillis)
        ? Math.trunc(entry.completedAtEpochMillis)
        : 0
    );
    const safeStars = clampInt(entry.starsEarned, 0, 100_000);
    const safeTarget = TreeGroveCodec.clampTargetStars(entry.targetStars);
    const safeStage = sanitizeStageId(entry.stageId);
    const safeReward =
      TreeGroveCodec.sanitizeIncentiveTitle(entry.rewardTitle) || "Grown Tree Reward";
    return `${safeId}|${safeTs}|${safeStars}|${safeTarget}|${safeStage}|${safeReward}`.slice(
      0,
      TreeGroveCodec.MAX_ENTRY_LENGTH
    );
  },

  decode(raw: string): TreeGroveEntry | null {
    if (typeof raw !== "string" || raw.trim().length === 0) return null;
    const parts = raw.split("|");
    if (parts.length < 6) return null;
    const idRaw = (parts[0] ?? "").trim();
    if (!SAFE_GROVE_ID_REGEX.test(idRaw)) return null;
    const tsRaw = parseStrictInt(parts[1] ?? "");
    const starsRaw = parseStrictInt(parts[2] ?? "");
    const targetRaw = parseStrictInt(parts[3] ?? "");
    if (tsRaw === null || starsRaw === null || targetRaw === null) return null;
    const stageId = sanitizeStageId(parts[4]);
    const rewardTitle =
      TreeGroveCodec.sanitizeIncentiveTitle(parts.slice(5).join(" ")) || "Grown Tree Reward";
    return {
      id: idRaw,
      completedAtEpochMillis: Math.max(0, tsRaw),
      starsEarned: clampInt(starsRaw, 0, 100_000),
      targetStars: TreeGroveCodec.clampTargetStars(targetRaw),
      stageId,
      rewardTitle
    };
  },

  prepend(existing: readonly string[] | undefined, entry: TreeGroveEntry): string[] {
    const encoded = TreeGroveCodec.encode(entry);
    const entryDecoded = TreeGroveCodec.decode(encoded);
    const entryId = entryDecoded?.id ?? entry.id;
    const rest = (existing ?? []).filter((item) => {
      const dec = TreeGroveCodec.decode(item);
      return dec !== null && dec.id !== entryId;
    });
    return [encoded, ...rest].slice(0, TreeGroveCodec.MAX_GROVE_ENTRIES);
  },

  mergeHistories(
    local: readonly string[] | undefined,
    cloud: readonly string[] | undefined
  ): string[] {
    const byId = new Map<string, { raw: string; ts: number }>();
    for (const rawEntry of [...(local ?? []), ...(cloud ?? [])]) {
      const decoded = TreeGroveCodec.decode(rawEntry);
      if (!decoded) continue;
      const encoded = TreeGroveCodec.encode(decoded);
      const existing = byId.get(decoded.id);
      if (!existing || decoded.completedAtEpochMillis > existing.ts) {
        byId.set(decoded.id, { raw: encoded, ts: decoded.completedAtEpochMillis });
      }
    }
    return Array.from(byId.values())
      .sort((a, b) => b.ts - a.ts || (a.raw < b.raw ? -1 : a.raw > b.raw ? 1 : 0))
      .slice(0, TreeGroveCodec.MAX_GROVE_ENTRIES)
      .map((item) => item.raw);
  },

  sanitizeHistoryList(raw: readonly string[] | undefined): string[] {
    if (!Array.isArray(raw)) return [];
    const seenIds = new Set<string>();
    const out: string[] = [];
    for (const entry of raw) {
      if (typeof entry !== "string") continue;
      const decoded = TreeGroveCodec.decode(entry);
      if (!decoded || seenIds.has(decoded.id)) continue;
      seenIds.add(decoded.id);
      out.push(TreeGroveCodec.encode(decoded));
      if (out.length >= TreeGroveCodec.MAX_GROVE_ENTRIES) break;
    }
    return out;
  }
} as const;
