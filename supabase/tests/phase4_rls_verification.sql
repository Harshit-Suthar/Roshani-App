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

-- 4. Verify authenticated has zero INSERT/UPDATE/DELETE grants on admin_organization_settings
SELECT table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'admin_organization_settings'
  AND privilege_type IN ('INSERT', 'UPDATE', 'DELETE');

-- 5. Verify SECURITY DEFINER functions set an explicit empty search_path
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

-- 6. Behavioral checks (self-protection, suspended staff, batch scoping, REVIEWER least privilege, org settings, audit logs)
DO $$
DECLARE
    v_admin    UUID := 'aaaaaaaa-1111-4000-8000-000000000001';
    v_fac_a    UUID := 'aaaaaaaa-1111-4000-8000-000000000002';
    v_fac_b    UUID := 'aaaaaaaa-1111-4000-8000-000000000003';
    v_stu_1    UUID := 'aaaaaaaa-1111-4000-8000-000000000004';
    v_fac_susp UUID := 'aaaaaaaa-1111-4000-8000-000000000005';
    v_fac_rev  UUID := 'aaaaaaaa-1111-4000-8000-000000000006';
    v_course_a UUID := 'bbbbbbbb-1111-4000-8000-000000000001';
    v_course_b UUID := 'bbbbbbbb-1111-4000-8000-000000000002';
    v_course_c UUID := 'bbbbbbbb-1111-4000-8000-000000000003';
    v_quiz_a   UUID := 'bbbbbbbb-1111-4000-8000-000000000004';
    v_assign_a UUID := 'bbbbbbbb-1111-4000-8000-000000000005';
    v_sub_a    UUID := 'bbbbbbbb-1111-4000-8000-000000000006';
    v_batch_a  UUID := 'cccccccc-1111-4000-8000-000000000001';
    v_batch_b  UUID := 'cccccccc-1111-4000-8000-000000000002';
    v_blocked BOOLEAN;
    v_cnt INT;
BEGIN
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_admin,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-admin@test.local',    '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_a,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-faca@test.local',     '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_b,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-facb@test.local',     '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_1,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-stu1@test.local',     '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_susp, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-facsusp@test.local',  '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_rev,  '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p4-facrev@test.local',   '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    INSERT INTO public.profiles (id, full_name, role, account_status) VALUES
        (v_admin,    'P4 Admin',            'Admin',   'ACTIVE'),
        (v_fac_a,    'P4 Fac A',            'Faculty', 'ACTIVE'),
        (v_fac_b,    'P4 Fac B',            'Faculty', 'ACTIVE'),
        (v_stu_1,    'P4 Stu 1',            'Student', 'ACTIVE'),
        (v_fac_susp, 'P4 Suspended Fac',    'Faculty', 'SUSPENDED'),
        (v_fac_rev,  'P4 Reviewer Fac',     'Faculty', 'ACTIVE')
    ON CONFLICT (id) DO UPDATE SET
        full_name = EXCLUDED.full_name,
        role = EXCLUDED.role,
        account_status = EXCLUDED.account_status;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id)
    VALUES
        (v_course_a, 'Course A', 'Fac A', 'Desc A', '4 Weeks', 'Sec', 'published', v_fac_a),
        (v_course_b, 'Course B', 'Fac B', 'Desc B', '4 Weeks', 'Sec', 'published', v_fac_b);

    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active)
    VALUES
        (v_fac_a, v_course_a, 'PRIMARY', true),
        (v_fac_rev, v_course_a, 'REVIEWER', true);

    INSERT INTO public.batches (id, name, code, course_id, academic_term, status)
    VALUES
        (v_batch_a, 'Cohort A', 'COH-A-1', v_course_a, '2026-Q4', 'ACTIVE'),
        (v_batch_b, 'Cohort B', 'COH-B-1', v_course_b, '2026-Q4', 'ACTIVE');

    INSERT INTO public.batch_memberships (batch_id, user_id, member_role, is_active)
    VALUES (v_batch_a, v_stu_1, 'STUDENT', true);

    INSERT INTO public.course_enrollments (user_id, course_id, status)
    VALUES (v_stu_1, v_course_a, 'active');

    INSERT INTO public.quizzes (id, course_id, title, is_published)
    VALUES (v_quiz_a, v_course_a, 'P4 Quiz A', true);

    INSERT INTO public.assignments (id, course_id, title, is_published, max_score)
    VALUES (v_assign_a, v_course_a, 'P4 Assignment A', true, 100);

    INSERT INTO public.assignment_submissions (id, assignment_id, course_id, user_id, submission_text, status)
    VALUES (v_sub_a, v_assign_a, v_course_a, v_stu_1, 'Student submission', 'submitted');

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

    -- Requirement J: even Admin cannot directly UPDATE/INSERT admin_organization_settings via authenticated role
    v_blocked := false;
    BEGIN
        UPDATE public.admin_organization_settings SET organization_name = 'Direct Tamper' WHERE setting_key = 'default';
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must not directly UPDATE admin_organization_settings';

    v_blocked := false;
    BEGIN
        PERFORM in_app_alerts_enabled FROM public.admin_organization_settings WHERE setting_key = 'default';
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must not directly SELECT sensitive admin_organization_settings columns';

    SELECT COUNT(*) INTO v_cnt FROM public.admin_organization_settings WHERE setting_key = 'default';
    ASSERT v_cnt = 1, 'FAIL: authenticated should be able to SELECT non-sensitive admin_organization_settings columns';

    -- Requirement E: SUSPENDED Faculty CANNOT insert or update public.courses, whereas ACTIVE Faculty CAN insert
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_susp, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id)
        VALUES (v_course_c, 'Blocked Suspended Course', 'Susp', 'Desc', '2 Weeks', 'Sec', 'draft', v_fac_susp);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: SUSPENDED faculty must not insert into public.courses';

    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);
    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id)
    VALUES (v_course_c, 'Active Faculty Course', 'Fac A', 'Desc', '2 Weeks', 'Sec', 'draft', v_fac_a);

    -- Faculty A cannot insert global announcements or non-course audience announcements
    v_blocked := false;
    BEGIN
        INSERT INTO public.announcements (title, message, target_audience, status, created_by)
        VALUES ('Bad Global', 'Should fail', 'all', 'published', v_fac_a);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: faculty must not insert global announcement';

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

    -- Requirement I: REVIEWER can read oversight data, but CANNOT mutate course, grade, inspect answer keys, or post announcements
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_rev, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.course_enrollments WHERE course_id = v_course_a;
    ASSERT v_cnt = 1, 'FAIL: REVIEWER should read course_enrollments for assigned course';

    v_blocked := false;
    BEGIN
        PERFORM public.get_quiz_for_staff(v_quiz_a);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER must not invoke get_quiz_for_staff';

    v_blocked := false;
    BEGIN
        PERFORM public.grade_assignment_submission(v_sub_a, 100, 'Unauthorized', 'graded');
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER must not grade assignment submissions';

    v_blocked := false;
    BEGIN
        INSERT INTO public.announcements (title, message, course_id, target_audience, status, created_by)
        VALUES ('Reviewer Post', 'Should fail', v_course_a, 'course', 'published', v_fac_rev);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER must not insert course announcements';

    UPDATE public.courses SET title = 'Reviewer Tamper' WHERE id = v_course_a;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: REVIEWER must not update assigned course';

    -- Phase A2: Even if REVIEWER is also a FACULTY member in a batch for Course A, must stay read-only
    RESET role;
    PERFORM set_config('request.jwt.claims', '', true);
    INSERT INTO public.batch_memberships (batch_id, user_id, member_role, is_active)
    VALUES (v_batch_a, v_fac_rev, 'FACULTY', true)
    ON CONFLICT (batch_id, user_id) DO UPDATE SET member_role = 'FACULTY', is_active = true;
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_rev, 'role', 'authenticated')::TEXT, true);
    UPDATE public.courses SET title = 'Reviewer Batch Escalation' WHERE id = v_course_a;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: REVIEWER with batch membership must not update assigned course';

    -- Phase A2: CO_INSTRUCTOR can update course title but CANNOT reassign instructor_id
    RESET role;
    PERFORM set_config('request.jwt.claims', '', true);
    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active)
    VALUES (v_fac_b, v_course_a, 'CO_INSTRUCTOR', true)
    ON CONFLICT (faculty_user_id, course_id) DO UPDATE SET assignment_role = 'CO_INSTRUCTOR', is_active = true;
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_b, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        UPDATE public.courses SET instructor_id = v_fac_b WHERE id = v_course_a;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: CO_INSTRUCTOR must not reassign courses.instructor_id';

    -- Requirement F: Student 1 can SELECT own batch v_batch_a, cannot SELECT unassigned v_batch_b, and cannot read audit logs
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.batches WHERE id = v_batch_a;
    ASSERT v_cnt = 1, 'FAIL: student must see assigned active batch in public.batches';

    SELECT COUNT(*) INTO v_cnt FROM public.batches WHERE id = v_batch_b;
    ASSERT v_cnt = 0, 'FAIL: student must not see unassigned batch in public.batches';

    SELECT COUNT(*) INTO v_cnt FROM public.auth_security_audit_logs;
    ASSERT v_cnt = 0, 'FAIL: student must not read auth_security_audit_logs';

    RAISE NOTICE 'ALL PHASE 4 BEHAVIORAL RLS CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
