-- Roshani LMS - Phase B Sync Idempotency & Least-Privilege Verification Script
-- Runs inside BEGIN ... ROLLBACK on BOTH Path A (fresh baseline) and Path B (legacy upgrade).
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_fac_a    UUID := 'f1111111-0000-4000-8000-000000000001';
    v_stu_1    UUID := 'f1111111-0000-4000-8000-000000000002';
    v_stu_2    UUID := 'f1111111-0000-4000-8000-000000000003';
    v_course   UUID := 'f2222222-0000-4000-8000-000000000001';
    v_quiz_1   UUID := 'f2222222-0000-4000-8000-000000000002';
    v_quiz_2   UUID := 'f2222222-0000-4000-8000-000000000003';
    v_q1       UUID := 'f2222222-0000-4000-8000-000000000004';
    v_opt_ok   UUID := 'f2222222-0000-4000-8000-000000000005';
    v_opt_bad  UUID := 'f2222222-0000-4000-8000-000000000006';
    v_assign   UUID := 'f2222222-0000-4000-8000-000000000007';

    v_att_1    UUID;
    v_att_2    UUID;
    v_att_3    UUID;
    v_sub_id   UUID;
    v_cnt      INT;
    v_blocked  BOOLEAN;
    v_err      BOOLEAN;
BEGIN
    -- Verify submit_quiz_attempt_idempotent is not callable by anon
    ASSERT NOT has_function_privilege('anon', 'public.submit_quiz_attempt_idempotent(uuid,jsonb,text)', 'EXECUTE'),
        'FAIL: anon must NOT execute submit_quiz_attempt_idempotent';

    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_fac_a, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pb-faca@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_1, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pb-stu1@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu_2, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pb-stu2@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    UPDATE public.profiles SET role = 'Faculty', full_name = 'PB Fac A', account_status = 'ACTIVE' WHERE id = v_fac_a;
    UPDATE public.profiles SET role = 'Student', full_name = 'PB Stu 1', account_status = 'ACTIVE' WHERE id = v_stu_1;
    UPDATE public.profiles SET role = 'Student', full_name = 'PB Stu 2', account_status = 'ACTIVE' WHERE id = v_stu_2;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id, enrollment_type)
    VALUES (v_course, 'Phase B Idempotency Course', 'PB Fac A', 'Sync tests', '4 Weeks', 'Sync', 'published', v_fac_a, 'open');

    INSERT INTO public.course_enrollments (user_id, course_id, status) VALUES
        (v_stu_1, v_course, 'active'),
        (v_stu_2, v_course, 'active');

    INSERT INTO public.quizzes (id, course_id, title, is_published, max_attempts, passing_percentage) VALUES
        (v_quiz_1, v_course, 'PB Quiz 1', true, 1, 50),
        (v_quiz_2, v_course, 'PB Quiz 2', true, 1, 50);

    INSERT INTO public.quiz_questions (id, quiz_id, course_id, question_text, question_type, explanation, points)
    VALUES (v_q1, v_quiz_1, v_course, '2+2=?', 'multiple_choice', '4', 1);

    INSERT INTO public.quiz_options (id, question_id, course_id, option_text, is_correct, sort_order) VALUES
        (v_opt_ok,  v_q1, v_course, '4', true,  0),
        (v_opt_bad, v_q1, v_course, '5', false, 1);

    INSERT INTO public.assignments (id, course_id, title, is_published, max_score)
    VALUES (v_assign, v_course, 'PB Assignment', true, 100);

    -- Impersonate Student 1
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);

    -- 1. First idempotent quiz submission succeeds (max_attempts = 1)
    SELECT attempt_id INTO v_att_1
    FROM public.submit_quiz_attempt_idempotent(v_quiz_1, jsonb_build_object(v_q1::TEXT, v_opt_ok::TEXT), 'req-quiz-stu1-001');
    ASSERT v_att_1 IS NOT NULL, 'FAIL: first idempotent quiz attempt should return attempt_id';

    -- 2. Retrying with same client_request_id returns EXACT same attempt_id without exhausting max_attempts!
    SELECT attempt_id INTO v_att_2
    FROM public.submit_quiz_attempt_idempotent(v_quiz_1, jsonb_build_object(v_q1::TEXT, v_opt_bad::TEXT), 'req-quiz-stu1-001');
    ASSERT v_att_2 = v_att_1, format('FAIL: retry must return same attempt_id (%s vs %s)', v_att_1, v_att_2);

    SELECT COUNT(*) INTO v_cnt FROM public.quiz_attempts WHERE quiz_id = v_quiz_1 AND user_id = v_stu_1;
    ASSERT v_cnt = 1, format('FAIL: expected 1 quiz attempt after retry, got %s', v_cnt);

    -- 3. Reusing the same client_request_id for a DIFFERENT quiz must fail
    v_err := false;
    BEGIN
        PERFORM * FROM public.submit_quiz_attempt_idempotent(v_quiz_2, '{}'::jsonb, 'req-quiz-stu1-001');
    EXCEPTION WHEN data_exception THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: reusing client_request_id across different quizzes must fail';

    -- 4. Student 2 CAN use the exact same client_request_id string (scoped per user!)
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_2, 'role', 'authenticated')::TEXT, true);
    SELECT attempt_id INTO v_att_3
    FROM public.submit_quiz_attempt_idempotent(v_quiz_1, jsonb_build_object(v_q1::TEXT, v_opt_ok::TEXT), 'req-quiz-stu1-001');
    ASSERT v_att_3 IS NOT NULL AND v_att_3 <> v_att_1,
        'FAIL: client_request_id uniqueness must be scoped per user_id';

    -- 5. Assignment submission with client_request_id works WITHOUT granting id or score
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);
    INSERT INTO public.assignment_submissions (assignment_id, course_id, user_id, submission_text, status, client_request_id)
    VALUES (v_assign, v_course, v_stu_1, 'First attempt', 'submitted', 'req-sub-stu1-001')
    RETURNING id INTO v_sub_id;
    ASSERT v_sub_id IS NOT NULL, 'FAIL: student submission with client_request_id should succeed';

    -- Duplicate insert with same client_request_id must hit unique_violation (23505)
    v_err := false;
    BEGIN
        INSERT INTO public.assignment_submissions (assignment_id, course_id, user_id, submission_text, status, client_request_id)
        VALUES (v_assign, v_course, v_stu_1, 'Duplicate retry', 'submitted', 'req-sub-stu1-001');
    EXCEPTION WHEN unique_violation THEN
        v_err := true;
    END;
    ASSERT v_err, 'FAIL: duplicate assignment_submissions client_request_id must raise unique_violation';

    -- Student still CANNOT insert explicit id or score
    v_blocked := false;
    BEGIN
        INSERT INTO public.assignment_submissions (id, assignment_id, course_id, user_id, submission_text, status, client_request_id)
        VALUES (pg_catalog.gen_random_uuid(), v_assign, v_course, v_stu_1, 'Spoof id', 'submitted', 'req-sub-spoof');
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must NOT insert explicit assignment_submissions.id';

    v_blocked := false;
    BEGIN
        UPDATE public.assignment_submissions SET score = 100 WHERE id = v_sub_id;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must NOT update assignment_submissions.score';

    v_blocked := false;
    BEGIN
        UPDATE public.assignment_submissions SET client_request_id = 'tampered' WHERE id = v_sub_id;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: authenticated must NOT update assignment_submissions.client_request_id';

    RAISE NOTICE 'ALL PHASE B IDEMPOTENCY & LEAST-PRIVILEGE CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
