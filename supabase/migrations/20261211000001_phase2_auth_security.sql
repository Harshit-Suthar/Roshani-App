-- Roshani LMS - Phase 2: Authentication & Security Infrastructure
-- Idempotent migration: strengthens RLS without self-referential recursion,
-- reconciles legacy permissive policies, enforces database-level role integrity,
-- restricts privileged RPC execution, and provisions server-only security tables.

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------------------
-- 1. Role Integrity & Protected Profile RLS (Non-Recursive)
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;

-- Restrict base table grants while preserving column-level least privilege on profiles:
-- anon has zero access; authenticated can only SELECT and INSERT/UPDATE non-privileged profile fields.
REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.profiles TO authenticated;
GRANT INSERT (id, full_name, phone, bio) ON TABLE public.profiles TO authenticated;
GRANT UPDATE (full_name, phone, bio) ON TABLE public.profiles TO authenticated;
GRANT ALL ON TABLE public.profiles TO service_role;

-- Preserve Student, Instructor, Faculty, and Admin roles (replaces narrower live constraint).
ALTER TABLE public.profiles
    DROP CONSTRAINT IF EXISTS profiles_role_check;
ALTER TABLE public.profiles
    ADD CONSTRAINT profiles_role_check
    CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin'));

-- SECURITY DEFINER helpers with fixed empty search_path prevent RLS recursion on public.profiles.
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

REVOKE ALL ON FUNCTION public.is_admin() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.current_user_role()
RETURNS TEXT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT p.role
    FROM public.profiles p
    WHERE p.id = (SELECT auth.uid())
    LIMIT 1;
$$;

REVOKE ALL ON FUNCTION public.current_user_role() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.current_user_role() TO authenticated, service_role;

-- Policy reconciliation:
-- Drop known Phase 2 policies and exact legacy/overlapping policies verified on live public.profiles
-- so PostgreSQL permissive OR semantics cannot bypass role protection or cause initplan warnings.
DROP POLICY IF EXISTS "profiles_select_own_or_admin" ON public.profiles;
DROP POLICY IF EXISTS "profiles_insert_own_student" ON public.profiles;
DROP POLICY IF EXISTS "profiles_update_own_no_role_change" ON public.profiles;
DROP POLICY IF EXISTS "Admins manage profiles" ON public.profiles;
DROP POLICY IF EXISTS "Users can view own profile" ON public.profiles;
DROP POLICY IF EXISTS "Users can update own profile" ON public.profiles;
DROP POLICY IF EXISTS "Users view own profiles" ON public.profiles;
DROP POLICY IF EXISTS "Users update own profiles" ON public.profiles;
DROP POLICY IF EXISTS "Public profiles are viewable by everyone." ON public.profiles;
DROP POLICY IF EXISTS "Users can insert their own profile." ON public.profiles;
DROP POLICY IF EXISTS "Users can update own profile." ON public.profiles;

-- Self-reads and admin-reads are permitted; anon cannot read profiles.
CREATE POLICY "profiles_select_own_or_admin"
    ON public.profiles
    FOR SELECT
    TO authenticated
    USING ((SELECT auth.uid()) = id OR public.is_admin());

-- Allow authenticated users to insert only their own profile with default Student role.
CREATE POLICY "profiles_insert_own_student"
    ON public.profiles
    FOR INSERT
    TO authenticated
    WITH CHECK ((SELECT auth.uid()) = id AND role = 'Student');

-- Allow users to update their own profile fields while forbidding role changes by non-Admins.
-- Uses SECURITY DEFINER current_user_role() to avoid RLS recursion on public.profiles.
CREATE POLICY "profiles_update_own_no_role_change"
    ON public.profiles
    FOR UPDATE
    TO authenticated
    USING ((SELECT auth.uid()) = id OR public.is_admin())
    WITH CHECK (
        public.is_admin()
        OR (
            (SELECT auth.uid()) = id
            AND role IS NOT DISTINCT FROM public.current_user_role()
        )
    );

-- ---------------------------------------------------------------------------
-- 2. Tamper-evident Security Audit Log (service_role write / admin read)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.auth_security_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    actor_user_id UUID NULL,
    target_user_id UUID NULL,
    event_type TEXT NOT NULL,
    status TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

ALTER TABLE public.auth_security_audit_logs ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.auth_security_audit_logs FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.auth_security_audit_logs TO authenticated;
GRANT ALL ON TABLE public.auth_security_audit_logs TO service_role;

DROP POLICY IF EXISTS "audit_logs_admin_select" ON public.auth_security_audit_logs;

CREATE POLICY "audit_logs_admin_select"
    ON public.auth_security_audit_logs
    FOR SELECT
    TO authenticated
    USING (public.is_admin());

-- Replace legacy protect_profile_role_trigger/function with unified audited guard.
DROP TRIGGER IF EXISTS protect_profile_role_trigger ON public.profiles;
DROP FUNCTION IF EXISTS public.protect_profile_role();

-- Trigger guard: blocks unauthorized role inserts and updates at the database layer.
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

    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.prevent_unauthorized_role_change() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_prevent_unauthorized_role_change ON public.profiles;
CREATE TRIGGER trg_prevent_unauthorized_role_change
    BEFORE UPDATE ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_unauthorized_role_change();

DROP TRIGGER IF EXISTS trg_prevent_unauthorized_role_insert ON public.profiles;
CREATE TRIGGER trg_prevent_unauthorized_role_insert
    BEFORE INSERT ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_unauthorized_role_change();

-- Service-role-only RPC for protected role updates (invoked exclusively by admin-update-role Edge Function).
DROP FUNCTION IF EXISTS public.admin_update_user_role(UUID, TEXT);
DROP FUNCTION IF EXISTS public.admin_update_user_role(UUID, TEXT, UUID);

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
-- 3. Brute-Force Lockout Table (15-minute configurable policy, service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.auth_lockouts (
    subject_key TEXT PRIMARY KEY,
    action_type TEXT NOT NULL,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    first_failed_at TIMESTAMPTZ NULL,
    last_failed_at TIMESTAMPTZ NULL,
    locked_until TIMESTAMPTZ NULL,
    lockout_count INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

ALTER TABLE public.auth_lockouts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.auth_lockouts FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.auth_lockouts TO service_role;

-- ---------------------------------------------------------------------------
-- 4. OAuth HMAC-SHA256 CSRF States (single-use, service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.oauth_csrf_states (
    state_id TEXT PRIMARY KEY,
    state_hmac TEXT NOT NULL,
    provider TEXT NOT NULL DEFAULT 'google',
    redirect_uri TEXT NOT NULL,
    pkce_code_challenge TEXT NULL,
    client_nonce TEXT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_oauth_csrf_states_expires_at
    ON public.oauth_csrf_states (expires_at);

ALTER TABLE public.oauth_csrf_states ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.oauth_csrf_states FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.oauth_csrf_states TO service_role;

-- ---------------------------------------------------------------------------
-- 5. Email OTP Challenges (expiration & resend rate limiting, service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.email_otp_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK (purpose IN ('login', 'signup', 'email_change', 'recovery')),
    resend_count INTEGER NOT NULL DEFAULT 0,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    last_sent_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    resend_available_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_email_purpose
    ON public.email_otp_challenges (email, purpose, created_at DESC);

ALTER TABLE public.email_otp_challenges ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.email_otp_challenges FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.email_otp_challenges TO service_role;

-- ---------------------------------------------------------------------------
-- 6. AES-256-GCM Encrypted Auth Tokens & Rotation (service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.encrypted_auth_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    token_family_id UUID NOT NULL,
    provider TEXT NOT NULL DEFAULT 'supabase',
    key_version TEXT NOT NULL DEFAULT 'v1',
    iv_b64 TEXT NOT NULL,
    ciphertext_b64 TEXT NOT NULL,
    aad TEXT NOT NULL,
    rotation_count INTEGER NOT NULL DEFAULT 0,
    rotated_at TIMESTAMPTZ NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

CREATE INDEX IF NOT EXISTS idx_encrypted_auth_tokens_user_family
    ON public.encrypted_auth_tokens (user_id, token_family_id);

ALTER TABLE public.encrypted_auth_tokens ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.encrypted_auth_tokens FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.encrypted_auth_tokens TO service_role;

COMMIT;
