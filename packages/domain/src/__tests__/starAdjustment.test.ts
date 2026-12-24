import { describe, expect, it } from "vitest";
import {
  ParentGateChallenge,
  StarAdjustmentCodec,
  StarAdjustmentMath,
  StarAdjustmentReason,
  type StarAdjustmentEntry
} from "../index.js";

describe("StarAdjustment domain models", () => {
  describe("StarAdjustmentReason", () => {
    it("exposes expected keys, labels, quick picks, and fallback lookup", () => {
      expect(StarAdjustmentReason.OUTSIDE_FACTOR).toBe("outside_factor");
      expect(StarAdjustmentReason.BONUS_EFFORT).toBe("bonus_effort");
      expect(StarAdjustmentReason.CORRECTION).toBe("correction");
      expect(StarAdjustmentReason.TREE_RESET).toBe("tree_reset");
      expect(StarAdjustmentReason.CUSTOM).toBe("custom");

      expect(StarAdjustmentReason.QUICK_PICK_REASONS).toEqual([
        "outside_factor",
        "bonus_effort",
        "correction"
      ]);

      expect(StarAdjustmentReason.label("outside_factor")).toBe(
        "Late start / outside factor"
      );
      expect(StarAdjustmentReason.label("bonus_effort")).toBe("Bonus effort");
      expect(StarAdjustmentReason.label("correction")).toBe("Fix mistake");
      expect(StarAdjustmentReason.label("tree_reset")).toBe("Fresh tree start");
      expect(StarAdjustmentReason.label("custom")).toBe("Parent adjustment");

      expect(StarAdjustmentReason.fromKey("bonus_effort")).toBe("bonus_effort");
      expect(StarAdjustmentReason.fromKey("unknown_key")).toBe("custom");
      expect(StarAdjustmentReason.fromKey(null)).toBe("custom");
      expect(StarAdjustmentReason.fromKey(undefined)).toBe("custom");
    });
  });

  describe("StarAdjustmentCodec", () => {
    it("round-trips valid entries and sanitizes pipe delimiters, whitespace, and bounds", () => {
      const entry: StarAdjustmentEntry = {
        timestampEpochMillis: 1_735_000_000_000,
        deltaStars: 1,
        resultingStars: 5,
        reasonKey: StarAdjustmentReason.BONUS_EFFORT,
        actorName: "  Mom |  and   Dad   with a very long display name  "
      };
      const encoded = StarAdjustmentCodec.encode(entry);
      expect(encoded.length).toBeLessThanOrEqual(StarAdjustmentCodec.MAX_ENTRY_LENGTH);
      const decoded = StarAdjustmentCodec.decode(encoded);
      expect(decoded).not.toBeNull();
      expect(decoded?.timestampEpochMillis).toBe(1_735_000_000_000);
      expect(decoded?.deltaStars).toBe(1);
      expect(decoded?.resultingStars).toBe(5);
      expect(decoded?.reasonKey).toBe("bonus_effort");
      expect(decoded?.actorName).toBe("Mom and Dad with a very long d");
      expect(decoded?.actorName.includes("|")).toBe(false);
    });

    it("clamps negative timestamp, out-of-range stars, and defaults blank actor to Parent", () => {
      const encoded = StarAdjustmentCodec.encode({
        timestampEpochMillis: -50,
        deltaStars: 999_999,
        resultingStars: 999_999,
        reasonKey: "something_else",
        actorName: "   "
      });
      const decoded = StarAdjustmentCodec.decode(encoded);
      expect(decoded).toEqual({
        timestampEpochMillis: 0,
        deltaStars: 100_000,
        resultingStars: 100_000,
        reasonKey: "custom",
        actorName: "Parent"
      });
    });

    it("rejects malformed history strings cleanly", () => {
      expect(StarAdjustmentCodec.decode("")).toBeNull();
      expect(StarAdjustmentCodec.decode("100|1|2|custom")).toBeNull();
      expect(StarAdjustmentCodec.decode("abc|1|2|custom|Mom")).toBeNull();
      expect(StarAdjustmentCodec.decode("100|1.5|2|custom|Mom")).toBeNull();
      expect(StarAdjustmentCodec.decode("100|1|2abc|custom|Mom")).toBeNull();
    });

    it("prepends uniquely and caps history at MAX_HISTORY_ENTRIES (10)", () => {
      let history: string[] = [];
      for (let i = 1; i <= 12; i++) {
        history = StarAdjustmentCodec.prepend(history, {
          timestampEpochMillis: i * 1_000,
          deltaStars: 1,
          resultingStars: i,
          reasonKey: StarAdjustmentReason.CORRECTION,
          actorName: "Parent"
        });
      }
      expect(history).toHaveLength(StarAdjustmentCodec.MAX_HISTORY_ENTRIES);
      expect(StarAdjustmentCodec.decode(history[0]!)?.resultingStars).toBe(12);
      expect(StarAdjustmentCodec.decode(history[9]!)?.resultingStars).toBe(3);

      // Re-prepending duplicate entry moves it to front without duplicating
      const dup = StarAdjustmentCodec.prepend(history, {
        timestampEpochMillis: 5_000,
        deltaStars: 1,
        resultingStars: 5,
        reasonKey: StarAdjustmentReason.CORRECTION,
        actorName: "Parent"
      });
      expect(dup).toHaveLength(StarAdjustmentCodec.MAX_HISTORY_ENTRIES);
      expect(StarAdjustmentCodec.decode(dup[0]!)?.timestampEpochMillis).toBe(5_000);
    });

    it("merges local and cloud histories sorted newest-first with deduplication and cap", () => {
      const make = (ts: number, stars: number) =>
        StarAdjustmentCodec.encode({
          timestampEpochMillis: ts,
          deltaStars: 1,
          resultingStars: stars,
          reasonKey: StarAdjustmentReason.OUTSIDE_FACTOR,
          actorName: "Caregiver"
        });
      const local = [make(3_000, 3), make(1_000, 1), "invalid_entry"];
      const cloud = [make(4_000, 4), make(3_000, 3), make(2_000, 2)];

      const merged = StarAdjustmentCodec.mergeHistories(local, cloud);
      expect(merged.map((raw) => StarAdjustmentCodec.decode(raw)?.timestampEpochMillis)).toEqual([
        4_000, 3_000, 2_000, 1_000
      ]);
    });

    it("sanitizes raw history lists by dropping invalid items and capping at 10", () => {
      const raw = [
        "bad",
        ...Array.from({ length: 12 }, (_, idx) => `${idx + 1}|1|${idx + 1}|bonus_effort|Mom`)
      ];
      const sanitized = StarAdjustmentCodec.sanitizeHistoryList(raw);
      expect(sanitized).toHaveLength(10);
      expect(StarAdjustmentCodec.decode(sanitized[0]!)?.timestampEpochMillis).toBe(1);
    });
  });

  describe("StarAdjustmentMath", () => {
    it("excuses a late finish without inflating total completions", () => {
      expect(StarAdjustmentMath.computeNextCounts(3, 5, 4)).toEqual({
        onTimeCompletions: 4,
        totalCompletions: 5
      });
    });

    it("raises total completions when granting a bonus star above total", () => {
      expect(StarAdjustmentMath.computeNextCounts(5, 5, 6)).toEqual({
        onTimeCompletions: 6,
        totalCompletions: 6
      });
    });

    it("lowers on-time stars without erasing total completions unless resetTotal is true", () => {
      expect(StarAdjustmentMath.computeNextCounts(5, 7, 3)).toEqual({
        onTimeCompletions: 3,
        totalCompletions: 7
      });
      expect(StarAdjustmentMath.computeNextCounts(5, 7, -4)).toEqual({
        onTimeCompletions: 0,
        totalCompletions: 7
      });
      expect(StarAdjustmentMath.computeNextCounts(5, 7, 0, true)).toEqual({
        onTimeCompletions: 0,
        totalCompletions: 0
      });
    });

    it("enforces MAX_STARS ceiling", () => {
      expect(
        StarAdjustmentMath.computeNextCounts(
          StarAdjustmentMath.MAX_STARS,
          StarAdjustmentMath.MAX_STARS,
          StarAdjustmentMath.MAX_STARS + 50
        )
      ).toEqual({
        onTimeCompletions: StarAdjustmentMath.MAX_STARS,
        totalCompletions: StarAdjustmentMath.MAX_STARS
      });
    });
  });

  describe("ParentGateChallenge", () => {
    it("generates an adult-friendly addition question with 4 distinct positive options", () => {
      let step = 0;
      const values = [0.1, 0.8, 0.2, 0.7, 0.4, 0.9, 0.3, 0.5, 0.6];
      const deterministicRng = () => values[step++ % values.length]!;

      const challenge = ParentGateChallenge.generate(deterministicRng);
      expect(challenge.questionText).toMatch(/^What is [6-9] \+ [5-9]\?$/);
      expect(challenge.options).toHaveLength(4);
      expect(new Set(challenge.options).size).toBe(4);
      expect(challenge.options.every((opt) => opt > 0)).toBe(true);
      expect(challenge.options).toContain(challenge.correctAnswer);
      expect(challenge.isCorrect(challenge.correctAnswer)).toBe(true);
      const wrong = challenge.options.find((opt) => opt !== challenge.correctAnswer)!;
      expect(challenge.isCorrect(wrong)).toBe(false);
    });
  });
});
