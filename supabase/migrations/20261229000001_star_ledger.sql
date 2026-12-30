-- Rootines — server-side star ledger (docs/plans/star-ledger.md, PR A)
-- counter = opening balance + counted ledger entries.
-- Direct counter writes from the current app keep working: they move the opening balance.
-- Rollback: disabling the *_ledger_compat triggers makes opening balances stale; rebase them
-- (opening = counter - counted entries) before re-enabling.

BEGIN;

-- ============================================================================
-- 1. Ledger table
-- ============================================================================

CREATE TABLE public.star_ledger (
  household_id     text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  id               text NOT NULL CHECK (char_length(id) BETWEEN 1 AND 200),
  kind             text NOT NULL CHECK (kind IN ('run', 'adjust', 'redeem', 'legacy')),
  state            text NOT NULL CHECK (state IN ('counted', 'held', 'discarded')),
  child_id         text NOT NULL,
  routine_id       text,
  run_id           text CHECK (run_id IS NULL OR char_length(run_id) BETWEEN 1 AND 128),
  on_time_delta    int NOT NULL DEFAULT 0,
  total_delta      int NOT NULL DEFAULT 0,
  on_time          boolean,
  excused          boolean NOT NULL DEFAULT false,
  started_at       timestamptz,
  finished_at      timestamptz,
  clock_calibrated boolean,
  tree_number      int,
  grove_entries    jsonb NOT NULL DEFAULT '[]'::jsonb
                   CHECK (jsonb_typeof(grove_entries) = 'array' AND jsonb_array_length(grove_entries) <= 50),
  hold_reason      text CHECK (hold_reason IN ('overlap', 'result_differs', 'bad_time', 'legacy')),
  recorded_by      uuid,
  recorded_by_name text,
  resolved_by      uuid,
  resolved_by_name text,
  resolved_at      timestamptz,
  created_at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, id),
  CHECK (kind <> 'run' OR (run_id IS NOT NULL AND routine_id IS NOT NULL
         AND started_at IS NOT NULL AND finished_at IS NOT NULL AND on_time IS NOT NULL))
);

CREATE UNIQUE INDEX star_ledger_one_counted_run
  ON public.star_ledger (household_id, run_id) WHERE kind = 'run' AND state = 'counted';
CREATE INDEX idx_star_ledger_child ON public.star_ledger (household_id, child_id);
CREATE INDEX idx_star_ledger_routine ON public.star_ledger (household_id, routine_id);
CREATE INDEX idx_star_ledger_run ON public.star_ledger (household_id, run_id);

ALTER TABLE public.star_ledger ENABLE ROW LEVEL SECURITY;
CREATE POLICY star_ledger_member_select ON public.star_ledger
  FOR SELECT TO authenticated USING (public.is_household_member(household_id));
REVOKE ALL ON public.star_ledger FROM PUBLIC, anon, authenticated;
GRANT SELECT ON public.star_ledger TO authenticated;

-- ============================================================================
-- 2. Opening balances (today's counters, so no existing stars change)
-- ============================================================================

ALTER TABLE public.children
  ADD COLUMN opening_on_time int NOT NULL DEFAULT 0,
  ADD COLUMN opening_total   int NOT NULL DEFAULT 0,
  ADD COLUMN tree_number     int NOT NULL DEFAULT 1;

ALTER TABLE public.routines
  ADD COLUMN opening_on_time       int NOT NULL DEFAULT 0,
  ADD COLUMN opening_total         int NOT NULL DEFAULT 0,
  ADD COLUMN opening_child_on_time jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN opening_child_total   jsonb NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE public.children DISABLE TRIGGER trg_children_monotonic;
UPDATE public.children
   SET opening_on_time = on_time_completions,
       opening_total = total_completions,
       tree_number = 1 + jsonb_array_length(tree_grove_history);
ALTER TABLE public.children ENABLE TRIGGER trg_children_monotonic;

ALTER TABLE public.routines DISABLE TRIGGER trg_routines_monotonic;
UPDATE public.routines
   SET opening_on_time = on_time_completions,
       opening_total = total_completions,
       opening_child_on_time = child_on_time_counts,
       opening_child_total = child_total_counts;
ALTER TABLE public.routines ENABLE TRIGGER trg_routines_monotonic;

-- ============================================================================
-- 3. Counter guards: ledger recalculation may lower counters
-- ============================================================================

CREATE OR REPLACE FUNCTION public.enforce_child_progress_monotonic()
RETURNS trigger LANGUAGE plpgsql SET search_path = public AS $$
BEGIN
  IF current_setting('rootines.ledger_write', true) = 'on' THEN
    NEW.updated_at := now();
    RETURN NEW;
  END IF;

  IF NEW.progress_revision < OLD.progress_revision THEN
    RAISE EXCEPTION 'Child progress_revision cannot regress (% < %)', NEW.progress_revision, OLD.progress_revision;
  END IF;

  IF NEW.progress_revision = OLD.progress_revision THEN
    IF NEW.total_completions < OLD.total_completions OR NEW.on_time_completions < OLD.on_time_completions THEN
      RAISE EXCEPTION 'Growing Tree progress cannot decrease without incrementing progress_revision';
    END IF;
    IF (NEW.total_completions - OLD.total_completions) < (NEW.on_time_completions - OLD.on_time_completions) THEN
      RAISE EXCEPTION 'on_time_completions delta cannot exceed total_completions delta at same progress_revision';
    END IF;
  END IF;

  NEW.updated_at := now();
  RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION public.enforce_routine_progress_monotonic()
RETURNS trigger LANGUAGE plpgsql SET search_path = public AS $$
BEGIN
  IF current_setting('rootines.ledger_write', true) = 'on' THEN
    NEW.updated_at := now();
    RETURN NEW;
  END IF;

  IF NEW.total_completions < OLD.total_completions OR NEW.on_time_completions < OLD.on_time_completions THEN
    RAISE EXCEPTION 'Routine completion counts cannot decrease';
  END IF;
  IF (NEW.total_completions - OLD.total_completions) < (NEW.on_time_completions - OLD.on_time_completions) THEN
    RAISE EXCEPTION 'Routine on_time delta cannot exceed total_completions delta';
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END $$;

-- ============================================================================
-- 4. Compatibility triggers: direct counter writes move the opening balance
-- ============================================================================

-- a + sign * b, key by key, for {child_id: count} maps.
CREATE FUNCTION public.ledger_add_counts(a jsonb, b jsonb, sign int)
RETURNS jsonb LANGUAGE sql IMMUTABLE SET search_path = public AS $$
  SELECT coalesce(jsonb_object_agg(k, v), '{}'::jsonb)
  FROM (
    SELECT k, sum(v)::int AS v
    FROM (
      SELECT key AS k, CASE WHEN value ~ '^-?\d{1,9}$' THEN value::int ELSE 0 END AS v
      FROM jsonb_each_text(a)
      UNION ALL
      SELECT key, sign * CASE WHEN value ~ '^-?\d{1,9}$' THEN value::int ELSE 0 END
      FROM jsonb_each_text(b)
    ) u
    GROUP BY k
  ) g;
$$;

CREATE FUNCTION public.children_ledger_compat()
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

CREATE TRIGGER trg_children_ledger_compat
BEFORE INSERT OR UPDATE ON public.children
FOR EACH ROW EXECUTE FUNCTION public.children_ledger_compat();

CREATE FUNCTION public.routines_ledger_compat()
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

CREATE TRIGGER trg_routines_ledger_compat
BEFORE INSERT OR UPDATE ON public.routines
FOR EACH ROW EXECUTE FUNCTION public.routines_ledger_compat();

-- ============================================================================
-- 5. Internal helpers (not callable by clients)
-- ============================================================================

-- Membership check plus one writer per household. NO KEY UPDATE does not block
-- the foreign-key locks taken by ordinary child and routine writes.
CREATE FUNCTION public.ledger_begin(p_household_id text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF auth.uid() IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;
  PERFORM 1 FROM public.households WHERE id = p_household_id FOR NO KEY UPDATE;
END $$;

CREATE FUNCTION public.ledger_actor_name(p_household_id text)
RETURNS text LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT display_name FROM public.household_members
   WHERE household_id = p_household_id AND user_id = auth.uid();
$$;

CREATE FUNCTION public.ledger_entry_json(p_household_id text, p_entry_id text)
RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT to_jsonb(l) FROM public.star_ledger l WHERE household_id = p_household_id AND id = p_entry_id;
$$;

-- Newest first, capped.
CREATE FUNCTION public.ledger_prepend(p_list jsonb, p_entry text, p_max int)
RETURNS jsonb LANGUAGE sql IMMUTABLE SET search_path = public AS $$
  SELECT CASE WHEN p_entry IS NULL THEN p_list ELSE (
    SELECT jsonb_agg(v ORDER BY ord)
      FROM (SELECT to_jsonb(p_entry) AS v, 0::bigint AS ord
            UNION ALL
            SELECT value, ordinality FROM jsonb_array_elements(p_list) WITH ORDINALITY) x
     WHERE ord < p_max)
  END;
$$;

CREATE FUNCTION public.ledger_recalc_child(p_household_id text, p_child_id text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  c            public.children%ROWTYPE;
  v_sum_on     int;
  v_sum_total  int;
  v_on         int;
  v_total      int;
  v_open_on    int;
  v_open_total int;
BEGIN
  SELECT * INTO c FROM public.children
   WHERE household_id = p_household_id AND id = p_child_id FOR UPDATE;
  IF NOT FOUND THEN RETURN; END IF;

  SELECT coalesce(sum(on_time_delta), 0), coalesce(sum(total_delta), 0)
    INTO v_sum_on, v_sum_total
    FROM public.star_ledger
   WHERE household_id = p_household_id AND child_id = p_child_id AND state = 'counted';

  v_open_on := c.opening_on_time;
  v_open_total := c.opening_total;
  v_on := v_open_on + v_sum_on;
  v_total := v_open_total + v_sum_total;

  -- No hidden debt: raise the opening balance instead of going below zero.
  IF v_on < 0 THEN
    v_open_on := v_open_on - v_on;
    v_on := 0;
  END IF;
  IF v_total < v_on THEN
    v_open_total := v_open_total + (v_on - v_total);
    v_total := v_on;
  END IF;
  v_total := least(v_total, 100000);
  v_on := least(v_on, v_total);

  PERFORM set_config('rootines.ledger_write', 'on', true);
  UPDATE public.children
     SET opening_on_time = v_open_on,
         opening_total = v_open_total,
         on_time_completions = v_on,
         total_completions = v_total,
         -- Anything but a plain increase must win over older merge code.
         progress_revision = c.progress_revision + CASE
           WHEN v_on >= c.on_time_completions
            AND (v_total - c.total_completions) >= (v_on - c.on_time_completions) THEN 0
           ELSE 1 END
   WHERE household_id = p_household_id AND id = p_child_id;
  PERFORM set_config('rootines.ledger_write', '', true);
END $$;

CREATE FUNCTION public.ledger_recalc_routine(p_household_id text, p_routine_id text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  r           public.routines%ROWTYPE;
  v_sum_on    int;
  v_sum_total int;
  v_child_on  jsonb;
  v_child_tot jsonb;
  v_total     int;
  v_on        int;
  v_last_at   timestamptz;
  v_last_on   boolean;
BEGIN
  SELECT * INTO r FROM public.routines
   WHERE household_id = p_household_id AND id = p_routine_id FOR UPDATE;
  IF NOT FOUND THEN RETURN; END IF;

  SELECT coalesce(sum(o), 0), coalesce(sum(t), 0),
         coalesce(jsonb_object_agg(child_id, o), '{}'::jsonb),
         coalesce(jsonb_object_agg(child_id, t), '{}'::jsonb)
    INTO v_sum_on, v_sum_total, v_child_on, v_child_tot
    FROM (SELECT child_id, sum(on_time_delta)::int AS o, sum(total_delta)::int AS t
            FROM public.star_ledger
           WHERE household_id = p_household_id AND routine_id = p_routine_id
             AND kind = 'run' AND state = 'counted'
           GROUP BY child_id) s;

  SELECT finished_at, on_time OR excused INTO v_last_at, v_last_on
    FROM public.star_ledger
   WHERE household_id = p_household_id AND routine_id = p_routine_id
     AND kind = 'run' AND state = 'counted'
   ORDER BY finished_at DESC
   LIMIT 1;

  v_total := least(greatest(r.opening_total + v_sum_total, 0), 100000);
  v_on := least(greatest(r.opening_on_time + v_sum_on, 0), v_total);

  PERFORM set_config('rootines.ledger_write', 'on', true);
  UPDATE public.routines
     SET on_time_completions = v_on,
         total_completions = v_total,
         child_on_time_counts = public.ledger_add_counts(r.opening_child_on_time, v_child_on, 1),
         child_total_counts = public.ledger_add_counts(r.opening_child_total, v_child_tot, 1),
         last_completed_at = CASE WHEN v_last_at >= coalesce(r.last_completed_at, v_last_at)
                                  THEN v_last_at ELSE r.last_completed_at END,
         last_completed_on_time = CASE WHEN v_last_at >= coalesce(r.last_completed_at, v_last_at)
                                       THEN v_last_on ELSE r.last_completed_on_time END
   WHERE household_id = p_household_id AND id = p_routine_id;
  PERFORM set_config('rootines.ledger_write', '', true);
END $$;

-- Recalculate everything touched by any entry of one run.
CREATE FUNCTION public.ledger_recalc_run(p_household_id text, p_run_id text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_rec record;
BEGIN
  FOR v_rec IN
    SELECT DISTINCT child_id, routine_id FROM public.star_ledger
     WHERE household_id = p_household_id AND run_id = p_run_id
  LOOP
    PERFORM public.ledger_recalc_child(p_household_id, v_rec.child_id);
    PERFORM public.ledger_recalc_routine(p_household_id, v_rec.routine_id);
  END LOOP;
END $$;

CREATE FUNCTION public.ledger_require_child(p_household_id text, p_child_id text)
RETURNS public.children LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  c public.children%ROWTYPE;
BEGIN
  SELECT * INTO c FROM public.children
   WHERE household_id = p_household_id AND id = p_child_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Child % no longer exists', p_child_id USING ERRCODE = 'no_data_found';
  END IF;
  RETURN c;
END $$;

-- ============================================================================
-- 6. Client functions
-- ============================================================================

CREATE FUNCTION public.record_run(
  p_household_id text,
  p_run_id text,
  p_child_id text,
  p_routine_id text,
  p_on_time boolean,
  p_started_at timestamptz,
  p_finished_at timestamptz,
  p_clock_calibrated boolean DEFAULT true
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_id     text := 'run:' || p_run_id || ':' || CASE WHEN p_on_time THEN '1' ELSE '0' END;
  v_reason text;
BEGIN
  PERFORM public.ledger_begin(p_household_id);

  IF EXISTS (SELECT 1 FROM public.star_ledger
              WHERE household_id = p_household_id AND run_id = p_run_id AND child_id <> p_child_id) THEN
    RAISE EXCEPTION 'Run % belongs to another child', p_run_id;
  END IF;
  IF EXISTS (SELECT 1 FROM public.star_ledger WHERE household_id = p_household_id AND id = v_id) THEN
    RETURN public.ledger_entry_json(p_household_id, v_id);
  END IF;
  PERFORM public.ledger_require_child(p_household_id, p_child_id);

  v_reason := CASE
    WHEN EXISTS (SELECT 1 FROM public.star_ledger
                  WHERE household_id = p_household_id AND run_id = p_run_id) THEN 'result_differs'
    WHEN p_finished_at > now() + interval '5 minutes' OR p_finished_at < p_started_at THEN 'bad_time'
    WHEN EXISTS (SELECT 1 FROM public.star_ledger
                  WHERE household_id = p_household_id AND child_id = p_child_id
                    AND routine_id = p_routine_id AND kind = 'run' AND state = 'counted'
                    AND started_at < p_finished_at AND p_started_at < finished_at) THEN 'overlap'
  END;

  INSERT INTO public.star_ledger (
    household_id, id, kind, state, child_id, routine_id, run_id, on_time_delta, total_delta,
    on_time, started_at, finished_at, clock_calibrated, hold_reason, recorded_by, recorded_by_name
  ) VALUES (
    p_household_id, v_id, 'run', CASE WHEN v_reason IS NULL THEN 'counted' ELSE 'held' END,
    p_child_id, p_routine_id, p_run_id, CASE WHEN p_on_time THEN 1 ELSE 0 END, 1,
    p_on_time, p_started_at, p_finished_at, p_clock_calibrated, v_reason,
    auth.uid(), public.ledger_actor_name(p_household_id)
  );

  IF v_reason IS NULL THEN
    PERFORM public.ledger_recalc_run(p_household_id, p_run_id);
  END IF;
  RETURN public.ledger_entry_json(p_household_id, v_id);
END $$;

-- Latest value wins, so an excused star can be undone.
CREATE FUNCTION public.set_run_excused(
  p_household_id text,
  p_run_id text,
  p_excused boolean
) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
  PERFORM public.ledger_begin(p_household_id);

  UPDATE public.star_ledger
     SET excused = p_excused,
         on_time_delta = CASE WHEN on_time OR p_excused THEN 1 ELSE 0 END
   WHERE household_id = p_household_id AND run_id = p_run_id AND kind = 'run';
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Run % is not recorded', p_run_id USING ERRCODE = 'no_data_found';
  END IF;

  PERFORM public.ledger_recalc_run(p_household_id, p_run_id);
END $$;

-- Applies the difference from what the parent saw, never going below zero.
CREATE FUNCTION public.adjust_stars(
  p_household_id text,
  p_entry_id text,
  p_child_id text,
  p_on_time_delta int,
  p_total_delta int,
  p_history_entry text DEFAULT NULL
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  c       public.children%ROWTYPE;
  v_on    int;
  v_total int;
BEGIN
  PERFORM public.ledger_begin(p_household_id);
  IF p_entry_id LIKE 'run:%' THEN RAISE EXCEPTION 'Reserved entry ID'; END IF;
  IF EXISTS (SELECT 1 FROM public.star_ledger WHERE household_id = p_household_id AND id = p_entry_id) THEN
    RETURN public.ledger_entry_json(p_household_id, p_entry_id);
  END IF;
  c := public.ledger_require_child(p_household_id, p_child_id);

  v_on := greatest(c.on_time_completions + p_on_time_delta, 0);
  v_total := greatest(c.total_completions + p_total_delta, v_on);

  INSERT INTO public.star_ledger (
    household_id, id, kind, state, child_id, on_time_delta, total_delta, recorded_by, recorded_by_name
  ) VALUES (
    p_household_id, p_entry_id, 'adjust', 'counted', p_child_id,
    v_on - c.on_time_completions, v_total - c.total_completions,
    auth.uid(), public.ledger_actor_name(p_household_id)
  );

  PERFORM set_config('rootines.ledger_write', 'on', true);
  UPDATE public.children
     SET star_adjustment_history = public.ledger_prepend(star_adjustment_history, p_history_entry, 10)
   WHERE household_id = p_household_id AND id = p_child_id;
  PERFORM set_config('rootines.ledger_write', '', true);

  PERFORM public.ledger_recalc_child(p_household_id, p_child_id);
  RETURN public.ledger_entry_json(p_household_id, p_entry_id);
END $$;

-- Removes the stars the parent saw. A second claim of the same tree is discarded.
CREATE FUNCTION public.redeem_tree(
  p_household_id text,
  p_entry_id text,
  p_child_id text,
  p_tree_number int,
  p_seen_on_time int,
  p_seen_total int,
  p_grove_entry text,
  p_keep_incentive boolean DEFAULT false,
  p_history_entry text DEFAULT NULL
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  c       public.children%ROWTYPE;
  v_on    int;
  v_total int;
BEGIN
  PERFORM public.ledger_begin(p_household_id);
  IF p_entry_id LIKE 'run:%' THEN RAISE EXCEPTION 'Reserved entry ID'; END IF;
  IF EXISTS (SELECT 1 FROM public.star_ledger WHERE household_id = p_household_id AND id = p_entry_id) THEN
    RETURN public.ledger_entry_json(p_household_id, p_entry_id);
  END IF;
  c := public.ledger_require_child(p_household_id, p_child_id);

  IF p_tree_number <> c.tree_number THEN
    INSERT INTO public.star_ledger (
      household_id, id, kind, state, child_id, tree_number, recorded_by, recorded_by_name
    ) VALUES (
      p_household_id, p_entry_id, 'redeem', 'discarded', p_child_id, p_tree_number,
      auth.uid(), public.ledger_actor_name(p_household_id)
    );
    RETURN public.ledger_entry_json(p_household_id, p_entry_id);
  END IF;

  v_on := c.on_time_completions - least(greatest(p_seen_on_time, 0), c.on_time_completions);
  v_total := greatest(c.total_completions - least(greatest(p_seen_total, 0), c.total_completions), v_on);

  INSERT INTO public.star_ledger (
    household_id, id, kind, state, child_id, on_time_delta, total_delta, tree_number,
    grove_entries, recorded_by, recorded_by_name
  ) VALUES (
    p_household_id, p_entry_id, 'redeem', 'counted', p_child_id,
    v_on - c.on_time_completions, v_total - c.total_completions, p_tree_number,
    jsonb_build_array(p_grove_entry), auth.uid(), public.ledger_actor_name(p_household_id)
  );

  PERFORM set_config('rootines.ledger_write', 'on', true);
  UPDATE public.children
     SET tree_number = tree_number + 1,
         tree_grove_history = public.ledger_prepend(tree_grove_history, p_grove_entry, 50),
         tree_incentive_title = CASE WHEN p_keep_incentive THEN tree_incentive_title ELSE '' END,
         star_adjustment_history = public.ledger_prepend(star_adjustment_history, p_history_entry, 10)
   WHERE household_id = p_household_id AND id = p_child_id;
  PERFORM set_config('rootines.ledger_write', '', true);

  PERFORM public.ledger_recalc_child(p_household_id, p_child_id);
  RETURN public.ledger_entry_json(p_household_id, p_entry_id);
END $$;

-- Stars found on one phone only. Always waits for a parent.
CREATE FUNCTION public.record_legacy(
  p_household_id text,
  p_entry_id text,
  p_child_id text,
  p_on_time_delta int,
  p_total_delta int,
  p_grove_entries jsonb DEFAULT '[]'::jsonb
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
  PERFORM public.ledger_begin(p_household_id);
  IF p_entry_id LIKE 'run:%' THEN RAISE EXCEPTION 'Reserved entry ID'; END IF;
  IF EXISTS (SELECT 1 FROM public.star_ledger WHERE household_id = p_household_id AND id = p_entry_id) THEN
    RETURN public.ledger_entry_json(p_household_id, p_entry_id);
  END IF;
  PERFORM public.ledger_require_child(p_household_id, p_child_id);

  INSERT INTO public.star_ledger (
    household_id, id, kind, state, child_id, on_time_delta, total_delta, grove_entries,
    hold_reason, recorded_by, recorded_by_name
  ) VALUES (
    p_household_id, p_entry_id, 'legacy', 'held', p_child_id, p_on_time_delta, p_total_delta,
    p_grove_entries, 'legacy', auth.uid(), public.ledger_actor_name(p_household_id)
  );
  RETURN public.ledger_entry_json(p_household_id, p_entry_id);
END $$;

-- First decision wins.
CREATE FUNCTION public.resolve_entry(
  p_household_id text,
  p_entry_id text,
  p_accept boolean
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  e       public.star_ledger%ROWTYPE;
  c       public.children%ROWTYPE;
  v_on    int;
  v_total int;
  v_grove jsonb;
  v_added int;
BEGIN
  PERFORM public.ledger_begin(p_household_id);

  SELECT * INTO e FROM public.star_ledger WHERE household_id = p_household_id AND id = p_entry_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Entry % not found', p_entry_id USING ERRCODE = 'no_data_found';
  END IF;
  IF e.state <> 'held' THEN
    RETURN public.ledger_entry_json(p_household_id, p_entry_id);
  END IF;

  IF p_accept THEN
    c := public.ledger_require_child(p_household_id, e.child_id);
    IF e.kind = 'run' THEN
      -- A different result replaces the counted one.
      UPDATE public.star_ledger SET state = 'discarded'
       WHERE household_id = p_household_id AND run_id = e.run_id AND state = 'counted';
    ELSIF e.kind = 'legacy' THEN
      v_on := greatest(c.on_time_completions + e.on_time_delta, 0);
      v_total := greatest(c.total_completions + e.total_delta, v_on);
      UPDATE public.star_ledger
         SET on_time_delta = v_on - c.on_time_completions,
             total_delta = v_total - c.total_completions
       WHERE household_id = p_household_id AND id = p_entry_id;

      SELECT coalesce(jsonb_agg(n.v ORDER BY n.ord), '[]'::jsonb), count(*)::int
        INTO v_grove, v_added
        FROM jsonb_array_elements(e.grove_entries) WITH ORDINALITY n(v, ord)
       WHERE split_part(n.v #>> '{}', '|', 1) NOT IN (
         SELECT split_part(o.v, '|', 1) FROM jsonb_array_elements_text(c.tree_grove_history) o(v));

      PERFORM set_config('rootines.ledger_write', 'on', true);
      UPDATE public.children
         SET tree_number = tree_number + v_added,
             tree_grove_history = (
               SELECT coalesce(jsonb_agg(value ORDER BY ordinality), '[]'::jsonb)
                 FROM jsonb_array_elements(tree_grove_history || v_grove) WITH ORDINALITY
                WHERE ordinality <= 50)
       WHERE household_id = p_household_id AND id = e.child_id;
      PERFORM set_config('rootines.ledger_write', '', true);
    END IF;
  END IF;

  UPDATE public.star_ledger
     SET state = CASE WHEN p_accept THEN 'counted' ELSE 'discarded' END,
         resolved_by = auth.uid(),
         resolved_by_name = public.ledger_actor_name(p_household_id),
         resolved_at = now()
   WHERE household_id = p_household_id AND id = p_entry_id;

  IF p_accept THEN
    IF e.kind = 'run' THEN
      PERFORM public.ledger_recalc_run(p_household_id, e.run_id);
    ELSE
      PERFORM public.ledger_recalc_child(p_household_id, e.child_id);
    END IF;
  END IF;
  RETURN public.ledger_entry_json(p_household_id, p_entry_id);
END $$;

-- Household data, held entries and requested entry statuses from one snapshot.
CREATE FUNCTION public.get_household_snapshot(
  p_household_id text,
  p_entry_ids text[] DEFAULT '{}'::text[]
) RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF auth.uid() IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;

  RETURN jsonb_build_object(
    'children', (SELECT coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) FROM public.children x WHERE household_id = p_household_id),
    'routines', (SELECT coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) FROM public.routines x WHERE household_id = p_household_id),
    'custom_icons', (SELECT coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) FROM public.custom_icons x WHERE household_id = p_household_id),
    'delete_register', (SELECT coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) FROM public.delete_register x WHERE household_id = p_household_id),
    'active_sessions', (SELECT coalesce(jsonb_agg(to_jsonb(x)), '[]'::jsonb) FROM public.active_sessions x WHERE household_id = p_household_id),
    'held', (SELECT coalesce(jsonb_agg(to_jsonb(x) ORDER BY x.created_at, x.id), '[]'::jsonb) FROM public.star_ledger x
              WHERE household_id = p_household_id AND state = 'held'),
    'entry_states', (SELECT coalesce(jsonb_object_agg(id, state), '{}'::jsonb) FROM public.star_ledger
                      WHERE household_id = p_household_id AND id = ANY (p_entry_ids))
  );
END $$;

-- ============================================================================
-- 7. Account deletion also clears the person from ledger rows that remain
-- ============================================================================

CREATE OR REPLACE FUNCTION public.delete_my_account_data()
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid          uuid := auth.uid();
  v_hh_id        text;
  v_owner_id     uuid;
  v_member_cnt   int;
  v_new_owner_id uuid;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Not authenticated'; END IF;

  -- Includes households the person has already left.
  UPDATE public.star_ledger SET recorded_by = NULL, recorded_by_name = NULL WHERE recorded_by = v_uid;
  UPDATE public.star_ledger SET resolved_by = NULL, resolved_by_name = NULL WHERE resolved_by = v_uid;

  FOR v_hh_id IN
    SELECT hm.household_id
    FROM public.household_members hm
    WHERE hm.user_id = v_uid
  LOOP
    SELECT owner_id INTO v_owner_id
    FROM public.households
    WHERE id = v_hh_id
    FOR UPDATE;

    IF NOT FOUND THEN
      CONTINUE;
    END IF;

    SELECT count(*) INTO v_member_cnt
    FROM public.household_members
    WHERE household_id = v_hh_id;

    IF v_member_cnt <= 1 THEN
      DELETE FROM public.households WHERE id = v_hh_id;
    ELSE
      IF v_owner_id = v_uid THEN
        SELECT user_id INTO v_new_owner_id
        FROM public.household_members
        WHERE household_id = v_hh_id AND user_id <> v_uid
        ORDER BY joined_at ASC, user_id ASC
        LIMIT 1;

        IF v_new_owner_id IS NOT NULL THEN
          UPDATE public.households
          SET owner_id = v_new_owner_id,
              updated_at = now()
          WHERE id = v_hh_id;

          UPDATE public.household_members
          SET role = 'owner'
          WHERE household_id = v_hh_id AND user_id = v_new_owner_id;
        END IF;
      END IF;

      DELETE FROM public.household_members
      WHERE household_id = v_hh_id AND user_id = v_uid;
    END IF;
  END LOOP;

  DELETE FROM public.user_profiles WHERE user_id = v_uid;
END $$;

-- ============================================================================
-- 8. Privileges and Realtime
-- ============================================================================

DO $$
DECLARE
  v_fn regprocedure;
BEGIN
  FOR v_fn IN
    SELECT p.oid::regprocedure FROM pg_proc p
    WHERE p.pronamespace = 'public'::regnamespace
      AND (p.proname LIKE 'ledger\_%'
           OR p.proname IN ('children_ledger_compat', 'routines_ledger_compat', 'record_run',
                            'set_run_excused', 'adjust_stars', 'redeem_tree', 'record_legacy',
                            'resolve_entry', 'get_household_snapshot', 'delete_my_account_data'))
  LOOP
    EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC, anon, authenticated', v_fn);
  END LOOP;
END $$;

-- Helpers stay private: only the SECURITY DEFINER functions above call them.
GRANT EXECUTE ON FUNCTION public.record_run(text, text, text, text, boolean, timestamptz, timestamptz, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.set_run_excused(text, text, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.adjust_stars(text, text, text, int, int, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.redeem_tree(text, text, text, int, int, int, text, boolean, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.record_legacy(text, text, text, int, int, jsonb) TO authenticated;
GRANT EXECUTE ON FUNCTION public.resolve_entry(text, text, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_household_snapshot(text, text[]) TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_my_account_data() TO authenticated;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime')
     AND NOT EXISTS (SELECT 1 FROM pg_publication_tables
                      WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'star_ledger') THEN
    ALTER PUBLICATION supabase_realtime ADD TABLE public.star_ledger;
  END IF;
END $$;

COMMIT;
