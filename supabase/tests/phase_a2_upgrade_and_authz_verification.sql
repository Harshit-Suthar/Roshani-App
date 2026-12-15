-- Roshani LMS - Phase A2 Behavioral Authorization, Policy, & Trigger Verification
-- Runs inside BEGIN ... ROLLBACK on BOTH Path A (fresh baseline) and Path B (legacy upgrade).
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_admin        UUID := 'dddddddd-0000-4000-8000-000000000001';
    v_fac_primary  UUID := 'dddddddd-0000-4000-8000-000000000002';
    v_fac_co       UUID := 'dddddddd-0000-4000-8000-000000000003';
    v_fac_reviewer UUID := 'dddddddd-0000-4000-8000-000000000004';
    v_fac_other    UUID := 'dddddddd-0000-4000-8000-000000000005';
    v_stu_1        UUID := 'dddddddd-0000-4000-8000-000000000006';
    v_stu_2        UUID := 'dddddddd-0000-4000-8000-000000000007';
    v_signup_uid   UUID := 'dddddddd-0000-4000-8000-000000000008';

    v_course_pub   UUID := 'eeeeeeee-1111-4000-8000-000000000001';
    v_course_draft UUID := 'eeeeeeee-1111-4000-8000-000000000002';
    v_sec_1        UUID := 'eeeeeeee-1111-4000-8000-000000000003';
    v_lesson_1     UUID := 'eeeeeeee-1111-4000-8000-000000000004';
    v_batch_1      UUID := 'eeeeeeee-1111-4000-8000-000000000005';
    v_quiz_1       UUID := 'eeeeeeee-1111-4000-8000-000000000006';
    v_assign_1     UUID := 'eeeeeeee-1111-4000-8000-000000000007';
    v_sub_1        UUID := 'eeeeeeee-1111-4000-8000-000000000008';
    v_ann_global   UUID := 'eeeeeeee-1111-4000-8000-000000000009';
    v_ann_draft    UUID := 'eeeeeeee-1111-4000-8000-000000000010';
    v_ann_course   UUID := 'eeeeeeee-1111-4000-8000-000000000011';
    v_ann_fac      UUID := 'eeeeeeee-1111-4000-8000-000000000012';

    v_cnt          INT;
    v_blocked      BOOLEAN;
    v_udt          TEXT;
    v_proacl       TEXT;
BEGIN
    -- =======================================================================
    -- 1. Verify obsolete broad permissive policies are REMOVED from pg_policies
    -- =======================================================================
    SELECT COUNT(*) INTO v_cnt
    FROM pg_policies
    WHERE schemaname = 'public'
      AND (
          (tablename = 'announcements' AND policyname IN ('Admins manage announcements', 'Authenticated users view announcements'))
          OR (tablename = 'courses' AND policyname IN ('Admins manage courses', 'Authenticated users view courses', 'Anyone can view courses', 'Authenticated users can view courses'))
          OR (tablename = 'lesson_progress' AND policyname IN (
              'Admins manage lesson progress', 'Users create own lesson progress',
              'Users delete own lesson progress', 'Users update own lesson progress',
              'Users view own lesson progress'
          ))
      );
    ASSERT v_cnt = 0, format('FAIL: Found %s obsolete legacy policy(ies) still attached!', v_cnt);

    -- Verify canonical public.lesson_progress.lesson_id is UUID
    SELECT udt_name INTO v_udt
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'lesson_progress' AND column_name = 'lesson_id';
    ASSERT v_udt = 'uuid', format('FAIL: public.lesson_progress.lesson_id must be uuid, got %s', v_udt);

    -- =======================================================================
    -- 2. Verify handle_new_user() ACL tightened & signup trigger still works
    -- =======================================================================
    SELECT COALESCE(p.proacl::text, '<NULL>') INTO v_proacl
    FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public' AND p.proname = 'handle_new_user' AND p.pronargs = 0;

    ASSERT v_proacl <> '<NULL>', 'FAIL: handle_new_user() still has default PUBLIC execute ACL (proacl is NULL)';
    ASSERT NOT has_function_privilege('anon', 'public.handle_new_user()', 'EXECUTE'),
        'FAIL: anon must NOT have EXECUTE on public.handle_new_user()';
    ASSERT NOT has_function_privilege('authenticated', 'public.handle_new_user()', 'EXECUTE'),
        'FAIL: authenticated must NOT have EXECUTE on public.handle_new_user()';

    -- Signup trigger test: inserting into auth.users creates public.profiles row
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES (
        v_signup_uid, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated',
        'a2-signup-test@test.local', '$2a$10$testplaceholderhash',
        pg_catalog.now(), pg_catalog.now(), pg_catalog.now(),
        '{"provider":"email","providers":["email"]}'::jsonb, '{"name":"Signup Trigger User"}'::jsonb
    );

    SELECT COUNT(*) INTO v_cnt
    FROM public.profiles
    WHERE id = v_signup_uid AND full_name = 'Signup Trigger User' AND role = 'Student';
    ASSERT v_cnt = 1, 'FAIL: auth.users INSERT trigger did not create expected public.profiles row after REVOKE';

    -- Direct invocation by anon and authenticated must fail with insufficient_privilege
    PERFORM set_config('role', 'anon', true);
    v_blocked := false;
    BEGIN
        PERFORM public.handle_new_user();
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: anon must not invoke handle_new_user() directly';

    PERFORM set_config('role', 'authenticated', true);
    v_blocked := false;
    BEGIN
        PERFORM public.handle_new_user();
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must not invoke handle_new_user() directly';

    -- Reset back to session user for fixture setup
    RESET role;

    -- =======================================================================
    -- 3. Seed fixtures for Courses, Co-instructor, Reviewer+Batch, Announcements, Lesson Progress
    -- =======================================================================
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_admin,        '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-admin@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_primary,  '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-facp@test.local',  '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_co,       '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-facco@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_reviewer, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-rev@test.local',   '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_other,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-other@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_1,        '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-stu1@test.local',  '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_2,        '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'a2-stu2@test.local',  '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    UPDATE public.profiles SET role = 'Admin',   full_name = 'A2 Admin',    account_status = 'ACTIVE' WHERE id = v_admin;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'A2 Primary',  account_status = 'ACTIVE' WHERE id = v_fac_primary;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'A2 CoInst',   account_status = 'ACTIVE' WHERE id = v_fac_co;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'A2 Reviewer', account_status = 'ACTIVE' WHERE id = v_fac_reviewer;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'A2 OtherFac', account_status = 'ACTIVE' WHERE id = v_fac_other;
    UPDATE public.profiles SET role = 'Student', full_name = 'A2 Stu 1',    account_status = 'ACTIVE' WHERE id = v_stu_1;
    UPDATE public.profiles SET role = 'Student', full_name = 'A2 Stu 2',    account_status = 'ACTIVE' WHERE id = v_stu_2;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id) VALUES
        (v_course_pub,   'A2 Published Course', 'A2 Primary', 'Published', '4 Weeks', 'Sec', 'published', v_fac_primary),
        (v_course_draft, 'A2 Draft Course',     'A2 Primary', 'Draft',     '2 Weeks', 'Sec', 'draft',     v_fac_primary);

    INSERT INTO public.course_sections (id, course_id, title, sort_order, is_published)
    VALUES (v_sec_1, v_course_pub, 'Unit 1', 0, true);

    INSERT INTO public.lessons (id, course_id, section_id, title, lesson_type, is_published, is_preview)
    VALUES (v_lesson_1, v_course_pub, v_sec_1, 'Lesson UUID 1', 'text', true, false);

    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active) VALUES
        (v_fac_primary,  v_course_pub, 'PRIMARY',       true),
        (v_fac_co,       v_course_pub, 'CO_INSTRUCTOR', true),
        (v_fac_reviewer, v_course_pub, 'REVIEWER',      true);

    INSERT INTO public.batches (id, name, code, course_id, academic_term, status)
    VALUES (v_batch_1, 'A2 Batch', 'A2-COH-1', v_course_pub, '2026-Q4', 'ACTIVE');

    -- Reviewer is ALSO in the batch as FACULTY (must NOT escalate to write!)
    INSERT INTO public.batch_memberships (batch_id, user_id, member_role, is_active) VALUES
        (v_batch_1, v_fac_reviewer, 'FACULTY', true),
        (v_batch_1, v_stu_1,        'STUDENT', true);

    INSERT INTO public.course_enrollments (user_id, course_id, status)
    VALUES (v_stu_1, v_course_pub, 'active');

    INSERT INTO public.quizzes (id, course_id, title, is_published)
    VALUES (v_quiz_1, v_course_pub, 'A2 Quiz', true);

    INSERT INTO public.assignments (id, course_id, title, is_published, max_score)
    VALUES (v_assign_1, v_course_pub, 'A2 Assign', true, 100);

    INSERT INTO public.assignment_submissions (id, assignment_id, course_id, user_id, submission_text, status)
    VALUES (v_sub_1, v_assign_1, v_course_pub, v_stu_1, 'Answer', 'submitted');

    INSERT INTO public.announcements (id, title, message, course_id, target_audience, status, created_by) VALUES
        (v_ann_global, 'Global Pub',  'All',     NULL,         'all',     'published', v_admin),
        (v_ann_draft,  'Global Draft','Secret',  NULL,         'all',     'draft',     v_admin),
        (v_ann_course, 'Course Pub',  'Course1', v_course_pub, 'course',  'published', v_fac_primary),
        (v_ann_fac,    'Faculty Only','Staff',   NULL,         'faculty', 'published', v_admin);

    -- =======================================================================
    -- 4. Courses & Co-Instructor Ownership Protection Checks
    -- =======================================================================
    PERFORM set_config('role', 'authenticated', true);

    -- Student sees published course, does NOT see draft course, cannot modify
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.courses WHERE id = v_course_pub;
    ASSERT v_cnt = 1, 'FAIL: Student should see published course';
    SELECT COUNT(*) INTO v_cnt FROM public.courses WHERE id = v_course_draft;
    ASSERT v_cnt = 0, 'FAIL: Student must NOT see draft course (legacy USING(true) policy must be gone)';

    UPDATE public.courses SET title = 'Student Hack' WHERE id = v_course_pub;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Student must not update courses';

    -- Other faculty cannot modify Faculty Primary's course
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_other, 'role', 'authenticated')::TEXT, true);
    UPDATE public.courses SET title = 'Other Fac Hack' WHERE id = v_course_pub;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Unassigned faculty must not update another instructor course';

    -- Co-instructor CAN update title/description, CANNOT reassign instructor_id
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_co, 'role', 'authenticated')::TEXT, true);
    UPDATE public.courses SET description = 'Updated by co-instructor' WHERE id = v_course_pub;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 1, 'FAIL: Active CO_INSTRUCTOR should be able to update non-owner course fields';

    v_blocked := false;
    BEGIN
        UPDATE public.courses SET instructor_id = v_fac_co WHERE id = v_course_pub;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: CO_INSTRUCTOR must NOT reassign courses.instructor_id';

    -- Admin CAN reassign instructor_id
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_admin, 'role', 'authenticated')::TEXT, true);
    UPDATE public.courses SET instructor_id = v_fac_other WHERE id = v_course_pub;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 1, 'FAIL: Admin must be able to reassign courses.instructor_id';
    -- Restore original owner
    UPDATE public.courses SET instructor_id = v_fac_primary WHERE id = v_course_pub;

    -- =======================================================================
    -- 5. REVIEWER + Batch Membership Escalation Checks (DB Layer)
    -- =======================================================================
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_reviewer, 'role', 'authenticated')::TEXT, true);

    -- Reviewer CAN read course, enrollments, and published course announcement
    SELECT COUNT(*) INTO v_cnt FROM public.courses WHERE id = v_course_pub;
    ASSERT v_cnt = 1, 'FAIL: REVIEWER should read assigned course';
    SELECT COUNT(*) INTO v_cnt FROM public.announcements WHERE id = v_ann_course;
    ASSERT v_cnt = 1, 'FAIL: REVIEWER should read published course announcement';

    -- Reviewer + batch membership CANNOT update course, insert announcement, inspect quiz key, or grade
    UPDATE public.courses SET title = 'Reviewer Batch Hack' WHERE id = v_course_pub;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: REVIEWER with batch membership must NOT update course';

    v_blocked := false;
    BEGIN
        INSERT INTO public.announcements (title, message, course_id, target_audience, status, created_by)
        VALUES ('Reviewer Hack', 'Blocked', v_course_pub, 'course', 'published', v_fac_reviewer);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER with batch membership must NOT insert announcements';

    v_blocked := false;
    BEGIN
        PERFORM public.get_quiz_for_staff(v_quiz_1);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER with batch membership must NOT call get_quiz_for_staff';

    v_blocked := false;
    BEGIN
        PERFORM public.grade_assignment_submission(v_sub_1, 100, 'Escalated', 'graded');
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER with batch membership must NOT grade submissions';

    -- =======================================================================
    -- 6. Announcements Targeting & Visibility Checks
    -- =======================================================================
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.announcements WHERE id IN (v_ann_global, v_ann_course);
    ASSERT v_cnt = 2, 'FAIL: Enrolled student should see global published and course published announcements';

    SELECT COUNT(*) INTO v_cnt FROM public.announcements WHERE id IN (v_ann_draft, v_ann_fac);
    ASSERT v_cnt = 0, 'FAIL: Student must NOT see draft or faculty-only announcements';

    v_blocked := false;
    BEGIN
        UPDATE public.announcements SET title = 'Student Edit' WHERE id = v_ann_global;
        GET DIAGNOSTICS v_cnt = ROW_COUNT;
        IF v_cnt = 0 THEN v_blocked := true; END IF;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Student must not modify announcements';

    -- Unenrolled student 2 must NOT see course announcement
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_2, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.announcements WHERE id = v_ann_course;
    ASSERT v_cnt = 0, 'FAIL: Unenrolled student must not see course announcement';

    -- =======================================================================
    -- 7. Canonical UUID lesson_progress Isolation Checks
    -- =======================================================================
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    INSERT INTO public.lesson_progress (user_id, course_id, lesson_id, completed, completed_at)
    VALUES (v_stu_1, v_course_pub, v_lesson_1, true, now());

    SELECT COUNT(*) INTO v_cnt FROM public.lesson_progress WHERE user_id = v_stu_1 AND lesson_id = v_lesson_1;
    ASSERT v_cnt = 1, 'FAIL: Enrolled student should save and read own UUID lesson_progress';

    -- Student 2 cannot read or write Student 1's UUID lesson_progress
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_2, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.lesson_progress WHERE user_id = v_stu_1;
    ASSERT v_cnt = 0, 'FAIL: Student 2 must not read Student 1 lesson_progress';

    v_blocked := false;
    BEGIN
        INSERT INTO public.lesson_progress (user_id, course_id, lesson_id, completed)
        VALUES (v_stu_2, v_course_pub, v_lesson_1, true);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Unenrolled student must not write lesson_progress';

    RAISE NOTICE 'ALL PHASE A2 AUTHORIZATION, POLICY & TRIGGER CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
