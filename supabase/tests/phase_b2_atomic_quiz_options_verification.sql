-- Roshani LMS - Phase B.2 Atomic Quiz Options RPC Verification Script (B1-04)
-- Runs inside BEGIN ... ROLLBACK on BOTH Path A (fresh baseline) and Path B (legacy upgrade).
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_fac_owner   UUID := 'b2111111-0000-4000-8000-000000000001';
    v_fac_other   UUID := 'b2111111-0000-4000-8000-000000000002';
    v_fac_rev     UUID := 'b2111111-0000-4000-8000-000000000003';
    v_fac_susp    UUID := 'b2111111-0000-4000-8000-000000000004';
    v_stu         UUID := 'b2111111-0000-4000-8000-000000000005';

    v_course_1    UUID := 'b2222222-0000-4000-8000-000000000001';
    v_course_2    UUID := 'b2222222-0000-4000-8000-000000000002';
    v_quiz_1      UUID := 'b2222222-0000-4000-8000-000000000011';
    v_quiz_2      UUID := 'b2222222-0000-4000-8000-000000000012';
    v_q1          UUID := 'b2222222-0000-4000-8000-000000000021';
    v_q2          UUID := 'b2222222-0000-4000-8000-000000000022';
    v_opt_old_1   UUID := 'b2222222-0000-4000-8000-000000000031';
    v_opt_old_2   UUID := 'b2222222-0000-4000-8000-000000000032';
    v_opt_q2      UUID := 'b2222222-0000-4000-8000-000000000033';
    v_opt_new_1   UUID := 'b2222222-0000-4000-8000-000000000041';
    v_opt_new_2   UUID := 'b2222222-0000-4000-8000-000000000042';
    v_opt_new_3   UUID := 'b2222222-0000-4000-8000-000000000043';

    v_res         JSONB;
    v_cnt         INT;
    v_blocked     BOOLEAN;
    v_err         BOOLEAN;
BEGIN
    -- 1. Least privilege: anon must NOT execute replace_quiz_options
    ASSERT NOT has_function_privilege('anon', 'public.replace_quiz_options(uuid,uuid,uuid,jsonb)', 'EXECUTE'),
        'FAIL: anon must NOT execute replace_quiz_options';

    -- Seed test identities
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_fac_owner, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b2-owner@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_other, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b2-other@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_rev,   '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b2-rev@test.local',   '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_susp,  '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b2-susp@test.local',  '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu,       '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b2-stu@test.local',   '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    UPDATE public.profiles SET role = 'Faculty', full_name = 'B2 Owner', account_status = 'ACTIVE' WHERE id = v_fac_owner;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'B2 Other', account_status = 'ACTIVE' WHERE id = v_fac_other;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'B2 Reviewer', account_status = 'ACTIVE' WHERE id = v_fac_rev;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'B2 Suspended', account_status = 'SUSPENDED' WHERE id = v_fac_susp;
    UPDATE public.profiles SET role = 'Student', full_name = 'B2 Student', account_status = 'ACTIVE' WHERE id = v_stu;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id, enrollment_type) VALUES
        (v_course_1, 'B2 Course 1', 'B2 Owner', 'Desc', '4 Weeks', 'Sync', 'published', v_fac_owner, 'open'),
        (v_course_2, 'B2 Course 2', 'B2 Other', 'Desc', '4 Weeks', 'Sync', 'published', v_fac_other, 'open');

    INSERT INTO public.course_enrollments (user_id, course_id, status) VALUES
        (v_stu, v_course_1, 'active');

    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active) VALUES
        (v_fac_rev, v_course_1, 'REVIEWER', true),
        (v_fac_susp, v_course_1, 'CO_INSTRUCTOR', true);

    INSERT INTO public.quizzes (id, course_id, title, is_published, max_attempts, passing_percentage) VALUES
        (v_quiz_1, v_course_1, 'B2 Quiz 1', true, 3, 60),
        (v_quiz_2, v_course_2, 'B2 Quiz 2', true, 3, 60);

    INSERT INTO public.quiz_questions (id, quiz_id, course_id, question_text, question_type, explanation, points) VALUES
        (v_q1, v_quiz_1, v_course_1, 'Which language?', 'multiple_choice', 'Kotlin', 1),
        (v_q2, v_quiz_2, v_course_2, 'Other course question?', 'multiple_choice', 'Yes', 1);

    INSERT INTO public.quiz_options (id, question_id, course_id, option_text, is_correct, sort_order) VALUES
        (v_opt_old_1, v_q1, v_course_1, 'Old Correct', true, 0),
        (v_opt_old_2, v_q1, v_course_1, 'Old Wrong', false, 1),
        (v_opt_q2,    v_q2, v_course_2, 'Q2 Opt', true, 0);

    -- Impersonate authenticated role
    PERFORM set_config('role', 'authenticated', true);

    -- 2. Student must be denied (42501) and direct SELECT on is_correct stays revoked
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must be denied replace_quiz_options';

    v_blocked := false;
    BEGIN
        PERFORM is_correct FROM public.quiz_options WHERE question_id = v_q1;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student direct SELECT on quiz_options.is_correct must remain revoked';

    -- 3. Unrelated faculty must be denied (42501)
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_other, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: unrelated faculty must be denied replace_quiz_options';

    -- 4. Active REVIEWER faculty must be denied (42501)
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_rev, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER faculty must be denied replace_quiz_options';

    -- 5. Suspended faculty must be denied (42501)
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_susp, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: suspended faculty must be denied replace_quiz_options';

    -- Switch to authorized owner faculty
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_owner, 'role', 'authenticated')::TEXT, true);

    -- 6. Cross-quiz / cross-course mismatch must fail without deleting existing options
    v_err := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_2, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: cross-quiz mismatch must be rejected';

    -- 7a. Invalid payload (< 2 options) rejected & existing options preserved
    v_err := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'Only One', 'is_correct', true, 'sort_order', 0)
            )
        );
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: fewer than 2 options must be rejected';

    -- 7b. Invalid payload (0 correct options) rejected
    v_err := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', false, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: 0 correct options must be rejected';

    -- 7c. Invalid payload (2 correct options) rejected
    v_err := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_new_1, 'option_text', 'A', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B', 'is_correct', true, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: 2 correct options must be rejected';

    -- 7d. Option ID hijacking from another question rejected
    v_err := false;
    BEGIN
        PERFORM public.replace_quiz_options(
            v_q1, v_quiz_1, v_course_1,
            jsonb_build_array(
                jsonb_build_object('id', v_opt_q2,    'option_text', 'Hijack', 'is_correct', true, 'sort_order', 0),
                jsonb_build_object('id', v_opt_new_2, 'option_text', 'B',      'is_correct', false, 'sort_order', 1)
            )
        );
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: hijacking option id from another question must be rejected';

    -- Confirm original 2 options are STILL completely intact after all rejected calls!
    SELECT COUNT(*) INTO v_cnt FROM public.quiz_options WHERE question_id = v_q1;
    ASSERT v_cnt = 2, format('FAIL: expected original 2 options preserved after failures, got %s', v_cnt);

    -- 8. Authorized atomic replacement succeeds
    v_res := public.replace_quiz_options(
        v_q1, v_quiz_1, v_course_1,
        jsonb_build_array(
            jsonb_build_object('id', v_opt_new_1, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'Kotlin', 'is_correct', true, 'sort_order', 0),
            jsonb_build_object('id', v_opt_new_2, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'COBOL', 'is_correct', false, 'sort_order', 1),
            jsonb_build_object('id', v_opt_new_3, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'Pascal', 'is_correct', false, 'sort_order', 2)
        )
    );
    ASSERT (v_res ->> 'replaced_count')::INT = 3,
        format('FAIL: expected replaced_count=3, got %s', v_res);

    SELECT COUNT(*) INTO v_cnt FROM public.quiz_options WHERE question_id = v_q1;
    ASSERT v_cnt = 3, format('FAIL: expected 3 options after replace, got %s', v_cnt);

    -- 9. Retry with identical payload is idempotent (zero duplicates, exact IDs preserved)
    v_res := public.replace_quiz_options(
        v_q1, v_quiz_1, v_course_1,
        jsonb_build_array(
            jsonb_build_object('id', v_opt_new_1, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'Kotlin', 'is_correct', true, 'sort_order', 0),
            jsonb_build_object('id', v_opt_new_2, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'COBOL', 'is_correct', false, 'sort_order', 1),
            jsonb_build_object('id', v_opt_new_3, 'question_id', v_q1, 'course_id', v_course_1, 'option_text', 'Pascal', 'is_correct', false, 'sort_order', 2)
        )
    );
    ASSERT (v_res ->> 'replaced_count')::INT = 3,
        format('FAIL: expected replaced_count=3 on retry, got %s', v_res);

    SELECT COUNT(*) INTO v_cnt FROM public.quiz_options WHERE question_id = v_q1;
    ASSERT v_cnt = 3, format('FAIL: expected 3 options after idempotent retry, got %s', v_cnt);

    SELECT COUNT(*) INTO v_cnt FROM public.quiz_options WHERE id IN (v_opt_new_1, v_opt_new_2, v_opt_new_3) AND question_id = v_q1;
    ASSERT v_cnt = 3, format('FAIL: expected exact option IDs preserved on retry, got %s', v_cnt);

    RAISE NOTICE 'ALL PHASE B.2 ATOMIC QUIZ OPTIONS CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
