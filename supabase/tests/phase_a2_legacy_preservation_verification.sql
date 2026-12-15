-- Roshani LMS - Phase A2 Legacy Upgrade Data Preservation Verification (Path B ONLY)
-- Run AFTER applying phase1_legacy_prod_baseline.sql, Phase 2 migrations,
-- phase1_legacy_seed.sql, and the corrected Phase 3 & Phase 4 migrations.
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_admin_id UUID := '99999999-0000-4000-8000-000000000001';
    v_stu_id   UUID := '99999999-0000-4000-8000-000000000002';
    v_cnt      INT;
    v_udt      TEXT;
    v_aud      TEXT;
    v_status   TEXT;
    v_pub_at   TIMESTAMPTZ;
    v_created  TIMESTAMPTZ;
BEGIN
    -- 1. Legacy announcements preserved & backfilled properly
    SELECT COUNT(*) INTO v_cnt
    FROM public.announcements
    WHERE id IN ('99999999-2222-4000-8000-000000000001', '99999999-2222-4000-8000-000000000002');
    ASSERT v_cnt = 2, format('FAIL: Expected 2 legacy announcements preserved, got %s', v_cnt);

    SELECT target_audience, status, published_at, created_at
    INTO v_aud, v_status, v_pub_at, v_created
    FROM public.announcements
    WHERE id = '99999999-2222-4000-8000-000000000001';
    ASSERT v_aud = 'all' AND v_status = 'published' AND v_pub_at = v_created,
        format('FAIL: Global legacy announcement backfill mismatch (aud=%s status=%s pub=%s created=%s)', v_aud, v_status, v_pub_at, v_created);

    SELECT target_audience, status, published_at, created_at
    INTO v_aud, v_status, v_pub_at, v_created
    FROM public.announcements
    WHERE id = '99999999-2222-4000-8000-000000000002';
    ASSERT v_aud = 'course' AND v_status = 'published' AND v_pub_at = v_created,
        format('FAIL: Course legacy announcement backfill mismatch (aud=%s status=%s pub=%s created=%s)', v_aud, v_status, v_pub_at, v_created);

    -- 2. Legacy lesson_progress preserved intact as lesson_progress_legacy_v1 with integer lesson_id
    SELECT udt_name INTO v_udt
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'lesson_progress_legacy_v1' AND column_name = 'lesson_id';
    ASSERT v_udt = 'int4', format('FAIL: lesson_progress_legacy_v1.lesson_id must remain int4, got %s', v_udt);

    SELECT COUNT(*) INTO v_cnt
    FROM public.lesson_progress_legacy_v1
    WHERE (id = '99999999-4444-4000-8000-000000000001' AND lesson_id = 101 AND lesson_title = 'Legacy Intro Lesson' AND completed = true)
       OR (id = '99999999-4444-4000-8000-000000000002' AND lesson_id = 102 AND lesson_title = 'Legacy Deep Dive' AND completed = true);
    ASSERT v_cnt = 2, format('FAIL: Expected 2 intact legacy lesson_progress rows in archive, got %s', v_cnt);

    -- Canonical lesson_progress is fresh UUID table (0 rows migrated without explicit mapping!)
    SELECT COUNT(*) INTO v_cnt FROM public.lesson_progress;
    ASSERT v_cnt = 0, format('FAIL: Canonical UUID lesson_progress must not receive guessed legacy rows, got %s', v_cnt);

    -- 3. Legacy archive RLS policies locked down (old broad policies removed)
    SELECT COUNT(*) INTO v_cnt
    FROM pg_policies
    WHERE schemaname = 'public'
      AND tablename = 'lesson_progress_legacy_v1'
      AND policyname IN (
          'Admins manage lesson progress', 'Users create own lesson progress',
          'Users delete own lesson progress', 'Users update own lesson progress',
          'Users view own lesson progress'
      );
    ASSERT v_cnt = 0, format('FAIL: Found %s obsolete policy(ies) on lesson_progress_legacy_v1', v_cnt);

    ASSERT NOT has_table_privilege('anon', 'public.lesson_progress_legacy_v1', 'SELECT'),
        'FAIL: anon must not have SELECT on lesson_progress_legacy_v1';
    ASSERT NOT has_table_privilege('authenticated', 'public.lesson_progress_legacy_v1', 'INSERT'),
        'FAIL: authenticated must not have INSERT on lesson_progress_legacy_v1';
    ASSERT NOT has_table_privilege('authenticated', 'public.lesson_progress_legacy_v1', 'UPDATE'),
        'FAIL: authenticated must not have UPDATE on lesson_progress_legacy_v1';
    ASSERT NOT has_table_privilege('authenticated', 'public.lesson_progress_legacy_v1', 'DELETE'),
        'FAIL: authenticated must not have DELETE on lesson_progress_legacy_v1';

    -- 4. Legacy enrollments & quiz_results preserved intact
    SELECT COUNT(*) INTO v_cnt FROM public.enrollments WHERE id = '99999999-3333-4000-8000-000000000001';
    ASSERT v_cnt = 1, 'FAIL: Legacy enrollment record missing';
    SELECT COUNT(*) INTO v_cnt FROM public.quiz_results WHERE id = '99999999-5555-4000-8000-000000000001';
    ASSERT v_cnt = 1, 'FAIL: Legacy quiz_results record missing';

    -- 5. Student cannot read lesson_progress_legacy_v1; Admin CAN read it
    PERFORM set_config('role', 'authenticated', true);
    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_stu_id, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.lesson_progress_legacy_v1;
    ASSERT v_cnt = 0, 'FAIL: Student must not read lesson_progress_legacy_v1';

    PERFORM set_config('request.jwt.claims', json_build_object('sub', v_admin_id, 'role', 'authenticated')::TEXT, true);
    SELECT COUNT(*) INTO v_cnt FROM public.lesson_progress_legacy_v1;
    ASSERT v_cnt = 2, format('FAIL: Admin should read 2 archived legacy lesson_progress rows, got %s', v_cnt);

    RAISE NOTICE 'ALL PHASE A2 LEGACY DATA PRESERVATION CHECKS PASSED (rolling back).';
END $$;

ROLLBACK;
