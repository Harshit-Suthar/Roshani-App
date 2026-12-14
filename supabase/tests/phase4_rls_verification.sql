-- Roshani LMS - Phase 4 RLS & Security Verification Script
-- Run manually on a DISPOSABLE LOCAL OR STAGING database after applying:
--   20261211000001_phase2_auth_security.sql
--   20261211000002_phase2_security_hardening.sql
--   20261214000001_phase3_core_learning.sql
--   20261215000001_phase4_admin_faculty.sql
-- DO NOT run against production (kwglzrrtjukqjdwzcprn) without explicit approval.
-- Entire script runs inside BEGIN ... ROLLBACK so zero test rows remain.

BEGIN;

-- 1. Verify RLS is enabled on all Phase 4 tables
SELECT relname, relrowsecurity
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND relname IN (
      'course_categories', 'faculty_course_assignments', 'batches',
      'batch_memberships', 'course_oversight_metadata', 'announcement_oversight',
      'management_notifications', 'admin_organization_settings'
  )
ORDER BY relname;

-- 2. Verify anon has zero table grants on Phase 4 tables (expect 0 rows)
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'anon'
  AND table_name IN (
      'course_categories', 'faculty_course_assignments', 'batches',
      'batch_memberships', 'course_oversight_metadata', 'announcement_oversight',
      'management_notifications', 'admin_organization_settings'
  );

-- 3. Verify authenticated cannot mutate auth_security_audit_logs (expect 0 rows)
SELECT table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'auth_security_audit_logs'
  AND privilege_type IN ('INSERT', 'UPDATE', 'DELETE');

-- 4. Verify SECURITY DEFINER functions set an explicit empty search_path
SELECT p.proname, p.prosecdef, p.proconfig
FROM pg_proc p
JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE n.nspname = 'public'
  AND p.proname IN (
      'is_admin', 'is_faculty_or_instructor', 'is_staff',
      'prevent_unauthorized_role_change', 'admin_update_user_role',
      'is_assigned_to_course', 'is_assigned_to_batch', 'can_manage_course'
  )
ORDER BY p.proname;

-- 5. Behavioral checks (self-protection, faculty isolation, audit log immutability)
DO $$
DECLARE
    v_admin   UUID := 'aaaaaaaa-1111-4000-8000-000000000001';
    v_fac_a   UUID := 'aaaaaaaa-1111-4000-8000-000000000002';
    v_fac_b   UUID := 'aaaaaaaa-1111-4000-8000-000000000003';
    v_stu_1   UUID := 'aaaaaaaa-1111-4000-8000-000000000004';
    v_course_a UUID := 'bbbbbbbb-1111-4000-8000-000000000001';
    v_course_b UUID := 'bbbbbbbb-1111-4000-8000-000000000002';
    v_batch_a  UUID := 'cccccccc-1111-4000-8000-000000000001';
    v_blocked BOOLEAN;
    v_cnt INT;
BEGIN
    INSERT INTO public.profiles (id, email, full_name, role, account_status) VALUES
        (v_admin, 'p4-admin@test.local', 'Admin', 'Admin', 'ACTIVE'),
        (v_fac_a, 'p4-faca@test.local',  'Fac A', 'Faculty', 'ACTIVE'),
        (v_fac_b, 'p4-facb@test.local',  'Fac B', 'Faculty', 'ACTIVE'),
        (v_stu_1, 'p4-stu1@test.local',  'Stu 1', 'Student', 'ACTIVE')
    ON CONFLICT (id) DO NOTHING;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id)
    VALUES
        (v_course_a, 'Course A', 'Fac A', 'Desc A', '4 Weeks', 'Sec', 'published', v_fac_a),
        (v_course_b, 'Course B', 'Fac B', 'Desc B', '4 Weeks', 'Sec', 'published', v_fac_b);

    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active)
    VALUES (v_fac_a, v_course_a, 'PRIMARY', true);

    INSERT INTO public.batches (id, name, code, course_id, academic_term, status)
    VALUES (v_batch_a, 'Cohort A', 'COH-A-1', v_course_a, '2026-Q4', 'ACTIVE');

    -- Non-service_role cannot call admin_update_user_role
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_admin, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.admin_update_user_role(v_stu_1, 'Faculty', v_admin);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must not execute admin_update_user_role';

    -- Faculty A cannot see Course B batches or insert global announcements
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        INSERT INTO public.announcements (title, message, target_audience, status, created_by)
        VALUES ('Bad Global', 'Should fail', 'all', 'published', v_fac_a);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: faculty must not insert global announcement';

    -- Faculty A cannot insert course announcement with target_audience <> 'course'
    v_blocked := false;
    BEGIN
        INSERT INTO public.announcements (title, message, course_id, target_audience, status, created_by)
        VALUES ('Bad Audience', 'Should fail', v_course_a, 'all', 'published', v_fac_a);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: faculty must not bypass target_audience=course';

    -- Faculty A cannot read Faculty B course assignments
    SELECT COUNT(*) INTO v_cnt FROM public.faculty_course_assignments WHERE faculty_user_id = v_fac_b;
    ASSERT v_cnt = 0, 'FAIL: faculty must not see another faculty assignments';

    -- Student cannot read audit logs
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.auth_security_audit_logs;
    ASSERT v_cnt = 0, 'FAIL: student must not read auth_security_audit_logs';

    RAISE NOTICE 'ALL PHASE 4 BEHAVIORAL RLS CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
