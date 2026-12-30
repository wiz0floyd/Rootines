import { describe, expect, it, vi } from "vitest";
import type { SupabaseClient } from "@supabase/supabase-js";
import {
  DefaultRoutines,
  createDefaultChild,
  type CloudDeleteEntry,
  type CustomSketchIcon,
  type LiveRoutineSession
} from "@rootines/domain";
import {
  ALL_SOCIAL_AUTH_PROVIDERS,
  DEFAULT_SOCIAL_AUTH_PROVIDERS,
  JOIN_CODE_ALPHABET,
  childToRow,
  createSupabaseAdapter,
  deleteEntryToRow,
  generateJoinCode,
  iconToRow,
  liveSessionToRow,
  parseConfiguredOAuthProviders,
  routineToRow,
  rowToChild,
  rowToDeleteEntry,
  rowToHousehold,
  rowToIcon,
  rowToLiveSession,
  rowToRoutine
} from "../supabaseAdapter";

function makeLiveSession(overrides: Partial<LiveRoutineSession> = {}): LiveRoutineSession {
  const routine = DefaultRoutines.morningPreschool("hh_1", "11111111-1111-4111-8111-111111111111");
  return {
    householdId: "hh_1",
    childId: "child_1",
    childName: "Maya",
    routineSnapshot: routine,
    status: "running",
    currentSegmentIndex: 2,
    currentSegmentActiveItems: 1,
    totalMillisInSegment: 300_000,
    segmentEndEpochMillis: 1_700_000_300_000,
    pausedRemainingMillis: 0,
    pausedOvertimeMillis: 0,
    routineStartEpochMillis: 1_700_000_000_000,
    totalPausedMillis: 5_000,
    effectiveTargetEpochMillis: 1_700_001_200_000,
    completedSegmentIds: ["m_potty", "m_brush_teeth"],
    skippedSegmentIds: [],
    savedProgressBySegment: {
      m_get_dressed: { remainingMillis: 120_000, overtimeMillis: 0, totalMillis: 300_000 }
    },
    segmentOvertimeMillisById: { m_potty: 4_000 },
    finishedOnTime: false,
    hasLiveRoutineChanges: true,
    updatedByDeviceId: "dev_abc123",
    updatedByName: "Mom",
    revision: 4,
    runId: "run_0123456789abcdef",
    watermarkEpochMillis: 1_700_000_010_000,
    serverClockCalibrated: true,
    publishedAtClientEpochMillis: 1_700_000_009_500,
    ...overrides
  };
}

describe("supabaseAdapter", () => {
  it("reports isConfigured: false cleanly when env vars are missing", async () => {
    const adapter = createSupabaseAdapter("", "");
    expect(adapter.isConfigured).toBe(false);
    expect(await adapter.getSession()).toBeNull();
    expect(await adapter.calibrateServerClockOffset()).toBeNull();

    const unsub = adapter.subscribeHouseholdRealtime("hh_1", () => {});
    expect(typeof unsub).toBe("function");
    expect(() => unsub()).not.toThrow();

    const report = await adapter.runDiagnostics(null, null);
    expect(report.mode).toBe("local");
    expect(report.overallStatus).toBe("warn");
    expect(report.steps.length).toBeGreaterThan(0);
  });

  it("generates 6-char join codes strictly from the unambiguous alphabet", () => {
    expect(JOIN_CODE_ALPHABET).toBe("ABCDEFGHJKLMNPQRSTUVWXYZ23456789");
    expect(JOIN_CODE_ALPHABET).not.toMatch(/[IO01]/);

    for (let i = 0; i < 50; i++) {
      const code = generateJoinCode();
      expect(code).toMatch(/^[A-HJ-NP-Z2-9]{6}$/);
    }
  });

  it("maps households between SQL columns and domain model", () => {
    const household = rowToHousehold({
      id: "hh_1",
      owner_id: "11111111-1111-4111-8111-111111111111",
      name: "Rivera Family",
      join_code: "AB23CD",
      pro_live_sync: true
    });

    expect(household).toEqual({
      id: "hh_1",
      ownerId: "11111111-1111-4111-8111-111111111111",
      name: "Rivera Family",
      joinCode: "AB23CD",
      proLiveSync: true
    });
  });

  it("maps child rows with exact SQL column parity", () => {
    const child = {
      ...createDefaultChild("hh_1"),
      id: "child_maya",
      name: "Maya",
      avatarIconKey: "sketch_12345678-1234-4123-8123-123456789abc",
      colorKey: "coral",
      sortOrder: 1,
      onTimeCompletions: 8,
      totalCompletions: 10,
      progressRevision: 3,
      starAdjustmentHistory: ["1700000000000|1|8|bonus_effort|Parent"]
    };

    const row = childToRow(child);
    expect(Object.keys(row).sort()).toEqual(
      [
        "avatar_icon_key",
        "color_key",
        "household_id",
        "id",
        "name",
        "on_time_completions",
        "progress_revision",
        "sort_order",
        "star_adjustment_history",
        "total_completions",
        "tree_grove_history",
        "tree_incentive_target_stars",
        "tree_incentive_title"
      ].sort()
    );
    expect(row.avatar_icon_key).toBe("sketch_12345678-1234-4123-8123-123456789abc");
    expect(row.tree_incentive_title).toBe("");
    expect(row.tree_incentive_target_stars).toBe(20);
    expect(row.tree_grove_history).toEqual([]);
    expect(rowToChild(row)).toEqual({
      ...child,
      treeIncentiveTitle: "",
      treeIncentiveTargetStars: 20,
      treeGroveHistory: []
    });
  });

  it("maps routine rows with exact SQL column parity", () => {
    const routine = {
      ...DefaultRoutines.morningPreschool("hh_1", "11111111-1111-4111-8111-111111111111"),
      iconKey: "sketch_12345678-1234-4123-8123-123456789abc",
      targetDays: [1, 2, 3, 4, 5],
      assignedChildIds: ["child_maya"],
      onTimeCompletions: 5,
      totalCompletions: 7,
      lastCompletedOnTime: true,
      childOnTimeCounts: { child_maya: 5 },
      childTotalCounts: { child_maya: 7 }
    };

    const row = routineToRow(routine);
    expect(Object.keys(row).sort()).toEqual(
      [
        "assigned_child_ids",
        "child_on_time_counts",
        "child_total_counts",
        "created_by_user_id",
        "household_id",
        "icon_key",
        "id",
        "last_completed_on_time",
        "on_time_completions",
        "one_time",
        "segments",
        "sort_order",
        "start_reminder_enabled",
        "start_reminder_minutes_before",
        "target_days",
        "target_hour",
        "target_minute",
        "target_time_enabled",
        "theme_key",
        "title",
        "total_completions"
      ].sort()
    );
    expect(row.icon_key).toBe("sketch_12345678-1234-4123-8123-123456789abc");
    expect(rowToRoutine(row)).toEqual(routine);
  });

  it("maps custom_icons rows with exact SQL column parity and nullifies empty payloads", () => {
    const icon: CustomSketchIcon = {
      id: "icon_1",
      householdId: "hh_1",
      createdByUserId: "11111111-1111-4111-8111-111111111111",
      label: "Dino",
      iconType: "vector",
      strokesData: "mint|m|0.100,0.100;0.900,0.900",
      storagePath: ""
    };

    const row = iconToRow(icon);
    expect(Object.keys(row).sort()).toEqual(
      [
        "created_by_user_id",
        "household_id",
        "icon_type",
        "id",
        "label",
        "storage_path",
        "strokes_data"
      ].sort()
    );
    expect(row.storage_path).toBeNull();
    expect(rowToIcon(row)).toEqual({
      id: "icon_1",
      householdId: "hh_1",
      createdByUserId: "11111111-1111-4111-8111-111111111111",
      label: "Dino",
      iconType: "vector",
      strokesData: "mint|m|0.100,0.100;0.900,0.900"
    });
  });

  it("maps delete_register rows with exact SQL column parity", () => {
    const entry: CloudDeleteEntry = {
      entityType: "routine",
      entityId: "r_deleted",
      deletedAtEpochMillis: 1_700_000_000_000,
      deletedByUid: "11111111-1111-4111-8111-111111111111"
    };

    const row = deleteEntryToRow("hh_1", entry);
    expect(Object.keys(row).sort()).toEqual(
      [
        "deleted_at_epoch_millis",
        "deleted_by_uid",
        "entity_id",
        "entity_type",
        "household_id"
      ].sort()
    );
    expect(rowToDeleteEntry(row)).toEqual(entry);
  });

  it("maps active_sessions rows including server_clock_calibrated and published_at_client_epoch_millis", () => {
    const session = makeLiveSession();
    const row = liveSessionToRow(session);

    expect(Object.keys(row).sort()).toEqual(
      [
        "child_id",
        "child_name",
        "completed_segment_ids",
        "current_segment_active_items",
        "current_segment_index",
        "effective_target_epoch_millis",
        "finished_on_time",
        "has_live_routine_changes",
        "household_id",
        "paused_overtime_millis",
        "paused_remaining_millis",
        "published_at_client_epoch_millis",
        "revision",
        "routine_snapshot",
        "routine_start_epoch_millis",
        "run_id",
        "saved_progress_by_segment",
        "segment_end_epoch_millis",
        "segment_overtime_millis_by_id",
        "server_clock_calibrated",
        "skipped_segment_ids",
        "status",
        "total_millis_in_segment",
        "total_paused_millis",
        "updated_by_device_id",
        "updated_by_name",
        "watermark_epoch_millis"
      ].sort()
    );
    expect(row.server_clock_calibrated).toBe(true);
    expect(row.published_at_client_epoch_millis).toBe(1_700_000_009_500);

    const parsed = rowToLiveSession({
      ...row,
      updated_at: "2026-12-24T19:00:00.000Z"
    });
    expect(parsed.serverClockCalibrated).toBe(true);
    expect(parsed.publishedAtClientEpochMillis).toBe(1_700_000_009_500);
    expect(parsed.serverUpdatedAtMillis).toBe(Date.parse("2026-12-24T19:00:00.000Z"));
    expect(parsed.completedSegmentIds).toEqual(["m_potty", "m_brush_teeth"]);
    expect(parsed.savedProgressBySegment.m_get_dressed?.remainingMillis).toBe(120_000);
  });

  it("handles active_sessions conflict without clobbering and returns authoritative serverSession", async () => {
    const staleLocal = makeLiveSession({ revision: 2, watermarkEpochMillis: 1_700_000_005_000 });
    const authoritativeRow = {
      ...liveSessionToRow(
        makeLiveSession({
          status: "finished",
          revision: 7,
          watermarkEpochMillis: 1_700_000_020_000,
          updatedByName: "Dad"
        })
      ),
      updated_at: "2026-12-24T19:05:00.000Z"
    };

    const singleFn = vi.fn().mockResolvedValue({
      data: null,
      error: {
        code: "P0001",
        message: "Live session watermark_epoch_millis cannot regress (1700000005000 < 1700000020000)"
      }
    });
    const maybeSingleFn = vi.fn().mockResolvedValue({
      data: authoritativeRow,
      error: null
    });

    const mockClient = {
      from: vi.fn().mockReturnValue({
        upsert: vi.fn().mockReturnValue({
          select: vi.fn().mockReturnValue({ single: singleFn })
        }),
        select: vi.fn().mockReturnValue({
          eq: vi.fn().mockReturnValue({
            eq: vi.fn().mockReturnValue({
              maybeSingle: maybeSingleFn
            })
          })
        })
      })
    } as unknown as SupabaseClient;

    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    const result = await adapter.publishLiveSessionConflictAware(staleLocal);
    expect(result.applied).toBe(false);
    expect(result.serverSession).not.toBeNull();
    expect(result.serverSession?.status).toBe("finished");
    expect(result.serverSession?.revision).toBe(7);
    expect(result.serverSession?.updatedByName).toBe("Dad");
    expect(result.serverSession?.watermarkEpochMillis).toBe(1_700_000_020_000);
  });

  it("reads and saves both per-device push switches (AC-RSA1, AC-RSA2)", async () => {
    const upsert = vi.fn().mockResolvedValue({ error: null });
    const updateEq = vi.fn().mockResolvedValue({ error: null });
    const update = vi.fn().mockReturnValue({ eq: updateEq });
    const select = vi.fn().mockReturnValue({
      eq: vi.fn().mockReturnValue({
        maybeSingle: vi.fn().mockResolvedValue({
          data: {
            start_reminders_enabled: false,
            routine_start_alerts_enabled: true,
            show_current_step_enabled: true,
            step_overtime_enabled: false,
            timezone: "America/New_York",
            default_reminder_lead_minutes: 10
          },
          error: null
        })
      })
    });
    const mockClient = {
      from: vi.fn().mockReturnValue({ upsert, update, select })
    } as unknown as SupabaseClient;
    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    expect(await adapter.getPushSubscription?.("dev-1")).toEqual({
      startRemindersEnabled: false,
      routineStartAlertsEnabled: true,
      showCurrentStepEnabled: true,
      stepOvertimeEnabled: false,
      timezone: "America/New_York",
      defaultReminderLeadMinutes: 10
    });
    expect(select.mock.calls[0]![0]).toContain("routine_start_alerts_enabled");

    await adapter.upsertPushSubscription?.({
      userId: "u",
      householdId: "h",
      deviceId: "dev-1",
      endpoint: "https://push.example.test/1",
      p256dh: "p",
      auth: "a",
      timezone: "UTC",
      startRemindersEnabled: false,
      routineStartAlertsEnabled: true,
      showCurrentStepEnabled: false,
      stepOvertimeEnabled: true,
      defaultReminderLeadMinutes: 5
    });
    expect(upsert.mock.calls[0]![0]).toMatchObject({
      start_reminders_enabled: false,
      routine_start_alerts_enabled: true,
      show_current_step_enabled: false,
      step_overtime_enabled: true
    });

    await adapter.updatePushSubscriptionPreferences?.("dev-1", { routineStartAlertsEnabled: false });
    expect(update.mock.calls[0]![0]).toMatchObject({ routine_start_alerts_enabled: false });
    expect(update.mock.calls[0]![0]).not.toHaveProperty("start_reminders_enabled");
    await adapter.updatePushSubscriptionPreferences?.("dev-1", { showCurrentStepEnabled: true, stepOvertimeEnabled: false });
    expect(update.mock.calls[1]![0]).toMatchObject({ show_current_step_enabled: true, step_overtime_enabled: false });
  });

  it("calibrates server clock offset using server_now_epoch_millis RPC", async () => {
    const nowSpy = vi.spyOn(Date, "now");
    nowSpy.mockReturnValueOnce(1_000).mockReturnValueOnce(1_100);

    const mockClient = {
      rpc: vi.fn().mockResolvedValue({ data: 1_550, error: null })
    } as unknown as SupabaseClient;

    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    const offset = await adapter.calibrateServerClockOffset();
    // midpoint = 1050, server = 1550 => offset = +500
    expect(offset).toBe(500);
    nowSpy.mockRestore();
  });

  it("retries regenerateJoinCode up to 3 times on unique violation (23505)", async () => {
    const rpc = vi
      .fn()
      .mockResolvedValueOnce({ data: null, error: { code: "23505", message: "duplicate key" } })
      .mockResolvedValueOnce({ data: null, error: { code: "23505", message: "duplicate key" } })
      .mockResolvedValueOnce({ data: "K9M4P7", error: null });

    const mockClient = { rpc } as unknown as SupabaseClient;
    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    const code = await adapter.regenerateJoinCode("hh_1");
    expect(code).toBe("K9M4P7");
    expect(rpc).toHaveBeenCalledTimes(3);
    for (const call of rpc.mock.calls) {
      expect(call[0]).toBe("regenerate_household_join_code");
      expect((call[1] as { p_new_join_code: string }).p_new_join_code).toMatch(
        /^[A-HJ-NP-Z2-9]{6}$/
      );
    }
  });

  it("orders household_members by joined_at (matching SQL schema) in listHouseholdMembers", async () => {
    const order = vi.fn().mockResolvedValue({
      data: [
        { user_id: "u1", display_name: "Mom", role: "owner" },
        { user_id: "u2", display_name: "Dad", role: "member" }
      ],
      error: null
    });
    const eq = vi.fn().mockReturnValue({ order });
    const select = vi.fn().mockReturnValue({ eq });
    const mockClient = {
      from: vi.fn().mockReturnValue({ select })
    } as unknown as SupabaseClient;

    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    const members = await adapter.listHouseholdMembers?.("hh_1");
    expect(mockClient.from).toHaveBeenCalledWith("household_members");
    expect(order).toHaveBeenCalledWith("joined_at", { ascending: true });
    expect(members).toEqual([
      { userId: "u1", displayName: "Mom", role: "owner" },
      { userId: "u2", displayName: "Dad", role: "member" }
    ]);
  });

  it("parses configured social OAuth providers with safe defaults and deduplication (AC-P1SYNC7)", () => {
    expect(ALL_SOCIAL_AUTH_PROVIDERS).toEqual(["google", "apple", "facebook"]);
    expect(DEFAULT_SOCIAL_AUTH_PROVIDERS).toEqual(["google", "facebook"]);
    expect(parseConfiguredOAuthProviders(undefined)).toEqual(["google", "facebook"]);
    expect(parseConfiguredOAuthProviders("")).toEqual(["google", "facebook"]);
    expect(parseConfiguredOAuthProviders(" Google, apple, google, twitter ")).toEqual([
      "google",
      "apple"
    ]);
    expect(parseConfiguredOAuthProviders("none")).toEqual([]);
  });

  it("invokes Supabase signInWithOAuth with subpath-preserving redirectTo and calm disabled-provider errors (AC-P1SYNC7)", async () => {
    const signInWithOAuth = vi
      .fn()
      .mockResolvedValueOnce({ data: { provider: "google", url: "https://accounts.google.com" }, error: null })
      .mockResolvedValueOnce({
        data: { provider: "apple", url: null },
        error: { message: "Unsupported provider: provider is not enabled" }
      });

    const mockClient = {
      auth: {
        signInWithOAuth,
        getSession: vi.fn().mockResolvedValue({
          data: {
            session: {
              user: {
                id: "u_oauth_1",
                email: "parent@gmail.com",
                user_metadata: { name: "Jordan Rivera" }
              }
            }
          },
          error: null
        })
      }
    } as unknown as SupabaseClient;

    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    await adapter.signInWithOAuth("google");
    expect(signInWithOAuth).toHaveBeenCalledWith({
      provider: "google",
      options: expect.objectContaining({
        redirectTo: expect.stringMatching(/^https?:\/\//)
      })
    });

    await expect(adapter.signInWithOAuth("apple")).rejects.toThrow(
      /Apple sign-in isn't enabled on this server yet/i
    );

    const session = await adapter.getSession();
    expect(session?.user.displayName).toBe("Jordan Rivera");
  });

  it("passes subpath-preserving emailRedirectTo on signUpWithPassword with and without displayName", async () => {
    const signUp = vi.fn().mockResolvedValue({
      data: { user: { id: "u_signup_1", email: "parent@example.com" }, session: null },
      error: null
    });

    const mockClient = {
      auth: { signUp }
    } as unknown as SupabaseClient;

    const adapter = createSupabaseAdapter("https://example.supabase.co", "anon-key", {
      client: mockClient
    });

    const pendingWithName = await adapter.signUpWithPassword(
      " parent@example.com ",
      "SuperSecret123!",
      "  Jordan  "
    );
    expect(pendingWithName).toBeNull();
    expect(signUp).toHaveBeenNthCalledWith(1, {
      email: "parent@example.com",
      password: "SuperSecret123!",
      options: {
        emailRedirectTo: expect.stringMatching(/^https?:\/\//),
        data: { display_name: "Jordan" }
      }
    });

    await adapter.signUpWithPassword("parent2@example.com", "SuperSecret123!");
    expect(signUp).toHaveBeenNthCalledWith(2, {
      email: "parent2@example.com",
      password: "SuperSecret123!",
      options: {
        emailRedirectTo: expect.stringMatching(/^https?:\/\//)
      }
    });
  });
});
