-- Phase 1 PWA Sync Enhancements Migration (Wave 2B)
-- 1. Extend icon_key / avatar_icon_key CHECK constraints from 40 -> 80 chars for sketch_<uuid> keys
-- 2. Add clock-calibration metadata columns to public.active_sessions
-- 3. Add regenerate_household_join_code and leave_household SECURITY DEFINER RPCs
-- 4. Register household sync tables on supabase_realtime publication when available

-- ============================================================================
-- 1. Extend icon key length constraints (40 -> 80 chars)
-- ============================================================================

DO $$
DECLARE
  v_con record;
BEGIN
  -- Drop legacy <= 40 char CHECK constraint(s) on public.routines.icon_key
  FOR v_con IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'public.routines'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) ILIKE '%icon_key%'
      AND pg_get_constraintdef(oid) LIKE '%40%'
  LOOP
    EXECUTE format('ALTER TABLE public.routines DROP CONSTRAINT %I', v_con.conname);
  END LOOP;

  -- Drop legacy BETWEEN 1 AND 40 CHECK constraint(s) on public.children.avatar_icon_key
  FOR v_con IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'public.children'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) ILIKE '%avatar_icon_key%'
      AND pg_get_constraintdef(oid) LIKE '%40%'
  LOOP
    EXECUTE format('ALTER TABLE public.children DROP CONSTRAINT %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE public.routines
  DROP CONSTRAINT IF EXISTS routines_icon_key_len_chk,
  ADD CONSTRAINT routines_icon_key_len_chk CHECK (char_length(icon_key) <= 80);

ALTER TABLE public.children
  DROP CONSTRAINT IF EXISTS children_avatar_icon_key_len_chk,
  ADD CONSTRAINT children_avatar_icon_key_len_chk CHECK (char_length(avatar_icon_key) BETWEEN 1 AND 80);

-- ============================================================================
-- 2. Active sessions clock-calibration metadata columns
-- ============================================================================

ALTER TABLE public.active_sessions
  ADD COLUMN IF NOT EXISTS server_clock_calibrated boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS published_at_client_epoch_millis bigint NOT NULL DEFAULT 0 CHECK (published_at_client_epoch_millis >= 0);

-- ============================================================================
-- 3. Household lifecycle RPCs
-- ============================================================================

CREATE OR REPLACE FUNCTION public.regenerate_household_join_code(
  p_household_id text,
  p_new_join_code text
) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid  uuid := auth.uid();
  v_code text;
BEGIN
  IF v_uid IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;

  v_code := upper(trim(p_new_join_code));
  IF v_code IS NULL OR v_code !~ '^[A-Z0-9]{6}$' THEN
    RAISE EXCEPTION 'Join code must be exactly 6 uppercase alphanumeric characters';
  END IF;

  UPDATE public.households
  SET join_code = v_code,
      updated_at = now()
  WHERE id = p_household_id;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Household not found: %', p_household_id;
  END IF;

  RETURN v_code;
END $$;

CREATE OR REPLACE FUNCTION public.leave_household(
  p_household_id text
) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid          uuid := auth.uid();
  v_member_count int;
  v_owner_id     uuid;
  v_new_owner_id uuid;
BEGIN
  IF v_uid IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;

  SELECT owner_id INTO v_owner_id
  FROM public.households
  WHERE id = p_household_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Household not found: %', p_household_id;
  END IF;

  SELECT count(*) INTO v_member_count
  FROM public.household_members
  WHERE household_id = p_household_id;

  UPDATE public.user_profiles
  SET active_household_id = NULL,
      updated_at = now()
  WHERE user_id = v_uid
    AND active_household_id = p_household_id;

  IF v_member_count <= 1 THEN
    DELETE FROM public.households WHERE id = p_household_id;
  ELSE
    DELETE FROM public.household_members
    WHERE household_id = p_household_id
      AND user_id = v_uid;

    IF v_owner_id = v_uid THEN
      SELECT user_id INTO v_new_owner_id
      FROM public.household_members
      WHERE household_id = p_household_id
      ORDER BY joined_at ASC, user_id ASC
      LIMIT 1;

      IF v_new_owner_id IS NOT NULL THEN
        UPDATE public.households
        SET owner_id = v_new_owner_id,
            updated_at = now()
        WHERE id = p_household_id;

        UPDATE public.household_members
        SET role = 'owner'
        WHERE household_id = p_household_id
          AND user_id = v_new_owner_id;
      END IF;
    END IF;
  END IF;
END $$;

GRANT EXECUTE ON FUNCTION public.regenerate_household_join_code(text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.leave_household(text) TO authenticated;

-- ============================================================================
-- 4. Guarded Realtime publication registration
-- ============================================================================

DO $$
DECLARE
  v_table text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH v_table IN ARRAY ARRAY[
      'children',
      'routines',
      'custom_icons',
      'delete_register',
      'active_sessions'
    ]
    LOOP
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
          AND schemaname = 'public'
          AND tablename = v_table
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', v_table);
      END IF;
    END LOOP;
  END IF;
END $$;
