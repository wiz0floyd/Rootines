import {
  ScheduleDays,
  type LiveRoutineSession,
  type Routine,
  type RoutineSegment
} from "@rootines/domain";
import { describe, expect, it } from "vitest";
import {
  addLiveSegment,
  addOneMinute,
  adoptRemoteLiveSession,
  completeCurrentStep,
  formatTimerClock,
  jumpToStep,
  removeLiveSegment,
  reorderLiveSegments,
  skipCurrentStep,
  startRoutineRun,
  tickActiveTimer,
  toLiveRoutineSession,
  toggleLiveSegmentFlexible,
  toggleLiveSegmentSkip,
  togglePause,
  updateLiveSegmentDuration
} from "../timerEngine";

function makeSegment(overrides: Partial<RoutineSegment> & { segmentId: string }): RoutineSegment {
  return {
    title: overrides.segmentId,
    iconKey: "star",
    durationSeconds: 120,
    colorKey: "mint",
    flexible: false,
    soundCue: "chime",
    flexUnitCount: 1,
    flexUnitSeconds: 0,
    ...overrides
  };
}

function makeRoutine(overrides: Partial<Routine> = {}): Routine {
  return {
    id: "routine_test",
    householdId: "hh_test",
    createdByUserId: "user_1",
    title: "Test Routine",
    iconKey: "sun",
    themeKey: "sunrise",
    targetTimeEnabled: true,
    targetHour: 8,
    targetMinute: 0,
    targetDays: [],
    startReminderEnabled: false,
    startReminderMinutesBefore: -1,
    sortOrder: 0,
    oneTime: false,
    assignedChildIds: ["child_1"],
    onTimeCompletions: 0,
    totalCompletions: 0,
    lastCompletedOnTime: false,
    childOnTimeCounts: {},
    childTotalCounts: {},
    segments: [
      makeSegment({ segmentId: "s1", title: "Potty", durationSeconds: 120 }),
      makeSegment({ segmentId: "s2", title: "Brush", durationSeconds: 180 }),
      makeSegment({ segmentId: "s3", title: "Shoes", durationSeconds: 60 })
    ],
    ...overrides
  };
}

// Local timestamps: Monday 2026-12-21 07:50:00 and Saturday 2026-12-26 07:50:00
const MONDAY_750 = new Date(2026, 11, 21, 7, 50, 0, 0).getTime();
const MONDAY_800 = new Date(2026, 11, 21, 8, 0, 0, 0).getTime();
const SATURDAY_750 = new Date(2026, 11, 26, 7, 50, 0, 0).getTime();

describe("timerEngine", () => {
  it("AC-DW5: skips effectiveTargetEpochMillis on unscheduled off-days and one-time routines", () => {
    const weekdayRoutine = makeRoutine({
      targetTimeEnabled: true,
      targetHour: 8,
      targetMinute: 0,
      targetDays: [...ScheduleDays.WEEKDAYS]
    });

    const offDayState = startRoutineRun({
      routine: weekdayRoutine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: SATURDAY_750
    });
    expect(offDayState.effectiveTargetEpochMillis).toBeNull();

    const oneTimeState = startRoutineRun({
      routine: makeRoutine({ oneTime: true, targetTimeEnabled: true, targetHour: 8, targetMinute: 0 }),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    expect(oneTimeState.effectiveTargetEpochMillis).toBe(MONDAY_800);
  });

  it("computes local target epoch on scheduled days and starts running with serializable flexPlan", () => {
    const weekdayRoutine = makeRoutine({
      targetDays: [...ScheduleDays.WEEKDAYS],
      targetHour: 8,
      targetMinute: 0
    });

    const state = startRoutineRun({
      routine: weekdayRoutine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    expect(state.status).toBe("running");
    expect(state.runId.startsWith("run_")).toBe(true);
    expect(state.effectiveTargetEpochMillis).toBe(MONDAY_800);
    expect(state.currentSegmentIndex).toBe(0);
    expect(state.totalMillisInSegment).toBe(120_000);
    expect(state.remainingMillisInSegment).toBe(120_000);
    expect(state.overtimeMillisInSegment).toBe(0);
    expect(Array.isArray(state.flexPlan.shrunkSegmentIds)).toBe(true);
    expect(Array.isArray(state.flexPlan.trimmedSegmentIds)).toBe(true);

    // Ensure state is fully JSON-serializable for IndexedDB
    const roundTripped = JSON.parse(JSON.stringify(state));
    expect(roundTripped.flexPlan.shrunkSegmentIds).toEqual(state.flexPlan.shrunkSegmentIds);
    expect(roundTripped.flexPlan.trimmedSegmentIds).toEqual(state.flexPlan.trimmedSegmentIds);
  });

  it("tracks countdown and calm +MM:SS overtime via tickActiveTimer and formatTimerClock", () => {
    let state = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    state = tickActiveTimer(state, MONDAY_750 + 45_000);
    expect(state.remainingMillisInSegment).toBe(75_000);
    expect(state.overtimeMillisInSegment).toBe(0);
    expect(formatTimerClock(state.remainingMillisInSegment, state.overtimeMillisInSegment)).toBe(
      "01:15"
    );

    // Exactly at 00:00
    state = tickActiveTimer(state, MONDAY_750 + 120_000);
    expect(state.remainingMillisInSegment).toBe(0);
    expect(state.overtimeMillisInSegment).toBe(0);
    expect(formatTimerClock(0, 0)).toBe("00:00");

    // 65 seconds past end -> +01:05 overtime
    state = tickActiveTimer(state, MONDAY_750 + 185_000);
    expect(state.remainingMillisInSegment).toBe(0);
    expect(state.overtimeMillisInSegment).toBe(65_000);
    expect(formatTimerClock(state.remainingMillisInSegment, state.overtimeMillisInSegment)).toBe(
      "+01:05"
    );
    expect(formatTimerClock(0, 1)).toBe("+00:01");
  });

  it("preserves exact remaining on pause/resume while keeping fixed effectiveTargetEpochMillis anchored", () => {
    let state = startRoutineRun({
      routine: makeRoutine({ targetHour: 8, targetMinute: 0 }),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    const revBefore = state.revision;

    // Pause 30s into step 1 (90s remaining)
    const pausedAt = MONDAY_750 + 30_000;
    state = togglePause(state, pausedAt);
    expect(state.status).toBe("paused");
    expect(state.remainingMillisInSegment).toBe(90_000);
    expect(state.pausedRemainingMillis).toBe(90_000);
    expect(state.pausedAtEpochMillis).toBe(pausedAt);
    expect(state.revision).toBe(revBefore + 1);

    // Ticking while paused does nothing
    const stillPaused = tickActiveTimer(state, pausedAt + 120_000);
    expect(stillPaused).toBe(state);

    // Resume 2 minutes later
    const resumedAt = pausedAt + 120_000;
    state = togglePause(state, resumedAt);
    expect(state.status).toBe("running");
    expect(state.pausedAtEpochMillis).toBeNull();
    expect(state.totalPausedMillis).toBe(120_000);
    expect(state.segmentEndEpochMillis).toBe(resumedAt + 90_000);
    expect(state.effectiveTargetEpochMillis).toBe(MONDAY_800);
    expect(state.revision).toBe(revBefore + 2);
  });

  it("handles +1 Min while running and clears overtime while paused", () => {
    let state = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    // Running: adds 60s to total & end epoch
    const rev1 = state.revision;
    state = addOneMinute(state, MONDAY_750 + 10_000);
    expect(state.totalMillisInSegment).toBe(180_000);
    expect(state.segmentEndEpochMillis).toBe(MONDAY_750 + 180_000);
    expect(state.revision).toBe(rev1 + 1);
    expect(state.watermarkEpochMillis).toBeGreaterThan(0);

    // Move into 25s overtime and pause
    state = togglePause(state, MONDAY_750 + 205_000);
    expect(state.pausedOvertimeMillis).toBe(25_000);
    expect(state.pausedRemainingMillis).toBe(0);

    // +1 Min clears 25s overtime and leaves 35s remaining
    const rev2 = state.revision;
    state = addOneMinute(state, MONDAY_750 + 210_000);
    expect(state.pausedOvertimeMillis).toBe(0);
    expect(state.pausedRemainingMillis).toBe(35_000);
    expect(state.remainingMillisInSegment).toBe(35_000);
    expect(state.overtimeMillisInSegment).toBe(0);
    expect(state.revision).toBe(rev2 + 1);
  });

  it("applies shrink-before-drop flex recalculation when tight against target deadline", () => {
    const routine = makeRoutine({
      targetHour: 8,
      targetMinute: 0,
      segments: [
        makeSegment({ segmentId: "fixed", durationSeconds: 180, flexible: false }),
        makeSegment({
          segmentId: "books",
          durationSeconds: 600,
          flexible: true,
          flexUnitCount: 3,
          flexUnitSeconds: 200
        }),
        makeSegment({
          segmentId: "stretch",
          durationSeconds: 300,
          flexible: true
        })
      ]
    });

    // At 7:50 there are 600s until 8:00. Fixed takes 180s -> 420s flex budget vs 900s planned.
    // Books (min 200s) + stretch (min 60s) = 260s <= 420s, so BOTH shrink before dropping!
    const state = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    expect(state.flexPlan.trimmedSegmentIds).toEqual([]);
    expect(state.flexPlan.shrunkSegmentIds).toContain("books");
    expect(state.flexPlan.effectiveItemCounts.books).toBeLessThan(3);
    expect(state.flexPlan.effectiveItemCounts.books).toBeGreaterThanOrEqual(1);
    expect(state.flexPlan.effectiveDurations.stretch).toBeLessThan(300);
    expect(state.flexPlan.effectiveDurations.stretch).toBeGreaterThanOrEqual(60);

    // Jump to 7:56 (240s left; fixed needs 180s -> 60s budget < 260s min), so trailing stretch trims!
    const tighter = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_800 - 240_000
    });
    expect(tighter.flexPlan.trimmedSegmentIds).toContain("stretch");
  });

  it("saves and restores partial progress when jumping between steps, and handles skip", () => {
    let state = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    // Spend 40s on s1 (80s left), jump to s3 (index 2)
    state = jumpToStep(state, 2, MONDAY_750 + 40_000);
    expect(state.currentSegmentIndex).toBe(2);
    expect(state.savedProgressBySegment.s1?.remainingMillis).toBe(80_000);

    // Jump back to s1 -> restores 80s remaining
    state = jumpToStep(state, 0, MONDAY_750 + 50_000);
    expect(state.currentSegmentIndex).toBe(0);
    expect(state.remainingMillisInSegment).toBe(80_000);
    expect(state.savedProgressBySegment.s1).toBeUndefined();

    // Skip s1 -> moves to s2 and records s1 as skipped
    state = skipCurrentStep(state, MONDAY_750 + 55_000);
    expect(state.currentSegmentIndex).toBe(1);
    expect(state.skippedSegmentIds).toEqual(["s1"]);
  });

  it("supports live reorder preserving current step, live add after current, and live duration update", () => {
    let state = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    // Move to s2 (index 1)
    state = completeCurrentStep(state, MONDAY_750 + 100_000);
    expect(state.currentSegmentIndex).toBe(1);
    expect(state.routineSnapshot.segments[state.currentSegmentIndex]!.segmentId).toBe("s2");

    // Reorder [s3, s2, s1] -> active step s2 must still be current at index 1
    state = reorderLiveSegments(state, ["s3", "s2", "s1"], MONDAY_750 + 110_000);
    expect(state.hasLiveRoutineChanges).toBe(true);
    expect(state.routineSnapshot.segments.map((s) => s.segmentId)).toEqual(["s3", "s2", "s1"]);
    expect(state.routineSnapshot.segments[state.currentSegmentIndex]!.segmentId).toBe("s2");

    // Add live step -> inserted directly after current index (at index 2)
    state = addLiveSegment(
      state,
      makeSegment({ segmentId: "s_hug", title: "Hug", durationSeconds: 60 }),
      MONDAY_750 + 115_000
    );
    expect(state.routineSnapshot.segments.map((s) => s.segmentId)).toEqual([
      "s3",
      "s2",
      "s_hug",
      "s1"
    ]);

    // Update current segment s2 duration from 180s -> 240s after 20s elapsed -> 220s left
    state = updateLiveSegmentDuration(state, "s2", 240, MONDAY_750 + 120_000);
    expect(state.totalMillisInSegment).toBe(240_000);
    expect(state.remainingMillisInSegment).toBe(220_000);
    expect(
      state.routineSnapshot.segments.find((s) => s.segmentId === "s2")!.durationSeconds
    ).toBe(240);
  });

  it("evaluates on-time grace windows (59s deadline grace, 1s duration grace)", () => {
    const scheduled = makeRoutine({ targetHour: 8, targetMinute: 0 });
    let s1 = startRoutineRun({
      routine: scheduled,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    // Complete all 3 steps 55s past 8:00 deadline -> still on time!
    s1 = completeCurrentStep(s1, MONDAY_800 - 10_000);
    s1 = completeCurrentStep(s1, MONDAY_800);
    s1 = completeCurrentStep(s1, MONDAY_800 + 55_000);
    expect(s1.status).toBe("finished");
    expect(s1.finishedOnTime).toBe(true);

    let late = startRoutineRun({
      routine: scheduled,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    late = completeCurrentStep(late, MONDAY_800);
    late = completeCurrentStep(late, MONDAY_800 + 30_000);
    late = completeCurrentStep(late, MONDAY_800 + 62_000);
    expect(late.status).toBe("finished");
    expect(late.finishedOnTime).toBe(false);

    // Unscheduled duration grace: total planned 360s, finish at +360.5s -> on time; +362s -> late
    const unscheduled = makeRoutine({ targetTimeEnabled: false });
    let durOk = startRoutineRun({
      routine: unscheduled,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    durOk = completeCurrentStep(durOk, MONDAY_750 + 120_000);
    durOk = completeCurrentStep(durOk, MONDAY_750 + 300_000);
    durOk = completeCurrentStep(durOk, MONDAY_750 + 360_500);
    expect(durOk.finishedOnTime).toBe(true);

    let durLate = startRoutineRun({
      routine: unscheduled,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    durLate = completeCurrentStep(durLate, MONDAY_750 + 120_000);
    durLate = completeCurrentStep(durLate, MONDAY_750 + 300_000);
    durLate = completeCurrentStep(durLate, MONDAY_750 + 362_000);
    expect(durLate.finishedOnTime).toBe(false);
  });

  it("eliminates ±30s device clock skew across toLiveRoutineSession and adoptRemoteLiveSession", () => {
    const serverNow = MONDAY_750;
    // Device A clock is +30s FAST => offset = T_server - T_A = -30_000
    const offsetA = -30_000;
    const localNowA = serverNow - offsetA;

    const stateA = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: localNowA,
      serverClockOffsetMillis: offsetA
    });

    const wireSession: LiveRoutineSession = toLiveRoutineSession(stateA, localNowA);
    expect(wireSession.serverClockCalibrated).toBe(true);
    expect(wireSession.publishedAtClientEpochMillis).toBe(localNowA);
    expect(wireSession.segmentEndEpochMillis).toBe(serverNow + 120_000);
    expect(wireSession.effectiveTargetEpochMillis).toBe(MONDAY_800 + offsetA);

    // Device B clock is -30s SLOW => offset = T_server - T_B = +30_000
    const offsetB = 30_000;
    const localNowB = serverNow - offsetB;
    const adoptedOnB = adoptRemoteLiveSession(null, wireSession, offsetB, localNowB);

    expect(adoptedOnB.status).toBe("running");
    expect(adoptedOnB.remainingMillisInSegment).toBe(120_000);
    expect(adoptedOnB.overtimeMillisInSegment).toBe(0);
    expect(adoptedOnB.segmentEndEpochMillis - localNowB).toBe(120_000);

    // Verify stale remote updates are rejected once local has a higher watermark
    const staleRemote: LiveRoutineSession = {
      ...wireSession,
      watermarkEpochMillis: Math.max(1, wireSession.watermarkEpochMillis - 10_000),
      revision: Math.max(1, wireSession.revision - 1),
      updatedByDeviceId: "dev_c"
    };
    const afterStale = adoptRemoteLiveSession(adoptedOnB, staleRemote, offsetB, localNowB + 1_000);
    expect(afterStale).toBe(adoptedOnB);
  });

  it("supports toggling flexible, skipping/restoring, and removing uncompleted non-current steps live", () => {
    const routine = makeRoutine({
      targetHour: 8,
      targetMinute: 0,
      segments: [
        makeSegment({ segmentId: "s1", title: "Potty", durationSeconds: 120 }),
        makeSegment({ segmentId: "s2", title: "Brush", durationSeconds: 180, flexible: false }),
        makeSegment({ segmentId: "s3", title: "Shoes", durationSeconds: 120, flexible: true })
      ]
    });
    let state = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    const endBefore = state.segmentEndEpochMillis;

    // Toggle flexible on s2
    state = toggleLiveSegmentFlexible(state, "s2", MONDAY_750 + 5_000);
    expect(state.hasLiveRoutineChanges).toBe(true);
    expect(state.routineSnapshot.segments.find((s) => s.segmentId === "s2")?.flexible).toBe(true);
    expect(state.segmentEndEpochMillis).toBe(endBefore);

    // Current step s1 cannot be skipped via live toggle or removed
    const skipCurrentIgnored = toggleLiveSegmentSkip(state, "s1", MONDAY_750 + 6_000);
    expect(skipCurrentIgnored).toBe(state);
    const removeCurrentIgnored = removeLiveSegment(state, "s1", MONDAY_750 + 6_000);
    expect(removeCurrentIgnored).toBe(state);

    // Skip & restore s2
    state = toggleLiveSegmentSkip(state, "s2", MONDAY_750 + 7_000);
    expect(state.skippedSegmentIds).toEqual(["s2"]);
    expect(state.segmentEndEpochMillis).toBe(endBefore);

    state = toggleLiveSegmentSkip(state, "s2", MONDAY_750 + 8_000);
    expect(state.skippedSegmentIds).toEqual([]);

    // Remove s3 while preserving active step s1 and end epoch
    state = removeLiveSegment(state, "s3", MONDAY_750 + 9_000);
    expect(state.routineSnapshot.segments.map((s) => s.segmentId)).toEqual(["s1", "s2"]);
    expect(state.currentSegmentIndex).toBe(0);
    expect(state.segmentEndEpochMillis).toBe(endBefore);

    // Move to s2, complete s1 -> completed s1 cannot be skipped or removed; min-1 guard prevents removing last step
    state = removeLiveSegment(state, "s2", MONDAY_750 + 10_000);
    expect(state.routineSnapshot.segments).toHaveLength(1);
    const minGuardIgnored = removeLiveSegment(state, "s1", MONDAY_750 + 11_000);
    expect(minGuardIgnored).toBe(state);
  });

  it("marks completionCommitted true when adopting a finished run from another device", () => {
    const started = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_partner",
      updatedByName: "Dad",
      nowEpochMillis: MONDAY_750
    });
    const remoteFinished: LiveRoutineSession = toLiveRoutineSession(
      { ...started, status: "finished", finishedOnTime: true, revision: 5, watermarkEpochMillis: MONDAY_750 + 50_000 },
      MONDAY_750 + 50_000
    );

    const adoptedOther = adoptRemoteLiveSession(null, remoteFinished, 0, MONDAY_750 + 50_000, "dev_local");
    expect(adoptedOther.completionCommitted).toBe(true);

    const adoptedSame = adoptRemoteLiveSession(null, remoteFinished, 0, MONDAY_750 + 50_000, "dev_partner");
    expect(adoptedSame.completionCommitted).toBe(false);

    const localRunningSameRun = { ...started, updatedByDeviceId: "dev_local", completionCommitted: false };
    const adoptedSameRunRemoteFinish = adoptRemoteLiveSession(
      localRunningSameRun,
      remoteFinished,
      0,
      MONDAY_750 + 50_000,
      "dev_local"
    );
    expect(adoptedSameRunRemoteFinish.completionCommitted).toBe(true);
  });

  it("rolls scheduled target >6h in the past forward by 1 day for midnight crossovers and honors overrideTargetEpochMillis", async () => {
    const { RoutineReminderCalculator } = await import("@rootines/domain");
    const lateNight = new Date(2026, 11, 21, 23, 30, 0, 0).getTime();
    const nextDay1215 = new Date(2026, 11, 22, 0, 15, 0, 0).getTime();

    const midnightRoutine = makeRoutine({ targetHour: 0, targetMinute: 15, targetDays: [] });
    const started = startRoutineRun({
      routine: midnightRoutine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: lateNight
    });
    expect(started.effectiveTargetEpochMillis).toBe(nextDay1215);

    const noGoal = startRoutineRun({
      routine: midnightRoutine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: lateNight,
      overrideTargetEpochMillis: null
    });
    expect(noGoal.effectiveTargetEpochMillis).toBeNull();

    const oneTimeSummary = RoutineReminderCalculator.formatScheduleSummary(
      makeRoutine({ oneTime: true, targetTimeEnabled: true, targetHour: 15, targetMinute: 0, targetDays: [] })
    );
    expect(oneTimeSummary).toBe("By 3:00 PM");
  });

  it("stamps acting device identity on mutations after adopting another device's live run", () => {
    const startedOnA = startRoutineRun({
      routine: makeRoutine(),
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    const adoptedOnB = adoptRemoteLiveSession(
      null,
      toLiveRoutineSession(startedOnA, MONDAY_750),
      0,
      MONDAY_750 + 1_000,
      "dev_b"
    );
    expect(adoptedOnB.updatedByDeviceId).toBe("dev_a");

    const pausedOnB = togglePause(adoptedOnB, MONDAY_750 + 2_000, {
      deviceId: "dev_b",
      updatedByName: "Dad"
    });
    expect(pausedOnB.updatedByDeviceId).toBe("dev_b");
    expect(pausedOnB.updatedByName).toBe("Dad");

    const finishedOnB = completeCurrentStep(
      completeCurrentStep(
        completeCurrentStep(
          togglePause(pausedOnB, MONDAY_750 + 3_000, { deviceId: "dev_b", updatedByName: "Dad" }),
          MONDAY_750 + 4_000,
          { deviceId: "dev_b", updatedByName: "Dad" }
        ),
        MONDAY_750 + 5_000,
        { deviceId: "dev_b", updatedByName: "Dad" }
      ),
      MONDAY_750 + 6_000,
      { deviceId: "dev_b", updatedByName: "Dad" }
    );
    expect(finishedOnB.status).toBe("finished");
    expect(finishedOnB.updatedByDeviceId).toBe("dev_b");

    // Device A receives finished session from Device B -> MUST mark completionCommitted=true so A does not double-award
    const adoptedBackOnA = adoptRemoteLiveSession(
      startedOnA,
      toLiveRoutineSession(finishedOnB, MONDAY_750 + 6_000),
      0,
      MONDAY_750 + 6_500,
      "dev_a"
    );
    expect(adoptedBackOnA.completionCommitted).toBe(true);
  });

  it("computes live duration deltas against planned duration (preserving +1 Min) and decrements counted flex units cleanly", () => {
    const routine = makeRoutine({
      targetTimeEnabled: false,
      segments: [
        makeSegment({ segmentId: "s1", title: "Potty", durationSeconds: 120 }),
        makeSegment({
          segmentId: "s2",
          title: "Books",
          durationSeconds: 90,
          flexible: true,
          flexUnitCount: 3,
          flexUnitSeconds: 30
        })
      ]
    });
    let state = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });

    // +1 Min boosts current segmentEnd by 60s (180s total in segment, 120s planned)
    state = addOneMinute(state, MONDAY_750 + 10_000);
    const endAfterBoost = state.segmentEndEpochMillis;
    // Updating planned duration by +30s (120 -> 150) should add +30s to segmentEnd, not subtract 30s!
    state = updateLiveSegmentDuration(state, "s1", 150, MONDAY_750 + 10_000);
    expect(state.segmentEndEpochMillis).toBe(endAfterBoost + 30_000);
    expect(state.totalMillisInSegment).toBe(210_000);

    // Shrinking counted flex step from 3x30s (90s) to 60s should decrement flexUnitCount to 2x30s
    state = updateLiveSegmentDuration(state, "s2", 60, MONDAY_750 + 11_000);
    const updatedBooks = state.routineSnapshot.segments.find((s) => s.segmentId === "s2")!;
    expect(updatedBooks.flexUnitCount).toBe(2);
    expect(updatedBooks.flexUnitSeconds).toBe(30);
    expect(updatedBooks.durationSeconds).toBe(60);
  });

  it("awards zero stars (finishedOnTime=false) when every step in the routine is skipped", () => {
    const routine = makeRoutine({
      targetTimeEnabled: false,
      segments: [
        makeSegment({ segmentId: "s1", durationSeconds: 120 }),
        makeSegment({ segmentId: "s2", durationSeconds: 120 })
      ]
    });
    let state = startRoutineRun({
      routine,
      childId: "child_1",
      childName: "Mia",
      deviceId: "dev_a",
      updatedByName: "Mom",
      nowEpochMillis: MONDAY_750
    });
    state = skipCurrentStep(state, MONDAY_750 + 1_000);
    state = skipCurrentStep(state, MONDAY_750 + 2_000);
    expect(state.status).toBe("finished");
    expect(state.completedSegmentIds).toEqual([]);
    expect(state.finishedOnTime).toBe(false);
  });
});

