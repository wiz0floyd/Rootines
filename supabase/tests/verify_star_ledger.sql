-- Star ledger invariants (docs/features/run-log.md). Runs in its own household.

\set ON_ERROR_STOP on

DO $$
DECLARE
  mom      uuid := 'aaaaaaaa-0000-0000-0000-000000000001';
  dad      uuid := 'aaaaaaaa-0000-0000-0000-000000000002';
  outsider uuid := 'aaaaaaaa-0000-0000-0000-000000000009';
  t0       timestamptz := now() - interval '1 day';
  res      jsonb;
  snap     jsonb;
  c        public.children%ROWTYPE;
  r        public.routines%ROWTYPE;
  v_failed boolean;
  v_count  int;
BEGIN
  EXECUTE 'SET LOCAL ROLE authenticated';
  PERFORM set_config('request.jwt.claim.sub', mom::text, true);
  PERFORM public.create_household('hh_ledger', 'Ledger Family', 'LDG234', 'Mom');
  PERFORM set_config('request.jwt.claim.sub', dad::text, true);
  PERFORM public.join_household_by_code('LDG234', 'Dad');
  PERFORM set_config('request.jwt.claim.sub', mom::text, true);

  -- AC-RL12: inserted counters become the opening balance
  INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions)
  VALUES ('kid_a', 'hh_ledger', 'Ana', 5, 6), ('kid_b', 'hh_ledger', 'Ben', 0, 0);
  INSERT INTO public.routines (id, household_id, created_by_user_id, title, segments, on_time_completions, total_completions, child_on_time_counts, child_total_counts)
  VALUES ('rt_1', 'hh_ledger', mom, 'Morning', '[{"title":"Dress"}]'::jsonb, 2, 3, '{"kid_a":2}', '{"kid_a":3}');
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.opening_on_time = 5 AND c.opening_total = 6, 'RL12 opening balance equals inserted counters';

  -- AC-RL1/2: a run counts once, two children and two runs add up
  res := public.record_run('hh_ledger', 'run_1', 'kid_a', 'rt_1', true, t0, t0 + interval '10 min', true);
  ASSERT res->>'state' = 'counted', 'RL1 first run counted';
  res := public.record_run('hh_ledger', 'run_1', 'kid_a', 'rt_1', true, t0, t0 + interval '10 min', true);
  PERFORM set_config('request.jwt.claim.sub', dad::text, true);
  res := public.record_run('hh_ledger', 'run_1', 'kid_a', 'rt_1', true, t0, t0 + interval '10 min', true);
  PERFORM public.record_run('hh_ledger', 'run_2', 'kid_a', 'rt_1', false, t0 + interval '10 min', t0 + interval '20 min', true);
  PERFORM public.record_run('hh_ledger', 'run_3', 'kid_b', 'rt_1', true, t0, t0 + interval '10 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 6 AND c.total_completions = 8, 'RL1/2 child totals';
  SELECT * INTO r FROM public.routines WHERE household_id = 'hh_ledger' AND id = 'rt_1';
  ASSERT r.on_time_completions = 4 AND r.total_completions = 6, 'RL2 routine totals';
  ASSERT (r.child_total_counts->>'kid_a')::int = 5 AND (r.child_total_counts->>'kid_b')::int = 1, 'RL2 per-child counts';

  v_failed := false;
  BEGIN
    PERFORM public.record_run('hh_ledger', 'run_1', 'kid_b', 'rt_1', true, t0, t0 + interval '10 min', true);
  EXCEPTION WHEN OTHERS THEN v_failed := true;
  END;
  ASSERT v_failed, 'RL1 same run ID for another child is refused';

  -- AC-RL3: overlapping run is held
  res := public.record_run('hh_ledger', 'run_overlap', 'kid_a', 'rt_1', true, t0 + interval '5 min', t0 + interval '15 min', true);
  ASSERT res->>'state' = 'held' AND res->>'hold_reason' = 'overlap', 'RL3 overlap held';

  -- AC-RL4: same run, different result, is held
  res := public.record_run('hh_ledger', 'run_2', 'kid_a', 'rt_1', true, t0 + interval '10 min', t0 + interval '20 min', true);
  ASSERT res->>'state' = 'held' AND res->>'hold_reason' = 'result_differs', 'RL4 different result held';
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 6 AND c.total_completions = 8, 'RL3/4 held entries change nothing';

  -- AC-RL5/8: every member reads held entries and requested statuses
  snap := public.get_household_snapshot('hh_ledger', ARRAY['run:run_1:1', 'missing']);
  ASSERT jsonb_array_length(snap->'held') = 2, 'RL5 snapshot lists held entries';
  ASSERT snap->'entry_states'->>'run:run_1:1' = 'counted', 'RL8 snapshot reports entry status';
  ASSERT NOT (snap->'entry_states' ? 'missing'), 'RL8 unknown entry absent';
  ASSERT jsonb_array_length(snap->'children') = 2, 'RL8 snapshot lists children';

  -- AC-RL6: replace for a different result, add for an overlap, decide once
  PERFORM public.resolve_entry('hh_ledger', 'run:run_2:1', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 7 AND c.total_completions = 8, 'RL6 accepted result replaces';
  PERFORM public.resolve_entry('hh_ledger', 'run:run_overlap:1', true);
  res := public.resolve_entry('hh_ledger', 'run:run_overlap:1', false);
  ASSERT res->>'state' = 'counted', 'RL6 later decision ignored';
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 8 AND c.total_completions = 9, 'RL6 accepted overlap adds';

  -- AC-RL1: resend after discard changes nothing
  res := public.record_run('hh_ledger', 'run_2', 'kid_a', 'rt_1', false, t0 + interval '10 min', t0 + interval '20 min', true);
  ASSERT res->>'state' = 'discarded', 'RL1 discarded run stays discarded';

  -- Bad times are held
  res := public.record_run('hh_ledger', 'run_future', 'kid_b', 'rt_1', true, now(), now() + interval '1 hour', false);
  ASSERT res->>'hold_reason' = 'bad_time', 'future finish held';
  PERFORM public.resolve_entry('hh_ledger', 'run:run_future:1', false);

  -- AC-RL15: excuse and undo are repeat safe
  PERFORM public.record_run('hh_ledger', 'run_late', 'kid_b', 'rt_1', false, t0 + interval '1 hour', t0 + interval '70 min', true);
  PERFORM public.set_run_excused('hh_ledger', 'run_late', true);
  PERFORM public.set_run_excused('hh_ledger', 'run_late', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 2 AND c.total_completions = 2, 'RL15 excused run earns one star';
  PERFORM public.set_run_excused('hh_ledger', 'run_late', false);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 1 AND c.total_completions = 2, 'RL15 undo';

  -- AC-RL9: adjustment applies its difference, clamps at zero, keeps other runs
  PERFORM public.adjust_stars('hh_ledger', 'adj_1', 'kid_a', -3, -3, '1|-3|5|fix|Mom');
  PERFORM public.adjust_stars('hh_ledger', 'adj_1', 'kid_a', -3, -3, '1|-3|5|fix|Mom');
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 5 AND c.total_completions = 6, 'RL9 adjustment applied once';
  ASSERT jsonb_array_length(c.star_adjustment_history) = 1, 'history appended once';
  PERFORM public.adjust_stars('hh_ledger', 'adj_2', 'kid_b', -50, -50, NULL);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 0 AND c.total_completions = 0, 'RL9 clamps at zero';

  -- AC-RL9/16: tree claim keeps unseen stars; second claim discarded; no hidden debt
  res := public.redeem_tree('hh_ledger', 'claim_1', 'kid_a', 1, 4, 5, 'grv_one|1735000000000|4|20|starlight_tree|Ice cream', false);
  ASSERT res->>'state' = 'counted', 'claim counted';
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_a';
  ASSERT c.on_time_completions = 1 AND c.total_completions = 1, 'RL9 unseen stars carry over';
  ASSERT c.tree_number = 2 AND jsonb_array_length(c.tree_grove_history) = 1, 'tree advanced';
  res := public.redeem_tree('hh_ledger', 'claim_2', 'kid_a', 1, 4, 5, 'grv_two|1735000000001|4|20|starlight_tree|Ice cream', false);
  ASSERT res->>'state' = 'discarded', 'RL9 second claim of same tree discarded';
  -- A claim that included a run which is later replaced must leave no debt
  INSERT INTO public.children (id, household_id, name) VALUES ('kid_c', 'hh_ledger', 'Cy');
  PERFORM public.record_run('hh_ledger', 'run_c', 'kid_c', 'rt_1', true, t0, t0 + interval '10 min', true);
  PERFORM public.record_run('hh_ledger', 'run_c', 'kid_c', 'rt_1', false, t0, t0 + interval '10 min', true);
  PERFORM public.redeem_tree('hh_ledger', 'claim_c', 'kid_c', 1, 1, 1, 'grv_c|1735000000000|1|20|tiny_seed|Park', false);
  PERFORM public.resolve_entry('hh_ledger', 'run:run_c:0', true);
  PERFORM public.record_run('hh_ledger', 'run_c2', 'kid_c', 'rt_1', true, t0 + interval '2 hour', t0 + interval '130 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_c';
  ASSERT c.on_time_completions = 1 AND c.total_completions = 1, 'RL16 next star counts after the claim';

  -- Found-on-one-phone stars are always held
  res := public.record_legacy('hh_ledger', 'legacy:dev1:kid_b', 'kid_b', 2, 2, '["grv_old|1700000000000|20|20|starlight_tree|Zoo"]'::jsonb);
  ASSERT res->>'state' = 'held' AND res->>'hold_reason' = 'legacy', 'legacy held';
  PERFORM public.resolve_entry('hh_ledger', 'legacy:dev1:kid_b', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 2 AND c.tree_number = 2 AND jsonb_array_length(c.tree_grove_history) = 1, 'RL6 accepted legacy adds';

  -- AC-RL18: an old app writing counters directly moves the opening balance
  UPDATE public.children SET on_time_completions = on_time_completions + 1, total_completions = total_completions + 1,
         opening_total = 999, opening_on_time = 999
   WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  PERFORM public.record_run('hh_ledger', 'run_5', 'kid_b', 'rt_1', true, t0 + interval '3 hour', t0 + interval '190 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 4 AND c.total_completions = 4, 'RL18 direct write and ledger both count';

  -- AC-RL14: delete and restore keeps counts once
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  PERFORM public.delete_entity_with_tombstone('hh_ledger', 'child', 'kid_b');
  v_failed := false;
  BEGIN
    PERFORM public.record_run('hh_ledger', 'run_gone', 'kid_b', 'rt_1', true, t0 + interval '4 hour', t0 + interval '250 min', true);
  EXCEPTION WHEN no_data_found THEN v_failed := true;
  END;
  ASSERT v_failed, 'run for a deleted child is refused';
  PERFORM public.clear_entity_tombstone('hh_ledger', 'child', 'kid_b');
  INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions, progress_revision)
  VALUES ('kid_b', 'hh_ledger', 'Ben', c.on_time_completions, c.total_completions, c.progress_revision);
  PERFORM public.record_run('hh_ledger', 'run_6', 'kid_b', 'rt_1', true, t0 + interval '5 hour', t0 + interval '310 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT c.on_time_completions = 5 AND c.total_completions = 5, 'RL14 restored counts once';

  -- Deleted routine: the child still gets the star
  res := public.record_run('hh_ledger', 'run_7', 'kid_b', 'rt_deleted', true, t0 + interval '6 hour', t0 + interval '370 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_ledger' AND id = 'kid_b';
  ASSERT res->>'state' = 'counted' AND c.on_time_completions = 6, 'deleted routine still earns';

  -- AC-RL20: members cannot write the ledger; outsiders cannot read or write
  v_failed := false;
  BEGIN
    INSERT INTO public.star_ledger (household_id, id, kind, state, child_id) VALUES ('hh_ledger', 'forged', 'adjust', 'counted', 'kid_a');
  EXCEPTION WHEN insufficient_privilege THEN v_failed := true;
  END;
  ASSERT v_failed, 'RL20 direct ledger insert refused';
  v_failed := false;
  BEGIN
    UPDATE public.star_ledger SET total_delta = 100 WHERE household_id = 'hh_ledger';
  EXCEPTION WHEN insufficient_privilege THEN v_failed := true;
  END;
  ASSERT v_failed, 'RL20 direct ledger update refused';
  PERFORM set_config('request.jwt.claim.sub', outsider::text, true);
  SELECT count(*) INTO v_count FROM public.star_ledger;
  ASSERT v_count = 0, 'outsider reads no ledger rows';
  v_failed := false;
  BEGIN
    PERFORM public.get_household_snapshot('hh_ledger', ARRAY[]::text[]);
  EXCEPTION WHEN OTHERS THEN v_failed := true;
  END;
  ASSERT v_failed, 'outsider snapshot refused';
  v_failed := false;
  BEGIN
    PERFORM public.adjust_stars('hh_ledger', 'adj_x', 'kid_a', 5, 5, NULL);
  EXCEPTION WHEN OTHERS THEN v_failed := true;
  END;
  ASSERT v_failed, 'outsider write refused';

  -- Account deletion clears the person but keeps the rows
  PERFORM set_config('request.jwt.claim.sub', dad::text, true);
  PERFORM public.delete_my_account_data();
  RESET ROLE;
  SELECT count(*) INTO v_count FROM public.star_ledger
   WHERE household_id = 'hh_ledger' AND (recorded_by = dad OR recorded_by_name = 'Dad' OR resolved_by = dad);
  ASSERT v_count = 0, 'deleted account is cleared from ledger';
  SELECT count(*) INTO v_count FROM public.star_ledger WHERE household_id = 'hh_ledger';
  ASSERT v_count > 10, 'ledger rows remain';
  DELETE FROM public.households WHERE id = 'hh_ledger';
  SELECT count(*) INTO v_count FROM public.star_ledger WHERE household_id = 'hh_ledger';
  ASSERT v_count = 0, 'household delete cascades ledger';

  RAISE NOTICE 'ALL STAR LEDGER INVARIANTS PASSED!';
END $$;
