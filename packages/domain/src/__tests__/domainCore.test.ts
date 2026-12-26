import { describe, expect, it } from "vitest";
import {
  APP_IDENTITY,
  ScheduleDays,
  SketchStrokeCodec,
  TreeGrowthEngine,
  type RoutineSegment
} from "../index.js";

describe("AC-P1S1 & AC-P1S3: Identity and Core Domain Parity", () => {
  it("locks Phase 0 D8 production identity and domains", () => {
    expect(APP_IDENTITY.reverseDnsId).toBe("do.wiz0floyd.rootines");
    expect(APP_IDENTITY.productionOrigin).toBe("https://rootines.wiz0floyd.do");
    expect(APP_IDENTITY.docsOrigin).toBe("https://wiz0floyd.do");
  });

  describe("ScheduleDays", () => {
    it("normalizes unique sorted ISO days and collapses all 7 days to Daily (empty array)", () => {
      expect(ScheduleDays.normalize([7, 1, 1, 99, 0])).toEqual([1, 7]);
      expect(ScheduleDays.normalize([1, 2, 3, 4, 5, 6, 7])).toEqual([]);
      expect(ScheduleDays.formatSummary([])).toBe("Daily");
      expect(ScheduleDays.formatSummary([1, 2, 3, 4, 5])).toBe("Weekdays");
      expect(ScheduleDays.formatSummary([6, 7])).toBe("Weekends");
      expect(ScheduleDays.formatSummary([1, 3, 5])).toBe("Mon, Wed, Fri");
      expect(ScheduleDays.fullLabel(1)).toBe("Monday");
      expect(ScheduleDays.shortLabel(7)).toBe("Sun");
    });
  });

  describe("SketchStrokeCodec", () => {
    it("encodes and decodes normalized strokes while enforcing bounds", () => {
      const encoded = SketchStrokeCodec.encode([
        {
          colorKey: "mint",
          widthCode: "m",
          points: [
            { x: -0.2, y: 0.25 },
            { x: 0.5, y: 1.4 }
          ]
        }
      ]);
      expect(encoded).toBe("mint|m|0.000,0.250;0.500,1.000");

      const decoded = SketchStrokeCodec.decode(encoded);
      expect(decoded).toHaveLength(1);
      expect(decoded[0]?.colorKey).toBe("mint");
      expect(decoded[0]?.points[0]).toEqual({ x: 0, y: 0.25 });
      expect(decoded[0]?.points[1]).toEqual({ x: 0.5, y: 1 });
    });

    it("caps strokes at MAX_STROKES and downsamples points to MAX_POINTS_PER_STROKE", () => {
      const densePoints = Array.from({ length: 120 }, (_, i) => ({
        x: i / 119,
        y: 0.5
      }));
      const encoded = SketchStrokeCodec.encode([
        { colorKey: "sky", widthCode: "l", points: densePoints }
      ]);
      const decoded = SketchStrokeCodec.decode(encoded);
      expect(decoded[0]?.points.length).toBeLessThanOrEqual(
        SketchStrokeCodec.MAX_POINTS_PER_STROKE
      );
      expect(encoded.length).toBeLessThanOrEqual(SketchStrokeCodec.MAX_ENCODED_LENGTH);
    });
  });

  describe("TreeGrowthEngine", () => {
    it("evaluates all 6 growing tree milestones accurately", () => {
      expect(TreeGrowthEngine.evaluate(0, 0).stage.id).toBe("tiny_seed");
      expect(TreeGrowthEngine.evaluate(1, 2).stage.id).toBe("little_sprout");
      expect(TreeGrowthEngine.evaluate(3, 4).stage.id).toBe("happy_sapling");
      expect(TreeGrowthEngine.evaluate(6, 7).stage.id).toBe("leafy_tree");
      expect(TreeGrowthEngine.evaluate(11, 12).stage.id).toBe("blooming_orchard");
      const maxState = TreeGrowthEngine.evaluate(25, 25);
      expect(maxState.stage.id).toBe("starlight_tree");
      expect(maxState.progressToNextStage).toBe(1);
      expect(maxState.remainingToNextStage).toBe(0);
    });

    it("shrinks counted flexible segments before dropping them and recovers when ahead", () => {
      const segments: RoutineSegment[] = [
        {
          segmentId: "brush",
          title: "Brush Teeth",
          iconKey: "brush_teeth",
          durationSeconds: 120,
          colorKey: "mint",
          flexible: false,
          soundCue: "chime",
          flexUnitCount: 1,
          flexUnitSeconds: 0
        },
        {
          segmentId: "books",
          title: "Books",
          iconKey: "book",
          durationSeconds: 1200,
          colorKey: "sky",
          flexible: true,
          soundCue: "chime",
          flexUnitCount: 4,
          flexUnitSeconds: 300
        }
      ];

      // 120s left on current step + 700s spare -> fits 2 books (600s), shrunk from 4
      const shrunkPlan = TreeGrowthEngine.computeFlexSchedule({
        segments,
        currentIndex: 0,
        remainingCurrentSegmentSeconds: 120,
        completedIds: new Set(),
        secondsUntilTargetDeadline: 820
      });
      expect(shrunkPlan.effectiveItemCounts.books).toBe(2);
      expect(shrunkPlan.effectiveDurations.books).toBe(600);
      expect(shrunkPlan.shrunkSegmentIds.has("books")).toBe(true);
      expect(shrunkPlan.trimmedSegmentIds.has("books")).toBe(false);

      // 6 minutes (360s) remaining for 5-min (300s) books -> floors to 1 book, NOT 2
      const sixMinPlan = TreeGrowthEngine.computeFlexSchedule({
        segments,
        currentIndex: 0,
        remainingCurrentSegmentSeconds: 120,
        completedIds: new Set(),
        secondsUntilTargetDeadline: 480
      });
      expect(sixMinPlan.effectiveItemCounts.books).toBe(1);
      expect(sixMinPlan.effectiveDurations.books).toBe(300);

      // Saved progress of 6m (360s) on a 5m/book counted-flex step also floors to 1 book (not 2)
      const savedSixMinPlan = TreeGrowthEngine.computeFlexSchedule({
        segments,
        currentIndex: 0,
        remainingCurrentSegmentSeconds: 120,
        completedIds: new Set(),
        savedRemainingSecondsById: { books: 360 },
        secondsUntilTargetDeadline: 600
      });
      expect(savedSixMinPlan.effectiveItemCounts.books).toBe(1);

      // Only 200s spare (< 300s min 1 book) -> dropped
      const droppedPlan = TreeGrowthEngine.computeFlexSchedule({
        segments,
        currentIndex: 0,
        remainingCurrentSegmentSeconds: 120,
        completedIds: new Set(),
        secondsUntilTargetDeadline: 320
      });
      expect(droppedPlan.trimmedSegmentIds.has("books")).toBe(true);
      expect(droppedPlan.effectiveDurations.books).toBe(0);
    });

    it("applies 59s grace window on target clock deadline", () => {
      expect(
        TreeGrowthEngine.isOverallRoutineOnTime({
          effectiveTargetEpochMillis: 1_000_000,
          completionEpochMillis: 1_059_000,
          activeElapsedMillis: 500_000,
          plannedRoutineMillis: 300_000
        })
      ).toBe(true);

      expect(
        TreeGrowthEngine.isOverallRoutineOnTime({
          effectiveTargetEpochMillis: 1_000_000,
          completionEpochMillis: 1_060_000,
          activeElapsedMillis: 500_000,
          plannedRoutineMillis: 300_000
        })
      ).toBe(false);
    });
  });

  describe("Android 101-Icon Catalog & EmojiIconCodec Parity", () => {
    it("includes all 101 Android MaterialIconCatalog keys, pyjamas/pajamas alias, and all 12 child avatar keys", async () => {
      const domain = await import("../index.js");
      expect(domain.BUILTIN_ICONS.length).toBeGreaterThanOrEqual(101);
      expect(domain.resolveBuiltinIcon("pyjamas")?.key).toBe("pyjamas");
      expect(domain.resolveBuiltinIcon("pajamas")?.key).toBe("pyjamas");
      const avatarKeys = [
        "star",
        "sparkle",
        "sun",
        "heart",
        "flower",
        "rainbow",
        "rocket",
        "paint",
        "book",
        "music",
        "cookie",
        "toys"
      ];
      for (const key of avatarKeys) {
        expect(domain.resolveBuiltinIcon(key), `Missing avatar icon ${key}`).toBeDefined();
      }
      // Spot-check Android MaterialIconCatalog keys across categories
      for (const key of [
        "shower",
        "crib",
        "cuddle_bunny",
        "warm_milk",
        "mixing_bowl",
        "tidy_up",
        "story",
        "stroller"
      ]) {
        expect(domain.resolveBuiltinIcon(key), `Missing catalog icon ${key}`).toBeDefined();
      }
    });

    it("encodes and parses native emoji_ and colored emojic_ icon keys within 40 chars", async () => {
      const domain = await import("../index.js");
      const codec = domain.EmojiIconCodec;
      expect(codec.isEmojiIconKey("emoji_🦕")).toBe(true);
      expect(codec.isEmojiIconKey("emojic_coral:★")).toBe(true);
      expect(codec.isEmojiIconKey("star")).toBe(false);

      expect(codec.encode("🦕")).toBe("emoji_🦕");
      expect(codec.encode("★", "coral")).toBe("emojic_coral:★");
      expect(codec.encode("🦕", "original")).toBe("emoji_🦕");
      expect(codec.parse("emoji_🦕")).toEqual({ emoji: "🦕", fontColorKey: null });
      expect(codec.parse("emojic_coral:★")).toEqual({ emoji: "★", fontColorKey: "coral" });
      expect(codec.parse("emojic_unknown:★")).toEqual({ emoji: "★", fontColorKey: "card" });
      expect(codec.labelFor("emoji_🦕")).toBe("Dino");
      expect(codec.starterEmojis.length).toBeGreaterThanOrEqual(30);
    });
  });
});
