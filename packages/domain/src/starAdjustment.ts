const STAR_REASON_KEYS = [
  "outside_factor",
  "bonus_effort",
  "correction",
  "tree_reset",
  "custom"
] as const;

export type StarAdjustmentReason = (typeof STAR_REASON_KEYS)[number];

const STAR_REASON_SET: ReadonlySet<string> = new Set(STAR_REASON_KEYS);

const STAR_REASON_LABELS: Readonly<Record<StarAdjustmentReason, string>> = {
  outside_factor: "Late start / outside factor",
  bonus_effort: "Bonus effort",
  correction: "Fix mistake",
  tree_reset: "Fresh tree start",
  custom: "Parent adjustment"
};

export const StarAdjustmentReason = {
  OUTSIDE_FACTOR: "outside_factor" as const,
  BONUS_EFFORT: "bonus_effort" as const,
  CORRECTION: "correction" as const,
  TREE_RESET: "tree_reset" as const,
  CUSTOM: "custom" as const,

  LABELS: STAR_REASON_LABELS,

  QUICK_PICK_REASONS: [
    "outside_factor",
    "bonus_effort",
    "correction"
  ] as readonly StarAdjustmentReason[],

  fromKey(key?: string | null): StarAdjustmentReason {
    if (key && STAR_REASON_SET.has(key)) {
      return key as StarAdjustmentReason;
    }
    return "custom";
  },

  label(key?: string | null): string {
    return STAR_REASON_LABELS[StarAdjustmentReason.fromKey(key)];
  }
} as const;

export interface StarAdjustmentEntry {
  timestampEpochMillis: number;
  deltaStars: number;
  resultingStars: number;
  reasonKey: string;
  actorName: string;
}

export interface AdjustedStarCounts {
  onTimeCompletions: number;
  totalCompletions: number;
}

export interface ParentGateChallengeResult {
  questionText: string;
  correctAnswer: number;
  options: number[];
  isCorrect(selected: number): boolean;
}

const MAX_ACTOR_LENGTH = 30;
const INT_PATTERN = /^-?\d+$/;

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : 0;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function parseStrictInt(raw: string): number | null {
  if (!INT_PATTERN.test(raw)) return null;
  const parsed = Number(raw);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

function sanitizeActorName(raw: string): string {
  const cleaned = raw.replace(/\|/g, " ").replace(/\s+/g, " ").trim().slice(0, MAX_ACTOR_LENGTH);
  return cleaned.length > 0 ? cleaned : "Parent";
}

function shuffleWithRng<T>(items: readonly T[], rng: () => number): T[] {
  const out = [...items];
  for (let i = out.length - 1; i > 0; i--) {
    const raw = rng();
    const clamped = Number.isFinite(raw) ? Math.min(Math.max(raw, 0), 0.999999999999) : 0;
    const j = Math.floor(clamped * (i + 1));
    const tmp = out[i]!;
    out[i] = out[j]!;
    out[j] = tmp;
  }
  return out;
}

/**
 * Compact pipe-delimited codec for ChildProfile.starAdjustmentHistory so history entries stay
 * tiny, deterministic, and cloud-friendly (plain string[], max 10 items, zero nested maps).
 *
 * Format: timestampEpochMillis|deltaStars|resultingStars|reasonKey|actorName
 */
export const StarAdjustmentCodec = {
  MAX_HISTORY_ENTRIES: 10,
  MAX_ENTRY_LENGTH: 140,

  encode(entry: StarAdjustmentEntry): string {
    const safeTs = Math.max(0, Number.isFinite(entry.timestampEpochMillis) ? Math.trunc(entry.timestampEpochMillis) : 0);
    const safeDelta = clampInt(entry.deltaStars, -100_000, 100_000);
    const safeResult = clampInt(entry.resultingStars, 0, 100_000);
    const safeReason = StarAdjustmentReason.fromKey(entry.reasonKey);
    const safeActor = sanitizeActorName(entry.actorName);
    return `${safeTs}|${safeDelta}|${safeResult}|${safeReason}|${safeActor}`.slice(
      0,
      StarAdjustmentCodec.MAX_ENTRY_LENGTH
    );
  },

  decode(raw: string): StarAdjustmentEntry | null {
    const parts = raw.split("|");
    if (parts.length < 5) return null;
    const tsRaw = parseStrictInt(parts[0] ?? "");
    const deltaRaw = parseStrictInt(parts[1] ?? "");
    const resultingRaw = parseStrictInt(parts[2] ?? "");
    if (tsRaw === null || deltaRaw === null || resultingRaw === null) return null;
    const reasonKey = StarAdjustmentReason.fromKey(parts[3]);
    const actorName = sanitizeActorName(parts.slice(4).join(" "));
    return {
      timestampEpochMillis: Math.max(0, tsRaw),
      deltaStars: clampInt(deltaRaw, -100_000, 100_000),
      resultingStars: clampInt(resultingRaw, 0, 100_000),
      reasonKey,
      actorName
    };
  },

  prepend(existing: readonly string[], entry: StarAdjustmentEntry): string[] {
    const encoded = StarAdjustmentCodec.encode(entry);
    const filtered = existing.filter((item) => item.trim().length > 0 && item !== encoded);
    return [encoded, ...filtered].slice(0, StarAdjustmentCodec.MAX_HISTORY_ENTRIES);
  },

  mergeHistories(local: readonly string[], cloud: readonly string[]): string[] {
    const seen = new Set<string>();
    const decodedItems: Array<{ raw: string; ts: number }> = [];
    for (const rawEntry of [...local, ...cloud]) {
      const decoded = StarAdjustmentCodec.decode(rawEntry);
      if (!decoded) continue;
      const truncated = rawEntry.slice(0, StarAdjustmentCodec.MAX_ENTRY_LENGTH);
      if (seen.has(truncated)) continue;
      seen.add(truncated);
      decodedItems.push({ raw: truncated, ts: decoded.timestampEpochMillis });
    }
    decodedItems.sort((a, b) => b.ts - a.ts);
    return decodedItems.slice(0, StarAdjustmentCodec.MAX_HISTORY_ENTRIES).map((item) => item.raw);
  },

  sanitizeHistoryList(raw: readonly string[]): string[] {
    const seen = new Set<string>();
    const out: string[] = [];
    for (const entry of raw) {
      const decoded = StarAdjustmentCodec.decode(entry);
      if (!decoded) continue;
      const encoded = StarAdjustmentCodec.encode(decoded);
      if (seen.has(encoded)) continue;
      seen.add(encoded);
      out.push(encoded);
      if (out.length >= StarAdjustmentCodec.MAX_HISTORY_ENTRIES) break;
    }
    return out;
  }
} as const;

/**
 * Pure star-count math preserving 0 <= onTimeCompletions <= totalCompletions <= 100_000.
 */
export const StarAdjustmentMath = {
  MAX_STARS: 100_000,

  computeNextCounts(
    currentOnTime: number,
    currentTotal: number,
    targetOnTime: number,
    resetTotal = false
  ): AdjustedStarCounts {
    if (resetTotal) {
      return { onTimeCompletions: 0, totalCompletions: 0 };
    }
    const safeCurrentOn = clampInt(currentOnTime, 0, StarAdjustmentMath.MAX_STARS);
    const safeCurrentTot = clampInt(currentTotal, safeCurrentOn, StarAdjustmentMath.MAX_STARS);
    const safeTargetOn = clampInt(targetOnTime, 0, StarAdjustmentMath.MAX_STARS);
    const safeTargetTot = clampInt(
      Math.max(safeCurrentTot, safeTargetOn),
      safeTargetOn,
      StarAdjustmentMath.MAX_STARS
    );
    return {
      onTimeCompletions: safeTargetOn,
      totalCompletions: safeTargetTot
    };
  }
} as const;

/**
 * WCAG 2.1 AA friendly arithmetic Parent Gate challenge (1-tap choices, screen-reader & motor accessible).
 */
export const ParentGateChallenge = {
  generate(rng: () => number = Math.random): ParentGateChallengeResult {
    const sample = () => {
      const v = rng();
      return Number.isFinite(v) ? Math.min(Math.max(v, 0), 0.999999999999) : 0;
    };
    const a = 6 + Math.floor(sample() * 4); // 6..9
    const b = 5 + Math.floor(sample() * 5); // 5..9
    const correctAnswer = a + b;
    const candidateOffsets = shuffleWithRng([-3, -2, -1, 1, 2, 3, 4], rng);
    const distractors: number[] = [];
    for (const offset of candidateOffsets) {
      const candidate = correctAnswer + offset;
      if (candidate > 0 && candidate !== correctAnswer && !distractors.includes(candidate)) {
        distractors.push(candidate);
      }
      if (distractors.length === 3) break;
    }
    const options = shuffleWithRng([...distractors, correctAnswer], rng);
    return {
      questionText: `What is ${a} + ${b}?`,
      correctAnswer,
      options,
      isCorrect(selected: number): boolean {
        return selected === correctAnswer;
      }
    };
  }
} as const;
