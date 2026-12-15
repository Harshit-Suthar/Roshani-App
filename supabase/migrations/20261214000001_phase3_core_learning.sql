-- Roshani LMS - Phase 3: Core Learning Management Modules
-- Branch: feat/phase3-core-learning-harshit
-- Dependencies: 20261211000001_phase2_auth_security.sql, 20261211000002_phase2_security_hardening.sql
--
-- IMPORTANT: Do NOT run directly against production (kwglzrrtjukqjdwzcprn) without explicit approval.
-- All statements are additive/idempotent, preserve existing rows, avoid destructive drops,
-- enforce least-privilege grants, RLS student isolation, and server-side quiz grading confidentiality.

BEGIN;

-- ---------------------------------------------------------------------------
-- 0. Shared Helper Functions (SECURITY DEFINER, empty search_path)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.phase3_set_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    NEW.updated_at := pg_catalog.now();
    RETURN NEW;
END;
$$;

-- Helper: true when caller is Faculty/Instructor (or Admin)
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
    );
$$;

REVOKE ALL ON FUNCTION public.is_staff() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_staff() TO authenticated, service_role;

-- Tighten Phase 1 signup trigger function privileges (prevents anon/authenticated RPC execution)
-- Trigger execution on auth.users (owned by supabase_auth_admin / postgres) is unaffected.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM pg_proc p
        JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public'
          AND p.proname = 'handle_new_user'
          AND p.pronargs = 0
    ) THEN
        REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 1. Module A: Extend public.courses with status, thumbnail, owner, enrollment_type
-- ---------------------------------------------------------------------------
ALTER TABLE public.courses
    ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'published',
    ADD COLUMN IF NOT EXISTS thumbnail_url TEXT NULL,
    ADD COLUMN IF NOT EXISTS instructor_id UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS enrollment_type TEXT NOT NULL DEFAULT 'open',
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now();

ALTER TABLE public.courses
    DROP CONSTRAINT IF EXISTS courses_status_check;
ALTER TABLE public.courses
    ADD CONSTRAINT courses_status_check
    CHECK (status IN ('draft', 'published', 'archived'));

ALTER TABLE public.courses
    DROP CONSTRAINT IF EXISTS courses_enrollment_type_check;
ALTER TABLE public.courses
    ADD CONSTRAINT courses_enrollment_type_check
    CHECK (enrollment_type IN ('open', 'approval_required', 'restricted'));

CREATE INDEX IF NOT EXISTS idx_courses_status ON public.courses (status);
CREATE INDEX IF NOT EXISTS idx_courses_category ON public.courses (category);
CREATE INDEX IF NOT EXISTS idx_courses_instructor_id ON public.courses (instructor_id);
CREATE INDEX IF NOT EXISTS idx_courses_created_id ON public.courses (created_at ASC, id ASC);

DROP TRIGGER IF EXISTS trg_courses_updated_at ON public.courses;
CREATE TRIGGER trg_courses_updated_at
    BEFORE UPDATE ON public.courses
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

-- Helper: true when caller is Admin or owns the specified course
CREATE OR REPLACE FUNCTION public.can_manage_course(p_course_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT public.is_admin() OR EXISTS (
        SELECT 1
        FROM public.courses c
        WHERE c.id = p_course_id
          AND c.instructor_id = (SELECT auth.uid())
          AND public.is_staff()
    );
$$;

REVOKE ALL ON FUNCTION public.can_manage_course(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.can_manage_course(UUID) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 2. Module C: Course Enrollments (created early for access-check helper)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.course_enrollments (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE RESTRICT,
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('pending', 'active', 'cancelled', 'completed', 'rejected')),
    progress REAL NOT NULL DEFAULT 0 CHECK (progress >= 0 AND progress <= 1),
    last_lesson_id UUID NULL,
    last_accessed_at TIMESTAMPTZ NULL,
    enrolled_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    completed_at TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    CONSTRAINT uq_course_enrollments_user_course UNIQUE (user_id, course_id)
);

CREATE INDEX IF NOT EXISTS idx_course_enrollments_user_id ON public.course_enrollments (user_id, enrolled_at DESC);
CREATE INDEX IF NOT EXISTS idx_course_enrollments_course_id ON public.course_enrollments (course_id, status);

DROP TRIGGER IF EXISTS trg_course_enrollments_updated_at ON public.course_enrollments;
CREATE TRIGGER trg_course_enrollments_updated_at
    BEFORE UPDATE ON public.course_enrollments
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE OR REPLACE FUNCTION public.has_active_enrollment(p_course_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.course_enrollments e
        WHERE e.course_id = p_course_id
          AND e.user_id = (SELECT auth.uid())
          AND e.status IN ('active', 'completed')
    );
$$;

REVOKE ALL ON FUNCTION public.has_active_enrollment(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.has_active_enrollment(UUID) TO authenticated, service_role;

-- Update public.courses RLS safely
ALTER TABLE public.courses ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.courses FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.courses TO authenticated;
GRANT ALL ON TABLE public.courses TO service_role;

DROP POLICY IF EXISTS "courses_select_accessible" ON public.courses;
DROP POLICY IF EXISTS "courses_insert_staff" ON public.courses;
DROP POLICY IF EXISTS "courses_update_owner_or_admin" ON public.courses;
DROP POLICY IF EXISTS "courses_delete_owner_or_admin" ON public.courses;
DROP POLICY IF EXISTS "Anyone can view courses" ON public.courses;
DROP POLICY IF EXISTS "Authenticated users can view courses" ON public.courses;
DROP POLICY IF EXISTS "Authenticated users view courses" ON public.courses;
DROP POLICY IF EXISTS "Admins manage courses" ON public.courses;

CREATE POLICY "courses_select_accessible"
    ON public.courses
    FOR SELECT
    TO authenticated
    USING (
        status = 'published'
        OR public.is_admin()
        OR instructor_id = (SELECT auth.uid())
        OR public.has_active_enrollment(id)
    );

CREATE POLICY "courses_insert_staff"
    ON public.courses
    FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR (
            public.is_staff()
            AND instructor_id = (SELECT auth.uid())
        )
    );

CREATE POLICY "courses_update_owner_or_admin"
    ON public.courses
    FOR UPDATE
    TO authenticated
    USING (public.can_manage_course(id))
    WITH CHECK (
        public.is_admin()
        OR (
            public.is_staff()
            AND instructor_id = (SELECT auth.uid())
        )
    );

CREATE POLICY "courses_delete_owner_or_admin"
    ON public.courses
    FOR DELETE
    TO authenticated
    USING (public.can_manage_course(id));

-- Course enrollments RLS
ALTER TABLE public.course_enrollments ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.course_enrollments FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.course_enrollments TO authenticated;
GRANT ALL ON TABLE public.course_enrollments TO service_role;

DROP POLICY IF EXISTS "enrollments_select_own_or_staff" ON public.course_enrollments;
DROP POLICY IF EXISTS "enrollments_insert_self_or_admin" ON public.course_enrollments;
DROP POLICY IF EXISTS "enrollments_update_own_or_manager" ON public.course_enrollments;
DROP POLICY IF EXISTS "enrollments_delete_admin" ON public.course_enrollments;

CREATE POLICY "enrollments_select_own_or_staff"
    ON public.course_enrollments
    FOR SELECT
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id));

CREATE POLICY "enrollments_insert_self_or_admin"
    ON public.course_enrollments
    FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR (
            user_id = (SELECT auth.uid())
            AND EXISTS (
                SELECT 1 FROM public.courses c
                WHERE c.id = course_id
                  AND c.status = 'published'
                  AND (
                      (c.enrollment_type = 'open' AND course_enrollments.status = 'active')
                      OR (c.enrollment_type = 'approval_required' AND course_enrollments.status = 'pending')
                  )
            )
        )
    );

CREATE POLICY "enrollments_update_own_or_manager"
    ON public.course_enrollments
    FOR UPDATE
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id))
    WITH CHECK (
        public.can_manage_course(course_id)
        OR (
            user_id = (SELECT auth.uid())
            AND status IN ('active', 'cancelled', 'completed')
        )
    );

-- Enforce strict state transitions so students cannot self-approve pending/rejected enrollments
CREATE OR REPLACE FUNCTION public.enforce_enrollment_status_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NOT public.can_manage_course(OLD.course_id) THEN
        IF NEW.user_id <> OLD.user_id OR NEW.course_id <> OLD.course_id THEN
            RAISE EXCEPTION 'Cannot reassign enrollment ownership or course' USING ERRCODE = '42501';
        END IF;
        IF OLD.status IN ('pending', 'rejected') AND NEW.status IN ('active', 'completed') THEN
            RAISE EXCEPTION 'Approval by course instructor or admin is required' USING ERRCODE = '42501';
        END IF;
        IF OLD.status = 'cancelled' AND NEW.status IN ('active', 'completed') THEN
            RAISE EXCEPTION 'Use enroll_in_course RPC to re-enroll' USING ERRCODE = '42501';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_course_enrollments_transition ON public.course_enrollments;
CREATE TRIGGER trg_course_enrollments_transition
    BEFORE UPDATE ON public.course_enrollments
    FOR EACH ROW EXECUTE FUNCTION public.enforce_enrollment_status_transition();

CREATE POLICY "enrollments_delete_admin"
    ON public.course_enrollments
    FOR DELETE
    TO authenticated
    USING (public.is_admin());

-- Atomic enrollment RPC respecting course enrollment_type & preventing duplicates
CREATE OR REPLACE FUNCTION public.enroll_in_course(p_course_id UUID)
RETURNS TABLE (
    enrollment_id UUID,
    enrollment_status TEXT,
    enrolled_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_course public.courses;
    v_existing public.course_enrollments;
    v_target_status TEXT;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_course
    FROM public.courses
    WHERE id = p_course_id;

    IF NOT FOUND OR v_course.status <> 'published' THEN
        RAISE EXCEPTION 'Course is not available for enrollment' USING ERRCODE = 'P0002';
    END IF;

    SELECT * INTO v_existing
    FROM public.course_enrollments
    WHERE user_id = v_uid AND course_id = p_course_id
    FOR UPDATE;

    IF FOUND THEN
        IF v_existing.status IN ('active', 'completed', 'pending') THEN
            RETURN QUERY SELECT v_existing.id, v_existing.status, v_existing.enrolled_at;
            RETURN;
        END IF;
    END IF;

    IF v_course.enrollment_type = 'restricted' THEN
        RAISE EXCEPTION 'Enrollment in this course is restricted' USING ERRCODE = '42501';
    ELSIF v_course.enrollment_type = 'approval_required' THEN
        v_target_status := 'pending';
    ELSE
        v_target_status := 'active';
    END IF;

    INSERT INTO public.course_enrollments (user_id, course_id, status, progress, enrolled_at)
    VALUES (v_uid, p_course_id, v_target_status, 0, pg_catalog.now())
    ON CONFLICT (user_id, course_id) DO UPDATE SET
        status = v_target_status,
        updated_at = pg_catalog.now()
    RETURNING
        course_enrollments.id,
        course_enrollments.status,
        course_enrollments.enrolled_at
    INTO v_existing.id, v_existing.status, v_existing.enrolled_at;

    RETURN QUERY SELECT v_existing.id, v_existing.status, v_existing.enrolled_at;
END;
$$;

REVOKE ALL ON FUNCTION public.enroll_in_course(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.enroll_in_course(UUID) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 3. Module B: Course Content & Curriculum (Sections → Lessons → Resources)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.course_sections (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0 CHECK (sort_order >= 0),
    is_published BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_course_sections_course_order ON public.course_sections (course_id, sort_order ASC);

DROP TRIGGER IF EXISTS trg_course_sections_updated_at ON public.course_sections;
CREATE TRIGGER trg_course_sections_updated_at
    BEFORE UPDATE ON public.course_sections
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE TABLE IF NOT EXISTS public.lessons (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    section_id UUID NOT NULL REFERENCES public.course_sections(id) ON DELETE CASCADE,
    legacy_lesson_number INTEGER NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    lesson_type TEXT NOT NULL DEFAULT 'video' CHECK (lesson_type IN ('video', 'text', 'document')),
    content TEXT NOT NULL DEFAULT '',
    media_url TEXT NULL CHECK (media_url IS NULL OR media_url ~* '^https://'),
    duration TEXT NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0 CHECK (sort_order >= 0),
    is_published BOOLEAN NOT NULL DEFAULT true,
    is_preview BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_lessons_course_section_order ON public.lessons (course_id, section_id, sort_order ASC);
CREATE INDEX IF NOT EXISTS idx_lessons_section_order ON public.lessons (section_id, sort_order ASC);

DROP TRIGGER IF EXISTS trg_lessons_updated_at ON public.lessons;
CREATE TRIGGER trg_lessons_updated_at
    BEFORE UPDATE ON public.lessons
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE TABLE IF NOT EXISTS public.lesson_resources (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    lesson_id UUID NOT NULL REFERENCES public.lessons(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    title TEXT NOT NULL,
    resource_type TEXT NOT NULL DEFAULT 'link' CHECK (resource_type IN ('pdf', 'document', 'video', 'link')),
    url TEXT NOT NULL CHECK (url ~* '^https://'),
    mime_type TEXT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0 CHECK (sort_order >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_lesson_resources_lesson ON public.lesson_resources (lesson_id, sort_order ASC);
CREATE INDEX IF NOT EXISTS idx_lesson_resources_course ON public.lesson_resources (course_id);

DROP TRIGGER IF EXISTS trg_lesson_resources_updated_at ON public.lesson_resources;
CREATE TRIGGER trg_lesson_resources_updated_at
    BEFORE UPDATE ON public.lesson_resources
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

-- Curriculum RLS
ALTER TABLE public.course_sections ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.course_sections FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.course_sections TO authenticated;
GRANT ALL ON TABLE public.course_sections TO service_role;

DROP POLICY IF EXISTS "sections_select_accessible" ON public.course_sections;
DROP POLICY IF EXISTS "sections_manage_owner_or_admin" ON public.course_sections;

CREATE POLICY "sections_select_accessible"
    ON public.course_sections
    FOR SELECT
    TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            is_published = true
            AND EXISTS (
                SELECT 1 FROM public.courses c
                WHERE c.id = course_id AND c.status = 'published'
            )
        )
    );

CREATE POLICY "sections_manage_owner_or_admin"
    ON public.course_sections
    FOR ALL
    TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

ALTER TABLE public.lessons ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.lessons FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.lessons TO authenticated;
GRANT ALL ON TABLE public.lessons TO service_role;

DROP POLICY IF EXISTS "lessons_select_accessible" ON public.lessons;
DROP POLICY IF EXISTS "lessons_manage_owner_or_admin" ON public.lessons;

CREATE POLICY "lessons_select_accessible"
    ON public.lessons
    FOR SELECT
    TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            is_published = true
            AND (is_preview = true OR public.has_active_enrollment(course_id))
        )
    );

CREATE POLICY "lessons_manage_owner_or_admin"
    ON public.lessons
    FOR ALL
    TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

ALTER TABLE public.lesson_resources ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.lesson_resources FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.lesson_resources TO authenticated;
GRANT ALL ON TABLE public.lesson_resources TO service_role;

DROP POLICY IF EXISTS "resources_select_accessible" ON public.lesson_resources;
DROP POLICY IF EXISTS "resources_manage_owner_or_admin" ON public.lesson_resources;

CREATE POLICY "resources_select_accessible"
    ON public.lesson_resources
    FOR SELECT
    TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            public.has_active_enrollment(course_id)
            AND EXISTS (
                SELECT 1 FROM public.lessons l
                WHERE l.id = lesson_id AND l.is_published = true
            )
        )
    );

CREATE POLICY "resources_manage_owner_or_admin"
    ON public.lesson_resources
    FOR ALL
    TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

-- ---------------------------------------------------------------------------
-- 4. Module D: Student Lesson Progress (strict owner isolation)
--    Data-preserving upgrade: if legacy Phase 1 public.lesson_progress exists
--    with integer lesson_id, preserve it intact as public.lesson_progress_legacy_v1
--    (never cast integer lesson IDs to UUIDs), lock down its RLS/grants, and create
--    the canonical Phase 3 UUID-based public.lesson_progress table.
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    v_lesson_id_udt TEXT;
    v_has_legacy_table BOOLEAN;
BEGIN
    SELECT c.udt_name
    INTO v_lesson_id_udt
    FROM information_schema.columns c
    WHERE c.table_schema = 'public'
      AND c.table_name = 'lesson_progress'
      AND c.column_name = 'lesson_id';

    SELECT EXISTS (
        SELECT 1
        FROM information_schema.tables t
        WHERE t.table_schema = 'public'
          AND t.table_name = 'lesson_progress_legacy_v1'
    ) INTO v_has_legacy_table;

    IF v_lesson_id_udt IN ('int2', 'int4', 'int8') THEN
        IF v_has_legacy_table THEN
            RAISE EXCEPTION 'Cannot migrate public.lesson_progress: legacy integer schema still exists alongside public.lesson_progress_legacy_v1. Manual reconciliation required.'
                USING ERRCODE = '55000';
        END IF;

        -- Preserve table, all rows, columns, constraints, and triggers intact.
        ALTER TABLE public.lesson_progress RENAME TO lesson_progress_legacy_v1;

        -- Rename legacy constraints/indexes so canonical names remain free for Phase 3 table.
        IF EXISTS (
            SELECT 1 FROM pg_constraint
            WHERE conrelid = 'public.lesson_progress_legacy_v1'::regclass
              AND conname = 'lesson_progress_pkey'
        ) THEN
            ALTER TABLE public.lesson_progress_legacy_v1
                RENAME CONSTRAINT lesson_progress_pkey TO lesson_progress_legacy_v1_pkey;
        END IF;
        IF EXISTS (
            SELECT 1 FROM pg_constraint
            WHERE conrelid = 'public.lesson_progress_legacy_v1'::regclass
              AND conname = 'lesson_progress_user_id_course_id_lesson_id_key'
        ) THEN
            ALTER TABLE public.lesson_progress_legacy_v1
                RENAME CONSTRAINT lesson_progress_user_id_course_id_lesson_id_key TO lesson_progress_legacy_v1_user_course_lesson_key;
        END IF;
        IF EXISTS (
            SELECT 1 FROM pg_constraint
            WHERE conrelid = 'public.lesson_progress_legacy_v1'::regclass
              AND conname = 'lesson_progress_course_id_fkey'
        ) THEN
            ALTER TABLE public.lesson_progress_legacy_v1
                RENAME CONSTRAINT lesson_progress_course_id_fkey TO lesson_progress_legacy_v1_course_id_fkey;
        END IF;
        IF EXISTS (
            SELECT 1 FROM pg_constraint
            WHERE conrelid = 'public.lesson_progress_legacy_v1'::regclass
              AND conname = 'lesson_progress_user_id_fkey'
        ) THEN
            ALTER TABLE public.lesson_progress_legacy_v1
                RENAME CONSTRAINT lesson_progress_user_id_fkey TO lesson_progress_legacy_v1_user_id_fkey;
        END IF;

        -- Restrict legacy archive: remove all legacy broad RLS policies & revoke client writes/anon access.
        ALTER TABLE public.lesson_progress_legacy_v1 ENABLE ROW LEVEL SECURITY;
        REVOKE ALL ON TABLE public.lesson_progress_legacy_v1 FROM PUBLIC, anon, authenticated;
        GRANT SELECT ON TABLE public.lesson_progress_legacy_v1 TO authenticated;
        GRANT ALL ON TABLE public.lesson_progress_legacy_v1 TO service_role;

        DROP POLICY IF EXISTS "Admins manage lesson progress" ON public.lesson_progress_legacy_v1;
        DROP POLICY IF EXISTS "Users create own lesson progress" ON public.lesson_progress_legacy_v1;
        DROP POLICY IF EXISTS "Users delete own lesson progress" ON public.lesson_progress_legacy_v1;
        DROP POLICY IF EXISTS "Users update own lesson progress" ON public.lesson_progress_legacy_v1;
        DROP POLICY IF EXISTS "Users view own lesson progress" ON public.lesson_progress_legacy_v1;
        DROP POLICY IF EXISTS "lesson_progress_legacy_v1_admin_select" ON public.lesson_progress_legacy_v1;

        CREATE POLICY "lesson_progress_legacy_v1_admin_select"
            ON public.lesson_progress_legacy_v1
            FOR SELECT
            TO authenticated
            USING (public.is_admin());
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.lesson_progress (
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    lesson_id UUID NOT NULL REFERENCES public.lessons(id) ON DELETE CASCADE,
    completed BOOLEAN NOT NULL DEFAULT false,
    completed_at TIMESTAMPTZ NULL,
    last_accessed_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    PRIMARY KEY (user_id, lesson_id)
);

CREATE INDEX IF NOT EXISTS idx_lesson_progress_user_course ON public.lesson_progress (user_id, course_id);
CREATE INDEX IF NOT EXISTS idx_lesson_progress_last_accessed ON public.lesson_progress (user_id, last_accessed_at DESC);

DROP TRIGGER IF EXISTS trg_lesson_progress_updated_at ON public.lesson_progress;
CREATE TRIGGER trg_lesson_progress_updated_at
    BEFORE UPDATE ON public.lesson_progress
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

ALTER TABLE public.lesson_progress ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.lesson_progress FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.lesson_progress TO authenticated;
GRANT ALL ON TABLE public.lesson_progress TO service_role;

DROP POLICY IF EXISTS "Admins manage lesson progress" ON public.lesson_progress;
DROP POLICY IF EXISTS "Users create own lesson progress" ON public.lesson_progress;
DROP POLICY IF EXISTS "Users delete own lesson progress" ON public.lesson_progress;
DROP POLICY IF EXISTS "Users update own lesson progress" ON public.lesson_progress;
DROP POLICY IF EXISTS "Users view own lesson progress" ON public.lesson_progress;
DROP POLICY IF EXISTS "lesson_progress_select_own_or_manager" ON public.lesson_progress;
DROP POLICY IF EXISTS "lesson_progress_write_own" ON public.lesson_progress;

CREATE POLICY "lesson_progress_select_own_or_manager"
    ON public.lesson_progress
    FOR SELECT
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id));

CREATE POLICY "lesson_progress_write_own"
    ON public.lesson_progress
    FOR ALL
    TO authenticated
    USING (user_id = (SELECT auth.uid()))
    WITH CHECK (user_id = (SELECT auth.uid()) AND public.has_active_enrollment(course_id));

-- ---------------------------------------------------------------------------
-- 5. Module E: Quizzes, Questions, Options (Confidential!), Attempts & Answers
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.quizzes (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    lesson_id UUID NULL REFERENCES public.lessons(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    instructions TEXT NOT NULL DEFAULT '',
    passing_percentage REAL NOT NULL DEFAULT 60 CHECK (passing_percentage >= 0 AND passing_percentage <= 100),
    max_attempts INTEGER NOT NULL DEFAULT 3 CHECK (max_attempts >= 1),
    is_published BOOLEAN NOT NULL DEFAULT false,
    available_from TIMESTAMPTZ NULL,
    available_until TIMESTAMPTZ NULL,
    created_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_quizzes_course_id ON public.quizzes (course_id, is_published);
CREATE INDEX IF NOT EXISTS idx_quizzes_lesson_id ON public.quizzes (lesson_id);

DROP TRIGGER IF EXISTS trg_quizzes_updated_at ON public.quizzes;
CREATE TRIGGER trg_quizzes_updated_at
    BEFORE UPDATE ON public.quizzes
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE TABLE IF NOT EXISTS public.quiz_questions (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    quiz_id UUID NOT NULL REFERENCES public.quizzes(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    question_text TEXT NOT NULL,
    question_type TEXT NOT NULL CHECK (question_type IN ('multiple_choice', 'true_false')),
    explanation TEXT NOT NULL DEFAULT '',
    points INTEGER NOT NULL DEFAULT 1 CHECK (points >= 1),
    sort_order INTEGER NOT NULL DEFAULT 0 CHECK (sort_order >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_quiz_questions_quiz_order ON public.quiz_questions (quiz_id, sort_order ASC);

DROP TRIGGER IF EXISTS trg_quiz_questions_updated_at ON public.quiz_questions;
CREATE TRIGGER trg_quiz_questions_updated_at
    BEFORE UPDATE ON public.quiz_questions
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE TABLE IF NOT EXISTS public.quiz_options (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    question_id UUID NOT NULL REFERENCES public.quiz_questions(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    option_text TEXT NOT NULL,
    is_correct BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0 CHECK (sort_order >= 0)
);

CREATE INDEX IF NOT EXISTS idx_quiz_options_question_order ON public.quiz_options (question_id, sort_order ASC);

CREATE TABLE IF NOT EXISTS public.quiz_attempts (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    quiz_id UUID NOT NULL REFERENCES public.quizzes(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    status TEXT NOT NULL DEFAULT 'submitted' CHECK (status IN ('in_progress', 'submitted')),
    total_questions INTEGER NOT NULL DEFAULT 0,
    correct_answers INTEGER NOT NULL DEFAULT 0,
    incorrect_answers INTEGER NOT NULL DEFAULT 0,
    unanswered INTEGER NOT NULL DEFAULT 0,
    score_points INTEGER NOT NULL DEFAULT 0,
    max_points INTEGER NOT NULL DEFAULT 0,
    percentage REAL NOT NULL DEFAULT 0,
    passed BOOLEAN NOT NULL DEFAULT false,
    started_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    submitted_at TIMESTAMPTZ NULL
);

CREATE INDEX IF NOT EXISTS idx_quiz_attempts_user_quiz ON public.quiz_attempts (user_id, quiz_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_quiz_attempts_course ON public.quiz_attempts (course_id, user_id);

CREATE TABLE IF NOT EXISTS public.quiz_answers (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    attempt_id UUID NOT NULL REFERENCES public.quiz_attempts(id) ON DELETE CASCADE,
    question_id UUID NOT NULL REFERENCES public.quiz_questions(id) ON DELETE CASCADE,
    selected_option_id UUID NULL REFERENCES public.quiz_options(id) ON DELETE SET NULL,
    is_correct BOOLEAN NOT NULL DEFAULT false,
    CONSTRAINT uq_quiz_answers_attempt_question UNIQUE (attempt_id, question_id)
);

-- Quiz RLS & Column-Level Confidentiality (students NEVER read is_correct directly!)
ALTER TABLE public.quizzes ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.quizzes FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.quizzes TO authenticated;
GRANT ALL ON TABLE public.quizzes TO service_role;

DROP POLICY IF EXISTS "quizzes_select_accessible" ON public.quizzes;
DROP POLICY IF EXISTS "quizzes_manage_owner_or_admin" ON public.quizzes;

CREATE POLICY "quizzes_select_accessible"
    ON public.quizzes FOR SELECT TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (is_published = true AND public.has_active_enrollment(course_id))
    );

CREATE POLICY "quizzes_manage_owner_or_admin"
    ON public.quizzes FOR ALL TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

ALTER TABLE public.quiz_questions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.quiz_questions FROM PUBLIC, anon, authenticated;
-- Hide explanation column from direct student SELECT (revealed post-submission by RPC)
GRANT SELECT (id, quiz_id, course_id, question_text, question_type, points, sort_order, created_at, updated_at)
    ON TABLE public.quiz_questions TO authenticated;
GRANT INSERT, UPDATE, DELETE ON TABLE public.quiz_questions TO authenticated;
GRANT ALL ON TABLE public.quiz_questions TO service_role;

DROP POLICY IF EXISTS "quiz_questions_select_accessible" ON public.quiz_questions;
DROP POLICY IF EXISTS "quiz_questions_manage_owner_or_admin" ON public.quiz_questions;

CREATE POLICY "quiz_questions_select_accessible"
    ON public.quiz_questions FOR SELECT TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            public.has_active_enrollment(course_id)
            AND EXISTS (SELECT 1 FROM public.quizzes q WHERE q.id = quiz_id AND q.is_published = true)
        )
    );

CREATE POLICY "quiz_questions_manage_owner_or_admin"
    ON public.quiz_questions FOR ALL TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

ALTER TABLE public.quiz_options ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.quiz_options FROM PUBLIC, anon, authenticated;
-- CRITICAL: Students may NOT SELECT quiz_options.is_correct!
GRANT SELECT (id, question_id, course_id, option_text, sort_order)
    ON TABLE public.quiz_options TO authenticated;
GRANT INSERT, UPDATE, DELETE ON TABLE public.quiz_options TO authenticated;
GRANT ALL ON TABLE public.quiz_options TO service_role;

DROP POLICY IF EXISTS "quiz_options_select_accessible" ON public.quiz_options;
DROP POLICY IF EXISTS "quiz_options_manage_owner_or_admin" ON public.quiz_options;

CREATE POLICY "quiz_options_select_accessible"
    ON public.quiz_options FOR SELECT TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (
            public.has_active_enrollment(course_id)
            AND EXISTS (
                SELECT 1
                FROM public.quiz_questions qq
                JOIN public.quizzes q ON q.id = qq.quiz_id
                WHERE qq.id = question_id AND q.is_published = true
            )
        )
    );

CREATE POLICY "quiz_options_manage_owner_or_admin"
    ON public.quiz_options FOR ALL TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

-- Attempts & answers: read-only for students; written exclusively by submit_quiz_attempt RPC!
ALTER TABLE public.quiz_attempts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.quiz_attempts FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.quiz_attempts TO authenticated;
GRANT ALL ON TABLE public.quiz_attempts TO service_role;

DROP POLICY IF EXISTS "quiz_attempts_select_own_or_manager" ON public.quiz_attempts;
CREATE POLICY "quiz_attempts_select_own_or_manager"
    ON public.quiz_attempts FOR SELECT TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id));

ALTER TABLE public.quiz_answers ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.quiz_answers FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.quiz_answers TO authenticated;
GRANT ALL ON TABLE public.quiz_answers TO service_role;

DROP POLICY IF EXISTS "quiz_answers_select_own_or_manager" ON public.quiz_answers;
CREATE POLICY "quiz_answers_select_own_or_manager"
    ON public.quiz_answers FOR SELECT TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.quiz_attempts a
            WHERE a.id = attempt_id
              AND (a.user_id = (SELECT auth.uid()) OR public.can_manage_course(a.course_id))
        )
    );

-- Server-side quiz grading RPC (students cannot tamper with scores or inspect answers pre-submit)
CREATE OR REPLACE FUNCTION public.submit_quiz_attempt(
    p_quiz_id UUID,
    p_answers JSONB -- {"<question_uuid>": "<option_uuid>", ...}
)
RETURNS TABLE (
    attempt_id UUID,
    total_questions INTEGER,
    correct_answers INTEGER,
    incorrect_answers INTEGER,
    unanswered INTEGER,
    score_points INTEGER,
    max_points INTEGER,
    percentage REAL,
    passed BOOLEAN,
    submitted_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_quiz public.quizzes;
    v_attempts_used INTEGER;
    v_q RECORD;
    v_selected_opt UUID;
    v_is_correct BOOLEAN;
    v_total INTEGER := 0;
    v_correct INTEGER := 0;
    v_incorrect INTEGER := 0;
    v_unanswered INTEGER := 0;
    v_score_pts INTEGER := 0;
    v_max_pts INTEGER := 0;
    v_pct REAL := 0;
    v_passed BOOLEAN := false;
    v_attempt_id UUID := pg_catalog.gen_random_uuid();
    v_now TIMESTAMPTZ := pg_catalog.now();
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_quiz FROM public.quizzes WHERE id = p_quiz_id;
    IF NOT FOUND OR NOT v_quiz.is_published THEN
        RAISE EXCEPTION 'Quiz not available' USING ERRCODE = 'P0002';
    END IF;

    IF NOT (public.has_active_enrollment(v_quiz.course_id) OR public.can_manage_course(v_quiz.course_id)) THEN
        RAISE EXCEPTION 'Enrollment required to attempt this quiz' USING ERRCODE = '42501';
    END IF;

    IF v_quiz.available_from IS NOT NULL AND v_now < v_quiz.available_from THEN
        RAISE EXCEPTION 'Quiz is not yet open' USING ERRCODE = '22000';
    END IF;
    IF v_quiz.available_until IS NOT NULL AND v_now > v_quiz.available_until THEN
        RAISE EXCEPTION 'Quiz deadline has passed' USING ERRCODE = '22000';
    END IF;

    SELECT COUNT(*) INTO v_attempts_used
    FROM public.quiz_attempts
    WHERE quiz_id = p_quiz_id AND user_id = v_uid AND status = 'submitted';

    IF v_attempts_used >= v_quiz.max_attempts THEN
        RAISE EXCEPTION 'Maximum quiz attempts reached' USING ERRCODE = '22000';
    END IF;

    INSERT INTO public.quiz_attempts (
        id, quiz_id, course_id, user_id, status, started_at, submitted_at
    ) VALUES (
        v_attempt_id, p_quiz_id, v_quiz.course_id, v_uid, 'submitted', v_now, v_now
    );

    FOR v_q IN
        SELECT id, points
        FROM public.quiz_questions
        WHERE quiz_id = p_quiz_id
        ORDER BY sort_order ASC
    LOOP
        v_total := v_total + 1;
        v_max_pts := v_max_pts + v_q.points;
        v_selected_opt := NULL;

        IF p_answers ? (v_q.id::TEXT) AND COALESCE(p_answers ->> (v_q.id::TEXT), '') <> '' THEN
            BEGIN
                v_selected_opt := (p_answers ->> (v_q.id::TEXT))::UUID;
            EXCEPTION WHEN invalid_text_representation THEN
                v_selected_opt := NULL;
            END;
        END IF;

        IF v_selected_opt IS NULL THEN
            v_unanswered := v_unanswered + 1;
            v_is_correct := false;
        ELSE
            SELECT o.is_correct INTO v_is_correct
            FROM public.quiz_options o
            WHERE o.id = v_selected_opt AND o.question_id = v_q.id;

            IF NOT FOUND THEN
                v_selected_opt := NULL;
                v_unanswered := v_unanswered + 1;
                v_is_correct := false;
            ELSIF v_is_correct THEN
                v_correct := v_correct + 1;
                v_score_pts := v_score_pts + v_q.points;
            ELSE
                v_incorrect := v_incorrect + 1;
            END IF;
        END IF;

        INSERT INTO public.quiz_answers (attempt_id, question_id, selected_option_id, is_correct)
        VALUES (v_attempt_id, v_q.id, v_selected_opt, COALESCE(v_is_correct, false));
    END LOOP;

    v_pct := CASE WHEN v_max_pts > 0 THEN (v_score_pts::REAL / v_max_pts::REAL) * 100 ELSE 0 END;
    v_passed := v_pct >= v_quiz.passing_percentage;

    UPDATE public.quiz_attempts
    SET total_questions = v_total,
        correct_answers = v_correct,
        incorrect_answers = v_incorrect,
        unanswered = v_unanswered,
        score_points = v_score_pts,
        max_points = v_max_pts,
        percentage = v_pct,
        passed = v_passed,
        submitted_at = v_now
    WHERE id = v_attempt_id;

    RETURN QUERY SELECT
        v_attempt_id, v_total, v_correct, v_incorrect, v_unanswered,
        v_score_pts, v_max_pts, v_pct, v_passed, v_now;
END;
$$;

REVOKE ALL ON FUNCTION public.submit_quiz_attempt(UUID, JSONB) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_quiz_attempt(UUID, JSONB) TO authenticated, service_role;

-- Authorized staff read RPC for quiz authoring/editing (direct SELECT on is_correct & explanation stays revoked)
CREATE OR REPLACE FUNCTION public.get_quiz_for_staff(p_quiz_id UUID)
RETURNS JSONB
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_quiz public.quizzes;
    v_payload JSONB;
BEGIN
    SELECT * INTO v_quiz FROM public.quizzes WHERE id = p_quiz_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Quiz not found' USING ERRCODE = 'P0002';
    END IF;
    IF NOT public.can_manage_course(v_quiz.course_id) THEN
        RAISE EXCEPTION 'Not authorized to inspect quiz answer keys' USING ERRCODE = '42501';
    END IF;

    SELECT jsonb_build_object(
        'quiz', to_jsonb(v_quiz),
        'questions', COALESCE((
            SELECT jsonb_agg(
                jsonb_build_object(
                    'id', qq.id,
                    'quiz_id', qq.quiz_id,
                    'course_id', qq.course_id,
                    'question_text', qq.question_text,
                    'question_type', qq.question_type,
                    'explanation', qq.explanation,
                    'points', qq.points,
                    'sort_order', qq.sort_order,
                    'options', COALESCE((
                        SELECT jsonb_agg(
                            jsonb_build_object(
                                'id', qo.id,
                                'question_id', qo.question_id,
                                'course_id', qo.course_id,
                                'option_text', qo.option_text,
                                'is_correct', qo.is_correct,
                                'sort_order', qo.sort_order
                            )
                            ORDER BY qo.sort_order ASC
                        )
                        FROM public.quiz_options qo
                        WHERE qo.question_id = qq.id
                    ), '[]'::JSONB)
                )
                ORDER BY qq.sort_order ASC
            )
            FROM public.quiz_questions qq
            WHERE qq.quiz_id = p_quiz_id
        ), '[]'::JSONB)
    )
    INTO v_payload;

    RETURN v_payload;
END;
$$;

REVOKE ALL ON FUNCTION public.get_quiz_for_staff(UUID) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_quiz_for_staff(UUID) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 6. Module F: Assignments & Submissions
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.assignments (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    lesson_id UUID NULL REFERENCES public.lessons(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    due_at TIMESTAMPTZ NULL,
    max_score INTEGER NOT NULL DEFAULT 100 CHECK (max_score >= 1),
    is_published BOOLEAN NOT NULL DEFAULT false,
    created_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_assignments_course_due ON public.assignments (course_id, is_published, due_at ASC);

DROP TRIGGER IF EXISTS trg_assignments_updated_at ON public.assignments;
CREATE TRIGGER trg_assignments_updated_at
    BEFORE UPDATE ON public.assignments
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

CREATE TABLE IF NOT EXISTS public.assignment_submissions (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    assignment_id UUID NOT NULL REFERENCES public.assignments(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    submission_text TEXT NOT NULL DEFAULT '',
    attachment_url TEXT NULL CHECK (attachment_url IS NULL OR attachment_url ~* '^https://'),
    attachment_name TEXT NULL,
    status TEXT NOT NULL DEFAULT 'submitted' CHECK (status IN ('draft', 'submitted', 'late', 'graded', 'returned')),
    score INTEGER NULL CHECK (score IS NULL OR score >= 0),
    feedback TEXT NULL,
    graded_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    graded_at TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_submissions_assignment_user ON public.assignment_submissions (assignment_id, user_id, submitted_at DESC);
CREATE INDEX IF NOT EXISTS idx_submissions_course_status ON public.assignment_submissions (course_id, status);

DROP TRIGGER IF EXISTS trg_assignment_submissions_updated_at ON public.assignment_submissions;
CREATE TRIGGER trg_assignment_submissions_updated_at
    BEFORE UPDATE ON public.assignment_submissions
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

ALTER TABLE public.assignments ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.assignments FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.assignments TO authenticated;
GRANT ALL ON TABLE public.assignments TO service_role;

DROP POLICY IF EXISTS "assignments_select_accessible" ON public.assignments;
DROP POLICY IF EXISTS "assignments_manage_owner_or_admin" ON public.assignments;

CREATE POLICY "assignments_select_accessible"
    ON public.assignments FOR SELECT TO authenticated
    USING (
        public.can_manage_course(course_id)
        OR (is_published = true AND public.has_active_enrollment(course_id))
    );

CREATE POLICY "assignments_manage_owner_or_admin"
    ON public.assignments FOR ALL TO authenticated
    USING (public.can_manage_course(course_id))
    WITH CHECK (public.can_manage_course(course_id));

ALTER TABLE public.assignment_submissions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.assignment_submissions FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.assignment_submissions TO authenticated;
-- Students may only INSERT/UPDATE non-grading submission fields
GRANT INSERT (assignment_id, course_id, user_id, submission_text, attachment_url, attachment_name, status)
    ON TABLE public.assignment_submissions TO authenticated;
GRANT UPDATE (submission_text, attachment_url, attachment_name, status)
    ON TABLE public.assignment_submissions TO authenticated;
GRANT ALL ON TABLE public.assignment_submissions TO service_role;

DROP POLICY IF EXISTS "submissions_select_own_or_manager" ON public.assignment_submissions;
DROP POLICY IF EXISTS "submissions_insert_own" ON public.assignment_submissions;
DROP POLICY IF EXISTS "submissions_update_own_ungraded" ON public.assignment_submissions;

CREATE POLICY "submissions_select_own_or_manager"
    ON public.assignment_submissions FOR SELECT TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.can_manage_course(course_id));

CREATE POLICY "submissions_insert_own"
    ON public.assignment_submissions FOR INSERT TO authenticated
    WITH CHECK (
        user_id = (SELECT auth.uid())
        AND status IN ('draft', 'submitted', 'late')
        AND public.has_active_enrollment(course_id)
        AND EXISTS (
            SELECT 1 FROM public.assignments a
            WHERE a.id = assignment_id
              AND a.course_id = assignment_submissions.course_id
              AND a.is_published = true
        )
    );

CREATE POLICY "submissions_update_own_ungraded"
    ON public.assignment_submissions FOR UPDATE TO authenticated
    USING (user_id = (SELECT auth.uid()) AND status IN ('draft', 'submitted', 'returned'))
    WITH CHECK (user_id = (SELECT auth.uid()) AND status IN ('draft', 'submitted', 'late'));

-- Authorized grading RPC (prevents students from modifying grades/feedback)
CREATE OR REPLACE FUNCTION public.grade_assignment_submission(
    p_submission_id UUID,
    p_score INTEGER,
    p_feedback TEXT,
    p_status TEXT DEFAULT 'graded'
)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_sub public.assignment_submissions;
    v_max INTEGER;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF p_status NOT IN ('graded', 'returned') THEN
        RAISE EXCEPTION 'Invalid grading status' USING ERRCODE = '22000';
    END IF;

    SELECT * INTO v_sub FROM public.assignment_submissions WHERE id = p_submission_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Submission not found' USING ERRCODE = 'P0002';
    END IF;
    IF NOT public.can_manage_course(v_sub.course_id) THEN
        RAISE EXCEPTION 'Not authorized to grade this submission' USING ERRCODE = '42501';
    END IF;

    SELECT max_score INTO v_max FROM public.assignments WHERE id = v_sub.assignment_id;
    IF p_score < 0 OR p_score > COALESCE(v_max, 100) THEN
        RAISE EXCEPTION 'Score out of valid range' USING ERRCODE = '22000';
    END IF;

    UPDATE public.assignment_submissions
    SET score = p_score,
        feedback = COALESCE(p_feedback, ''),
        status = p_status,
        graded_by = v_uid,
        graded_at = pg_catalog.now()
    WHERE id = p_submission_id;

    RETURN true;
END;
$$;

REVOKE ALL ON FUNCTION public.grade_assignment_submission(UUID, INTEGER, TEXT, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.grade_assignment_submission(UUID, INTEGER, TEXT, TEXT) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 7. Module G: Announcements (Global & Course-Scoped)
--    Explicitly upgrades legacy Phase 1 public.announcements in-place without
--    discarding existing rows, columns, IDs, or timestamps.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.announcements (
    id UUID PRIMARY KEY DEFAULT pg_catalog.gen_random_uuid(),
    course_id UUID NULL REFERENCES public.courses(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    target_audience TEXT NOT NULL DEFAULT 'all',
    status TEXT NOT NULL DEFAULT 'published',
    created_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    published_at TIMESTAMPTZ NULL DEFAULT pg_catalog.now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

DO $$
DECLARE
    v_had_target_audience BOOLEAN;
    v_had_published_at BOOLEAN;
    v_had_updated_at BOOLEAN;
BEGIN
    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'announcements' AND column_name = 'target_audience'
    ) INTO v_had_target_audience;

    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'announcements' AND column_name = 'published_at'
    ) INTO v_had_published_at;

    SELECT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'announcements' AND column_name = 'updated_at'
    ) INTO v_had_updated_at;

    ALTER TABLE public.announcements
        ADD COLUMN IF NOT EXISTS course_id UUID NULL REFERENCES public.courses(id) ON DELETE SET NULL,
        ADD COLUMN IF NOT EXISTS title TEXT NOT NULL DEFAULT '',
        ADD COLUMN IF NOT EXISTS message TEXT NOT NULL DEFAULT '',
        ADD COLUMN IF NOT EXISTS target_audience TEXT NOT NULL DEFAULT 'all',
        ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'published',
        ADD COLUMN IF NOT EXISTS created_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
        ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ NULL,
        ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
        ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NULL;

    -- One-time legacy backfill when upgrading Phase 1 announcements:
    -- preserve course-scoped legacy rows as target_audience = 'course' and
    -- align published_at / updated_at with original created_at.
    IF NOT v_had_target_audience THEN
        UPDATE public.announcements
        SET target_audience = 'course'
        WHERE course_id IS NOT NULL;
    END IF;

    IF NOT v_had_published_at THEN
        UPDATE public.announcements
        SET published_at = COALESCE(created_at, pg_catalog.now())
        WHERE published_at IS NULL
          AND status = 'published';
    END IF;

    IF NOT v_had_updated_at THEN
        UPDATE public.announcements
        SET updated_at = COALESCE(created_at, pg_catalog.now())
        WHERE updated_at IS NULL;
    END IF;

    UPDATE public.announcements
    SET updated_at = COALESCE(created_at, pg_catalog.now())
    WHERE updated_at IS NULL;

    ALTER TABLE public.announcements
        ALTER COLUMN published_at SET DEFAULT pg_catalog.now(),
        ALTER COLUMN updated_at SET DEFAULT pg_catalog.now(),
        ALTER COLUMN updated_at SET NOT NULL;
END $$;

ALTER TABLE public.announcements
    DROP CONSTRAINT IF EXISTS announcements_target_audience_check;
ALTER TABLE public.announcements
    ADD CONSTRAINT announcements_target_audience_check
    CHECK (target_audience IN ('all', 'students', 'faculty', 'course'));

ALTER TABLE public.announcements
    DROP CONSTRAINT IF EXISTS announcements_status_check;
ALTER TABLE public.announcements
    ADD CONSTRAINT announcements_status_check
    CHECK (status IN ('draft', 'published'));

CREATE INDEX IF NOT EXISTS idx_announcements_course_status ON public.announcements (course_id, status, published_at DESC);
CREATE INDEX IF NOT EXISTS idx_announcements_audience_status ON public.announcements (target_audience, status, published_at DESC);

DROP TRIGGER IF EXISTS trg_announcements_updated_at ON public.announcements;
CREATE TRIGGER trg_announcements_updated_at
    BEFORE UPDATE ON public.announcements
    FOR EACH ROW EXECUTE FUNCTION public.phase3_set_updated_at();

ALTER TABLE public.announcements ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.announcements FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.announcements TO authenticated;
GRANT ALL ON TABLE public.announcements TO service_role;

DROP POLICY IF EXISTS "Admins manage announcements" ON public.announcements;
DROP POLICY IF EXISTS "Authenticated users view announcements" ON public.announcements;
DROP POLICY IF EXISTS "announcements_select_targeted" ON public.announcements;
DROP POLICY IF EXISTS "announcements_insert_authorized" ON public.announcements;
DROP POLICY IF EXISTS "announcements_update_authorized" ON public.announcements;
DROP POLICY IF EXISTS "announcements_delete_authorized" ON public.announcements;

CREATE POLICY "announcements_select_targeted"
    ON public.announcements FOR SELECT TO authenticated
    USING (
        public.is_admin()
        OR created_by = (SELECT auth.uid())
        OR (
            status = 'published'
            AND (
                (course_id IS NULL AND target_audience = 'all')
                OR (course_id IS NULL AND target_audience = 'students' AND public.current_user_role() = 'Student')
                OR (course_id IS NULL AND target_audience = 'faculty' AND public.is_staff())
                OR (course_id IS NOT NULL AND (public.has_active_enrollment(course_id) OR public.can_manage_course(course_id)))
            )
        )
    );

CREATE POLICY "announcements_insert_authorized"
    ON public.announcements FOR INSERT TO authenticated
    WITH CHECK (
        public.is_admin()
        OR (
            course_id IS NOT NULL
            AND target_audience = 'course'
            AND created_by = (SELECT auth.uid())
            AND public.can_manage_course(course_id)
        )
    );

CREATE POLICY "announcements_update_authorized"
    ON public.announcements FOR UPDATE TO authenticated
    USING (
        public.is_admin()
        OR (course_id IS NOT NULL AND public.can_manage_course(course_id))
    )
    WITH CHECK (
        public.is_admin()
        OR (course_id IS NOT NULL AND target_audience = 'course' AND public.can_manage_course(course_id))
    );

CREATE POLICY "announcements_delete_authorized"
    ON public.announcements FOR DELETE TO authenticated
    USING (
        public.is_admin()
        OR (course_id IS NOT NULL AND public.can_manage_course(course_id))
    );

COMMIT;
