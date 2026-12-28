-- Automated SQL verification suite for Spike S2 (Supabase Postgres sync & RLS invariants)
-- Fails loudly on any violated security or non-destructive sync rule.

\set ON_ERROR_STOP on

DO $$
DECLARE
  parent_a uuid := '11111111-1111-1111-1111-111111111111';
  parent_b uuid := '22222222-2222-2222-2222-222222222222';
  outsider uuid := '99999999-9999-9999-9999-999999999999';
  v_hh_id        text;
  v_count        int;
  v_now          bigint;
  v_failed       boolean;
  v_sketch_key   text := 'sketch_12345678-1234-1234-1234-1234567890ab';
  v_join_code    text;
  v_active_hh    text;
  v_owner_id     uuid;
  v_calibrated   boolean;
  v_published_at bigint;
BEGIN
  -- Switch to Supabase 'authenticated' role so RLS is strictly enforced!
  EXECUTE 'SET LOCAL ROLE authenticated';

  -- 1. Server clock RPC works
  v_now := public.server_now_epoch_millis();
  ASSERT v_now > 1700000000000, 'Expected valid server epoch millis';

  -- 2. Parent A creates household via atomic RPC
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.create_household('hh_family_1', 'The Smiths', 'ABC234', 'Mom');

  -- 3. Outsider CANNOT read household or children (RLS isolation)
  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  SELECT count(*) INTO v_count FROM public.households;
  ASSERT v_count = 0, 'Outsider must not see any households';

  -- 4. Parent B joins via valid 6-char code
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  v_hh_id := public.join_household_by_code('abc234', 'Dad');
  ASSERT v_hh_id = 'hh_family_1', 'Join code should resolve household';

  -- 5. Parent A inserts child with 5 stars / 6 runs
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions, progress_revision)
  VALUES ('child_1', 'hh_family_1', 'Leo', 5, 6, 0);

  -- 6. Monotonic protection: stale client CANNOT decrease stars at same progress_revision
  v_failed := false;
  BEGIN
    UPDATE public.children SET on_time_completions = 4, total_completions = 6
    WHERE household_id = 'hh_family_1' AND id = 'child_1';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Stale star decrease at same progress_revision MUST be rejected';

  -- 7. Parent manual adjustment (Parents Corner) SUCCEEDS when progress_revision strictly increases
  UPDATE public.children
  SET on_time_completions = 4,
      total_completions = 6,
      progress_revision = 1,
      star_adjustment_history = '["-1 fix mistake"]'::jsonb
  WHERE household_id = 'hh_family_1' AND id = 'child_1';

  -- 8. Explicit tombstone guard: bare DELETE without delete_register MUST fail
  v_failed := false;
  BEGIN
    DELETE FROM public.children WHERE household_id = 'hh_family_1' AND id = 'child_1';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Bare DELETE without delete_register tombstone MUST be rejected';

  -- 9. Atomic delete_entity_with_tombstone SUCCEEDS and records tombstone
  PERFORM public.delete_entity_with_tombstone('hh_family_1', 'child', 'child_1');
  SELECT count(*) INTO v_count FROM public.delete_register
  WHERE household_id = 'hh_family_1' AND entity_type = 'child' AND entity_id = 'child_1';
  ASSERT v_count = 1, 'Tombstone must exist in delete_register';

  -- 10. Live Timer Watermark & Terminal Finished Lock
  INSERT INTO public.active_sessions (
    household_id, child_id, child_name, routine_snapshot, status,
    current_segment_index, total_millis_in_segment, segment_end_epoch_millis,
    routine_start_epoch_millis, updated_by_device_id, updated_by_name,
    revision, run_id, watermark_epoch_millis
  ) VALUES (
    'hh_family_1', 'child_2', 'Mia', '{"title":"Bedtime"}'::jsonb, 'running',
    0, 120000, v_now + 120000, v_now, 'dev_ios_1', 'Mom', 1, 'run_001', v_now
  );

  -- Stale watermark MUST be rejected
  v_failed := false;
  BEGIN
    UPDATE public.active_sessions
    SET revision = 2, watermark_epoch_millis = v_now - 5000
    WHERE household_id = 'hh_family_1' AND child_id = 'child_2';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Regressing watermark_epoch_millis MUST be rejected';

  -- Finish session
  UPDATE public.active_sessions
  SET status = 'finished', revision = 2, watermark_epoch_millis = v_now + 1000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_2';

  -- Mutating finished session with same run_id MUST be rejected
  v_failed := false;
  BEGIN
    UPDATE public.active_sessions
    SET status = 'running', revision = 3, watermark_epoch_millis = v_now + 2000
    WHERE household_id = 'hh_family_1' AND child_id = 'child_2';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Reopening finished session without new run_id MUST be rejected';

  -- Starting a genuinely new run_id with higher watermark SUCCEEDS (Parent B)
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  UPDATE public.active_sessions
  SET status = 'running', run_id = 'run_002', revision = 3, watermark_epoch_millis = v_now + 3000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_2';

  -- 16. Starting a brand-new run_id at revision = 1 after finished run succeeds; same-run revision regression rejected
  UPDATE public.active_sessions
  SET status = 'finished', revision = 4, watermark_epoch_millis = v_now + 4000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_2';

  UPDATE public.active_sessions
  SET status = 'running', run_id = 'run_003', revision = 1, watermark_epoch_millis = v_now + 5000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_2';

  UPDATE public.active_sessions
  SET revision = 2, watermark_epoch_millis = v_now + 6000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_2';

  v_failed := false;
  BEGIN
    UPDATE public.active_sessions
    SET revision = 1, watermark_epoch_millis = v_now + 7000
    WHERE household_id = 'hh_family_1' AND child_id = 'child_2';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Same-run revision regression (2 -> 1) MUST be rejected';

  -- Run invariants 12-15 BEFORE invariant 11 (which deletes hh_family_1)

  -- 12. Extended icon key length (sketch_<uuid>, 43 chars) succeeds; 81 chars still rejected
  ASSERT char_length(v_sketch_key) = 43, 'Expected sketch_<uuid> key length to be 43';
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);

  INSERT INTO public.routines (
    id, household_id, created_by_user_id, title, icon_key, segments
  ) VALUES (
    'rt_sketch_1', 'hh_family_1', parent_a, 'Morning Sketch', v_sketch_key,
    '[{"id":"seg_1","label":"Brush","durationSeconds":120}]'::jsonb
  );

  INSERT INTO public.children (
    id, household_id, name, avatar_icon_key
  ) VALUES (
    'child_sketch_1', 'hh_family_1', 'Zoe', v_sketch_key
  );

  v_failed := false;
  BEGIN
    INSERT INTO public.routines (
      id, household_id, created_by_user_id, title, icon_key, segments
    ) VALUES (
      'rt_sketch_too_long', 'hh_family_1', parent_a, 'Too Long', repeat('x', 81),
      '[{"id":"seg_1","label":"Brush","durationSeconds":120}]'::jsonb
    );
  EXCEPTION WHEN check_violation THEN
    v_failed := true;
  END;
  ASSERT v_failed, '81-char routines.icon_key MUST be rejected';

  v_failed := false;
  BEGIN
    INSERT INTO public.children (
      id, household_id, name, avatar_icon_key
    ) VALUES (
      'child_sketch_too_long', 'hh_family_1', 'Max', repeat('x', 81)
    );
  EXCEPTION WHEN check_violation THEN
    v_failed := true;
  END;
  ASSERT v_failed, '81-char children.avatar_icon_key MUST be rejected';

  -- 13. regenerate_household_join_code RPC succeeds for member (normalizing uppercase), fails for outsider
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  v_join_code := public.regenerate_household_join_code('hh_family_1', ' k9m4p7 ');
  ASSERT v_join_code = 'K9M4P7', 'Regenerated join code must be trimmed and uppercased';
  SELECT join_code INTO v_join_code FROM public.households WHERE id = 'hh_family_1';
  ASSERT v_join_code = 'K9M4P7', 'Stored join_code must match regenerated uppercase code';

  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  v_failed := false;
  BEGIN
    PERFORM public.regenerate_household_join_code('hh_family_1', 'Z8X9W2');
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Outsider MUST NOT regenerate household join code';

  -- 17. regenerate_household_join_code rejects ambiguous characters (I, O, 0, 1)
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  v_failed := false;
  BEGIN
    PERFORM public.regenerate_household_join_code('hh_family_1', 'AIO012');
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Ambiguous join code characters (I, O, 0, 1) MUST be rejected';

  -- 14. leave_household RPC keeps multi-member household intact, cascades sole-member, rejects outsider
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.create_household('hh_leave_test', 'Leave Test', 'M7P8R2', 'Mom');
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  v_hh_id := public.join_household_by_code('M7P8R2', 'Dad');
  ASSERT v_hh_id = 'hh_leave_test', 'Parent B should join hh_leave_test';

  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  v_failed := false;
  BEGIN
    PERFORM public.leave_household('hh_leave_test');
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Outsider MUST NOT leave a household they do not belong to';

  -- Owner (Parent A) leaves while Parent B remains -> household stays intact, ownership transfers, active_household_id cleared
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.leave_household('hh_leave_test');
  SELECT active_household_id INTO v_active_hh FROM public.user_profiles WHERE user_id = parent_a;
  ASSERT v_active_hh IS NULL, 'Caller active_household_id must be cleared after leaving household';

  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  SELECT count(*) INTO v_count FROM public.households WHERE id = 'hh_leave_test';
  ASSERT v_count = 1, 'Household must remain intact when > 1 members existed';
  SELECT count(*) INTO v_count FROM public.household_members WHERE household_id = 'hh_leave_test';
  ASSERT v_count = 1, 'Only remaining member row should stay after caller leaves';
  SELECT owner_id INTO v_owner_id FROM public.households WHERE id = 'hh_leave_test';
  ASSERT v_owner_id = parent_b, 'Household owner_id must transfer to remaining member when owner leaves';

  -- Sole remaining member (Parent B) leaves -> household cascades/deletes cleanly and active_household_id cleared
  PERFORM public.leave_household('hh_leave_test');
  SELECT count(*) INTO v_count FROM public.households WHERE id = 'hh_leave_test';
  ASSERT v_count = 0, 'Sole-member household must cascade delete cleanly when last member leaves';
  SELECT active_household_id INTO v_active_hh FROM public.user_profiles WHERE user_id = parent_b;
  ASSERT v_active_hh IS NULL, 'Sole member active_household_id must be cleared after leaving household';

  -- 15. active_sessions calibration columns, non-negative check, and preserved monotonic watermark
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  INSERT INTO public.active_sessions (
    household_id, child_id, child_name, routine_snapshot, status,
    current_segment_index, total_millis_in_segment, segment_end_epoch_millis,
    routine_start_epoch_millis, updated_by_device_id, updated_by_name,
    revision, run_id, watermark_epoch_millis,
    server_clock_calibrated, published_at_client_epoch_millis
  ) VALUES (
    'hh_family_1', 'child_3', 'Nora', '{"title":"Morning"}'::jsonb, 'running',
    0, 60000, v_now + 60000, v_now, 'dev_web_1', 'Mom',
    1, 'run_cal_1', v_now,
    true, v_now
  );

  SELECT server_clock_calibrated, published_at_client_epoch_millis
  INTO v_calibrated, v_published_at
  FROM public.active_sessions
  WHERE household_id = 'hh_family_1' AND child_id = 'child_3';
  ASSERT v_calibrated = true, 'server_clock_calibrated must persist true';
  ASSERT v_published_at = v_now, 'published_at_client_epoch_millis must persist exact value';

  v_failed := false;
  BEGIN
    UPDATE public.active_sessions
    SET published_at_client_epoch_millis = -1
    WHERE household_id = 'hh_family_1' AND child_id = 'child_3';
  EXCEPTION WHEN check_violation THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Negative published_at_client_epoch_millis MUST be rejected';

  v_failed := false;
  BEGIN
    UPDATE public.active_sessions
    SET revision = 2,
        watermark_epoch_millis = v_now - 1000,
        server_clock_calibrated = true,
        published_at_client_epoch_millis = v_now + 1000
    WHERE household_id = 'hh_family_1' AND child_id = 'child_3';
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Regressing watermark_epoch_millis MUST still be rejected with calibration columns present';

  -- 11. Migration 004 hardening: paused new run_id allowed after finished run
  UPDATE public.active_sessions
  SET status = 'finished', revision = 2, watermark_epoch_millis = v_now + 2000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_3';

  UPDATE public.active_sessions
  SET status = 'paused', run_id = 'run_paused_new', revision = 1, watermark_epoch_millis = v_now + 3000
  WHERE household_id = 'hh_family_1' AND child_id = 'child_3';

  -- 12. Migration 004 hardening: hyphen-tolerant join_household_by_code & idempotent re-join
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  SELECT join_code INTO v_join_code FROM public.households WHERE id = 'hh_family_1';
  PERFORM public.join_household_by_code(substr(v_join_code, 1, 3) || '-' || substr(v_join_code, 4, 3), 'Dad Rejoined');

  -- 13. Migration 004 hardening: clear_entity_tombstone works for members and rejects non-members
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  INSERT INTO public.delete_register (household_id, entity_type, entity_id, deleted_by_uid, deleted_at_epoch_millis)
  VALUES ('hh_family_1', 'routine', 'r_revive_test', parent_a, v_now)
  ON CONFLICT DO NOTHING;

  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  v_failed := false;
  BEGIN
    PERFORM public.clear_entity_tombstone('hh_family_1', 'routine', 'r_revive_test');
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Outsider MUST NOT be able to clear household tombstones';

  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.clear_entity_tombstone('hh_family_1', 'routine', 'r_revive_test');
  SELECT count(*) INTO v_count
  FROM public.delete_register
  WHERE household_id = 'hh_family_1' AND entity_id = 'r_revive_test';
  ASSERT v_count = 0, 'clear_entity_tombstone must remove tombstone for member';

  -- 14. Migration 004 hardening: server_now_epoch_millis is VOLATILE & PUBLIC execute revoked
  ASSERT (
    SELECT provolatile = 'v'
    FROM pg_proc
    WHERE pronamespace = 'public'::regnamespace AND proname = 'server_now_epoch_millis'
  ), 'server_now_epoch_millis must be VOLATILE';

  ASSERT NOT has_function_privilege('public', 'public.delete_my_account_data()', 'EXECUTE'),
    'PUBLIC must not have EXECUTE privilege on delete_my_account_data';
  ASSERT NOT has_function_privilege('public', 'public.clear_entity_tombstone(text, text, text)', 'EXECUTE'),
    'PUBLIC must not have EXECUTE privilege on clear_entity_tombstone';

  -- 15. Migration 005 hardening: anon execute revoked & search_path pinned on triggers/utility
  ASSERT NOT has_function_privilege('anon', 'public.create_household(text, text, text, text)', 'EXECUTE'),
    'anon must not have EXECUTE privilege on create_household';
  ASSERT NOT has_function_privilege('anon', 'public.join_household_by_code(text, text)', 'EXECUTE'),
    'anon must not have EXECUTE privilege on join_household_by_code';
  ASSERT NOT has_function_privilege('anon', 'public.delete_my_account_data()', 'EXECUTE'),
    'anon must not have EXECUTE privilege on delete_my_account_data';
  ASSERT NOT has_function_privilege('anon', 'public.delete_entity_with_tombstone(text, text, text)', 'EXECUTE'),
    'anon must not have EXECUTE privilege on delete_entity_with_tombstone';
  ASSERT (
    SELECT count(*) = 5
    FROM pg_proc
    WHERE pronamespace = 'public'::regnamespace
      AND proname IN (
        'server_now_epoch_millis',
        'enforce_child_progress_monotonic',
        'enforce_routine_progress_monotonic',
        'enforce_active_session_watermark',
        'require_delete_tombstone'
      )
      AND proconfig IS NOT NULL
      AND 'search_path=public' = ANY(proconfig)
  ), 'All 5 utility/trigger functions must have search_path=public pinned';

  -- 16. Server-Side Start-Time Reminders (AC-SSR1..AC-SSR4)
  -- Parent A registers a push subscription on device_parent_a (America/New_York, default lead 10m)
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  INSERT INTO public.push_subscriptions (
    user_id, household_id, device_id, endpoint, p256dh, auth,
    timezone, start_reminders_enabled, default_reminder_lead_minutes, device_label
  ) VALUES (
    parent_a, 'hh_family_1', 'device_parent_a',
    'https://push.example.test/sub/parent_a_1',
    'BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8U',
    'tBHItJI5svbpez7KI4CCXg',
    'America/New_York', true, 10, 'Parent A Phone'
  );

  -- Parent B registers own device on same household
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  INSERT INTO public.push_subscriptions (
    user_id, household_id, device_id, endpoint, p256dh, auth,
    timezone, start_reminders_enabled, default_reminder_lead_minutes, device_label
  ) VALUES (
    parent_b, 'hh_family_1', 'device_parent_b',
    'https://push.example.test/sub/parent_b_1',
    'BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8V',
    'tBHItJI5svbpez7KI4CCXh',
    'America/New_York', true, 5, 'Parent B Phone'
  );

  -- RLS isolation: Parent B MUST only see their own push subscription, never Parent A's
  SELECT count(*) INTO v_count FROM public.push_subscriptions;
  ASSERT v_count = 1, 'RLS MUST restrict push_subscriptions SELECT to caller own rows';

  -- Outsider MUST NOT insert a push subscription for hh_family_1
  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  v_failed := false;
  BEGIN
    INSERT INTO public.push_subscriptions (
      user_id, household_id, device_id, endpoint, p256dh, auth, timezone
    ) VALUES (
      outsider, 'hh_family_1', 'device_outsider',
      'https://push.example.test/sub/outsider_1',
      'BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8W',
      'tBHItJI5svbpez7KI4CCXi',
      'UTC'
    );
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Outsider MUST NOT insert push_subscriptions for another household';

  -- reminder_deliveries MUST NOT be readable by authenticated users (REVOKE ALL defense-in-depth)
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  v_failed := false;
  BEGIN
    PERFORM count(*) FROM public.reminder_deliveries;
  EXCEPTION WHEN OTHERS THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Authenticated users must be denied access to reminder_deliveries';

  -- get_due_start_reminders privilege check: revoked from PUBLIC, anon, authenticated
  ASSERT NOT has_function_privilege('public', 'public.get_due_start_reminders(timestamptz)', 'EXECUTE'),
    'PUBLIC must not execute get_due_start_reminders';
  ASSERT NOT has_function_privilege('anon', 'public.get_due_start_reminders(timestamptz)', 'EXECUTE'),
    'anon must not execute get_due_start_reminders';
  ASSERT NOT has_function_privilege('authenticated', 'public.get_due_start_reminders(timestamptz)', 'EXECUTE'),
    'authenticated must not execute get_due_start_reminders';

  -- Create a weekday routine with counted-flex (3 x 300s = 15m) + fixed (15m) = 30m total, target 08:00, App Default lead (-1)
  INSERT INTO public.routines (
    id, household_id, created_by_user_id, title,
    target_time_enabled, target_hour, target_minute, target_days,
    start_reminder_enabled, start_reminder_minutes_before, one_time, segments
  ) VALUES (
    'r_push_weekday', 'hh_family_1', parent_a, 'Morning School',
    true, 8, 0, ARRAY[1,2,3,4,5],
    true, -1, false,
    '[
      {"segmentId":"s1","title":"Breakfast","durationSeconds":900,"flexible":false,"flexUnitCount":1,"flexUnitSeconds":0},
      {"segmentId":"s2","title":"Books","durationSeconds":60,"flexible":true,"flexUnitCount":3,"flexUnitSeconds":300}
    ]'::jsonb
  );

  -- Create a midnight-crossing daily routine: target 00:15, duration 30m (1800s), explicit 10m lead -> fires 23:35 previous evening
  INSERT INTO public.routines (
    id, household_id, created_by_user_id, title,
    target_time_enabled, target_hour, target_minute, target_days,
    start_reminder_enabled, start_reminder_minutes_before, one_time, segments
  ) VALUES (
    'r_push_midnight', 'hh_family_1', parent_a, 'Late Wind Down',
    true, 0, 15, ARRAY[]::int[],
    true, 10, false,
    '[{"segmentId":"m1","title":"Rest","durationSeconds":1800,"flexible":false,"flexUnitCount":1,"flexUnitSeconds":0}]'::jsonb
  );

  -- Switch to postgres (service_role equivalent) to test get_due_start_reminders
  RESET ROLE;

  -- Monday 2026-12-28 07:21 AM EST (UTC-5 -> 12:21 UTC):
  -- Parent A (lead 10m): fire_ts = 07:20 AM EST -> within 5m window -> DUE!
  -- Parent B (lead 5m):  fire_ts = 07:25 AM EST -> future -> NOT due yet!
  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-28 12:21:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday' AND device_id = 'device_parent_a';
  ASSERT v_count = 1, 'Morning School must be due for Parent A at 07:21 AM EST (7:20 AM fire time)';

  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-28 12:21:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday' AND device_id = 'device_parent_b';
  ASSERT v_count = 0, 'Morning School must NOT be due for Parent B at 07:21 AM EST (7:25 AM fire time)';

  -- Saturday 2026-12-26 07:21 AM EST (UTC-5 -> 12:21 UTC): Weekday routine MUST NOT fire on Saturday
  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-26 12:21:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday';
  ASSERT v_count = 0, 'Weekday routine must not fire on Saturday';

  -- Midnight crossing: Sunday 2026-12-27 23:36 EST (Monday 2026-12-28 04:36 UTC) -> target 00:15 Monday, fires 23:35 Sunday
  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-28 04:36:00+00'::timestamptz)
  WHERE routine_id = 'r_push_midnight' AND scheduled_for_date = DATE '2026-12-28';
  ASSERT v_count = 2, 'Midnight-crossing routine must fire for both devices at 23:36 EST for next-day 00:15 target';

  -- Active-session suppression: when r_push_weekday is running, it MUST be suppressed
  INSERT INTO public.active_sessions (
    household_id, child_id, child_name, routine_snapshot, status,
    current_segment_index, total_millis_in_segment, segment_end_epoch_millis,
    routine_start_epoch_millis, updated_by_device_id, updated_by_name,
    revision, run_id, watermark_epoch_millis
  ) VALUES (
    'hh_family_1', 'c_push_suppress', 'Maya',
    '{"id":"r_push_weekday","title":"Morning School"}'::jsonb,
    'running', 0, 900000, 1798460000000, 1798459100000,
    'device_parent_a', 'Parent A', 1, 'run_push_1', 1798459100000
  );

  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-28 12:21:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday';
  ASSERT v_count = 0, 'Active running session MUST suppress start-time reminder';

  -- Remove running session & test idempotency ledger
  DELETE FROM public.active_sessions WHERE household_id = 'hh_family_1' AND child_id = 'c_push_suppress';

  INSERT INTO public.reminder_deliveries (subscription_id, routine_id, scheduled_for_date, scheduled_fire_at)
  SELECT subscription_id, routine_id, scheduled_for_date, scheduled_fire_at
  FROM public.get_due_start_reminders('2026-12-28 12:21:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday' AND device_id = 'device_parent_a';

  SELECT count(*) INTO v_count
  FROM public.get_due_start_reminders('2026-12-28 12:22:00+00'::timestamptz)
  WHERE routine_id = 'r_push_weekday' AND device_id = 'device_parent_a';
  ASSERT v_count = 0, 'Already-delivered reminder MUST NOT be returned again within grace window';

  -- 16a. Routine start alerts (AC-RSA1..AC-RSA5, AC-RSA8)
  SELECT count(*) INTO v_count FROM public.push_subscriptions WHERE routine_start_alerts_enabled;
  ASSERT v_count = 0, 'Routine start alerts MUST be off by default on existing subscriptions';
  UPDATE public.push_subscriptions SET routine_start_alerts_enabled = true;

  SET LOCAL ROLE authenticated;
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  v_now := public.server_now_epoch_millis();
  INSERT INTO public.active_sessions (
    household_id, child_id, child_name, routine_snapshot, status,
    current_segment_index, total_millis_in_segment, segment_end_epoch_millis,
    routine_start_epoch_millis, updated_by_device_id, updated_by_name,
    revision, run_id, watermark_epoch_millis
  ) VALUES (
    'hh_family_1', 'c_alert', 'Leo',
    '{"id":"r_bed","title":"Bedtime","segments":[{"durationSeconds":600},{"durationSeconds":300}]}'::jsonb,
    'running', 0, 600000, v_now + 600000, v_now, 'device_parent_a', 'Parent A', 1, 'run_alert_1', v_now
  );
  UPDATE public.active_sessions SET revision = 2, status = 'paused', watermark_epoch_millis = v_now + 1
  WHERE household_id = 'hh_family_1' AND child_id = 'c_alert';
  UPDATE public.active_sessions SET revision = 3, status = 'running', watermark_epoch_millis = v_now + 2
  WHERE household_id = 'hh_family_1' AND child_id = 'c_alert';

  v_failed := false;
  BEGIN
    PERFORM count(*) FROM public.routine_start_alerts;
  EXCEPTION WHEN insufficient_privilege THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Signed-in users MUST NOT read the routine start alert queue';
  v_failed := false;
  BEGIN
    PERFORM count(*) FROM public.claim_routine_start_alerts();
  EXCEPTION WHEN insufficient_privilege THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'Signed-in users MUST NOT claim routine start alerts';

  RESET ROLE;
  SELECT count(*) INTO v_count
  FROM public.routine_start_alerts a
  JOIN public.push_subscriptions s ON s.id = a.subscription_id
  WHERE a.run_id = 'run_alert_1' AND s.user_id = parent_b;
  ASSERT v_count = 1, 'Other household member MUST be alerted exactly once per run';
  SELECT count(*) INTO v_count FROM public.routine_start_alerts;
  ASSERT v_count = 1, 'The member who started the routine MUST NOT be alerted';

  SELECT count(*) INTO v_count
  FROM public.claim_routine_start_alerts() c
  WHERE c.child_name = 'Leo' AND c.routine_title = 'Bedtime' AND c.started_by_name = 'Parent A'
    AND c.step_count = 2 AND c.expected_finish_at = to_timestamp((v_now + 900000) / 1000.0);
  ASSERT v_count = 1, 'Claim MUST return the queued alert with routine details';
  SELECT count(*) INTO v_count FROM public.claim_routine_start_alerts();
  ASSERT v_count = 0, 'A claimed alert MUST NOT be returned again';

  -- A new run alerts again, but not once it has finished
  SET LOCAL ROLE authenticated;
  UPDATE public.active_sessions
  SET run_id = 'run_alert_2', revision = 1, watermark_epoch_millis = v_now + 3
  WHERE household_id = 'hh_family_1' AND child_id = 'c_alert';
  UPDATE public.active_sessions
  SET status = 'finished', revision = 2, watermark_epoch_millis = v_now + 4
  WHERE household_id = 'hh_family_1' AND child_id = 'c_alert';
  RESET ROLE;
  SELECT count(*) INTO v_count FROM public.routine_start_alerts WHERE run_id = 'run_alert_2';
  ASSERT v_count = 1, 'A new run MUST queue a new alert';
  SELECT count(*) INTO v_count FROM public.claim_routine_start_alerts();
  ASSERT v_count = 0, 'A finished run MUST NOT send an alert';

  -- A run synced more than 5 minutes after it began stays quiet
  SET LOCAL ROLE authenticated;
  UPDATE public.active_sessions
  SET run_id = 'run_alert_3', status = 'running', revision = 1,
      routine_start_epoch_millis = v_now - 301000, watermark_epoch_millis = v_now + 5
  WHERE household_id = 'hh_family_1' AND child_id = 'c_alert';
  RESET ROLE;
  SELECT count(*) INTO v_count FROM public.routine_start_alerts WHERE run_id = 'run_alert_3';
  ASSERT v_count = 0, 'A run synced more than 5 minutes late MUST NOT queue an alert';

  -- Restore authenticated role for Tree Incentive & Grove + account deletion tests below
  SET LOCAL ROLE authenticated;
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);

  -- 16b. Tree Incentive & Grove constraints and progress_revision restart
  -- Uses its own child: child_1 was tombstone-deleted in step 8.
  INSERT INTO public.children (id, household_id, name)
  VALUES ('child_tree', 'hh_family_1', 'Ivy');

  UPDATE public.children
  SET tree_incentive_title = 'Ice cream trip',
      tree_incentive_target_stars = 20,
      on_time_completions = 20,
      total_completions = 20
  WHERE household_id = 'hh_family_1' AND id = 'child_tree';

  v_failed := false;
  BEGIN
    UPDATE public.children
    SET tree_incentive_target_stars = 0
    WHERE household_id = 'hh_family_1' AND id = 'child_tree';
  EXCEPTION WHEN check_violation THEN
    v_failed := true;
  END;
  ASSERT v_failed, 'tree_incentive_target_stars = 0 MUST be rejected';

  UPDATE public.children
  SET on_time_completions = 0,
      total_completions = 0,
      progress_revision = progress_revision + 1,
      tree_incentive_title = '',
      tree_grove_history = '["grv_test1|1735000000000|20|20|starlight_tree|Ice cream trip"]'::jsonb
  WHERE household_id = 'hh_family_1' AND id = 'child_tree';

  SELECT count(*) INTO v_count
  FROM public.children
  WHERE household_id = 'hh_family_1'
    AND id = 'child_tree'
    AND on_time_completions = 0
    AND total_completions = 0
    AND jsonb_array_length(tree_grove_history) = 1;
  ASSERT v_count = 1, 'Tree incentive restart with incremented progress_revision MUST persist grove entry and 0 stars';

  -- 17. Account deletion: Owner (Parent A) deletes account in multi-member household -> ownership transfers to Parent B & Parent A push_subscriptions deleted!
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.delete_my_account_data();
  RESET ROLE;
  SELECT count(*) INTO v_count FROM public.push_subscriptions WHERE user_id = parent_a;
  ASSERT v_count = 0, 'delete_my_account_data MUST delete caller push_subscriptions';
  SELECT count(*) INTO v_count FROM public.push_subscriptions WHERE user_id = parent_b;
  ASSERT v_count = 1, 'Parent B push_subscriptions must remain intact when Parent A deletes account';
  SET LOCAL ROLE authenticated;

  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  SELECT count(*) INTO v_count
  FROM public.households
  WHERE id = 'hh_family_1' AND owner_id = parent_b;
  ASSERT v_count = 1, 'Household ownership must transfer to Parent B when owner Parent A deletes account';

  SELECT count(*) INTO v_count
  FROM public.household_members
  WHERE household_id = 'hh_family_1' AND user_id = parent_b AND role = 'owner';
  ASSERT v_count = 1, 'Remaining member role must be promoted to owner on owner account deletion';

  -- Parent B (now sole member) deletes account -> household & push_subscriptions cascade cleanly
  PERFORM public.delete_my_account_data();
  SELECT count(*) INTO v_count FROM public.households WHERE id = 'hh_family_1';
  ASSERT v_count = 0, 'Sole-member household must cascade delete cleanly';

  RAISE NOTICE 'ALL 44 SUPABASE POSTGRES SYNC, RLS, TREE GROVE & PUSH NOTIFICATION INVARIANTS PASSED!';
END $$;
