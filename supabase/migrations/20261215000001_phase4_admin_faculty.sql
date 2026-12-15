-- Roshani LMS - Phase 4: Admin & Faculty Management Workflows
-- Additive, idempotent PostgreSQL migration.
-- DO NOT apply automatically to production without explicit review/approval.
--
-- Scope:
--   1. Profile account status columns & self-role-change prevention
--   2. Course categories & non-breaking course oversight metadata
--   3. Faculty-to-course assignments
--   4. Academic batches & batch memberships (students + faculty)
--   5. Announcement oversight metadata & scoped Faculty announcement RLS
--   6. In-app management notifications
--   7. Admin organization settings
--   8. Faculty-scoped SELECT RLS on enrollments, lesson_progress, quiz_results
--   9. Audit log query indexes

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------------------
-- 0. Shared updated_at Trigger Function
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.set_row_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    NEW.updated_at := pg_catalog.now();
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.set_row_updated_at() FROM PUBLIC, anon, authenticated;

-- ---------------------------------------------------------------------------
-- 1. Profile Account Status, Role Helpers & Self-Role-Change Hardening
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles
    ADD COLUMN IF NOT EXISTS account_status TEXT NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS status_reason TEXT NULL,
    ADD COLUMN IF NOT EXISTS status_updated_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS status_updated_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE public.profiles
    DROP CONSTRAINT IF EXISTS profiles_account_status_check;
ALTER TABLE public.profiles
    ADD CONSTRAINT profiles_account_status_check
    CHECK (account_status IN ('ACTIVE', 'SUSPENDED'));

-- Keep least-privilege column grants intact (non-admins cannot update role or account_status)
REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.profiles TO authenticated;
GRANT INSERT (id, full_name, phone, bio) ON TABLE public.profiles TO authenticated;
GRANT UPDATE (full_name, phone, bio) ON TABLE public.profiles TO authenticated;
GRANT ALL ON TABLE public.profiles TO service_role;

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.profiles
        WHERE id = (SELECT auth.uid())
          AND role = 'Admin'
          AND COALESCE(account_status, 'ACTIVE') = 'ACTIVE'
    );
$$;

REVOKE ALL ON FUNCTION public.is_admin() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.is_faculty_or_instructor()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.profiles
        WHERE id = (SELECT auth.uid())
          AND role IN ('Faculty', 'Instructor')
          AND COALESCE(account_status, 'ACTIVE') = 'ACTIVE'
    );
$$;

REVOKE ALL ON FUNCTION public.is_faculty_or_instructor() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_faculty_or_instructor() TO authenticated, service_role;

-- Align Phase 3 helper is_staff() so suspended staff accounts are denied by RLS
CREATE OR REPLACE FUNCTION public.is_staff()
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
          AND p.role IN ('Admin', 'Faculty', 'Instructor')
          AND COALESCE(p.account_status, 'ACTIVE') = 'ACTIVE'
    );
$$;

REVOKE ALL ON FUNCTION public.is_staff() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_staff() TO authenticated, service_role;

-- Prevent non-admin / non-service_role modification of role OR account_status
CREATE OR REPLACE FUNCTION public.prevent_unauthorized_role_change()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    caller_role TEXT;
    effective_actor UUID;
    is_direct_dba_session BOOLEAN;
BEGIN
    caller_role := COALESCE(auth.role(), '');
    effective_actor := COALESCE(
        auth.uid(),
        NULLIF(pg_catalog.current_setting('app.actor_user_id', true), '')::uuid
    );
    is_direct_dba_session := (
        current_user IN ('postgres', 'supabase_admin')
        AND caller_role = ''
        AND COALESCE(pg_catalog.current_setting('request.jwt.claims', true), '') = ''
    );

    IF TG_OP = 'INSERT' THEN
        IF NEW.role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin') THEN
            RAISE EXCEPTION 'Invalid role value: %', NEW.role
                USING ERRCODE = '22023';
        END IF;

        IF NEW.role <> 'Student'
           AND caller_role <> 'service_role'
           AND NOT is_direct_dba_session
           AND NOT public.is_admin() THEN
            RAISE EXCEPTION 'Unauthorized role assignment attempted on profile creation'
                USING ERRCODE = '42501';
        END IF;

        IF COALESCE(NEW.account_status, 'ACTIVE') <> 'ACTIVE'
           AND caller_role <> 'service_role'
           AND NOT is_direct_dba_session
           AND NOT public.is_admin() THEN
            RAISE EXCEPTION 'Unauthorized account_status assignment attempted on profile creation'
                USING ERRCODE = '42501';
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.role IS DISTINCT FROM OLD.role THEN
        IF NEW.role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin') THEN
            RAISE EXCEPTION 'Invalid role value: %', NEW.role
                USING ERRCODE = '22023';
        END IF;

        IF caller_role <> 'service_role'
           AND NOT is_direct_dba_session
           AND NOT public.is_admin() THEN
            RAISE EXCEPTION 'Unauthorized role modification attempted for user %', OLD.id
                USING ERRCODE = '42501';
        END IF;

        IF effective_actor IS NOT NULL AND effective_actor = OLD.id AND NOT is_direct_dba_session THEN
            RAISE EXCEPTION 'Self role modification is forbidden for user %', OLD.id
                USING ERRCODE = '42501';
        END IF;

        INSERT INTO public.auth_security_audit_logs (
            actor_user_id,
            target_user_id,
            event_type,
            status,
            metadata
        ) VALUES (
            effective_actor,
            OLD.id,
            'ROLE_CHANGED',
            'ALLOWED',
            pg_catalog.jsonb_build_object(
                'old_role', OLD.role,
                'new_role', NEW.role,
                'caller_role', CASE WHEN is_direct_dba_session THEN 'dba_sql' ELSE caller_role END
            )
        );
    END IF;

    IF NEW.account_status IS DISTINCT FROM OLD.account_status THEN
        IF caller_role <> 'service_role'
           AND NOT is_direct_dba_session
           AND NOT public.is_admin() THEN
            RAISE EXCEPTION 'Unauthorized account status modification attempted for user %', OLD.id
                USING ERRCODE = '42501';
        END IF;

        IF effective_actor IS NOT NULL AND effective_actor = OLD.id AND NOT is_direct_dba_session THEN
            RAISE EXCEPTION 'Self account status modification is forbidden for user %', OLD.id
                USING ERRCODE = '42501';
        END IF;

        INSERT INTO public.auth_security_audit_logs (
            actor_user_id,
            target_user_id,
            event_type,
            status,
            metadata
        ) VALUES (
            effective_actor,
            OLD.id,
            'ACCOUNT_STATUS_CHANGED',
            'ALLOWED',
            pg_catalog.jsonb_build_object(
                'old_status', OLD.account_status,
                'new_status', NEW.account_status
            )
        );
    END IF;

    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.prevent_unauthorized_role_change() FROM PUBLIC, anon, authenticated;

-- Harden admin_update_user_role RPC to block self-role modification explicitly
CREATE OR REPLACE FUNCTION public.admin_update_user_role(
    target_user_id UUID,
    new_role TEXT,
    actor_user_id UUID DEFAULT NULL
)
RETURNS public.profiles
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    updated_profile public.profiles;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'Privileged role update RPC requires service_role authorization.'
            USING ERRCODE = '42501';
    END IF;

    IF actor_user_id IS NOT NULL AND target_user_id = actor_user_id THEN
        RAISE EXCEPTION 'Self role modification is forbidden.'
            USING ERRCODE = '42501';
    END IF;

    IF new_role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin') THEN
        RAISE EXCEPTION 'Unsupported role: %', new_role
            USING ERRCODE = '22023';
    END IF;

    IF actor_user_id IS NOT NULL THEN
        PERFORM pg_catalog.set_config('app.actor_user_id', actor_user_id::text, true);
    END IF;

    UPDATE public.profiles
    SET role = new_role
    WHERE id = target_user_id
    RETURNING * INTO updated_profile;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Profile not found for user %', target_user_id
            USING ERRCODE = 'P0002';
    END IF;

    RETURN updated_profile;
END;
$$;

REVOKE ALL ON FUNCTION public.admin_update_user_role(UUID, TEXT, UUID) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.admin_update_user_role(UUID, TEXT, UUID) TO service_role;

-- ---------------------------------------------------------------------------
-- 2. Course Categories & Non-Breaking Course Oversight Metadata
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.course_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name TEXT NOT NULL UNIQUE,
    description TEXT NOT NULL DEFAULT '',
    is_active BOOLEAN NOT NULL DEFAULT true,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_course_categories_active_sort
    ON public.course_categories (is_active, sort_order, name);

DROP TRIGGER IF EXISTS trg_course_categories_updated_at ON public.course_categories;
CREATE TRIGGER trg_course_categories_updated_at
    BEFORE UPDATE ON public.course_categories
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

ALTER TABLE public.course_categories ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.course_categories FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.course_categories TO authenticated;
GRANT INSERT, UPDATE, DELETE ON TABLE public.course_categories TO authenticated;
GRANT ALL ON TABLE public.course_categories TO service_role;

DROP POLICY IF EXISTS "course_categories_select" ON public.course_categories;
CREATE POLICY "course_categories_select"
    ON public.course_categories
    FOR SELECT
    TO authenticated
    USING (is_active = true OR public.is_admin());

DROP POLICY IF EXISTS "course_categories_admin_all" ON public.course_categories;
CREATE POLICY "course_categories_admin_all"
    ON public.course_categories
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- ---------------------------------------------------------------------------
-- 3. Faculty Course Assignments
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.faculty_course_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    faculty_user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    assignment_role TEXT NOT NULL DEFAULT 'PRIMARY'
        CHECK (assignment_role IN ('PRIMARY', 'CO_INSTRUCTOR', 'REVIEWER')),
    is_active BOOLEAN NOT NULL DEFAULT true,
    assigned_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    CONSTRAINT uq_faculty_course_assignment UNIQUE (faculty_user_id, course_id)
);

CREATE INDEX IF NOT EXISTS idx_faculty_assignments_user
    ON public.faculty_course_assignments (faculty_user_id, is_active);
CREATE INDEX IF NOT EXISTS idx_faculty_assignments_course
    ON public.faculty_course_assignments (course_id, is_active);

DROP TRIGGER IF EXISTS trg_faculty_assignments_updated_at ON public.faculty_course_assignments;
CREATE TRIGGER trg_faculty_assignments_updated_at
    BEFORE UPDATE ON public.faculty_course_assignments
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

ALTER TABLE public.faculty_course_assignments ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.faculty_course_assignments FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.faculty_course_assignments TO authenticated;
GRANT ALL ON TABLE public.faculty_course_assignments TO service_role;

DROP POLICY IF EXISTS "faculty_assignments_select_own_or_admin" ON public.faculty_course_assignments;
CREATE POLICY "faculty_assignments_select_own_or_admin"
    ON public.faculty_course_assignments
    FOR SELECT
    TO authenticated
    USING (public.is_admin() OR faculty_user_id = (SELECT auth.uid()));

DROP POLICY IF EXISTS "faculty_assignments_admin_write" ON public.faculty_course_assignments;
CREATE POLICY "faculty_assignments_admin_write"
    ON public.faculty_course_assignments
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- ---------------------------------------------------------------------------
-- 4. Academic Batches & Batch Memberships
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.batches (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name TEXT NOT NULL,
    code TEXT NOT NULL UNIQUE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE RESTRICT,
    academic_term TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    max_capacity INTEGER NULL CHECK (max_capacity IS NULL OR max_capacity > 0),
    created_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_batches_course_id ON public.batches (course_id);
CREATE INDEX IF NOT EXISTS idx_batches_status ON public.batches (status);

DROP TRIGGER IF EXISTS trg_batches_updated_at ON public.batches;
CREATE TRIGGER trg_batches_updated_at
    BEFORE UPDATE ON public.batches
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

CREATE TABLE IF NOT EXISTS public.batch_memberships (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    batch_id UUID NOT NULL REFERENCES public.batches(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    member_role TEXT NOT NULL CHECK (member_role IN ('STUDENT', 'FACULTY')),
    is_active BOOLEAN NOT NULL DEFAULT true,
    assigned_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    CONSTRAINT uq_batch_membership UNIQUE (batch_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_batch_memberships_batch
    ON public.batch_memberships (batch_id, member_role, is_active);
CREATE INDEX IF NOT EXISTS idx_batch_memberships_user
    ON public.batch_memberships (user_id, is_active);

DROP TRIGGER IF EXISTS trg_batch_memberships_updated_at ON public.batch_memberships;
CREATE TRIGGER trg_batch_memberships_updated_at
    BEFORE UPDATE ON public.batch_memberships
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

-- Scoped assignment helpers (SECURITY DEFINER to avoid RLS recursion)
-- Honors both Phase 3 course ownership (courses.instructor_id) and Phase 4 assignments/batches.
CREATE OR REPLACE FUNCTION public.is_assigned_to_course(p_course_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT public.is_admin()
        OR (
            public.is_faculty_or_instructor()
            AND (
                EXISTS (
                    SELECT 1
                    FROM public.courses c
                    WHERE c.id = p_course_id
                      AND c.instructor_id = (SELECT auth.uid())
                )
                OR EXISTS (
                    SELECT 1
                    FROM public.faculty_course_assignments fca
                    WHERE fca.faculty_user_id = (SELECT auth.uid())
                      AND fca.course_id = p_course_id
                      AND fca.is_active = true
                )
                OR EXISTS (
                    SELECT 1
                    FROM public.batch_memberships bm
                    INNER JOIN public.batches b ON b.id = bm.batch_id
                    WHERE bm.user_id = (SELECT auth.uid())
                      AND bm.member_role = 'FACULTY'
                      AND bm.is_active = true
                      AND b.course_id = p_course_id
                )
            )
        );
$$;

REVOKE ALL ON FUNCTION public.is_assigned_to_course(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_assigned_to_course(UUID) TO authenticated, service_role;

-- Align Phase 3 can_manage_course() with active status & writable faculty assignments.
-- REVIEWER role in faculty_course_assignments is strictly read-only and MUST NOT gain write,
-- quiz answer-key (get_quiz_for_staff), or grading (grade_assignment_submission) access —
-- even if the same faculty member is also present in a batch for that course.
CREATE OR REPLACE FUNCTION public.can_manage_course(p_course_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT public.is_admin()
        OR (
            public.is_faculty_or_instructor()
            AND NOT EXISTS (
                SELECT 1
                FROM public.faculty_course_assignments fca_rev
                WHERE fca_rev.faculty_user_id = (SELECT auth.uid())
                  AND fca_rev.course_id = p_course_id
                  AND fca_rev.is_active = true
                  AND fca_rev.assignment_role = 'REVIEWER'
            )
            AND (
                EXISTS (
                    SELECT 1
                    FROM public.courses c
                    WHERE c.id = p_course_id
                      AND c.instructor_id = (SELECT auth.uid())
                )
                OR EXISTS (
                    SELECT 1
                    FROM public.faculty_course_assignments fca
                    WHERE fca.faculty_user_id = (SELECT auth.uid())
                      AND fca.course_id = p_course_id
                      AND fca.is_active = true
                      AND fca.assignment_role IN ('PRIMARY', 'CO_INSTRUCTOR')
                )
                OR EXISTS (
                    SELECT 1
                    FROM public.batch_memberships bm
                    INNER JOIN public.batches b ON b.id = bm.batch_id
                    WHERE bm.user_id = (SELECT auth.uid())
                      AND bm.member_role = 'FACULTY'
                      AND bm.is_active = true
                      AND b.course_id = p_course_id
                )
            )
        );
$$;

REVOKE ALL ON FUNCTION public.can_manage_course(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_manage_course(UUID) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.is_assigned_to_batch(p_batch_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT public.is_admin()
        OR (
            public.is_faculty_or_instructor()
            AND (
                EXISTS (
                    SELECT 1
                    FROM public.batch_memberships bm
                    WHERE bm.batch_id = p_batch_id
                      AND bm.user_id = (SELECT auth.uid())
                      AND bm.member_role = 'FACULTY'
                      AND bm.is_active = true
                )
                OR EXISTS (
                    SELECT 1
                    FROM public.batches b
                    INNER JOIN public.faculty_course_assignments fca
                        ON fca.course_id = b.course_id
                    WHERE b.id = p_batch_id
                      AND fca.faculty_user_id = (SELECT auth.uid())
                      AND fca.is_active = true
                )
            )
        );
$$;

REVOKE ALL ON FUNCTION public.is_assigned_to_batch(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_assigned_to_batch(UUID) TO authenticated, service_role;

ALTER TABLE public.batches ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.batches FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.batches TO authenticated;
GRANT ALL ON TABLE public.batches TO service_role;

DROP POLICY IF EXISTS "batches_select_scoped" ON public.batches;
CREATE POLICY "batches_select_scoped"
    ON public.batches
    FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_assigned_to_batch(id)
        OR EXISTS (
            SELECT 1
            FROM public.batch_memberships bm
            WHERE bm.batch_id = batches.id
              AND bm.user_id = (SELECT auth.uid())
              AND bm.is_active = true
        )
    );

DROP POLICY IF EXISTS "batches_admin_write" ON public.batches;
CREATE POLICY "batches_admin_write"
    ON public.batches
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

ALTER TABLE public.batch_memberships ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.batch_memberships FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.batch_memberships TO authenticated;
GRANT ALL ON TABLE public.batch_memberships TO service_role;

DROP POLICY IF EXISTS "batch_memberships_select_scoped" ON public.batch_memberships;
CREATE POLICY "batch_memberships_select_scoped"
    ON public.batch_memberships
    FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR user_id = (SELECT auth.uid())
        OR public.is_assigned_to_batch(batch_id)
    );

DROP POLICY IF EXISTS "batch_memberships_admin_write" ON public.batch_memberships;
CREATE POLICY "batch_memberships_admin_write"
    ON public.batch_memberships
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- ---------------------------------------------------------------------------
-- 5. Course Oversight Metadata (Additive, Non-Conflicting with Phase 3)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.course_oversight_metadata (
    course_id UUID PRIMARY KEY REFERENCES public.courses(id) ON DELETE CASCADE,
    publication_status TEXT NOT NULL DEFAULT 'PUBLISHED'
        CHECK (publication_status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    owner_faculty_id UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    category_id UUID NULL REFERENCES public.course_categories(id) ON DELETE SET NULL,
    oversight_notes TEXT NULL,
    published_at TIMESTAMPTZ NULL DEFAULT pg_catalog.now(),
    archived_at TIMESTAMPTZ NULL,
    updated_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_course_oversight_status
    ON public.course_oversight_metadata (publication_status);
CREATE INDEX IF NOT EXISTS idx_course_oversight_owner
    ON public.course_oversight_metadata (owner_faculty_id);

DROP TRIGGER IF EXISTS trg_course_oversight_updated_at ON public.course_oversight_metadata;
CREATE TRIGGER trg_course_oversight_updated_at
    BEFORE UPDATE ON public.course_oversight_metadata
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

ALTER TABLE public.course_oversight_metadata ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.course_oversight_metadata FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.course_oversight_metadata TO authenticated;
GRANT ALL ON TABLE public.course_oversight_metadata TO service_role;

DROP POLICY IF EXISTS "course_oversight_select" ON public.course_oversight_metadata;
CREATE POLICY "course_oversight_select"
    ON public.course_oversight_metadata
    FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_assigned_to_course(course_id)
        OR publication_status = 'PUBLISHED'
    );

DROP POLICY IF EXISTS "course_oversight_admin_write" ON public.course_oversight_metadata;
CREATE POLICY "course_oversight_admin_write"
    ON public.course_oversight_metadata
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- ---------------------------------------------------------------------------
-- 6. Announcement Oversight & Faculty-Scoped Announcements RLS
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.announcement_oversight (
    announcement_id UUID PRIMARY KEY REFERENCES public.announcements(id) ON DELETE CASCADE,
    audience_scope TEXT NOT NULL DEFAULT 'GLOBAL'
        CHECK (audience_scope IN ('GLOBAL', 'COURSE', 'BATCH', 'ROLE')),
    target_role TEXT NULL
        CHECK (target_role IS NULL OR target_role IN ('Student', 'Instructor', 'Faculty', 'Admin')),
    batch_id UUID NULL REFERENCES public.batches(id) ON DELETE SET NULL,
    is_published BOOLEAN NOT NULL DEFAULT true,
    published_at TIMESTAMPTZ NULL DEFAULT pg_catalog.now(),
    updated_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_announcement_oversight_scope
    ON public.announcement_oversight (audience_scope, is_published);
CREATE INDEX IF NOT EXISTS idx_announcement_oversight_batch
    ON public.announcement_oversight (batch_id);

DROP TRIGGER IF EXISTS trg_announcement_oversight_updated_at ON public.announcement_oversight;
CREATE TRIGGER trg_announcement_oversight_updated_at
    BEFORE UPDATE ON public.announcement_oversight
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

ALTER TABLE public.announcement_oversight ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.announcement_oversight FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.announcement_oversight TO authenticated;
GRANT ALL ON TABLE public.announcement_oversight TO service_role;

DROP POLICY IF EXISTS "announcement_oversight_select" ON public.announcement_oversight;
CREATE POLICY "announcement_oversight_select"
    ON public.announcement_oversight
    FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR is_published = true
        OR (
            public.is_faculty_or_instructor()
            AND batch_id IS NOT NULL
            AND public.is_assigned_to_batch(batch_id)
        )
    );

DROP POLICY IF EXISTS "announcement_oversight_admin_all" ON public.announcement_oversight;
CREATE POLICY "announcement_oversight_admin_all"
    ON public.announcement_oversight
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- Scoped Faculty announcement read policy (allows REVIEWER & assigned faculty to read published course announcements)
DROP POLICY IF EXISTS "announcements_faculty_assigned_select" ON public.announcements;
CREATE POLICY "announcements_faculty_assigned_select"
    ON public.announcements
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND course_id IS NOT NULL
        AND target_audience = 'course'
        AND status = 'published'
        AND public.is_assigned_to_course(course_id)
    );

-- Scoped Faculty announcement rights on public.announcements (cannot publish GLOBAL/ROLE; REVIEWER is read-only)
DROP POLICY IF EXISTS "announcements_faculty_scoped_insert" ON public.announcements;
CREATE POLICY "announcements_faculty_scoped_insert"
    ON public.announcements
    FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_faculty_or_instructor()
        AND course_id IS NOT NULL
        AND target_audience = 'course'
        AND created_by = (SELECT auth.uid())
        AND public.can_manage_course(course_id)
    );

DROP POLICY IF EXISTS "announcements_faculty_scoped_update" ON public.announcements;
CREATE POLICY "announcements_faculty_scoped_update"
    ON public.announcements
    FOR UPDATE
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND course_id IS NOT NULL
        AND public.can_manage_course(course_id)
    )
    WITH CHECK (
        public.is_faculty_or_instructor()
        AND course_id IS NOT NULL
        AND target_audience = 'course'
        AND public.can_manage_course(course_id)
    );

DROP POLICY IF EXISTS "announcements_faculty_scoped_delete" ON public.announcements;
CREATE POLICY "announcements_faculty_scoped_delete"
    ON public.announcements
    FOR DELETE
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND course_id IS NOT NULL
        AND public.can_manage_course(course_id)
    );

-- ---------------------------------------------------------------------------
-- 7. Management Notifications (In-App Alert Feed)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.management_notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    alert_type TEXT NOT NULL DEFAULT 'SYSTEM'
        CHECK (alert_type IN ('SYSTEM', 'SECURITY', 'COURSE', 'BATCH', 'FACULTY', 'ANNOUNCEMENT')),
    severity TEXT NOT NULL DEFAULT 'INFO'
        CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    target_role TEXT NULL
        CHECK (target_role IS NULL OR target_role IN ('Student', 'Instructor', 'Faculty', 'Admin')),
    recipient_user_id UUID NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    batch_id UUID NULL REFERENCES public.batches(id) ON DELETE CASCADE,
    is_read BOOLEAN NOT NULL DEFAULT false,
    read_at TIMESTAMPTZ NULL,
    created_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_mgmt_notifications_recipient
    ON public.management_notifications (recipient_user_id, is_read, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_mgmt_notifications_role_created
    ON public.management_notifications (target_role, created_at DESC);

ALTER TABLE public.management_notifications ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.management_notifications FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.management_notifications TO authenticated;
GRANT UPDATE (is_read, read_at) ON TABLE public.management_notifications TO authenticated;
GRANT INSERT, DELETE ON TABLE public.management_notifications TO authenticated;
GRANT ALL ON TABLE public.management_notifications TO service_role;

DROP POLICY IF EXISTS "management_notifications_select_scoped" ON public.management_notifications;
CREATE POLICY "management_notifications_select_scoped"
    ON public.management_notifications
    FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR recipient_user_id = (SELECT auth.uid())
        OR (
            public.is_faculty_or_instructor()
            AND target_role IN ('Faculty', 'Instructor')
            AND (course_id IS NULL OR public.is_assigned_to_course(course_id))
        )
    );

DROP POLICY IF EXISTS "management_notifications_admin_write" ON public.management_notifications;
CREATE POLICY "management_notifications_admin_write"
    ON public.management_notifications
    FOR ALL
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "management_notifications_mark_read" ON public.management_notifications;
CREATE POLICY "management_notifications_mark_read"
    ON public.management_notifications
    FOR UPDATE
    TO authenticated
    USING (
        public.is_admin()
        OR recipient_user_id = (SELECT auth.uid())
    )
    WITH CHECK (
        public.is_admin()
        OR recipient_user_id = (SELECT auth.uid())
    );

-- ---------------------------------------------------------------------------
-- 8. Admin Organization & Academic Settings
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.admin_organization_settings (
    setting_key TEXT PRIMARY KEY,
    organization_name TEXT NOT NULL DEFAULT 'Roshani Technologies',
    academic_year TEXT NOT NULL DEFAULT '2026-2027',
    default_enrollment_policy TEXT NOT NULL DEFAULT 'OPEN'
        CHECK (default_enrollment_policy IN ('OPEN', 'ADMIN_APPROVAL', 'BATCH_ONLY')),
    in_app_alerts_enabled BOOLEAN NOT NULL DEFAULT true,
    email_notifications_enabled BOOLEAN NOT NULL DEFAULT true,
    default_max_batch_size INTEGER NOT NULL DEFAULT 60 CHECK (default_max_batch_size > 0),
    maintenance_mode BOOLEAN NOT NULL DEFAULT false,
    updated_by UUID NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

DROP TRIGGER IF EXISTS trg_admin_org_settings_updated_at ON public.admin_organization_settings;
CREATE TRIGGER trg_admin_org_settings_updated_at
    BEFORE UPDATE ON public.admin_organization_settings
    FOR EACH ROW
    EXECUTE FUNCTION public.set_row_updated_at();

INSERT INTO public.admin_organization_settings (setting_key)
VALUES ('default')
ON CONFLICT (setting_key) DO NOTHING;

ALTER TABLE public.admin_organization_settings ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.admin_organization_settings FROM PUBLIC, anon, authenticated;
-- Non-sensitive read columns only; all Admin mutations go through admin-management Edge Function (service_role)
GRANT SELECT (
    setting_key,
    organization_name,
    academic_year,
    default_enrollment_policy,
    maintenance_mode,
    updated_at
) ON TABLE public.admin_organization_settings TO authenticated;
GRANT ALL ON TABLE public.admin_organization_settings TO service_role;

DROP POLICY IF EXISTS "admin_org_settings_select" ON public.admin_organization_settings;
CREATE POLICY "admin_org_settings_select"
    ON public.admin_organization_settings
    FOR SELECT
    TO authenticated
    USING (true);

DROP POLICY IF EXISTS "admin_org_settings_admin_write" ON public.admin_organization_settings;

-- ---------------------------------------------------------------------------
-- 9. Phase 3 Course Write Hardening & Faculty-Scoped Read RLS
-- ---------------------------------------------------------------------------
-- Explicitly ensure SUSPENDED Faculty/Instructor accounts cannot insert or update courses
DROP POLICY IF EXISTS "courses_insert_staff" ON public.courses;
CREATE POLICY "courses_insert_staff"
    ON public.courses
    FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR (
            public.is_faculty_or_instructor()
            AND instructor_id = (SELECT auth.uid())
        )
    );

-- Prevent non-admin / non-service_role callers (including CO_INSTRUCTOR) from reassigning course ownership
CREATE OR REPLACE FUNCTION public.prevent_unauthorized_course_owner_change()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    caller_role TEXT;
    is_direct_dba_session BOOLEAN;
BEGIN
    IF NEW.instructor_id IS DISTINCT FROM OLD.instructor_id THEN
        caller_role := COALESCE(auth.role(), '');
        is_direct_dba_session := (
            current_user IN ('postgres', 'supabase_admin')
            AND caller_role = ''
            AND COALESCE(pg_catalog.current_setting('request.jwt.claims', true), '') = ''
        );
        IF caller_role <> 'service_role'
           AND NOT is_direct_dba_session
           AND NOT public.is_admin() THEN
            RAISE EXCEPTION 'Only administrators can reassign course ownership (instructor_id).'
                USING ERRCODE = '42501';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.prevent_unauthorized_course_owner_change() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_prevent_unauthorized_course_owner_change ON public.courses;
CREATE TRIGGER trg_prevent_unauthorized_course_owner_change
    BEFORE UPDATE ON public.courses
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_unauthorized_course_owner_change();

DROP POLICY IF EXISTS "courses_update_owner_or_admin" ON public.courses;
CREATE POLICY "courses_update_owner_or_admin"
    ON public.courses
    FOR UPDATE
    TO authenticated
    USING (public.can_manage_course(id))
    WITH CHECK (public.can_manage_course(id));

DROP POLICY IF EXISTS "courses_faculty_assigned_select" ON public.courses;
CREATE POLICY "courses_faculty_assigned_select"
    ON public.courses
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(id)
    );

DROP POLICY IF EXISTS "course_sections_faculty_assigned_select" ON public.course_sections;
CREATE POLICY "course_sections_faculty_assigned_select"
    ON public.course_sections
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "lessons_faculty_assigned_select" ON public.lessons;
CREATE POLICY "lessons_faculty_assigned_select"
    ON public.lessons
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "lesson_resources_faculty_assigned_select" ON public.lesson_resources;
CREATE POLICY "lesson_resources_faculty_assigned_select"
    ON public.lesson_resources
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "quizzes_faculty_assigned_select" ON public.quizzes;
CREATE POLICY "quizzes_faculty_assigned_select"
    ON public.quizzes
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "course_enrollments_faculty_scoped_select" ON public.course_enrollments;
CREATE POLICY "course_enrollments_faculty_scoped_select"
    ON public.course_enrollments
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "lesson_progress_faculty_scoped_select" ON public.lesson_progress;
CREATE POLICY "lesson_progress_faculty_scoped_select"
    ON public.lesson_progress
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "quiz_attempts_faculty_scoped_select" ON public.quiz_attempts;
CREATE POLICY "quiz_attempts_faculty_scoped_select"
    ON public.quiz_attempts
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "assignments_faculty_scoped_select" ON public.assignments;
CREATE POLICY "assignments_faculty_scoped_select"
    ON public.assignments
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

DROP POLICY IF EXISTS "assignment_submissions_faculty_scoped_select" ON public.assignment_submissions;
CREATE POLICY "assignment_submissions_faculty_scoped_select"
    ON public.assignment_submissions
    FOR SELECT
    TO authenticated
    USING (
        public.is_faculty_or_instructor()
        AND public.is_assigned_to_course(course_id)
    );

-- ---------------------------------------------------------------------------
-- 10. Audit Log Query Indexes
-- ---------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_audit_logs_created_at
    ON public.auth_security_audit_logs (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_logs_event_status
    ON public.auth_security_audit_logs (event_type, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_logs_actor
    ON public.auth_security_audit_logs (actor_user_id, created_at DESC);

COMMIT;
