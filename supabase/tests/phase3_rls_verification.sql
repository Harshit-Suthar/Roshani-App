-- Roshani LMS - Phase 3 RLS & Behavioral Security Verification Script
-- Run manually on a DISPOSABLE LOCAL OR STAGING database after applying:
--   20261214000001_phase3_core_learning.sql
-- DO NOT run against production (kwglzrrtjukqjdwzcprn) unless explicitly approved.
-- Entire script runs inside BEGIN ... ROLLBACK so zero test records remain.

BEGIN;

-- ===========================================================================
-- A. Catalog / Privilege Metadata Verification
-- ===========================================================================

-- 1. Verify RLS is enabled on all Phase 3 tables
SELECT relname, relrowsecurity
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND relname IN (
      'courses', 'course_enrollments', 'course_sections', 'lessons',
      'lesson_resources', 'lesson_progress', 'quizzes', 'quiz_questions',
      'quiz_options', 'quiz_attempts', 'quiz_answers', 'assignments',
      'assignment_submissions', 'announcements'
  )
ORDER BY relname;

-- 2. Verify anon has zero table grants on Phase 3 tables (expect 0 rows)
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'anon'
  AND table_name IN (
      'courses', 'course_enrollments', 'course_sections', 'lessons',
      'lesson_resources', 'lesson_progress', 'quizzes', 'quiz_questions',
      'quiz_options', 'quiz_attempts', 'quiz_answers', 'assignments',
      'assignment_submissions', 'announcements'
  );

-- 3. Verify authenticated CANNOT directly SELECT quiz_options.is_correct
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'quiz_options'
ORDER BY column_name;

-- 4. Verify authenticated CANNOT directly SELECT quiz_questions.explanation
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'quiz_questions'
ORDER BY column_name;

-- 5. Verify authenticated CANNOT directly INSERT/UPDATE score/feedback on assignment_submissions
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'assignment_submissions'
  AND privilege_type IN ('INSERT', 'UPDATE')
ORDER BY column_name, privilege_type;

-- 6. Verify authenticated has zero INSERT/UPDATE/DELETE grants on quiz_attempts / quiz_answers (expect 0 rows)
SELECT table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name IN ('quiz_attempts', 'quiz_answers')
  AND privilege_type IN ('INSERT', 'UPDATE', 'DELETE');

-- 7. Verify SECURITY DEFINER functions set an explicit empty search_path
SELECT p.proname, p.prosecdef, p.proconfig
FROM pg_proc p
JOIN pg_namespace n ON n.oid = p.pronamespace
WHERE n.nspname = 'public'
  AND p.proname IN (
      'is_staff', 'can_manage_course', 'has_active_enrollment',
      'enroll_in_course', 'enforce_enrollment_status_transition',
      'submit_quiz_attempt', 'get_quiz_for_staff', 'grade_assignment_submission'
  )
ORDER BY p.proname;

-- ===========================================================================
-- B. Behavioral Security Tests (using real role switching & JWT claim mocks)
-- ===========================================================================
-- Fixtures (rolled back at end of script)
DO $$
DECLARE
    v_admin   UUID := 'aaaaaaaa-0000-4000-8000-000000000001';
    v_fac_a   UUID := 'aaaaaaaa-0000-4000-8000-000000000002';
    v_fac_b   UUID := 'aaaaaaaa-0000-4000-8000-000000000003';
    v_stu_1   UUID := 'aaaaaaaa-0000-4000-8000-000000000004';
    v_stu_2   UUID := 'aaaaaaaa-0000-4000-8000-000000000005';
    v_course  UUID := 'bbbbbbbb-0000-4000-8000-000000000001';
    v_sec     UUID := 'bbbbbbbb-0000-4000-8000-000000000002';
    v_lesson  UUID := 'bbbbbbbb-0000-4000-8000-000000000003';
    v_quiz    UUID := 'bbbbbbbb-0000-4000-8000-000000000004';
    v_q       UUID := 'bbbbbbbb-0000-4000-8000-000000000005';
    v_opt_ok  UUID := 'bbbbbbbb-0000-4000-8000-000000000006';
    v_opt_bad UUID := 'bbbbbbbb-0000-4000-8000-000000000007';
    v_assign  UUID := 'bbbbbbbb-0000-4000-8000-000000000008';
    v_sub_1   UUID := 'bbbbbbbb-0000-4000-8000-000000000009';
    v_enr_cnt INT;
    v_blocked BOOLEAN;
BEGIN
    -- Seed matching auth.users and public.profiles inside BEGIN ... ROLLBACK
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_admin, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p3-rls-admin@test.local', '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_a, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p3-rls-faca@test.local',  '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_b, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p3-rls-facb@test.local',  '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_1, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p3-rls-stu1@test.local',  '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_2, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'p3-rls-stu2@test.local',  '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    INSERT INTO public.profiles (id, full_name, role) VALUES
        (v_admin, 'P3 Admin', 'Admin'),
        (v_fac_a, 'P3 Fac A', 'Faculty'),
        (v_fac_b, 'P3 Fac B', 'Faculty'),
        (v_stu_1, 'P3 Stu 1', 'Student'),
        (v_stu_2, 'P3 Stu 2', 'Student')
    ON CONFLICT (id) DO UPDATE
        SET full_name = EXCLUDED.full_name,
            role = EXCLUDED.role;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id, enrollment_type)
    VALUES
        (v_course, 'RLS Test Course', 'Fac A', 'Test course', '4 Weeks', 'Security', 'published', v_fac_a, 'approval_required'),
        ('bbbbbbbb-0000-4000-8000-000000000099', 'RLS Draft Course', 'Fac A', 'Draft course', '2 Weeks', 'Security', 'draft', v_fac_a, 'open');

    INSERT INTO public.course_sections (id, course_id, title, sort_order, is_published)
    VALUES (v_sec, v_course, 'Sec 1', 0, true);

    INSERT INTO public.lessons (id, course_id, section_id, title, lesson_type, is_published, is_preview)
    VALUES (v_lesson, v_course, v_sec, 'Private Lesson', 'text', true, false);

    INSERT INTO public.quizzes (id, course_id, title, is_published, max_attempts, passing_percentage)
    VALUES (v_quiz, v_course, 'RLS Quiz', true, 2, 50);

    INSERT INTO public.quiz_questions (id, quiz_id, course_id, question_text, question_type, explanation, points)
    VALUES (v_q, v_quiz, v_course, '1+1=?', 'multiple_choice', 'Secret explanation', 1);

    INSERT INTO public.quiz_options (id, question_id, course_id, option_text, is_correct, sort_order) VALUES
        (v_opt_ok,  v_q, v_course, '2', true,  0),
        (v_opt_bad, v_q, v_course, '3', false, 1);

    INSERT INTO public.assignments (id, course_id, title, is_published, max_score)
    VALUES (v_assign, v_course, 'RLS Assignment', true, 100);

    -- Impersonate Student 1
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);

    -- Test 0: Student 1 CANNOT read draft courses (ensures legacy "Authenticated users view courses" policy was dropped)
    SELECT COUNT(*) INTO v_enr_cnt FROM public.courses WHERE id = 'bbbbbbbb-0000-4000-8000-000000000099';
    ASSERT v_enr_cnt = 0, 'FAIL: student must not read draft courses';

    -- Test 1: Student 1 enroll_in_course on approval_required yields 'pending'
    PERFORM public.enroll_in_course(v_course);
    SELECT COUNT(*) INTO v_enr_cnt FROM public.course_enrollments WHERE user_id = v_stu_1 AND course_id = v_course AND status = 'pending';
    ASSERT v_enr_cnt = 1, 'FAIL: approval_required enrollment should start as pending';

    -- Test 2: Student 1 CANNOT self-approve pending enrollment (to active OR completed)
    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments SET status = 'active' WHERE user_id = v_stu_1 AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not self-approve pending enrollment';

    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments SET status = 'completed' WHERE user_id = v_stu_1 AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not transition pending enrollment directly to completed';

    -- Test 3: Student 1 CANNOT directly SELECT quiz_options.is_correct
    v_blocked := false;
    BEGIN
        PERFORM is_correct FROM public.quiz_options WHERE id = v_opt_ok;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not read quiz_options.is_correct';

    -- Test 4: Student 1 CANNOT directly SELECT quiz_questions.explanation
    v_blocked := false;
    BEGIN
        PERFORM explanation FROM public.quiz_questions WHERE id = v_q;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not read quiz_questions.explanation';

    -- Test 5: Student 1 CANNOT call get_quiz_for_staff
    v_blocked := false;
    BEGIN
        PERFORM public.get_quiz_for_staff(v_quiz);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not invoke get_quiz_for_staff';

    -- Switch to Faculty B (non-owner) and verify denied get_quiz_for_staff
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_b, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.get_quiz_for_staff(v_quiz);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: non-owning faculty must not invoke get_quiz_for_staff';

    -- Switch to Faculty A (owner): approve enrollment & verify staff quiz RPC succeeds
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);
    UPDATE public.course_enrollments SET status = 'active' WHERE user_id = v_stu_1 AND course_id = v_course;
    PERFORM public.get_quiz_for_staff(v_quiz);

    -- Student 1 submits assignment & quiz attempt
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    INSERT INTO public.assignment_submissions (assignment_id, course_id, user_id, submission_text, status)
    VALUES (v_assign, v_course, v_stu_1, 'My work', 'submitted')
    RETURNING id INTO v_sub_1;

    PERFORM public.submit_quiz_attempt(v_quiz, jsonb_build_object(v_q::TEXT, v_opt_ok::TEXT));

    -- Test 6: Student 1 CANNOT grade own assignment
    v_blocked := false;
    BEGIN
        PERFORM public.grade_assignment_submission(v_sub_1, 100, 'Cheating', 'graded');
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not grade own assignment';

    -- Test 7: Student 2 CANNOT read Student 1's submission or quiz attempt
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_2, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_enr_cnt FROM public.assignment_submissions WHERE id = v_sub_1;
    ASSERT v_enr_cnt = 0, 'FAIL: student 2 must not read student 1 submission';
    SELECT COUNT(*) INTO v_enr_cnt FROM public.quiz_attempts WHERE quiz_id = v_quiz AND user_id = v_stu_1;
    ASSERT v_enr_cnt = 0, 'FAIL: student 2 must not read student 1 quiz attempts';

    -- Test 8: Faculty B (non-owner) CANNOT grade Faculty A's course submission
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_b, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.grade_assignment_submission(v_sub_1, 90, 'Unauthorized', 'graded');
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: non-owning faculty must not grade submission';

    -- Test 9: Faculty A (owner) CAN grade Student 1's submission
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);
    PERFORM public.grade_assignment_submission(v_sub_1, 95, 'Well done', 'graded');

    RAISE NOTICE 'ALL PHASE 3 BEHAVIORAL RLS CHECKS PASSED (rolling back fixture data).';
END $$;

ROLLBACK;
