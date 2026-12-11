-- Roshani LMS - Phase 2: Authentication & Security Infrastructure
-- Idempotent migration: strengthens RLS, prevents unauthorized role escalation,
-- and provisions server-only tables for brute-force lockouts, OAuth CSRF states,
-- email OTP challenges, AES-256-GCM encrypted tokens, and security audit logs.

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------------------------------------------------------------------------
-- 1. Role Integrity & Protected Profile RLS
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;

-- Preserve Student, Instructor/Faculty, and Admin roles.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'profiles_role_check'
          AND conrelid = 'public.profiles'::regclass
    ) THEN
        ALTER TABLE public.profiles
            ADD CONSTRAINT profiles_role_check
            CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin'));
    END IF;
END $$;

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.profiles
        WHERE id = auth.uid()
          AND role = 'Admin'
    );
$$;

REVOKE ALL ON FUNCTION public.is_admin() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated, service_role;

-- Ensure self-reads and admin-reads are permitted without exposing profiles to anon.
DROP POLICY IF EXISTS "profiles_select_own_or_admin" ON public.profiles;
CREATE POLICY "profiles_select_own_or_admin"
    ON public.profiles
    FOR SELECT
    TO authenticated
    USING (auth.uid() = id OR public.is_admin());

-- Allow authenticated users to insert only their own profile with the default Student role.
DROP POLICY IF EXISTS "profiles_insert_own_student" ON public.profiles;
CREATE POLICY "profiles_insert_own_student"
    ON public.profiles
    FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = id AND role = 'Student');

-- Allow users to update their own profile fields (full_name, phone, bio),
-- while strictly forbidding role modification by non-admins.
DROP POLICY IF EXISTS "profiles_update_own_no_role_change" ON public.profiles;
CREATE POLICY "profiles_update_own_no_role_change"
    ON public.profiles
    FOR UPDATE
    TO authenticated
    USING (auth.uid() = id OR public.is_admin())
    WITH CHECK (
        public.is_admin()
        OR (
            auth.uid() = id
            AND role = (
                SELECT p.role
                FROM public.profiles p
                WHERE p.id = auth.uid()
            )
        )
    );

-- ---------------------------------------------------------------------------
-- 2. Tamper-evident Security Audit Log (service_role / admin read)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.auth_security_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    actor_user_id UUID NULL,
    target_user_id UUID NULL,
    event_type TEXT NOT NULL,
    status TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.auth_security_audit_logs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "audit_logs_admin_select" ON public.auth_security_audit_logs;
CREATE POLICY "audit_logs_admin_select"
    ON public.auth_security_audit_logs
    FOR SELECT
    TO authenticated
    USING (public.is_admin());

-- Trigger guard: blocks any role modification unless caller is service_role or Admin.
CREATE OR REPLACE FUNCTION public.prevent_unauthorized_role_change()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    caller_role TEXT;
BEGIN
    IF NEW.role IS DISTINCT FROM OLD.role THEN
        IF NEW.role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin') THEN
            RAISE EXCEPTION 'Invalid role value: %', NEW.role
                USING ERRCODE = '22023';
        END IF;

        caller_role := COALESCE(auth.role(), '');
        IF caller_role <> 'service_role' AND NOT public.is_admin() THEN
            INSERT INTO public.auth_security_audit_logs (
                actor_user_id,
                target_user_id,
                event_type,
                status,
                metadata
            ) VALUES (
                auth.uid(),
                OLD.id,
                'ROLE_CHANGE_BLOCKED',
                'DENIED',
                jsonb_build_object(
                    'attempted_role', NEW.role,
                    'existing_role', OLD.role
                )
            );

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
            auth.uid(),
            OLD.id,
            'ROLE_CHANGED',
            'ALLOWED',
            jsonb_build_object(
                'old_role', OLD.role,
                'new_role', NEW.role,
                'caller_role', caller_role
            )
        );
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_prevent_unauthorized_role_change ON public.profiles;
CREATE TRIGGER trg_prevent_unauthorized_role_change
    BEFORE UPDATE ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_unauthorized_role_change();

-- Admin-only RPC for protected role updates (also invoked by admin-update-role Edge Function)
CREATE OR REPLACE FUNCTION public.admin_update_user_role(
    target_user_id UUID,
    new_role TEXT
)
RETURNS public.profiles
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    updated_profile public.profiles;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' AND NOT public.is_admin() THEN
        RAISE EXCEPTION 'Only Administrators can modify user roles.'
            USING ERRCODE = '42501';
    END IF;

    IF new_role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin') THEN
        RAISE EXCEPTION 'Unsupported role: %', new_role
            USING ERRCODE = '22023';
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

REVOKE ALL ON FUNCTION public.admin_update_user_role(UUID, TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.admin_update_user_role(UUID, TEXT) TO authenticated, service_role;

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
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.auth_lockouts ENABLE ROW LEVEL SECURITY;
-- No client RLS policies: accessible only to service_role Edge Functions.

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
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_oauth_csrf_states_expires_at
    ON public.oauth_csrf_states (expires_at);

ALTER TABLE public.oauth_csrf_states ENABLE ROW LEVEL SECURITY;
-- No client RLS policies: accessible only to service_role Edge Functions.

-- ---------------------------------------------------------------------------
-- 5. Email OTP Challenges (expiration & resend rate limiting, service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.email_otp_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK (purpose IN ('login', 'signup', 'email_change', 'recovery')),
    resend_count INTEGER NOT NULL DEFAULT 0,
    failed_attempts INTEGER NOT NULL DEFAULT 0,
    last_sent_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resend_available_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_email_otp_challenges_email_purpose
    ON public.email_otp_challenges (email, purpose, created_at DESC);

ALTER TABLE public.email_otp_challenges ENABLE ROW LEVEL SECURITY;
-- No client RLS policies: accessible only to service_role Edge Functions.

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
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_encrypted_auth_tokens_user_family
    ON public.encrypted_auth_tokens (user_id, token_family_id);

ALTER TABLE public.encrypted_auth_tokens ENABLE ROW LEVEL SECURITY;
-- No client RLS policies: accessible only to service_role Edge Functions.

COMMIT;
