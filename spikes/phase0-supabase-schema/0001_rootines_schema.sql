-- Phase 0 Spike S2: Supabase PostgreSQL Schema, RLS, Monotonic Sync Triggers & Atomic RPCs
-- Demonstrates 1:1 replacement of Rootines' 813-line firestore.rules with cleaner SQL invariants.
-- Compatible with Supabase (Postgres 15/16) where auth.uid() returns the signed-in user's UUID.

-- Local test harness shim (Supabase provides auth.users + auth.uid() automatically in production)
CREATE SCHEMA IF NOT EXISTS auth;
DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'auth' AND p.proname = 'uid'
  ) THEN
    CREATE FUNCTION auth.uid() RETURNS uuid
    LANGUAGE sql STABLE AS $fn$
      SELECT NULLIF(current_setting('request.jwt.claim.sub', true), '')::uuid;
    $fn$;
  END IF;
END $$;

-- Ensure standard Supabase roles exist when running against vanilla Postgres in CI/Docker
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
    CREATE ROLE authenticated NOLOGIN;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
    CREATE ROLE anon NOLOGIN;
  END IF;
END $$;

-- ============================================================================
-- 1. Core Tables
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.households (
  id                  text PRIMARY KEY CHECK (id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  owner_id            uuid NOT NULL,
  name                text NOT NULL DEFAULT 'Our Family' CHECK (char_length(name) BETWEEN 1 AND 40),
  join_code           text NOT NULL UNIQUE CHECK (join_code ~ '^[A-HJ-NP-Z2-9]{6}$'),
  pro_live_sync       boolean NOT NULL DEFAULT true,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.household_members (
  household_id        text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  user_id             uuid NOT NULL,
  display_name        text NOT NULL DEFAULT 'Parent' CHECK (char_length(display_name) BETWEEN 1 AND 40),
  role                text NOT NULL DEFAULT 'member' CHECK (role IN ('owner', 'member')),
  joined_at           timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, user_id)
);

CREATE TABLE IF NOT EXISTS public.user_profiles (
  user_id             uuid PRIMARY KEY,
  active_household_id text REFERENCES public.households(id) ON DELETE SET NULL,
  display_name        text NOT NULL DEFAULT 'Parent' CHECK (char_length(display_name) BETWEEN 1 AND 40),
  live_sync_enabled   boolean NOT NULL DEFAULT true,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.children (
  id                      text NOT NULL CHECK (id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  household_id            text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  name                    text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 30),
  avatar_icon_key         text NOT NULL DEFAULT 'star' CHECK (char_length(avatar_icon_key) BETWEEN 1 AND 40),
  color_key               text NOT NULL DEFAULT 'mint' CHECK (char_length(color_key) BETWEEN 1 AND 30),
  sort_order              int NOT NULL DEFAULT 0 CHECK (sort_order BETWEEN 0 AND 20),
  on_time_completions     int NOT NULL DEFAULT 0 CHECK (on_time_completions BETWEEN 0 AND 100000),
  total_completions       int NOT NULL DEFAULT 0 CHECK (total_completions BETWEEN 0 AND 100000),
  progress_revision       bigint NOT NULL DEFAULT 0 CHECK (progress_revision BETWEEN 0 AND 100000000),
  star_adjustment_history jsonb NOT NULL DEFAULT '[]'::jsonb
                          CHECK (jsonb_typeof(star_adjustment_history) = 'array' AND jsonb_array_length(star_adjustment_history) <= 10),
  created_at              timestamptz NOT NULL DEFAULT now(),
  updated_at              timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, id),
  CHECK (total_completions >= on_time_completions)
);

CREATE TABLE IF NOT EXISTS public.routines (
  id                            text NOT NULL CHECK (id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  household_id                  text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  created_by_user_id            uuid NOT NULL,
  title                         text NOT NULL CHECK (char_length(title) BETWEEN 1 AND 60),
  icon_key                      text NOT NULL DEFAULT '' CHECK (char_length(icon_key) <= 40),
  theme_key                     text NOT NULL DEFAULT 'meadow'
                                CHECK (theme_key IN ('sunrise', 'twilight', 'meadow', 'ocean', 'berry', 'sunshine')),
  target_time_enabled           boolean NOT NULL DEFAULT false,
  target_hour                   int NOT NULL DEFAULT 8 CHECK (target_hour BETWEEN 0 AND 23),
  target_minute                 int NOT NULL DEFAULT 0 CHECK (target_minute BETWEEN 0 AND 59),
  target_days                   int[] NOT NULL DEFAULT '{}'::int[]
                                CHECK (cardinality(target_days) <= 7 AND target_days <@ ARRAY[1,2,3,4,5,6,7]),
  start_reminder_enabled        boolean NOT NULL DEFAULT false,
  start_reminder_minutes_before int NOT NULL DEFAULT -1 CHECK (start_reminder_minutes_before BETWEEN -1 AND 120),
  sort_order                    int NOT NULL DEFAULT 0 CHECK (sort_order BETWEEN 0 AND 1000),
  one_time                      boolean NOT NULL DEFAULT false,
  assigned_child_ids            text[] NOT NULL DEFAULT '{}'::text[] CHECK (cardinality(assigned_child_ids) <= 20),
  on_time_completions           int NOT NULL DEFAULT 0 CHECK (on_time_completions BETWEEN 0 AND 100000),
  total_completions             int NOT NULL DEFAULT 0 CHECK (total_completions BETWEEN 0 AND 100000),
  last_completed_on_time        boolean NOT NULL DEFAULT false,
  last_completed_at             timestamptz,
  child_on_time_counts          jsonb NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(child_on_time_counts) = 'object'),
  child_total_counts            jsonb NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(child_total_counts) = 'object'),
  segments                      jsonb NOT NULL
                                CHECK (jsonb_typeof(segments) = 'array' AND jsonb_array_length(segments) BETWEEN 1 AND 25),
  created_at                    timestamptz NOT NULL DEFAULT now(),
  updated_at                    timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, id),
  CHECK (total_completions >= on_time_completions)
);

CREATE TABLE IF NOT EXISTS public.custom_icons (
  id                  text NOT NULL CHECK (id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  household_id        text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  created_by_user_id  uuid NOT NULL,
  label               text NOT NULL CHECK (char_length(label) BETWEEN 1 AND 30),
  icon_type           text NOT NULL DEFAULT 'vector' CHECK (icon_type IN ('vector', 'photo')),
  strokes_data        text CHECK (strokes_data IS NULL OR char_length(strokes_data) BETWEEN 1 AND 16000),
  storage_path        text CHECK (storage_path IS NULL OR char_length(storage_path) BETWEEN 1 AND 512),
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, id),
  CHECK (
    (icon_type = 'vector' AND strokes_data IS NOT NULL) OR
    (icon_type = 'photo' AND (storage_path IS NOT NULL OR strokes_data IS NOT NULL))
  )
);

CREATE TABLE IF NOT EXISTS public.delete_register (
  household_id            text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  entity_type             text NOT NULL CHECK (entity_type IN ('child', 'routine', 'icon')),
  entity_id               text NOT NULL CHECK (entity_id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  deleted_by_uid          uuid NOT NULL,
  deleted_at_epoch_millis bigint NOT NULL CHECK (deleted_at_epoch_millis >= 0),
  created_at              timestamptz NOT NULL DEFAULT now(),
  updated_at              timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, entity_type, entity_id)
);

CREATE TABLE IF NOT EXISTS public.active_sessions (
  household_id                     text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  child_id                         text NOT NULL CHECK (child_id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  child_name                       text NOT NULL CHECK (char_length(child_name) BETWEEN 1 AND 30),
  routine_snapshot                 jsonb NOT NULL CHECK (jsonb_typeof(routine_snapshot) = 'object'),
  status                           text NOT NULL CHECK (status IN ('running', 'paused', 'finished')),
  current_segment_index            int NOT NULL CHECK (current_segment_index BETWEEN 0 AND 24),
  current_segment_active_items     int NOT NULL DEFAULT 1 CHECK (current_segment_active_items BETWEEN 1 AND 12),
  total_millis_in_segment          bigint NOT NULL CHECK (total_millis_in_segment BETWEEN 1000 AND 14400000),
  segment_end_epoch_millis         bigint NOT NULL CHECK (segment_end_epoch_millis >= 0),
  paused_remaining_millis          bigint NOT NULL DEFAULT 0 CHECK (paused_remaining_millis >= 0),
  paused_overtime_millis           bigint NOT NULL DEFAULT 0 CHECK (paused_overtime_millis >= 0),
  routine_start_epoch_millis       bigint NOT NULL CHECK (routine_start_epoch_millis >= 0),
  total_paused_millis              bigint NOT NULL DEFAULT 0 CHECK (total_paused_millis >= 0),
  effective_target_epoch_millis    bigint NOT NULL DEFAULT 0 CHECK (effective_target_epoch_millis >= 0),
  completed_segment_ids            text[] NOT NULL DEFAULT '{}'::text[] CHECK (cardinality(completed_segment_ids) <= 25),
  skipped_segment_ids              text[] NOT NULL DEFAULT '{}'::text[] CHECK (cardinality(skipped_segment_ids) <= 25),
  saved_progress_by_segment        jsonb NOT NULL DEFAULT '{}'::jsonb,
  segment_overtime_millis_by_id    jsonb NOT NULL DEFAULT '{}'::jsonb,
  finished_on_time                 boolean NOT NULL DEFAULT false,
  has_live_routine_changes         boolean NOT NULL DEFAULT false,
  updated_by_device_id             text NOT NULL CHECK (char_length(updated_by_device_id) BETWEEN 1 AND 64),
  updated_by_name                  text NOT NULL CHECK (char_length(updated_by_name) BETWEEN 1 AND 40),
  revision                         bigint NOT NULL DEFAULT 1 CHECK (revision BETWEEN 1 AND 100000000),
  run_id                           text NOT NULL CHECK (char_length(run_id) BETWEEN 1 AND 64),
  watermark_epoch_millis           bigint NOT NULL CHECK (watermark_epoch_millis >= 0),
  created_at                       timestamptz NOT NULL DEFAULT now(),
  updated_at                       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (household_id, child_id)
);

-- ============================================================================
-- 2. Non-Destructive Sync & Monotonic Guardrail Triggers
-- ============================================================================

-- 2a. Children: prevent stale snapshots from decreasing stars unless progress_revision strictly increases
CREATE OR REPLACE FUNCTION public.enforce_child_progress_monotonic()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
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

DROP TRIGGER IF EXISTS trg_children_monotonic ON public.children;
CREATE TRIGGER trg_children_monotonic
BEFORE UPDATE ON public.children
FOR EACH ROW EXECUTE FUNCTION public.enforce_child_progress_monotonic();

-- 2b. Routines: prevent completion counters from regressing
CREATE OR REPLACE FUNCTION public.enforce_routine_progress_monotonic()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.total_completions < OLD.total_completions OR NEW.on_time_completions < OLD.on_time_completions THEN
    RAISE EXCEPTION 'Routine completion counts cannot decrease';
  END IF;
  IF (NEW.total_completions - OLD.total_completions) < (NEW.on_time_completions - OLD.on_time_completions) THEN
    RAISE EXCEPTION 'Routine on_time delta cannot exceed total_completions delta';
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_routines_monotonic ON public.routines;
CREATE TRIGGER trg_routines_monotonic
BEFORE UPDATE ON public.routines
FOR EACH ROW EXECUTE FUNCTION public.enforce_routine_progress_monotonic();

-- 2c. Active Sessions: enforce monotonic revision + watermark + terminal finished lock
CREATE OR REPLACE FUNCTION public.enforce_active_session_watermark()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.revision < OLD.revision THEN
    RAISE EXCEPTION 'Live session revision cannot regress (% < %)', NEW.revision, OLD.revision;
  END IF;
  IF NEW.watermark_epoch_millis < OLD.watermark_epoch_millis THEN
    RAISE EXCEPTION 'Live session watermark_epoch_millis cannot regress (% < %)', NEW.watermark_epoch_millis, OLD.watermark_epoch_millis;
  END IF;
  IF OLD.status = 'finished' THEN
    IF NOT (
      NEW.status = 'running' AND
      NEW.run_id <> OLD.run_id AND
      NEW.watermark_epoch_millis > OLD.watermark_epoch_millis
    ) THEN
      RAISE EXCEPTION 'Cannot mutate a finished live session unless starting a new run_id with higher watermark';
    END IF;
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_active_sessions_watermark ON public.active_sessions;
CREATE TRIGGER trg_active_sessions_watermark
BEFORE UPDATE ON public.active_sessions
FOR EACH ROW EXECUTE FUNCTION public.enforce_active_session_watermark();

-- 2d. Explicit delete safety net: require a delete_register tombstone before deleting child/routine/icon
CREATE OR REPLACE FUNCTION public.require_delete_tombstone()
RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  v_entity_type text := TG_ARGV[0];
BEGIN
  -- Allow household cascade delete (household row already removed)
  IF NOT EXISTS (SELECT 1 FROM public.households WHERE id = OLD.household_id) THEN
    RETURN OLD;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM public.delete_register
    WHERE household_id = OLD.household_id
      AND entity_type = v_entity_type
      AND entity_id = OLD.id
  ) THEN
    RAISE EXCEPTION 'Explicit tombstone required in delete_register before deleting % %', v_entity_type, OLD.id;
  END IF;

  RETURN OLD;
END $$;

DROP TRIGGER IF EXISTS trg_children_require_tombstone ON public.children;
CREATE TRIGGER trg_children_require_tombstone
BEFORE DELETE ON public.children
FOR EACH ROW EXECUTE FUNCTION public.require_delete_tombstone('child');

DROP TRIGGER IF EXISTS trg_routines_require_tombstone ON public.routines;
CREATE TRIGGER trg_routines_require_tombstone
BEFORE DELETE ON public.routines
FOR EACH ROW EXECUTE FUNCTION public.require_delete_tombstone('routine');

DROP TRIGGER IF EXISTS trg_icons_require_tombstone ON public.custom_icons;
CREATE TRIGGER trg_icons_require_tombstone
BEFORE DELETE ON public.custom_icons
FOR EACH ROW EXECUTE FUNCTION public.require_delete_tombstone('icon');

-- ============================================================================
-- 3. Row-Level Security (RLS) Helpers & Policies
-- ============================================================================

CREATE OR REPLACE FUNCTION public.is_household_member(p_household_id text)
RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT EXISTS (
    SELECT 1 FROM public.household_members
    WHERE household_id = p_household_id
      AND user_id = auth.uid()
  );
$$;

ALTER TABLE public.households ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.household_members ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.user_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.children ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.routines ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.custom_icons ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.delete_register ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.active_sessions ENABLE ROW LEVEL SECURITY;

-- User profile: owner-only
CREATE POLICY user_profiles_owner_all ON public.user_profiles
  FOR ALL TO authenticated
  USING (user_id = auth.uid())
  WITH CHECK (user_id = auth.uid());

-- Households: members can read/update; only owner can create/delete
CREATE POLICY households_member_select ON public.households
  FOR SELECT TO authenticated
  USING (public.is_household_member(id));

CREATE POLICY households_member_update ON public.households
  FOR UPDATE TO authenticated
  USING (public.is_household_member(id))
  WITH CHECK (public.is_household_member(id) AND owner_id = (SELECT owner_id FROM public.households h WHERE h.id = households.id));

-- Household members: visible to members of the same household
CREATE POLICY household_members_select ON public.household_members
  FOR SELECT TO authenticated
  USING (public.is_household_member(household_id));

-- Household-scoped tables: strictly isolated to household members
CREATE POLICY children_member_all ON public.children
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id));

CREATE POLICY routines_member_all ON public.routines
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id));

CREATE POLICY custom_icons_member_all ON public.custom_icons
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id));

CREATE POLICY delete_register_member_all ON public.delete_register
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id) AND deleted_by_uid = auth.uid());

CREATE POLICY active_sessions_member_all ON public.active_sessions
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id));

-- ============================================================================
-- 4. Atomic Security-Definer RPCs
-- ============================================================================

-- 4a. Authoritative server clock (replaces Firestore NTP write+read workaround!)
CREATE OR REPLACE FUNCTION public.server_now_epoch_millis()
RETURNS bigint LANGUAGE sql STABLE AS $$
  SELECT (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::bigint;
$$;

-- 4b. Bootstrap a new household + owner membership + profile atomically
CREATE OR REPLACE FUNCTION public.create_household(
  p_household_id text,
  p_name text,
  p_join_code text,
  p_display_name text
) RETURNS public.households
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_hh public.households;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Not authenticated'; END IF;

  INSERT INTO public.households (id, owner_id, name, join_code)
  VALUES (p_household_id, v_uid, p_name, upper(p_join_code))
  RETURNING * INTO v_hh;

  INSERT INTO public.household_members (household_id, user_id, display_name, role)
  VALUES (v_hh.id, v_uid, p_display_name, 'owner');

  INSERT INTO public.user_profiles (user_id, active_household_id, display_name)
  VALUES (v_uid, v_hh.id, p_display_name)
  ON CONFLICT (user_id) DO UPDATE
    SET active_household_id = EXCLUDED.active_household_id,
        display_name = EXCLUDED.display_name,
        updated_at = now();

  RETURN v_hh;
END $$;

-- 4c. Join a household by exact 6-char code (non-enumerable, max 10 members)
CREATE OR REPLACE FUNCTION public.join_household_by_code(
  p_join_code text,
  p_display_name text
) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_hh_id text;
  v_member_count int;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Not authenticated'; END IF;

  SELECT id INTO v_hh_id
  FROM public.households
  WHERE join_code = upper(trim(p_join_code));

  IF v_hh_id IS NULL THEN
    RAISE EXCEPTION 'Invalid household join code';
  END IF;

  SELECT count(*) INTO v_member_count
  FROM public.household_members
  WHERE household_id = v_hh_id;

  IF v_member_count >= 10 THEN
    RAISE EXCEPTION 'Household has reached the maximum of 10 caregivers';
  END IF;

  INSERT INTO public.household_members (household_id, user_id, display_name, role)
  VALUES (v_hh_id, v_uid, p_display_name, 'member')
  ON CONFLICT (household_id, user_id) DO UPDATE
    SET display_name = EXCLUDED.display_name;

  INSERT INTO public.user_profiles (user_id, active_household_id, display_name)
  VALUES (v_uid, v_hh_id, p_display_name)
  ON CONFLICT (user_id) DO UPDATE
    SET active_household_id = v_hh_id,
        display_name = EXCLUDED.display_name,
        updated_at = now();

  RETURN v_hh_id;
END $$;

-- 4d. Atomic tombstone + entity delete
CREATE OR REPLACE FUNCTION public.delete_entity_with_tombstone(
  p_household_id text,
  p_entity_type text,
  p_entity_id text
) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid uuid := auth.uid();
BEGIN
  IF v_uid IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;

  INSERT INTO public.delete_register (household_id, entity_type, entity_id, deleted_by_uid, deleted_at_epoch_millis)
  VALUES (p_household_id, p_entity_type, p_entity_id, v_uid, public.server_now_epoch_millis())
  ON CONFLICT (household_id, entity_type, entity_id) DO UPDATE
    SET deleted_by_uid = EXCLUDED.deleted_by_uid,
        deleted_at_epoch_millis = GREATEST(public.delete_register.deleted_at_epoch_millis, EXCLUDED.deleted_at_epoch_millis),
        updated_at = now();

  IF p_entity_type = 'child' THEN
    DELETE FROM public.children WHERE household_id = p_household_id AND id = p_entity_id;
  ELSIF p_entity_type = 'routine' THEN
    DELETE FROM public.routines WHERE household_id = p_household_id AND id = p_entity_id;
  ELSIF p_entity_type = 'icon' THEN
    DELETE FROM public.custom_icons WHERE household_id = p_household_id AND id = p_entity_id;
  ELSE
    RAISE EXCEPTION 'Unsupported entity_type: %', p_entity_type;
  END IF;
END $$;

-- 4e. In-app Account Deletion cleanup (Apple Guideline 5.1.1(v) / privacy hygiene)
CREATE OR REPLACE FUNCTION public.delete_my_account_data()
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_rec record;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Not authenticated'; END IF;

  FOR v_rec IN
    SELECT hm.household_id,
           (SELECT count(*) FROM public.household_members m WHERE m.household_id = hm.household_id) AS member_cnt
    FROM public.household_members hm
    WHERE hm.user_id = v_uid
  LOOP
    IF v_rec.member_cnt <= 1 THEN
      DELETE FROM public.households WHERE id = v_rec.household_id;
    ELSE
      DELETE FROM public.household_members WHERE household_id = v_rec.household_id AND user_id = v_uid;
    END IF;
  END LOOP;

  DELETE FROM public.user_profiles WHERE user_id = v_uid;
END $$;

GRANT USAGE ON SCHEMA public TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO authenticated;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA public TO authenticated;
