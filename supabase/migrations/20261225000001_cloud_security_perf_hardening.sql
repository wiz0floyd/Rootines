-- Cloud Security & Performance Hardening Migration (Supabase Advisor Remediation)
-- 1. Explicitly revoke EXECUTE from `anon` (in addition to `PUBLIC`) on all Rootines RPCs
--    because Supabase Cloud sets default privileges granting EXECUTE to `anon`.
-- 2. Pin `SET search_path = public` on all remaining trigger & utility functions.
-- 3. Optimize RLS policies (`user_profiles_owner_all`, `delete_register_member_all`) with
--    `(select auth.uid())` initPlan caching.
-- 4. Add covering index for `user_profiles.active_household_id` foreign key.

-- ============================================================================
-- 1. Revoke EXECUTE from anon (and PUBLIC) on all Rootines functions
-- ============================================================================

REVOKE ALL ON FUNCTION public.server_now_epoch_millis() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.is_household_member(text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.create_household(text, text, text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.join_household_by_code(text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.regenerate_household_join_code(text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.leave_household(text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.delete_entity_with_tombstone(text, text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.clear_entity_tombstone(text, text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.delete_my_account_data() FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.server_now_epoch_millis() TO authenticated;
GRANT EXECUTE ON FUNCTION public.is_household_member(text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.create_household(text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.join_household_by_code(text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.regenerate_household_join_code(text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.leave_household(text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_entity_with_tombstone(text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.clear_entity_tombstone(text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_my_account_data() TO authenticated;

-- ============================================================================
-- 2. Pin immutable search_path on utility & trigger functions
-- ============================================================================

ALTER FUNCTION public.server_now_epoch_millis() SET search_path = public;
ALTER FUNCTION public.enforce_child_progress_monotonic() SET search_path = public;
ALTER FUNCTION public.enforce_routine_progress_monotonic() SET search_path = public;
ALTER FUNCTION public.enforce_active_session_watermark() SET search_path = public;
ALTER FUNCTION public.require_delete_tombstone() SET search_path = public;

-- ============================================================================
-- 3. Optimize RLS initPlan calls with (select auth.uid())
-- ============================================================================

DROP POLICY IF EXISTS user_profiles_owner_all ON public.user_profiles;
CREATE POLICY user_profiles_owner_all ON public.user_profiles
  FOR ALL TO authenticated
  USING (user_id = (select auth.uid()))
  WITH CHECK (user_id = (select auth.uid()));

DROP POLICY IF EXISTS delete_register_member_all ON public.delete_register;
CREATE POLICY delete_register_member_all ON public.delete_register
  FOR ALL TO authenticated
  USING (public.is_household_member(household_id))
  WITH CHECK (public.is_household_member(household_id) AND deleted_by_uid = (select auth.uid()));

-- ============================================================================
-- 4. Covering index for user_profiles.active_household_id FK
-- ============================================================================

CREATE INDEX IF NOT EXISTS idx_user_profiles_active_household_id
  ON public.user_profiles (active_household_id);
