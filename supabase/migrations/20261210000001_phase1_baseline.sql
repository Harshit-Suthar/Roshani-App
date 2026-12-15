-- Roshani LMS - Phase 1: Reconstructed Authoritative Core Database Baseline
-- Reconstructed strictly from read-only pre-Phase-2 production catalog exports
-- (kwglzrrtjukqjdwzcprn) and Phase 1 Android client/audit documentation.
--
-- Scope:
--   - public.profiles (schema, constraints, RLS, grants, legacy policies)
--   - public.courses (schema, constraints, RLS, grants, initial policies)
--   - public.handle_new_user() + auth.users trigger on_auth_user_created
--   - public.is_admin() (v1, subsequently replaced by Phase 2 and Phase 4)
--   - public.protect_profile_role() + protect_profile_role_trigger (replaced by Phase 2)
--
-- Deliberately excluded (documented in docs/PHASE1_HISTORICAL_RECONSTRUCTION.md):
--   - Unversioned pre-Phase-2 Dashboard prototype tables (announcements, enrollments,
--     lesson_progress, quiz_results) and protect_record_ownership(): confirmed Room-only
--     in Android Phase 1 (docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md), unreferenced by Phase 2-4
--     migrations, and incompatible with Phase 3 lesson_progress/announcements schemas.
--   - Secondary non-constraint indexes (no pg_indexes export was collected pre-Phase-2).

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. Core Phase 1 Tables: public.profiles & public.courses
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.profiles (
    id UUID NOT NULL,
    full_name TEXT NOT NULL DEFAULT ''::text,
    phone TEXT NOT NULL DEFAULT ''::text,
    bio TEXT NOT NULL DEFAULT ''::text,
    role TEXT NOT NULL DEFAULT 'Student'::text,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT profiles_pkey PRIMARY KEY (id),
    CONSTRAINT profiles_id_fkey FOREIGN KEY (id) REFERENCES auth.users(id) ON DELETE CASCADE,
    CONSTRAINT profiles_role_check CHECK (role = ANY (ARRAY['Student'::text, 'Instructor'::text, 'Admin'::text]))
);

CREATE TABLE IF NOT EXISTS public.courses (
    id UUID NOT NULL DEFAULT gen_random_uuid(),
    title TEXT NOT NULL,
    instructor TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT ''::text,
    duration TEXT NOT NULL DEFAULT ''::text,
    category TEXT NOT NULL DEFAULT ''::text,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT courses_pkey PRIMARY KEY (id),
    CONSTRAINT courses_title_key UNIQUE (title)
);

-- ---------------------------------------------------------------------------
-- 2. Phase 1 Helper, Auth Signup Trigger & Role Protection Trigger
-- ---------------------------------------------------------------------------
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
    );
$$;

CREATE OR REPLACE FUNCTION public.handle_new_user()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    INSERT INTO public.profiles (id, full_name)
    VALUES (
        NEW.id,
        COALESCE(NEW.raw_user_meta_data ->> 'name', '')
    );

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW
    EXECUTE FUNCTION public.handle_new_user();

CREATE OR REPLACE FUNCTION public.protect_profile_role()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path TO 'public', 'auth'
AS $$
BEGIN
    IF NEW.role IS DISTINCT FROM OLD.role THEN
        IF NOT (
            NULLIF(auth.role(), '') = 'service_role'
            OR (
                current_user IN ('postgres', 'supabase_admin')
                AND NULLIF(auth.role(), '') IS NULL
            )
        ) THEN
            RAISE EXCEPTION 'You are not authorized to change user roles.';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS protect_profile_role_trigger ON public.profiles;
CREATE TRIGGER protect_profile_role_trigger
    BEFORE UPDATE ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.protect_profile_role();

-- ---------------------------------------------------------------------------
-- 3. Pre-Phase-2 RLS, Grants & Legacy Policies on public.profiles
--    (Replaced and hardened by 20261211000001_phase2_auth_security.sql)
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.profiles TO authenticated;
GRANT UPDATE (full_name, phone, bio) ON TABLE public.profiles TO authenticated;
GRANT ALL ON TABLE public.profiles TO service_role;

DROP POLICY IF EXISTS "Admins manage profiles" ON public.profiles;
DROP POLICY IF EXISTS "Users can view own profile" ON public.profiles;
DROP POLICY IF EXISTS "Users can update own profile" ON public.profiles;
DROP POLICY IF EXISTS "Users view own profiles" ON public.profiles;
DROP POLICY IF EXISTS "Users update own profiles" ON public.profiles;

CREATE POLICY "Admins manage profiles"
    ON public.profiles
    FOR ALL
    TO authenticated
    USING ((SELECT public.is_admin()))
    WITH CHECK ((SELECT public.is_admin()));

CREATE POLICY "Users can view own profile"
    ON public.profiles
    FOR SELECT
    TO authenticated
    USING (auth.uid() = id);

CREATE POLICY "Users can update own profile"
    ON public.profiles
    FOR UPDATE
    TO authenticated
    USING (auth.uid() = id)
    WITH CHECK (auth.uid() = id);

CREATE POLICY "Users view own profiles"
    ON public.profiles
    FOR SELECT
    TO authenticated
    USING ((id = (SELECT auth.uid())) OR (SELECT public.is_admin()));

CREATE POLICY "Users update own profiles"
    ON public.profiles
    FOR UPDATE
    TO authenticated
    USING (id = (SELECT auth.uid()))
    WITH CHECK (id = (SELECT auth.uid()));

-- ---------------------------------------------------------------------------
-- 4. Pre-Phase-2 RLS, Grants & Initial Policies on public.courses
--    (Replaced and hardened by 20261214000001_phase3_core_learning.sql)
-- ---------------------------------------------------------------------------
ALTER TABLE public.courses ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.courses FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.courses TO authenticated;
GRANT ALL ON TABLE public.courses TO service_role;

DROP POLICY IF EXISTS "Admins manage courses" ON public.courses;
DROP POLICY IF EXISTS "Authenticated users view courses" ON public.courses;

CREATE POLICY "Admins manage courses"
    ON public.courses
    FOR ALL
    TO authenticated
    USING ((SELECT public.is_admin()))
    WITH CHECK ((SELECT public.is_admin()));

CREATE POLICY "Authenticated users view courses"
    ON public.courses
    FOR SELECT
    TO authenticated
    USING (true);

COMMIT;
