-- Roshani LMS - Phase C Complete 65-Course Catalogue Verification
-- Runs inside BEGIN ... ROLLBACK on staging and CI Path A / Path B.
-- DO NOT run against production (kwglzrrtjukqjdwzcprn).

BEGIN;

DO $$
DECLARE
    v_pdm_cnt        INT;
    v_aec_cnt        INT;
    v_pro_cnt        INT;
    v_total_cat_cnt  INT;
    v_dup_cnt        INT;
    v_empty_desc_cnt INT;
    v_infra_pdm_desc TEXT;
    v_infra_aec_desc TEXT;
    v_cat_table_cnt  INT;
    v_blocked        BOOLEAN;
BEGIN
    SELECT COUNT(*) INTO v_pdm_cnt FROM public.courses WHERE category = 'PDM';
    SELECT COUNT(*) INTO v_aec_cnt FROM public.courses WHERE category = 'AEC';
    SELECT COUNT(*) INTO v_pro_cnt FROM public.courses WHERE category = 'PRO';
    SELECT COUNT(*) INTO v_total_cat_cnt FROM public.courses WHERE category IN ('PDM', 'AEC', 'PRO');

    ASSERT v_pdm_cnt = 30, pg_catalog.format('FAIL: Expected 30 PDM courses, found %s', v_pdm_cnt);
    ASSERT v_aec_cnt = 30, pg_catalog.format('FAIL: Expected 30 AEC courses, found %s', v_aec_cnt);
    ASSERT v_pro_cnt = 5,  pg_catalog.format('FAIL: Expected 5 PRO courses, found %s', v_pro_cnt);
    ASSERT v_total_cat_cnt = 65, pg_catalog.format('FAIL: Expected 65 total catalogue courses, found %s', v_total_cat_cnt);

    SELECT COUNT(*) INTO v_dup_cnt
    FROM (
        SELECT category, title
        FROM public.courses
        GROUP BY category, title
        HAVING COUNT(*) > 1
    ) d;
    ASSERT v_dup_cnt = 0, pg_catalog.format('FAIL: Found %s duplicate (category, title) groups', v_dup_cnt);

    SELECT COUNT(*) INTO v_empty_desc_cnt
    FROM public.courses
    WHERE category IN ('PDM', 'AEC', 'PRO')
      AND pg_catalog.length(pg_catalog.btrim(description)) = 0;
    ASSERT v_empty_desc_cnt = 0, pg_catalog.format('FAIL: Found %s catalogue courses with empty descriptions', v_empty_desc_cnt);

    -- Verify Autodesk Infraworks exists in both PDM and AEC with distinct descriptions
    SELECT description INTO v_infra_pdm_desc
    FROM public.courses
    WHERE id = '2e17b076-3c49-3620-bd9c-c6555e50a776'::uuid
      AND category = 'PDM'
      AND title = 'Autodesk Infraworks';
    ASSERT v_infra_pdm_desc IS NOT NULL, 'FAIL: Missing PDM Autodesk Infraworks';

    SELECT description INTO v_infra_aec_desc
    FROM public.courses
    WHERE id = 'c8218899-0590-36a6-8162-d4ef8b205188'::uuid
      AND category = 'AEC'
      AND title = 'Autodesk Infraworks';
    ASSERT v_infra_aec_desc IS NOT NULL, 'FAIL: Missing AEC Autodesk Infraworks';
    ASSERT v_infra_pdm_desc <> v_infra_aec_desc, 'FAIL: PDM and AEC Autodesk Infraworks must retain distinct descriptions';

    -- Verify within-category duplicate title is still rejected by uq_courses_category_title
    v_blocked := false;
    BEGIN
        INSERT INTO public.courses (id, title, instructor, description, duration, category, status, enrollment_type)
        VALUES (pg_catalog.gen_random_uuid(), 'AutoCAD Mechanical', 'Roshani Technologies', 'Dup check', '8 Weeks', 'PDM', 'published', 'open');
    EXCEPTION WHEN unique_violation THEN
        v_blocked := true;
    END;
    ASSERT v_blocked, 'FAIL: Duplicate (category, title) must be blocked by uq_courses_category_title';

    -- Verify course_categories seeded with all 3 categories
    SELECT COUNT(*) INTO v_cat_table_cnt
    FROM public.course_categories
    WHERE name IN (
        'Product Design Manufacture',
        'Architecture, Engineering & Construction',
        'Professional Courses'
    );
    ASSERT v_cat_table_cnt = 3, pg_catalog.format('FAIL: Expected 3 course_categories rows, found %s', v_cat_table_cnt);

    RAISE NOTICE 'ALL PHASE C COURSE CATALOGUE CHECKS PASSED';
END $$;

ROLLBACK;
