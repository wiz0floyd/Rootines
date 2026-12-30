-- Runs after supabase/scripts/rollback_ledger_lockout.sql (AC-RL22).

\set ON_ERROR_STOP on

DO $$
DECLARE
  mom uuid := 'dddddddd-0000-0000-0000-000000000001';
  c   public.children%ROWTYPE;
  r   public.routines%ROWTYPE;
BEGIN
  EXECUTE 'SET LOCAL ROLE authenticated';
  PERFORM set_config('request.jwt.claim.sub', mom::text, true);
  PERFORM public.create_household('hh_back', 'Back Family', 'BCK234', 'Mom');
  INSERT INTO public.children (id, household_id, name, on_time_completions, total_completions)
  VALUES ('kid_b', 'hh_back', 'Bo', 3, 3);
  INSERT INTO public.routines (id, household_id, created_by_user_id, title, segments)
  VALUES ('rt_b', 'hh_back', mom, 'Morning', '[{"title":"Dress"}]'::jsonb);

  UPDATE public.children SET on_time_completions = 4, total_completions = 4
   WHERE household_id = 'hh_back' AND id = 'kid_b';
  UPDATE public.routines SET on_time_completions = 1, total_completions = 1
   WHERE household_id = 'hh_back' AND id = 'rt_b';
  PERFORM public.record_run('hh_back', 'run_b', 'kid_b', 'rt_b', true, now() - interval '20 min', now() - interval '10 min', true);

  SELECT * INTO c FROM public.children WHERE household_id = 'hh_back' AND id = 'kid_b';
  ASSERT c.opening_total = 4 AND c.total_completions = 5 AND c.on_time_completions = 5, 'RL22 child';
  SELECT * INTO r FROM public.routines WHERE household_id = 'hh_back' AND id = 'rt_b';
  ASSERT r.opening_total = 1 AND r.total_completions = 2, 'RL22 routine';

  RESET ROLE;
  DELETE FROM public.households WHERE id = 'hh_back';
  RAISE NOTICE 'LOCKOUT ROLLBACK INVARIANTS PASSED!';
END $$;
