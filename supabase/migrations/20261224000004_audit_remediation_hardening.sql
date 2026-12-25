-- Phase 1 Audit Remediation SQL Hardening Migration
-- 1. Allow a new run_id with strictly higher watermark_epoch_millis to start in either 'running' or 'paused' status.
-- 2. Transfer household ownership cleanly in delete_my_account_data() with FOR UPDATE row locking.
-- 3. Strip hyphens in join_household_by_code(), lock row FOR UPDATE, and allow idempotent re-join for existing members.
-- 4. Add member-checked clear_entity_tombstone() RPC for explicit backup/icon-pack restores.
-- 5. Mark server_now_epoch_millis() VOLATILE so clock_timestamp() is never cached.
-- 6. Revoke PUBLIC execute on all SECURITY DEFINER RPCs and grant strictly to authenticated.

-- ============================================================================
-- 1. VOLATILE server clock RPC
-- ============================================================================

CREATE OR REPLACE FUNCTION public.server_now_epoch_millis()
RETURNS bigint LANGUAGE sql VOLATILE AS $$
  SELECT (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::bigint;
$$;

-- ============================================================================
-- 2. Active sessions watermark guard: allow running OR paused on new run_id
-- ============================================================================

CREATE OR REPLACE FUNCTION public.enforce_active_session_watermark()
RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  v_is_new_run boolean;
BEGIN
  IF NEW.watermark_epoch_millis < OLD.watermark_epoch_millis THEN
    RAISE EXCEPTION 'Live session watermark_epoch_millis cannot regress (% < %)', NEW.watermark_epoch_millis, OLD.watermark_epoch_millis;
  END IF;

  v_is_new_run := (
    NEW.status IN ('running', 'paused') AND
    NEW.run_id <> OLD.run_id AND
    NEW.watermark_epoch_millis > OLD.watermark_epoch_millis
  );

  IF OLD.status = 'finished' AND NOT v_is_new_run THEN
    RAISE EXCEPTION 'Cannot mutate a finished live session unless starting a new run_id with higher watermark';
  END IF;

  IF NOT v_is_new_run AND NEW.revision < OLD.revision THEN
    RAISE EXCEPTION 'Live session revision cannot regress (% < %)', NEW.revision, OLD.revision;
  END IF;

  NEW.updated_at := now();
  RETURN NEW;
END $$;

-- ============================================================================
-- 3. join_household_by_code: hyphen-tolerant, FOR UPDATE lock, idempotent re-join
-- ============================================================================

CREATE OR REPLACE FUNCTION public.join_household_by_code(
  p_join_code text,
  p_display_name text
) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid              uuid := auth.uid();
  v_code             text;
  v_hh_id            text;
  v_already_member   boolean;
  v_member_count     int;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Not authenticated'; END IF;

  v_code := regexp_replace(upper(trim(coalesce(p_join_code, ''))), '-', '', 'g');
  IF v_code = '' THEN
    RAISE EXCEPTION 'Invalid household join code';
  END IF;

  SELECT id INTO v_hh_id
  FROM public.households
  WHERE join_code = v_code
  FOR UPDATE;

  IF v_hh_id IS NULL THEN
    RAISE EXCEPTION 'Invalid household join code';
  END IF;

  SELECT EXISTS (
    SELECT 1
    FROM public.household_members
    WHERE household_id = v_hh_id AND user_id = v_uid
  ) INTO v_already_member;

  IF NOT v_already_member THEN
    SELECT count(*) INTO v_member_count
    FROM public.household_members
    WHERE household_id = v_hh_id;

    IF v_member_count >= 10 THEN
      RAISE EXCEPTION 'Household has reached the maximum of 10 caregivers';
    END IF;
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

-- ============================================================================
-- 4. delete_my_account_data: FOR UPDATE lock + atomic owner_id transfer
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
-- 5. Member-checked clear_entity_tombstone RPC for explicit restores
-- ============================================================================

CREATE OR REPLACE FUNCTION public.clear_entity_tombstone(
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

  IF p_entity_type NOT IN ('child', 'routine', 'icon') THEN
    RAISE EXCEPTION 'Unsupported entity_type: %', p_entity_type;
  END IF;

  DELETE FROM public.delete_register
  WHERE household_id = p_household_id
    AND entity_type = p_entity_type
    AND entity_id = p_entity_id;
END $$;

-- ============================================================================
-- 6. Explicit least-privilege EXECUTE grants (revoke PUBLIC, grant authenticated)
-- ============================================================================

REVOKE ALL ON FUNCTION public.server_now_epoch_millis() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.is_household_member(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.create_household(text, text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.join_household_by_code(text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.regenerate_household_join_code(text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.leave_household(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.delete_entity_with_tombstone(text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.clear_entity_tombstone(text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.delete_my_account_data() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION public.server_now_epoch_millis() TO authenticated;
GRANT EXECUTE ON FUNCTION public.is_household_member(text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.create_household(text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.join_household_by_code(text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.regenerate_household_join_code(text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.leave_household(text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_entity_with_tombstone(text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.clear_entity_tombstone(text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_my_account_data() TO authenticated;
