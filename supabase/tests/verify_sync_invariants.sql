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

  -- 15. Account deletion: Owner (Parent A) deletes account in multi-member household -> ownership transfers to Parent B!
  PERFORM set_config('request.jwt.claim.sub', parent_a::text, true);
  PERFORM public.delete_my_account_data();
  PERFORM set_config('request.jwt.claim.sub', parent_b::text, true);
  SELECT count(*) INTO v_count
  FROM public.households
  WHERE id = 'hh_family_1' AND owner_id = parent_b;
  ASSERT v_count = 1, 'Household ownership must transfer to Parent B when owner Parent A deletes account';

  SELECT count(*) INTO v_count
  FROM public.household_members
  WHERE household_id = 'hh_family_1' AND user_id = parent_b AND role = 'owner';
  ASSERT v_count = 1, 'Remaining member role must be promoted to owner on owner account deletion';

  -- Parent B (now sole member) deletes account -> household cascades cleanly
  PERFORM public.delete_my_account_data();
  SELECT count(*) INTO v_count FROM public.households WHERE id = 'hh_family_1';
  ASSERT v_count = 0, 'Sole-member household must cascade delete cleanly';

  RAISE NOTICE 'ALL 23 SUPABASE POSTGRES SYNC & RLS INVARIANTS PASSED!';
END $$;
