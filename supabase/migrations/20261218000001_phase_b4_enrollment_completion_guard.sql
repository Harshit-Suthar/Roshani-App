-- Roshani LMS - Phase B.4 Remediation (B4-01)
-- Closes student self-completion privilege escalation on public.course_enrollments.
--
-- Root cause (confirmed live on staging jnkvtexlalmgmgmjnvec):
--   1. Policy "enrollments_update_own_or_manager" allowed non-managers to write status = 'completed'.
--   2. Trigger function enforce_enrollment_status_transition() blocked pending/rejected/cancelled -> active/completed,
--      but omitted blocking active -> completed and mutations away from completed.
--   3. enforce_enrollment_status_transition() lacked explicit REVOKE ALL from PUBLIC, anon, authenticated.
--
-- Idempotent and safe to re-run on both Path A (fresh) and Path B (legacy upgrade).

DROP POLICY IF EXISTS "enrollments_update_own_or_manager" ON public.course_enrollments;
CREATE POLICY "enrollments_update_own_or_manager"
    ON public.course_enrollments
    FOR UPDATE
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id))
    WITH CHECK (
        public.can_manage_course(course_id)
        OR (
            user_id = (SELECT auth.uid())
            AND status IN ('active', 'cancelled')
        )
    );

CREATE OR REPLACE FUNCTION public.enforce_enrollment_status_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NOT public.can_manage_course(OLD.course_id) THEN
        IF NEW.user_id <> OLD.user_id OR NEW.course_id <> OLD.course_id THEN
            RAISE EXCEPTION 'Cannot reassign enrollment ownership or course' USING ERRCODE = '42501';
        END IF;
        IF OLD.status = 'completed' AND NEW.status IS DISTINCT FROM OLD.status THEN
            RAISE EXCEPTION 'Completed enrollments cannot be modified by students' USING ERRCODE = '42501';
        END IF;
        IF NEW.status = 'completed' AND OLD.status IS DISTINCT FROM 'completed' THEN
            RAISE EXCEPTION 'Only course managers or server completion workflows can mark an enrollment completed' USING ERRCODE = '42501';
        END IF;
        IF OLD.status IN ('pending', 'rejected') AND NEW.status IN ('active', 'completed') THEN
            RAISE EXCEPTION 'Approval by course instructor or admin is required' USING ERRCODE = '42501';
        END IF;
        IF OLD.status = 'cancelled' AND NEW.status IN ('active', 'completed') THEN
            RAISE EXCEPTION 'Use enroll_in_course RPC to re-enroll' USING ERRCODE = '42501';
        END IF;
        IF NEW.status IS DISTINCT FROM OLD.status
           AND NOT (OLD.status IN ('pending', 'active') AND NEW.status = 'cancelled') THEN
            RAISE EXCEPTION 'Unauthorized enrollment status transition from % to %', OLD.status, NEW.status USING ERRCODE = '42501';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.enforce_enrollment_status_transition() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_course_enrollments_transition ON public.course_enrollments;
CREATE TRIGGER trg_course_enrollments_transition
    BEFORE UPDATE ON public.course_enrollments
    FOR EACH ROW EXECUTE FUNCTION public.enforce_enrollment_status_transition();
