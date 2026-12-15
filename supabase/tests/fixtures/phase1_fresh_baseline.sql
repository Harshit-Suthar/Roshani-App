-- Disposable test/CI fixture ONLY (do NOT apply directly to production).
-- Reconstructs the authoritative Phase 1 baseline exported read-only from kwglzrrtjukqjdwzcprn
-- in docs/DATABASE_BASELINE_AND_VERIFICATION.md (Path A: Fresh database replay).

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS public.profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    full_name TEXT NOT NULL DEFAULT ''::text,
    phone TEXT NOT NULL DEFAULT ''::text,
    bio TEXT NOT NULL DEFAULT ''::text,
    role TEXT NOT NULL DEFAULT 'Student'::text CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.courses (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title TEXT NOT NULL UNIQUE,
    instructor TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT ''::text,
    duration TEXT NOT NULL DEFAULT ''::text,
    category TEXT NOT NULL DEFAULT ''::text,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.courses ENABLE ROW LEVEL SECURITY;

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
    FOR EACH ROW EXECUTE FUNCTION public.handle_new_user();
