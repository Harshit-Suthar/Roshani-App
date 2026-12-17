-- Roshani LMS - Phase C-A: Supabase Storage Backend & Security
-- Additive, idempotent PostgreSQL + Supabase Storage migration.
-- Target staging: jnkvtexlalmgmgmjnvec
-- CRITICAL: Do NOT apply to production (kwglzrrtjukqjdwzcprn) without explicit release approval.
--
-- Scope:
--   1. Private Storage buckets: 'course-resources' (50 MiB) and 'assignment-submissions' (25 MiB).
--   2. Canonical UUID-based path validation and SQL-planner-safe UUID extractors.
--   3. Least-privilege SECURITY DEFINER authorization helpers (empty search_path) covering
--      ACTIVE account verification, Faculty course management vs read-only REVIEWER,
--      Student active enrollment/ownership, Admin management, and immutable-object protections.
--   4. Storage RLS policies on storage.buckets and storage.objects (strictly private, zero anon,
--      no UPDATE/overwrite for non-service roles, graded-evidence DELETE protection).
--   5. Additive Storage metadata columns, CHECK constraints, column-level grants, and consistency
--      triggers on public.lesson_resources and public.assignment_submissions.
--   6. Admin file listing helper RPC public.list_storage_objects_admin().

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. Private Storage Buckets
-- ---------------------------------------------------------------------------
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'course-resources',
    'course-resources',
    false,
    52428800, -- 50 MiB
    ARRAY[
        'application/pdf',
        'application/msword',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'application/vnd.ms-powerpoint',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
        'application/vnd.ms-excel',
        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'text/plain',
        'text/csv',
        'image/png',
        'image/jpeg',
        'image/webp',
        'video/mp4'
    ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    public = false,
    file_size_limit = EXCLUDED.file_size_limit,
    allowed_mime_types = EXCLUDED.allowed_mime_types;

INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'assignment-submissions',
    'assignment-submissions',
    false,
    26214400, -- 25 MiB
    ARRAY[
        'application/pdf',
        'application/msword',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'application/vnd.ms-powerpoint',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
        'application/vnd.ms-excel',
        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'text/plain',
        'text/csv',
        'image/png',
        'image/jpeg',
        'image/webp'
    ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    public = false,
    file_size_limit = EXCLUDED.file_size_limit,
    allowed_mime_types = EXCLUDED.allowed_mime_types;

-- ---------------------------------------------------------------------------
-- 2. Account Status, Canonical Path Validators & Safe UUID Extractors
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.is_active_account()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.profiles p
        WHERE p.id = (SELECT auth.uid())
          AND COALESCE(p.account_status, 'ACTIVE') = 'ACTIVE'
    );
$$;

REVOKE ALL ON FUNCTION public.is_active_account() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_active_account() TO authenticated, service_role;

-- Canonical course resource path:
--   courses/<course_uuid>/lessons/<lesson_uuid>/<file_uuid>.<ext>
CREATE OR REPLACE FUNCTION public.is_valid_course_resource_object_path(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE sql
IMMUTABLE
SET search_path = ''
AS $$
    SELECT COALESCE(
        p_name ~ '^courses/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/lessons/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.[a-z0-9]{1,10}$',
        false
    );
$$;

REVOKE ALL ON FUNCTION public.is_valid_course_resource_object_path(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_valid_course_resource_object_path(TEXT) TO authenticated, service_role;

-- Canonical assignment submission path:
--   courses/<course_uuid>/assignments/<assignment_uuid>/students/<student_uuid>/<file_uuid>.<ext>
CREATE OR REPLACE FUNCTION public.is_valid_assignment_submission_object_path(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE sql
IMMUTABLE
SET search_path = ''
AS $$
    SELECT COALESCE(
        p_name ~ '^courses/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/assignments/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/students/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.[a-z0-9]{1,10}$',
        false
    );
$$;

REVOKE ALL ON FUNCTION public.is_valid_assignment_submission_object_path(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_valid_assignment_submission_object_path(TEXT) TO authenticated, service_role;

-- PL/pgSQL extractors guarantee regex validation completes BEFORE any ::UUID cast
CREATE OR REPLACE FUNCTION public.extract_course_resource_course_id(p_name TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_valid_course_resource_object_path(p_name) THEN
        RETURN NULL;
    END IF;
    RETURN ((pg_catalog.string_to_array(p_name, '/'))[2])::UUID;
END;
$$;

REVOKE ALL ON FUNCTION public.extract_course_resource_course_id(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.extract_course_resource_course_id(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.extract_course_resource_lesson_id(p_name TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_valid_course_resource_object_path(p_name) THEN
        RETURN NULL;
    END IF;
    RETURN ((pg_catalog.string_to_array(p_name, '/'))[4])::UUID;
END;
$$;

REVOKE ALL ON FUNCTION public.extract_course_resource_lesson_id(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.extract_course_resource_lesson_id(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.extract_submission_course_id(p_name TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_valid_assignment_submission_object_path(p_name) THEN
        RETURN NULL;
    END IF;
    RETURN ((pg_catalog.string_to_array(p_name, '/'))[2])::UUID;
END;
$$;

REVOKE ALL ON FUNCTION public.extract_submission_course_id(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.extract_submission_course_id(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.extract_submission_assignment_id(p_name TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_valid_assignment_submission_object_path(p_name) THEN
        RETURN NULL;
    END IF;
    RETURN ((pg_catalog.string_to_array(p_name, '/'))[4])::UUID;
END;
$$;

REVOKE ALL ON FUNCTION public.extract_submission_assignment_id(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.extract_submission_assignment_id(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.extract_submission_student_id(p_name TEXT)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_valid_assignment_submission_object_path(p_name) THEN
        RETURN NULL;
    END IF;
    RETURN ((pg_catalog.string_to_array(p_name, '/'))[6])::UUID;
END;
$$;

REVOKE ALL ON FUNCTION public.extract_submission_student_id(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.extract_submission_student_id(TEXT) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 3. Storage Object Authorization Helpers (SECURITY DEFINER, empty search_path)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.can_select_course_resource_object(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_course_id UUID := public.extract_course_resource_course_id(p_name);
    v_lesson_id UUID := public.extract_course_resource_lesson_id(p_name);
BEGIN
    IF v_course_id IS NULL OR v_lesson_id IS NULL THEN
        RETURN false;
    END IF;

    IF NOT public.is_active_account() THEN
        RETURN false;
    END IF;

    IF public.is_admin() OR public.is_assigned_to_course(v_course_id) THEN
        RETURN EXISTS (
            SELECT 1
            FROM public.lessons l
            WHERE l.id = v_lesson_id
              AND l.course_id = v_course_id
        );
    END IF;

    IF public.has_active_enrollment(v_course_id) THEN
        RETURN EXISTS (
            SELECT 1
            FROM public.lessons l
            WHERE l.id = v_lesson_id
              AND l.course_id = v_course_id
              AND l.is_published = true
        );
    END IF;

    RETURN false;
END;
$$;

REVOKE ALL ON FUNCTION public.can_select_course_resource_object(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_select_course_resource_object(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.can_insert_course_resource_object(
    p_name TEXT,
    p_owner UUID DEFAULT NULL,
    p_owner_id TEXT DEFAULT NULL
)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_course_id UUID := public.extract_course_resource_course_id(p_name);
    v_lesson_id UUID := public.extract_course_resource_lesson_id(p_name);
BEGIN
    IF v_uid IS NULL OR v_course_id IS NULL OR v_lesson_id IS NULL THEN
        RETURN false;
    END IF;

    IF (p_owner IS NOT NULL AND p_owner <> v_uid)
       OR (p_owner_id IS NOT NULL AND p_owner_id <> v_uid::TEXT) THEN
        RETURN false;
    END IF;

    IF NOT public.can_manage_course(v_course_id) THEN
        RETURN false;
    END IF;

    RETURN EXISTS (
        SELECT 1
        FROM public.lessons l
        WHERE l.id = v_lesson_id
          AND l.course_id = v_course_id
    );
END;
$$;

REVOKE ALL ON FUNCTION public.can_insert_course_resource_object(TEXT, UUID, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_insert_course_resource_object(TEXT, UUID, TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.can_delete_course_resource_object(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_course_id UUID := public.extract_course_resource_course_id(p_name);
    v_lesson_id UUID := public.extract_course_resource_lesson_id(p_name);
BEGIN
    IF public.is_admin() THEN
        RETURN true;
    END IF;

    IF v_course_id IS NULL OR v_lesson_id IS NULL THEN
        RETURN false;
    END IF;

    RETURN public.can_manage_course(v_course_id)
       AND EXISTS (
           SELECT 1
           FROM public.lessons l
           WHERE l.id = v_lesson_id
             AND l.course_id = v_course_id
       );
END;
$$;

REVOKE ALL ON FUNCTION public.can_delete_course_resource_object(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_delete_course_resource_object(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.can_select_assignment_submission_object(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_course_id UUID := public.extract_submission_course_id(p_name);
    v_assignment_id UUID := public.extract_submission_assignment_id(p_name);
    v_student_id UUID := public.extract_submission_student_id(p_name);
BEGIN
    IF v_uid IS NULL OR v_course_id IS NULL OR v_assignment_id IS NULL OR v_student_id IS NULL THEN
        RETURN false;
    END IF;

    IF NOT public.is_active_account() THEN
        RETURN false;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM public.assignments a
        WHERE a.id = v_assignment_id
          AND a.course_id = v_course_id
    ) THEN
        RETURN false;
    END IF;

    IF public.is_admin() OR public.is_assigned_to_course(v_course_id) THEN
        RETURN true;
    END IF;

    IF v_student_id = v_uid THEN
        RETURN public.has_active_enrollment(v_course_id)
            OR EXISTS (
                SELECT 1
                FROM public.assignment_submissions s
                WHERE s.assignment_id = v_assignment_id
                  AND s.course_id = v_course_id
                  AND s.user_id = v_student_id
                  AND s.attachment_bucket = 'assignment-submissions'
                  AND s.attachment_path = p_name
            );
    END IF;

    RETURN false;
END;
$$;

REVOKE ALL ON FUNCTION public.can_select_assignment_submission_object(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_select_assignment_submission_object(TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.can_insert_assignment_submission_object(
    p_name TEXT,
    p_owner UUID DEFAULT NULL,
    p_owner_id TEXT DEFAULT NULL
)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_course_id UUID := public.extract_submission_course_id(p_name);
    v_assignment_id UUID := public.extract_submission_assignment_id(p_name);
    v_student_id UUID := public.extract_submission_student_id(p_name);
BEGIN
    IF v_uid IS NULL OR v_course_id IS NULL OR v_assignment_id IS NULL OR v_student_id IS NULL THEN
        RETURN false;
    END IF;

    IF (p_owner IS NOT NULL AND p_owner <> v_uid)
       OR (p_owner_id IS NOT NULL AND p_owner_id <> v_uid::TEXT) THEN
        RETURN false;
    END IF;

    IF public.is_admin() THEN
        RETURN EXISTS (
            SELECT 1 FROM public.profiles p WHERE p.id = v_student_id
        ) AND EXISTS (
            SELECT 1
            FROM public.assignments a
            WHERE a.id = v_assignment_id
              AND a.course_id = v_course_id
        );
    END IF;

    IF v_student_id <> v_uid THEN
        RETURN false;
    END IF;

    IF NOT (public.is_active_account() AND public.has_active_enrollment(v_course_id)) THEN
        RETURN false;
    END IF;

    RETURN EXISTS (
        SELECT 1
        FROM public.assignments a
        WHERE a.id = v_assignment_id
          AND a.course_id = v_course_id
          AND a.is_published = true
    );
END;
$$;

REVOKE ALL ON FUNCTION public.can_insert_assignment_submission_object(TEXT, UUID, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_insert_assignment_submission_object(TEXT, UUID, TEXT) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.can_delete_assignment_submission_object(p_name TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_course_id UUID := public.extract_submission_course_id(p_name);
    v_assignment_id UUID := public.extract_submission_assignment_id(p_name);
    v_student_id UUID := public.extract_submission_student_id(p_name);
BEGIN
    IF public.is_admin() THEN
        RETURN true;
    END IF;

    IF v_uid IS NULL OR v_course_id IS NULL OR v_assignment_id IS NULL OR v_student_id IS NULL THEN
        RETURN false;
    END IF;

    IF v_student_id <> v_uid THEN
        RETURN false;
    END IF;

    IF NOT (public.is_active_account() AND public.has_active_enrollment(v_course_id)) THEN
        RETURN false;
    END IF;

    -- Prevent deleting objects linked to already submitted, late, or graded submissions.
    RETURN NOT EXISTS (
        SELECT 1
        FROM public.assignment_submissions s
        WHERE s.assignment_id = v_assignment_id
          AND s.course_id = v_course_id
          AND s.user_id = v_student_id
          AND s.attachment_bucket = 'assignment-submissions'
          AND s.attachment_path = p_name
          AND s.status IN ('submitted', 'late', 'graded')
    );
END;
$$;

REVOKE ALL ON FUNCTION public.can_delete_assignment_submission_object(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_delete_assignment_submission_object(TEXT) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 4. Storage RLS Policies (Private Buckets; Zero anon Access; No Non-Admin Overwrite)
-- ---------------------------------------------------------------------------
DROP POLICY IF EXISTS "buckets_select_learnhub_authenticated" ON storage.buckets;
CREATE POLICY "buckets_select_learnhub_authenticated"
    ON storage.buckets
    FOR SELECT
    TO authenticated
    USING (
        id IN ('course-resources', 'assignment-submissions')
        AND public.is_active_account()
    );

-- Bucket 1: course-resources
DROP POLICY IF EXISTS "course_resources_select_authorized" ON storage.objects;
DROP POLICY IF EXISTS "course_resources_insert_faculty_or_admin" ON storage.objects;
DROP POLICY IF EXISTS "course_resources_delete_faculty_or_admin" ON storage.objects;

CREATE POLICY "course_resources_select_authorized"
    ON storage.objects
    FOR SELECT
    TO authenticated
    USING (
        bucket_id = 'course-resources'
        AND public.can_select_course_resource_object(name)
    );

CREATE POLICY "course_resources_insert_faculty_or_admin"
    ON storage.objects
    FOR INSERT
    TO authenticated
    WITH CHECK (
        bucket_id = 'course-resources'
        AND public.can_insert_course_resource_object(name, owner, owner_id)
    );

CREATE POLICY "course_resources_delete_faculty_or_admin"
    ON storage.objects
    FOR DELETE
    TO authenticated
    USING (
        bucket_id = 'course-resources'
        AND public.can_delete_course_resource_object(name)
    );

-- Bucket 2: assignment-submissions
DROP POLICY IF EXISTS "assignment_submissions_select_authorized" ON storage.objects;
DROP POLICY IF EXISTS "assignment_submissions_insert_owner_or_admin" ON storage.objects;
DROP POLICY IF EXISTS "assignment_submissions_delete_unsubmitted_owner_or_admin" ON storage.objects;

CREATE POLICY "assignment_submissions_select_authorized"
    ON storage.objects
    FOR SELECT
    TO authenticated
    USING (
        bucket_id = 'assignment-submissions'
        AND public.can_select_assignment_submission_object(name)
    );

CREATE POLICY "assignment_submissions_insert_owner_or_admin"
    ON storage.objects
    FOR INSERT
    TO authenticated
    WITH CHECK (
        bucket_id = 'assignment-submissions'
        AND public.can_insert_assignment_submission_object(name, owner, owner_id)
    );

CREATE POLICY "assignment_submissions_delete_unsubmitted_owner_or_admin"
    ON storage.objects
    FOR DELETE
    TO authenticated
    USING (
        bucket_id = 'assignment-submissions'
        AND public.can_delete_assignment_submission_object(name)
    );

-- Intentionally ZERO UPDATE policies on storage.objects for authenticated or anon:
-- Objects use immutable UUID filenames; replacement uploads a new UUID and deletes the old object if authorized.

-- ---------------------------------------------------------------------------
-- 5. Additive Storage Metadata Columns, Constraints, Grants & Triggers
-- ---------------------------------------------------------------------------
-- 5a. public.lesson_resources
ALTER TABLE public.lesson_resources
    ADD COLUMN IF NOT EXISTS storage_bucket TEXT NULL,
    ADD COLUMN IF NOT EXISTS storage_path TEXT NULL,
    ADD COLUMN IF NOT EXISTS file_name TEXT NULL,
    ADD COLUMN IF NOT EXISTS file_size_bytes BIGINT NULL,
    ADD COLUMN IF NOT EXISTS uploaded_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL;

ALTER TABLE public.lesson_resources
    DROP CONSTRAINT IF EXISTS lesson_resources_storage_bucket_check;
ALTER TABLE public.lesson_resources
    ADD CONSTRAINT lesson_resources_storage_bucket_check
    CHECK (storage_bucket IS NULL OR storage_bucket = 'course-resources');

ALTER TABLE public.lesson_resources
    DROP CONSTRAINT IF EXISTS lesson_resources_storage_pair_check;
ALTER TABLE public.lesson_resources
    ADD CONSTRAINT lesson_resources_storage_pair_check
    CHECK (
        (storage_bucket IS NULL AND storage_path IS NULL AND file_size_bytes IS NULL)
        OR (storage_bucket = 'course-resources' AND storage_path IS NOT NULL)
    );

ALTER TABLE public.lesson_resources
    DROP CONSTRAINT IF EXISTS lesson_resources_storage_path_check;
ALTER TABLE public.lesson_resources
    ADD CONSTRAINT lesson_resources_storage_path_check
    CHECK (storage_path IS NULL OR public.is_valid_course_resource_object_path(storage_path));

ALTER TABLE public.lesson_resources
    DROP CONSTRAINT IF EXISTS lesson_resources_file_size_check;
ALTER TABLE public.lesson_resources
    ADD CONSTRAINT lesson_resources_file_size_check
    CHECK (file_size_bytes IS NULL OR (file_size_bytes > 0 AND file_size_bytes <= 52428800));

ALTER TABLE public.lesson_resources
    DROP CONSTRAINT IF EXISTS lesson_resources_no_signed_token_url_check;
ALTER TABLE public.lesson_resources
    ADD CONSTRAINT lesson_resources_no_signed_token_url_check
    CHECK (url !~* '[\?&]token=');

CREATE INDEX IF NOT EXISTS idx_lesson_resources_storage_path
    ON public.lesson_resources (storage_bucket, storage_path)
    WHERE storage_path IS NOT NULL;

-- Ensure suspended students cannot read lesson_resources
DROP POLICY IF EXISTS "resources_select_accessible" ON public.lesson_resources;
CREATE POLICY "resources_select_accessible"
    ON public.lesson_resources
    FOR SELECT
    TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            public.is_active_account()
            AND public.has_active_enrollment(course_id)
            AND EXISTS (
                SELECT 1 FROM public.lessons l
                WHERE l.id = lesson_id AND l.is_published = true
            )
        )
    );

CREATE OR REPLACE FUNCTION public.enforce_lesson_resource_storage_integrity()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_path_course UUID;
    v_path_lesson UUID;
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM public.lessons l
        WHERE l.id = NEW.lesson_id
          AND l.course_id = NEW.course_id
    ) THEN
        RAISE EXCEPTION 'Lesson does not belong to specified course' USING ERRCODE = '23514';
    END IF;

    IF NEW.storage_bucket IS NOT NULL OR NEW.storage_path IS NOT NULL THEN
        v_path_course := public.extract_course_resource_course_id(NEW.storage_path);
        v_path_lesson := public.extract_course_resource_lesson_id(NEW.storage_path);

        IF v_path_course IS NULL OR v_path_lesson IS NULL
           OR v_path_course <> NEW.course_id
           OR v_path_lesson <> NEW.lesson_id THEN
            RAISE EXCEPTION 'Storage path does not match resource course_id/lesson_id' USING ERRCODE = '42501';
        END IF;

        IF COALESCE(NEW.mime_type, '') NOT IN (
            'application/pdf',
            'application/msword',
            'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
            'application/vnd.ms-powerpoint',
            'application/vnd.openxmlformats-officedocument.presentationml.presentation',
            'application/vnd.ms-excel',
            'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
            'text/plain',
            'text/csv',
            'image/png',
            'image/jpeg',
            'image/webp',
            'video/mp4'
        ) THEN
            RAISE EXCEPTION 'Disallowed MIME type for course-resources bucket' USING ERRCODE = '22023';
        END IF;

        IF NOT EXISTS (
            SELECT 1
            FROM storage.objects o
            WHERE o.bucket_id = 'course-resources'
              AND o.name = NEW.storage_path
        ) THEN
            RAISE EXCEPTION 'Referenced course-resources Storage object does not exist' USING ERRCODE = '23503';
        END IF;

        IF v_uid IS NOT NULL AND NOT public.is_admin() THEN
            IF TG_OP = 'INSERT' THEN
                IF NEW.uploaded_by IS NOT NULL AND NEW.uploaded_by <> v_uid THEN
                    RAISE EXCEPTION 'Cannot spoof uploaded_by identity' USING ERRCODE = '42501';
                END IF;
                NEW.uploaded_by := v_uid;
            ELSIF NEW.uploaded_by IS DISTINCT FROM OLD.uploaded_by AND NEW.uploaded_by <> v_uid THEN
                RAISE EXCEPTION 'Cannot spoof uploaded_by identity' USING ERRCODE = '42501';
            END IF;
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.enforce_lesson_resource_storage_integrity() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_lesson_resources_storage_integrity ON public.lesson_resources;
CREATE TRIGGER trg_lesson_resources_storage_integrity
    BEFORE INSERT OR UPDATE ON public.lesson_resources
    FOR EACH ROW EXECUTE FUNCTION public.enforce_lesson_resource_storage_integrity();

-- 5b. public.assignment_submissions
ALTER TABLE public.assignment_submissions
    ADD COLUMN IF NOT EXISTS attachment_bucket TEXT NULL,
    ADD COLUMN IF NOT EXISTS attachment_path TEXT NULL,
    ADD COLUMN IF NOT EXISTS attachment_mime_type TEXT NULL,
    ADD COLUMN IF NOT EXISTS attachment_size_bytes BIGINT NULL;

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_attachment_bucket_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_attachment_bucket_check
    CHECK (attachment_bucket IS NULL OR attachment_bucket = 'assignment-submissions');

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_attachment_pair_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_attachment_pair_check
    CHECK (
        (attachment_bucket IS NULL AND attachment_path IS NULL AND attachment_mime_type IS NULL AND attachment_size_bytes IS NULL)
        OR (attachment_bucket = 'assignment-submissions' AND attachment_path IS NOT NULL)
    );

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_attachment_path_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_attachment_path_check
    CHECK (attachment_path IS NULL OR public.is_valid_assignment_submission_object_path(attachment_path));

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_attachment_size_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_attachment_size_check
    CHECK (attachment_size_bytes IS NULL OR (attachment_size_bytes > 0 AND attachment_size_bytes <= 26214400));

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_no_signed_token_url_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_no_signed_token_url_check
    CHECK (attachment_url IS NULL OR attachment_url !~* '[\?&]token=');

CREATE INDEX IF NOT EXISTS idx_assignment_submissions_attachment_path
    ON public.assignment_submissions (attachment_bucket, attachment_path)
    WHERE attachment_path IS NOT NULL;

-- Preserve least-privilege column grants (score, feedback, graded_by, graded_at stay strictly revoked)
GRANT INSERT (attachment_bucket, attachment_path, attachment_mime_type, attachment_size_bytes)
    ON TABLE public.assignment_submissions TO authenticated;
GRANT UPDATE (attachment_bucket, attachment_path, attachment_mime_type, attachment_size_bytes)
    ON TABLE public.assignment_submissions TO authenticated;

CREATE OR REPLACE FUNCTION public.enforce_submission_storage_integrity()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_path_course UUID;
    v_path_assignment UUID;
    v_path_student UUID;
BEGIN
    IF NOT public.is_active_account() AND COALESCE(auth.role(), '') = 'authenticated' THEN
        RAISE EXCEPTION 'Suspended accounts cannot modify assignment submissions' USING ERRCODE = '42501';
    END IF;

    IF NEW.attachment_bucket IS NOT NULL OR NEW.attachment_path IS NOT NULL THEN
        v_path_course := public.extract_submission_course_id(NEW.attachment_path);
        v_path_assignment := public.extract_submission_assignment_id(NEW.attachment_path);
        v_path_student := public.extract_submission_student_id(NEW.attachment_path);

        IF v_path_course IS NULL OR v_path_assignment IS NULL OR v_path_student IS NULL
           OR v_path_course <> NEW.course_id
           OR v_path_assignment <> NEW.assignment_id
           OR v_path_student <> NEW.user_id THEN
            RAISE EXCEPTION 'Attachment path does not match submission course_id, assignment_id, or user_id' USING ERRCODE = '42501';
        END IF;

        IF COALESCE(NEW.attachment_mime_type, '') NOT IN (
            'application/pdf',
            'application/msword',
            'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
            'application/vnd.ms-powerpoint',
            'application/vnd.openxmlformats-officedocument.presentationml.presentation',
            'application/vnd.ms-excel',
            'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
            'text/plain',
            'text/csv',
            'image/png',
            'image/jpeg',
            'image/webp'
        ) THEN
            RAISE EXCEPTION 'Disallowed MIME type for assignment-submissions bucket' USING ERRCODE = '22023';
        END IF;

        IF NOT EXISTS (
            SELECT 1
            FROM storage.objects o
            WHERE o.bucket_id = 'assignment-submissions'
              AND o.name = NEW.attachment_path
              AND (
                  public.is_admin()
                  OR o.owner IS NULL
                  OR o.owner = NEW.user_id
              )
        ) THEN
            RAISE EXCEPTION 'Referenced assignment-submissions Storage object does not exist or belongs to another user' USING ERRCODE = '42501';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.enforce_submission_storage_integrity() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_assignment_submissions_storage_integrity ON public.assignment_submissions;
CREATE TRIGGER trg_assignment_submissions_storage_integrity
    BEFORE INSERT OR UPDATE ON public.assignment_submissions
    FOR EACH ROW EXECUTE FUNCTION public.enforce_submission_storage_integrity();

-- ---------------------------------------------------------------------------
-- 6. Admin Storage File Management Inspection RPC
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.list_storage_objects_admin(
    p_bucket_id TEXT DEFAULT NULL,
    p_limit INTEGER DEFAULT 100,
    p_offset INTEGER DEFAULT 0
)
RETURNS TABLE (
    object_id UUID,
    bucket_id TEXT,
    object_path TEXT,
    owner_user_id UUID,
    size_bytes BIGINT,
    mime_type TEXT,
    created_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_admin() THEN
        RAISE EXCEPTION 'Admin privileges required to list global storage objects' USING ERRCODE = '42501';
    END IF;

    IF p_bucket_id IS NOT NULL AND p_bucket_id NOT IN ('course-resources', 'assignment-submissions') THEN
        RAISE EXCEPTION 'Invalid bucket_id filter' USING ERRCODE = '22023';
    END IF;

    RETURN QUERY
    SELECT
        o.id,
        o.bucket_id,
        o.name,
        o.owner,
        NULLIF(o.metadata ->> 'size', '')::BIGINT,
        o.metadata ->> 'mimetype',
        o.created_at,
        o.updated_at
    FROM storage.objects o
    WHERE o.bucket_id IN ('course-resources', 'assignment-submissions')
      AND (p_bucket_id IS NULL OR o.bucket_id = p_bucket_id)
      AND COALESCE((pg_catalog.to_jsonb(o) ->> 'is_delete_marker')::BOOLEAN, false) = false
    ORDER BY o.created_at DESC
    LIMIT GREATEST(1, LEAST(COALESCE(p_limit, 100), 500))
    OFFSET GREATEST(0, COALESCE(p_offset, 0));
END;
$$;

REVOKE ALL ON FUNCTION public.list_storage_objects_admin(TEXT, INTEGER, INTEGER) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.list_storage_objects_admin(TEXT, INTEGER, INTEGER) TO authenticated, service_role;

COMMIT;
