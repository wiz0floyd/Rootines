-- Lockout of outdated apps (docs/features/run-log.md, AC-RL11 and AC-RL21).

\set ON_ERROR_STOP on

DO $$
DECLARE
  mom    uuid := 'cccccccc-0000-0000-0000-000000000001';
  c      public.children%ROWTYPE;
  r      public.routines%ROWTYPE;
  v_sql  text;
  v_msg  text;
BEGIN
  EXECUTE 'SET LOCAL ROLE authenticated';
  PERFORM set_config('request.jwt.claim.sub', mom::text, true);
  PERFORM public.create_household('hh_lock', 'Lock Family', 'LCK234', 'Mom');

  -- AC-RL21: new rows may still carry stars
  INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions)
  VALUES ('kid_l', 'hh_lock', 'Lou', 3, 4);
  INSERT INTO public.routines (id, household_id, created_by_user_id, title, segments, on_time_completions, total_completions)
  VALUES ('rt_l', 'hh_lock', mom, 'Morning', '[{"title":"Dress"}]'::jsonb, 2, 2);

  -- AC-RL11: every direct progress change is refused with a readable message
  FOREACH v_sql IN ARRAY ARRAY[
    'UPDATE public.children SET on_time_completions = 4, total_completions = 5',
    'UPDATE public.children SET total_completions = 5',
    'UPDATE public.children SET progress_revision = progress_revision + 1',
    'UPDATE public.children SET star_adjustment_history = ''["x"]''',
    'UPDATE public.children SET tree_grove_history = ''["grv_x|1|1|20|t|x"]''',
    'UPDATE public.children SET tree_number = 9',
    'UPDATE public.children SET opening_on_time = 9',
    'UPDATE public.children SET opening_total = 9',
    'UPDATE public.routines SET on_time_completions = 3, total_completions = 3',
    'UPDATE public.routines SET total_completions = 3',
    'UPDATE public.routines SET child_on_time_counts = ''{"kid_l":1}''',
    'UPDATE public.routines SET child_total_counts = ''{"kid_l":1}''',
    'UPDATE public.routines SET last_completed_on_time = NOT coalesce(last_completed_on_time, false)',
    'UPDATE public.routines SET last_completed_at = now()',
    'UPDATE public.routines SET opening_on_time = 9',
    'UPDATE public.routines SET opening_total = 9',
    'UPDATE public.routines SET opening_child_on_time = ''{"kid_l":9}''',
    'UPDATE public.routines SET opening_child_total = ''{"kid_l":9}''',
    -- an outdated app saves whole rows with upsert
    'INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions)
       VALUES (''kid_l'', ''hh_lock'', ''Lou'', 4, 5)
       ON CONFLICT (household_id, id) DO UPDATE
       SET on_time_completions = EXCLUDED.on_time_completions, total_completions = EXCLUDED.total_completions'
  ]
  LOOP
    v_msg := NULL;
    BEGIN
      EXECUTE v_sql || CASE WHEN v_sql LIKE 'UPDATE%' THEN ' WHERE household_id = ''hh_lock''' ELSE '' END;
    EXCEPTION WHEN insufficient_privilege THEN v_msg := SQLERRM;
    END;
    ASSERT v_msg LIKE '%out of date%', 'RL11 not refused: ' || v_sql;
  END LOOP;

  -- AC-RL21: settings edits, unchanged progress values and ledger writes work
  UPDATE public.children SET name = 'Louie', tree_incentive_title = 'Park', on_time_completions = 3
   WHERE household_id = 'hh_lock' AND id = 'kid_l';
  UPDATE public.routines SET title = 'Early', total_completions = 2
   WHERE household_id = 'hh_lock' AND id = 'rt_l';
  PERFORM public.record_run('hh_lock', 'run_l', 'kid_l', 'rt_l', true, now() - interval '20 min', now() - interval '10 min', true);
  SELECT * INTO c FROM public.children WHERE household_id = 'hh_lock' AND id = 'kid_l';
  ASSERT c.name = 'Louie' AND c.on_time_completions = 4 AND c.total_completions = 5, 'RL21 edit and run';
  SELECT * INTO r FROM public.routines WHERE household_id = 'hh_lock' AND id = 'rt_l';
  ASSERT r.title = 'Early' AND r.total_completions = 3, 'RL21 routine edit and run';

  RESET ROLE;
  DELETE FROM public.households WHERE id = 'hh_lock';
  RAISE NOTICE 'ALL LEDGER LOCKOUT INVARIANTS PASSED!';
END $$;
