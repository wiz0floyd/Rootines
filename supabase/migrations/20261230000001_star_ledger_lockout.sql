-- Rootines — lock out outdated apps (docs/plans/star-ledger.md, PR C).
-- Stars change only through the ledger functions. Inserting a new child or routine and editing
-- names or settings still work. Apply only after every family phone runs the ledger app.
-- Rollback: supabase/scripts/rollback_ledger_lockout.sql

BEGIN;

CREATE OR REPLACE FUNCTION public.children_ledger_compat()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_on    int;
  v_total int;
BEGIN
  IF current_setting('rootines.ledger_write', true) = 'on' THEN RETURN NEW; END IF;

  IF TG_OP = 'INSERT' THEN
    -- A restored child already has ledger entries: do not count them twice.
    SELECT coalesce(sum(on_time_delta), 0), coalesce(sum(total_delta), 0)
      INTO v_on, v_total
      FROM public.star_ledger
     WHERE household_id = NEW.household_id AND child_id = NEW.id AND state = 'counted';
    NEW.opening_on_time := NEW.on_time_completions - v_on;
    NEW.opening_total := NEW.total_completions - v_total;
    NEW.tree_number := greatest(
      1 + jsonb_array_length(NEW.tree_grove_history),
      coalesce((SELECT max(tree_number) + 1 FROM public.star_ledger
                 WHERE household_id = NEW.household_id AND child_id = NEW.id
                   AND kind = 'redeem' AND state = 'counted'), 1));
  ELSIF (
      NEW.on_time_completions,
      NEW.total_completions,
      NEW.progress_revision,
      NEW.star_adjustment_history,
      NEW.tree_grove_history,
      NEW.tree_number,
      NEW.opening_on_time,
      NEW.opening_total
    ) IS DISTINCT FROM (
      OLD.on_time_completions,
      OLD.total_completions,
      OLD.progress_revision,
      OLD.star_adjustment_history,
      OLD.tree_grove_history,
      OLD.tree_number,
      OLD.opening_on_time,
      OLD.opening_total
    ) THEN
    RAISE EXCEPTION 'This version of Rootines is out of date. Close and reopen the app to update.'
      USING ERRCODE = 'insufficient_privilege';
  END IF;
  RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION public.routines_ledger_compat()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_on        int;
  v_total     int;
  v_child_on  jsonb;
  v_child_tot jsonb;
BEGIN
  IF current_setting('rootines.ledger_write', true) = 'on' THEN RETURN NEW; END IF;

  IF TG_OP = 'INSERT' THEN
    SELECT coalesce(sum(o), 0), coalesce(sum(t), 0),
           coalesce(jsonb_object_agg(child_id, o), '{}'::jsonb),
           coalesce(jsonb_object_agg(child_id, t), '{}'::jsonb)
      INTO v_on, v_total, v_child_on, v_child_tot
      FROM (SELECT child_id, sum(on_time_delta)::int AS o, sum(total_delta)::int AS t
              FROM public.star_ledger
             WHERE household_id = NEW.household_id AND routine_id = NEW.id
               AND kind = 'run' AND state = 'counted'
             GROUP BY child_id) s;
    NEW.opening_on_time := NEW.on_time_completions - v_on;
    NEW.opening_total := NEW.total_completions - v_total;
    NEW.opening_child_on_time := public.ledger_add_counts(NEW.child_on_time_counts, v_child_on, -1);
    NEW.opening_child_total := public.ledger_add_counts(NEW.child_total_counts, v_child_tot, -1);
  ELSIF (
      NEW.on_time_completions,
      NEW.total_completions,
      NEW.child_on_time_counts,
      NEW.child_total_counts,
      NEW.last_completed_on_time,
      NEW.last_completed_at,
      NEW.opening_on_time,
      NEW.opening_total,
      NEW.opening_child_on_time,
      NEW.opening_child_total
    ) IS DISTINCT FROM (
      OLD.on_time_completions,
      OLD.total_completions,
      OLD.child_on_time_counts,
      OLD.child_total_counts,
      OLD.last_completed_on_time,
      OLD.last_completed_at,
      OLD.opening_on_time,
      OLD.opening_total,
      OLD.opening_child_on_time,
      OLD.opening_child_total
    ) THEN
    RAISE EXCEPTION 'This version of Rootines is out of date. Close and reopen the app to update.'
      USING ERRCODE = 'insufficient_privilege';
  END IF;
  RETURN NEW;
END $$;

COMMIT;
