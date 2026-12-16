-- Roshani LMS - Phase B.4 Enrollment Completion Guard Verification (B4-01)
-- Runs inside BEGIN ... ROLLBACK on staging and CI Path A / Path B.
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_fac_owner   UUID := 'b4111111-0000-4000-8000-000000000001';
    v_fac_other   UUID := 'b4111111-0000-4000-8000-000000000002';
    v_stu         UUID := 'b4111111-0000-4000-8000-000000000003';
    v_course      UUID := 'b4222222-0000-4000-8000-000000000001';
    v_blocked     BOOLEAN;
    v_status      TEXT;
    v_updated_cnt INT;
BEGIN
    -- 1. Least privilege: trigger function must not be directly executable by PUBLIC, anon, or authenticated
    ASSERT NOT has_function_privilege('anon', 'public.enforce_enrollment_status_transition()', 'EXECUTE'),
        'FAIL: anon must NOT execute enforce_enrollment_status_transition';
    ASSERT NOT has_function_privilege('authenticated', 'public.enforce_enrollment_status_transition()', 'EXECUTE'),
        'FAIL: authenticated must NOT execute enforce_enrollment_status_transition';

    -- Seed synthetic identities
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_fac_owner, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b4-guard-owner@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_fac_other, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b4-guard-other@test.local', '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb),
        (v_stu,       '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'b4-guard-stu@test.local',   '$2a$10$testplaceholderhash', now(), now(), now(), '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    UPDATE public.profiles SET role = 'Faculty', full_name = 'B4 Guard Owner', account_status = 'ACTIVE' WHERE id = v_fac_owner;
    UPDATE public.profiles SET role = 'Faculty', full_name = 'B4 Guard Other', account_status = 'ACTIVE' WHERE id = v_fac_other;
    UPDATE public.profiles SET role = 'Student', full_name = 'B4 Guard Student', account_status = 'ACTIVE' WHERE id = v_stu;

    INSERT INTO public.courses (id, title, instructor, description, duration, category, status, instructor_id, enrollment_type)
    VALUES (v_course, 'B4 Guard Course', 'B4 Guard Owner', 'Desc', '4 Weeks', 'Security', 'published', v_fac_owner, 'open');

    INSERT INTO public.course_enrollments (user_id, course_id, status)
    VALUES (v_stu, v_course, 'active');

    -- Switch to student
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu, 'role', 'authenticated')::TEXT, true);

    -- 2. Student CANNOT self-promote active -> completed
    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'completed'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not self-promote active enrollment to completed';

    -- 3. Student CANNOT set arbitrary status active -> rejected
    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'rejected'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not set enrollment status to rejected';

    -- 4. Student CAN cancel own active enrollment (active -> cancelled)
    UPDATE public.course_enrollments
    SET status = 'cancelled'
    WHERE user_id = v_stu AND course_id = v_course;
    SELECT status INTO v_status FROM public.course_enrollments WHERE user_id = v_stu AND course_id = v_course;
    ASSERT v_status = 'cancelled', 'FAIL: student must be allowed to cancel own active enrollment';

    -- 5. Student CANNOT resurrect cancelled -> active or completed
    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'active'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not update cancelled enrollment to active directly';

    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'completed'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not update cancelled enrollment to completed directly';

    -- 6. Non-owning faculty CANNOT mark enrollment completed
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_other, 'role', 'authenticated')::TEXT, true);
    UPDATE public.course_enrollments
    SET status = 'completed'
    WHERE user_id = v_stu AND course_id = v_course;
    GET DIAGNOSTICS v_updated_cnt = ROW_COUNT;
    ASSERT v_updated_cnt = 0, 'FAIL: non-owning faculty must not update another course enrollment';

    -- 7. Owning faculty CAN move cancelled -> active -> completed
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_owner, 'role', 'authenticated')::TEXT, true);
    UPDATE public.course_enrollments
    SET status = 'active'
    WHERE user_id = v_stu AND course_id = v_course;
    UPDATE public.course_enrollments
    SET status = 'completed'
    WHERE user_id = v_stu AND course_id = v_course;
    SELECT status INTO v_status FROM public.course_enrollments WHERE user_id = v_stu AND course_id = v_course;
    ASSERT v_status = 'completed', 'FAIL: owning faculty must be allowed to mark enrollment completed';

    -- 8. Student CANNOT alter completed enrollment back to active or cancelled
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu, 'role', 'authenticated')::TEXT, true);
    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'active'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not revert completed enrollment to active';

    v_blocked := false;
    BEGIN
        UPDATE public.course_enrollments
        SET status = 'cancelled'
        WHERE user_id = v_stu AND course_id = v_course;
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: student must not cancel completed enrollment';

    -- 9. Student CAN perform no-op same-status update? Keep strict: still blocked on completed? Wait, policy rejects status='completed' for student.
    RAISE NOTICE 'ALL PHASE B.4 ENROLLMENT COMPLETION GUARD CHECKS PASSED';
END $$;

ROLLBACK;
