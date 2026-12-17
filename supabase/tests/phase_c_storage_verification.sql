-- Roshani LMS - Phase C-A Storage Security & Behavioral Verification Script
-- Covers:
--   1. Private bucket config (public = false, size limits, MIME allowlists).
--   2. Storage RLS catalog checks & zero anon access.
--   3. Function privilege hygiene (SECURITY DEFINER, SET search_path = '').
--   4. Column-level least privilege preservation on assignment_submissions.
--   5. Authorized vs unauthorized uploads, downloads, overwrites, deletes,
--      cross-user access, cross-course access, REVIEWER read-only enforcement,
--      suspended account blocking, path traversal rejection, and Admin management.
-- Runs entirely inside BEGIN ... ROLLBACK so zero test records remain.

BEGIN;

-- ===========================================================================
-- A. Catalog, Bucket, Privilege & Metadata Checks
-- ===========================================================================

DO $$
DECLARE
    v_cr_public BOOLEAN;
    v_cr_limit BIGINT;
    v_cr_mimes TEXT[];
    v_as_public BOOLEAN;
    v_as_limit BIGINT;
    v_as_mimes TEXT[];
    v_anon_storage_policies INT;
    v_auth_obj_update_policies INT;
    v_bad_funcs INT;
    v_bad_revokes INT;
BEGIN
    SELECT public, file_size_limit, allowed_mime_types
    INTO v_cr_public, v_cr_limit, v_cr_mimes
    FROM storage.buckets WHERE id = 'course-resources';
    ASSERT FOUND, 'FAIL: bucket course-resources missing';
    ASSERT v_cr_public = false, 'FAIL: course-resources must be private (public=false)';
    ASSERT v_cr_limit = 52428800, 'FAIL: course-resources file_size_limit must be 52428800 (50 MiB)';
    ASSERT 'application/pdf' = ANY(v_cr_mimes) AND 'video/mp4' = ANY(v_cr_mimes),
        'FAIL: course-resources allowed_mime_types incomplete';

    SELECT public, file_size_limit, allowed_mime_types
    INTO v_as_public, v_as_limit, v_as_mimes
    FROM storage.buckets WHERE id = 'assignment-submissions';
    ASSERT FOUND, 'FAIL: bucket assignment-submissions missing';
    ASSERT v_as_public = false, 'FAIL: assignment-submissions must be private (public=false)';
    ASSERT v_as_limit = 26214400, 'FAIL: assignment-submissions file_size_limit must be 26214400 (25 MiB)';
    ASSERT 'application/pdf' = ANY(v_as_mimes) AND NOT ('video/mp4' = ANY(v_as_mimes)),
        'FAIL: assignment-submissions allowed_mime_types mismatch';

    -- Expect zero policies granted to anon on storage schema
    SELECT COUNT(*) INTO v_anon_storage_policies
    FROM pg_policies
    WHERE schemaname = 'storage'
      AND 'anon'::name = ANY(roles);
    ASSERT v_anon_storage_policies = 0, 'FAIL: anon must have zero policies on storage schema';

    -- Expect zero UPDATE (overwrite) policies on storage.objects for authenticated/anon
    SELECT COUNT(*) INTO v_auth_obj_update_policies
    FROM pg_policies
    WHERE schemaname = 'storage'
      AND tablename = 'objects'
      AND cmd IN ('UPDATE', 'ALL')
      AND ('authenticated'::name = ANY(roles) OR 'anon'::name = ANY(roles) OR 'public'::name = ANY(roles));
    ASSERT v_auth_obj_update_policies = 0,
        'FAIL: storage.objects must not expose UPDATE/ALL policies to non-service roles';

    -- Verify all new SECURITY DEFINER helpers have explicit empty search_path
    SELECT COUNT(*) INTO v_bad_funcs
    FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public'
      AND p.proname IN (
          'is_active_account',
          'can_select_course_resource_object',
          'can_insert_course_resource_object',
          'can_delete_course_resource_object',
          'can_select_assignment_submission_object',
          'can_insert_assignment_submission_object',
          'can_delete_assignment_submission_object',
          'enforce_lesson_resource_storage_integrity',
          'enforce_submission_storage_integrity',
          'list_storage_objects_admin'
      )
      AND (
          NOT p.prosecdef
          OR p.proconfig IS NULL
          OR NOT ('search_path=' = ANY(p.proconfig) OR 'search_path=""' = ANY(p.proconfig))
      );
    ASSERT v_bad_funcs = 0, 'FAIL: One or more Phase C Storage SECURITY DEFINER functions lack SET search_path = ''''''';

    -- Verify grading columns stay strictly ungranted on assignment_submissions
    SELECT COUNT(*) INTO v_bad_revokes
    FROM information_schema.column_privileges
    WHERE table_schema = 'public'
      AND grantee = 'authenticated'
      AND table_name = 'assignment_submissions'
      AND column_name IN ('id', 'score', 'feedback', 'graded_by', 'graded_at')
      AND privilege_type IN ('INSERT', 'UPDATE');
    ASSERT v_bad_revokes = 0, 'FAIL: Grading columns or id must remain ungranted on assignment_submissions';
END $$;

-- ===========================================================================
-- B. Behavioral Security Verification (Role Switching + Claims)
-- ===========================================================================
DO $$
DECLARE
    v_admin     UUID := 'c0000000-0000-4000-8000-000000000001';
    v_fac_a     UUID := 'c0000000-0000-4000-8000-000000000002';
    v_fac_b     UUID := 'c0000000-0000-4000-8000-000000000003';
    v_fac_rev   UUID := 'c0000000-0000-4000-8000-000000000004';
    v_stu_1     UUID := 'c0000000-0000-4000-8000-000000000005';
    v_stu_2     UUID := 'c0000000-0000-4000-8000-000000000006';
    v_stu_susp  UUID := 'c0000000-0000-4000-8000-000000000007';

    v_course_a  UUID := 'c1000000-0000-4000-8000-000000000001';
    v_course_b  UUID := 'c1000000-0000-4000-8000-000000000002';
    v_sec_a     UUID := 'c2000000-0000-4000-8000-000000000001';
    v_sec_b     UUID := 'c2000000-0000-4000-8000-000000000002';
    v_lesson_a  UUID := 'c3000000-0000-4000-8000-000000000001';
    v_lesson_a_unpub UUID := 'c3000000-0000-4000-8000-000000000002';
    v_lesson_b  UUID := 'c3000000-0000-4000-8000-000000000003';
    v_assign_a  UUID := 'c4000000-0000-4000-8000-000000000001';
    v_assign_b  UUID := 'c4000000-0000-4000-8000-000000000002';

    v_res_a_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/lessons/c3000000-0000-4000-8000-000000000001/d1000000-0000-4000-8000-000000000001.pdf';
    v_res_a_unpub_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/lessons/c3000000-0000-4000-8000-000000000002/d1000000-0000-4000-8000-000000000002.pdf';
    v_res_a_repl_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/lessons/c3000000-0000-4000-8000-000000000001/d1000000-0000-4000-8000-000000000003.pdf';
    v_res_b_path TEXT := 'courses/c1000000-0000-4000-8000-000000000002/lessons/c3000000-0000-4000-8000-000000000003/d1000000-0000-4000-8000-000000000004.pdf';
    v_sub_s1_draft_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/assignments/c4000000-0000-4000-8000-000000000001/students/c0000000-0000-4000-8000-000000000005/e1000000-0000-4000-8000-000000000001.pdf';
    v_sub_s1_graded_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/assignments/c4000000-0000-4000-8000-000000000001/students/c0000000-0000-4000-8000-000000000005/e1000000-0000-4000-8000-000000000002.pdf';
    v_sub_s2_path TEXT := 'courses/c1000000-0000-4000-8000-000000000001/assignments/c4000000-0000-4000-8000-000000000001/students/c0000000-0000-4000-8000-000000000006/e1000000-0000-4000-8000-000000000003.pdf';

    v_res_id UUID := 'f1000000-0000-4000-8000-000000000001';
    v_sub_id UUID;
    v_cnt INT;
    v_blocked BOOLEAN;
BEGIN
    -- Simulate storage-api's statement guard flag inside this rolled-back test transaction
    -- so PostgreSQL exercises our storage.objects DELETE RLS policies across all roles.
    PERFORM set_config('storage.allow_delete_query', 'true', true);

    -- Seed test identities & courses safely inside transaction
    INSERT INTO auth.users (
        id, instance_id, aud, role, email, encrypted_password,
        email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
    ) VALUES
        (v_admin,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-admin@test.local',    '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_fac_a,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-faca@test.local',     '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_fac_b,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-facb@test.local',     '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_fac_rev,  '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-facrev@test.local',   '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_stu_1,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-stu1@test.local',     '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_stu_2,    '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-stu2@test.local',     '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb),
        (v_stu_susp, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'pc-stususp@test.local',  '$2a$10$hash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{}'::jsonb, '{}'::jsonb)
    ON CONFLICT (id) DO NOTHING;

    INSERT INTO public.profiles (id, full_name, role, account_status) VALUES
        (v_admin,    'PC Admin',           'Admin',   'ACTIVE'),
        (v_fac_a,    'PC Faculty A',       'Faculty', 'ACTIVE'),
        (v_fac_b,    'PC Faculty B',       'Faculty', 'ACTIVE'),
        (v_fac_rev,  'PC Faculty Rev',     'Faculty', 'ACTIVE'),
        (v_stu_1,    'PC Student 1',       'Student', 'ACTIVE'),
        (v_stu_2,    'PC Student 2',       'Student', 'ACTIVE'),
        (v_stu_susp, 'PC Student Susp',    'Student', 'SUSPENDED')
    ON CONFLICT (id) DO UPDATE SET role = EXCLUDED.role, account_status = EXCLUDED.account_status;

    INSERT INTO public.courses (id, title, instructor, instructor_id, status, enrollment_type) VALUES
        (v_course_a, 'Phase C Storage Course A', 'PC Faculty A', v_fac_a, 'published', 'open'),
        (v_course_b, 'Phase C Storage Course B', 'PC Faculty B', v_fac_b, 'published', 'open');

    INSERT INTO public.faculty_course_assignments (faculty_user_id, course_id, assignment_role, is_active) VALUES
        (v_fac_rev, v_course_a, 'REVIEWER', true);

    INSERT INTO public.course_sections (id, course_id, title, sort_order, is_published) VALUES
        (v_sec_a, v_course_a, 'Sec A', 0, true),
        (v_sec_b, v_course_b, 'Sec B', 0, true);

    INSERT INTO public.lessons (id, course_id, section_id, title, lesson_type, sort_order, is_published) VALUES
        (v_lesson_a,       v_course_a, v_sec_a, 'Lesson A Pub',   'document', 0, true),
        (v_lesson_a_unpub, v_course_a, v_sec_a, 'Lesson A Draft', 'document', 1, false),
        (v_lesson_b,       v_course_b, v_sec_b, 'Lesson B Pub',   'document', 0, true);

    INSERT INTO public.assignments (id, course_id, lesson_id, title, is_published) VALUES
        (v_assign_a, v_course_a, v_lesson_a, 'Assignment A', true),
        (v_assign_b, v_course_b, v_lesson_b, 'Assignment B', true);

    -- Stu 1 & Suspended Stu active in Course A; Stu 2 enrolled only in Course B
    INSERT INTO public.course_enrollments (user_id, course_id, status) VALUES
        (v_stu_1,    v_course_a, 'active'),
        (v_stu_susp, v_course_a, 'active'),
        (v_stu_2,    v_course_b, 'active');

    -- -----------------------------------------------------------------------
    -- 1. anon must have ZERO access to storage.buckets & storage.objects
    -- -----------------------------------------------------------------------
    PERFORM set_config('role', 'anon', true);
    PERFORM set_config('request.jwt.claims', '{}', true);

    SELECT COUNT(*) INTO v_cnt FROM storage.buckets;
    ASSERT v_cnt = 0, 'FAIL: anon must see 0 storage buckets';

    SELECT COUNT(*) INTO v_cnt FROM storage.objects;
    ASSERT v_cnt = 0, 'FAIL: anon must see 0 storage objects';

    -- -----------------------------------------------------------------------
    -- 2. Faculty A authorized upload + metadata link on Course A
    -- -----------------------------------------------------------------------
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);

    INSERT INTO storage.objects (bucket_id, name, owner, owner_id, metadata)
    VALUES
        ('course-resources', v_res_a_path,       v_fac_a, v_fac_a::TEXT, '{"mimetype":"application/pdf","size":1024}'::jsonb),
        ('course-resources', v_res_a_unpub_path, v_fac_a, v_fac_a::TEXT, '{"mimetype":"application/pdf","size":2048}'::jsonb);

    INSERT INTO public.lesson_resources (
        id, lesson_id, course_id, title, resource_type, url, mime_type,
        storage_bucket, storage_path, file_name, file_size_bytes
    ) VALUES (
        v_res_id,
        v_lesson_a,
        v_course_a,
        'Design Spec PDF',
        'pdf',
        'https://jnkvtexlalmgmgmjnvec.supabase.co/storage/v1/object/authenticated/course-resources/' || v_res_a_path,
        'application/pdf',
        'course-resources',
        v_res_a_path,
        'design_spec.pdf',
        1024
    );

    -- Faculty A CANNOT upload to Course B (cross-course denied)
    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('course-resources', v_res_b_path, v_fac_a, v_fac_a::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Faculty A must not upload to Course B';

    -- Path traversal / non-UUID paths denied (and must not throw 22P02 cast errors)
    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('course-resources', 'courses/' || v_course_a::TEXT || '/lessons/../evil.pdf', v_fac_a, v_fac_a::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Path traversal must be rejected by RLS';

    -- Overwrite (UPDATE) on storage.objects strictly blocked even for owner Faculty A
    UPDATE storage.objects SET metadata = '{"tampered":true}'::jsonb
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Direct UPDATE/overwrite on storage.objects must be denied';

    -- -----------------------------------------------------------------------
    -- 3. Faculty B (unassigned) denied download & delete on Course A
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_b, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    ASSERT v_cnt = 0, 'FAIL: Unassigned Faculty B must not see Course A resource';

    DELETE FROM storage.objects WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Unassigned Faculty B must not delete Course A resource';

    -- -----------------------------------------------------------------------
    -- 4. REVIEWER Faculty can SELECT Course A resources, CANNOT upload or delete
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_rev, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    ASSERT v_cnt = 1, 'FAIL: REVIEWER should read Course A resource';

    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('course-resources', v_res_a_repl_path, v_fac_rev, v_fac_rev::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: REVIEWER must not upload to course-resources';

    DELETE FROM storage.objects WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: REVIEWER must not delete course-resources';

    -- -----------------------------------------------------------------------
    -- 5. Student 1: can download published Course A resource, NOT unpublished lesson, NOT upload/delete resource
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    ASSERT v_cnt = 1, 'FAIL: Enrolled Student 1 should see published Course A resource';

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_unpub_path;
    ASSERT v_cnt = 0, 'FAIL: Enrolled Student 1 must NOT see unpublished lesson resource';

    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('course-resources', v_res_a_repl_path, v_stu_1, v_stu_1::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Student must not upload to course-resources';

    DELETE FROM storage.objects WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Student must not delete course-resources';

    -- -----------------------------------------------------------------------
    -- 6. Unenrolled Student 2 cannot access Course A resources or upload to Course A submissions
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_2, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    ASSERT v_cnt = 0, 'FAIL: Unenrolled Student 2 must not see Course A resources';

    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('assignment-submissions', v_sub_s2_path, v_stu_2, v_stu_2::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Unenrolled Student 2 must not upload to Course A assignment-submissions';

    -- -----------------------------------------------------------------------
    -- 7. Suspended Student denied despite active enrollment row
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_susp, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'course-resources' AND name = v_res_a_path;
    ASSERT v_cnt = 0, 'FAIL: Suspended student must not read Course A resource';

    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (
            bucket_id, name, owner, owner_id
        ) VALUES (
            'assignment-submissions',
            'courses/' || v_course_a::TEXT || '/assignments/' || v_assign_a::TEXT || '/students/' || v_stu_susp::TEXT || '/e1000000-0000-4000-8000-000000000099.pdf',
            v_stu_susp,
            v_stu_susp::TEXT
        );
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Suspended student must not upload submission';

    -- -----------------------------------------------------------------------
    -- 8. Student 1 submission upload, cross-student spoof rejection, & delete restriction after submit/grade
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_1, 'role', 'authenticated')::TEXT, true);

    -- Spoofing Student 2 folder denied
    v_blocked := false;
    BEGIN
        INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
        VALUES ('assignment-submissions', v_sub_s2_path, v_stu_1, v_stu_1::TEXT);
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Student 1 must not upload under Student 2 path';

    -- Upload two own objects: one draft-deletable, one submitted/graded
    INSERT INTO storage.objects (bucket_id, name, owner, owner_id, metadata)
    VALUES
        ('assignment-submissions', v_sub_s1_draft_path,  v_stu_1, v_stu_1::TEXT, '{"mimetype":"application/pdf","size":1200}'::jsonb),
        ('assignment-submissions', v_sub_s1_graded_path, v_stu_1, v_stu_1::TEXT, '{"mimetype":"application/pdf","size":2400}'::jsonb);

    -- Can delete unlinked draft file before submitting it
    DELETE FROM storage.objects WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_draft_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 1, 'FAIL: Student 1 should delete unsubmitted/unlinked draft upload';

    -- Submit with storage attachment metadata (never allowing signed token URL or cross-user path)
    v_blocked := false;
    BEGIN
        INSERT INTO public.assignment_submissions (
            assignment_id, course_id, user_id, submission_text,
            attachment_url, attachment_name, attachment_bucket, attachment_path,
            attachment_mime_type, attachment_size_bytes, status
        ) VALUES (
            v_assign_a, v_course_a, v_stu_1, 'Bad signed token url',
            'https://jnkvtexlalmgmgmjnvec.supabase.co/storage/v1/object/sign/assignment-submissions/' || v_sub_s1_graded_path || '?token=evil',
            'work.pdf', 'assignment-submissions', v_sub_s1_graded_path, 'application/pdf', 2400, 'submitted'
        );
    EXCEPTION WHEN check_violation THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Signed ?token= URLs must not be stored in attachment_url';

    INSERT INTO public.assignment_submissions (
        assignment_id, course_id, user_id, submission_text,
        attachment_url, attachment_name, attachment_bucket, attachment_path,
        attachment_mime_type, attachment_size_bytes, status
    ) VALUES (
        v_assign_a, v_course_a, v_stu_1, 'Completed CAD worksheet',
        'https://jnkvtexlalmgmgmjnvec.supabase.co/storage/v1/object/authenticated/assignment-submissions/' || v_sub_s1_graded_path,
        'worksheet.pdf', 'assignment-submissions', v_sub_s1_graded_path, 'application/pdf', 2400, 'submitted'
    ) RETURNING id INTO v_sub_id;

    -- Student 1 CANNOT overwrite or delete submitted attachment
    UPDATE storage.objects SET name = v_sub_s1_draft_path
    WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Student 1 must not overwrite submitted attachment';

    DELETE FROM storage.objects WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Student 1 must not delete already submitted attachment';

    -- Faculty B (cross-course) cannot see Student 1's submission object
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_b, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    ASSERT v_cnt = 0, 'FAIL: Unassigned Faculty B must not see Course A student submission';

    -- Faculty A can download & grade Student 1's submission, but CANNOT delete student file
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_fac_a, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM storage.objects
    WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    ASSERT v_cnt = 1, 'FAIL: Assigned Faculty A should read Course A student submission';

    DELETE FROM storage.objects WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 0, 'FAIL: Non-admin Faculty must not delete student submission file';

    ASSERT public.grade_assignment_submission(v_sub_id, 95, 'Well structured', 'graded') = true,
        'FAIL: Faculty A should grade submission';

    -- Non-admin Faculty A cannot call Admin global list RPC
    v_blocked := false;
    BEGIN
        PERFORM * FROM public.list_storage_objects_admin();
    EXCEPTION WHEN insufficient_privilege THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Non-admin must not call list_storage_objects_admin';

    -- -----------------------------------------------------------------------
    -- 9. Admin global inspection & administrative delete
    -- -----------------------------------------------------------------------
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_admin, 'role', 'authenticated')::TEXT, true);

    SELECT COUNT(*) INTO v_cnt
    FROM public.list_storage_objects_admin(NULL, 100, 0)
    WHERE object_path IN (v_res_a_path, v_sub_s1_graded_path);
    ASSERT v_cnt = 2, 'FAIL: Admin should list objects across both buckets';

    DELETE FROM storage.objects WHERE bucket_id = 'assignment-submissions' AND name = v_sub_s1_graded_path;
    GET DIAGNOSTICS v_cnt = ROW_COUNT;
    ASSERT v_cnt = 1, 'FAIL: Admin should be able to perform administrative delete';

    RAISE NOTICE 'ALL PHASE C STORAGE BEHAVIORAL SECURITY CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
