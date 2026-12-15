-- Disposable test/CI fixture ONLY (do NOT apply directly to production).
-- Reconstructs the EXACT legacy Phase 1 production schema exported read-only
-- from kwglzrrtjukqjdwzcprn in docs/DATABASE_BASELINE_AND_VERIFICATION.md
-- including legacy announcements, integer-keyed lesson_progress, enrollments,
-- quiz_results, protect_record_ownership(), and legacy permissive RLS policies.
-- (Path B: Existing Phase 1 + Phase 2 upgrade replay.)

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE public.profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    full_name TEXT NOT NULL DEFAULT ''::text,
    phone TEXT NOT NULL DEFAULT ''::text,
    bio TEXT NOT NULL DEFAULT ''::text,
    role TEXT NOT NULL DEFAULT 'Student'::text CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE public.courses (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title TEXT NOT NULL UNIQUE,
    instructor TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT ''::text,
    duration TEXT NOT NULL DEFAULT ''::text,
    category TEXT NOT NULL DEFAULT ''::text,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE public.announcements (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    course_id UUID NULL REFERENCES public.courses(id) ON DELETE SET NULL,
    created_by UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE public.enrollments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    progress REAL NOT NULL DEFAULT 0 CHECK ((progress >= (0)::double precision) AND (progress <= (1)::double precision)),
    enrolled_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, course_id)
);

CREATE TABLE public.lesson_progress (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    lesson_id INTEGER NOT NULL,
    lesson_title TEXT NOT NULL,
    completed BOOLEAN NOT NULL DEFAULT true,
    completed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, course_id, lesson_id)
);

CREATE TABLE public.quiz_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    course_id UUID NOT NULL REFERENCES public.courses(id) ON DELETE CASCADE,
    total_questions INTEGER NOT NULL,
    correct_answers INTEGER NOT NULL,
    incorrect_answers INTEGER NOT NULL,
    unanswered INTEGER NOT NULL DEFAULT 0,
    percentage REAL NOT NULL,
    attempt_date TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.courses ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.announcements ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.enrollments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.lesson_progress ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.quiz_results ENABLE ROW LEVEL SECURITY;

-- Pre-Phase 2 helper needed by legacy policies (Phase 2 replaces with hardened search_path='')
CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT EXISTS (
        SELECT 1 FROM public.profiles
        WHERE id = (SELECT auth.uid()) AND role = 'Admin'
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

CREATE OR REPLACE FUNCTION public.protect_record_ownership()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_admin() AND (
        NEW.user_id IS DISTINCT FROM OLD.user_id
        OR NEW.course_id IS DISTINCT FROM OLD.course_id
    ) THEN
        RAISE EXCEPTION 'You cannot change record ownership.';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW EXECUTE FUNCTION public.handle_new_user();

CREATE TRIGGER protect_enrollment_ownership
    BEFORE UPDATE ON public.enrollments
    FOR EACH ROW EXECUTE FUNCTION public.protect_record_ownership();

CREATE TRIGGER protect_lesson_ownership
    BEFORE UPDATE ON public.lesson_progress
    FOR EACH ROW EXECUTE FUNCTION public.protect_record_ownership();

CREATE TRIGGER protect_quiz_ownership
    BEFORE UPDATE ON public.quiz_results
    FOR EACH ROW EXECUTE FUNCTION public.protect_record_ownership();

-- Exact legacy permissive policies from live production export
CREATE POLICY "Admins manage announcements" ON public.announcements FOR ALL TO authenticated
    USING (( SELECT public.is_admin() AS is_admin)) WITH CHECK (( SELECT public.is_admin() AS is_admin));
CREATE POLICY "Authenticated users view announcements" ON public.announcements FOR SELECT TO authenticated
    USING (true);

CREATE POLICY "Admins manage courses" ON public.courses FOR ALL TO authenticated
    USING (( SELECT public.is_admin() AS is_admin)) WITH CHECK (( SELECT public.is_admin() AS is_admin));
CREATE POLICY "Authenticated users view courses" ON public.courses FOR SELECT TO authenticated
    USING (true);

CREATE POLICY "Admins manage enrollments" ON public.enrollments FOR ALL TO authenticated
    USING (( SELECT public.is_admin() AS is_admin)) WITH CHECK (( SELECT public.is_admin() AS is_admin));
CREATE POLICY "Users create own enrollments" ON public.enrollments FOR INSERT TO authenticated
    WITH CHECK (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users update own enrollments" ON public.enrollments FOR UPDATE TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid)) WITH CHECK (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users view own enrollments" ON public.enrollments FOR SELECT TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid));

CREATE POLICY "Admins manage lesson progress" ON public.lesson_progress FOR ALL TO authenticated
    USING (( SELECT public.is_admin() AS is_admin)) WITH CHECK (( SELECT public.is_admin() AS is_admin));
CREATE POLICY "Users create own lesson progress" ON public.lesson_progress FOR INSERT TO authenticated
    WITH CHECK (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users delete own lesson progress" ON public.lesson_progress FOR DELETE TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users update own lesson progress" ON public.lesson_progress FOR UPDATE TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid)) WITH CHECK (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users view own lesson progress" ON public.lesson_progress FOR SELECT TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid));

CREATE POLICY "Admins manage quiz results" ON public.quiz_results FOR ALL TO authenticated
    USING (( SELECT public.is_admin() AS is_admin)) WITH CHECK (( SELECT public.is_admin() AS is_admin));
CREATE POLICY "Users create own quiz results" ON public.quiz_results FOR INSERT TO authenticated
    WITH CHECK (user_id = ( SELECT auth.uid() AS uid));
CREATE POLICY "Users view own quiz results" ON public.quiz_results FOR SELECT TO authenticated
    USING (user_id = ( SELECT auth.uid() AS uid));
