-- Undoes 20261230000001_star_ledger_lockout.sql: direct counter writes move the opening balance again.
-- No rebase is needed: no direct write could have changed a counter while lockout was on.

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
  ELSE
    NEW.opening_on_time := OLD.opening_on_time + (NEW.on_time_completions - OLD.on_time_completions);
    NEW.opening_total := OLD.opening_total + (NEW.total_completions - OLD.total_completions);
    NEW.tree_number := OLD.tree_number + (
      SELECT count(*)::int FROM jsonb_array_elements_text(NEW.tree_grove_history) n(v)
       WHERE split_part(n.v, '|', 1) NOT IN (
         SELECT split_part(o.v, '|', 1) FROM jsonb_array_elements_text(OLD.tree_grove_history) o(v)));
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
  ELSE
    NEW.opening_on_time := OLD.opening_on_time + (NEW.on_time_completions - OLD.on_time_completions);
    NEW.opening_total := OLD.opening_total + (NEW.total_completions - OLD.total_completions);
    NEW.opening_child_on_time := public.ledger_add_counts(OLD.opening_child_on_time,
      public.ledger_add_counts(NEW.child_on_time_counts, OLD.child_on_time_counts, -1), 1);
    NEW.opening_child_total := public.ledger_add_counts(OLD.opening_child_total,
      public.ledger_add_counts(NEW.child_total_counts, OLD.child_total_counts, -1), 1);
  END IF;
  RETURN NEW;
END $$;

COMMIT;
