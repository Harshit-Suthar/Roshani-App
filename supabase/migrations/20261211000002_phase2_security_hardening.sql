-- Roshani LMS - Phase 2 Security Hardening Migration
-- Adds atomic PostgreSQL RPCs for OAuth CSRF consumption, refresh-token rotation & reuse
-- detection, brute-force lockout updates, OTP challenge rate/attempt enforcement, and
-- IP/device abuse rate limiting. Safe and idempotent for staging/production review.

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. Token Rotation & Reuse-Detection Columns
-- ---------------------------------------------------------------------------
ALTER TABLE public.encrypted_auth_tokens
    ADD COLUMN IF NOT EXISTS current_token_hash TEXT NULL,
    ADD COLUMN IF NOT EXISTS rotated_token_hashes TEXT[] NOT NULL DEFAULT '{}'::text[];

-- ---------------------------------------------------------------------------
-- 2. IP / Device Sliding-Window Rate Limiting Table (service_role only)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.auth_rate_limits (
    rate_key TEXT PRIMARY KEY,
    window_started_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now(),
    request_count INTEGER NOT NULL DEFAULT 0,
    blocked_until TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT pg_catalog.now()
);

ALTER TABLE public.auth_rate_limits ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.auth_rate_limits FROM PUBLIC, anon, authenticated;
GRANT ALL ON TABLE public.auth_rate_limits TO service_role;

-- ---------------------------------------------------------------------------
-- 3. Atomic IP/Device Rate Limiter RPC (service_role only)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.check_ip_rate_limit(
    p_rate_key TEXT,
    p_max_requests INTEGER,
    p_window_seconds INTEGER,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    allowed BOOLEAN,
    request_count INTEGER,
    retry_after_seconds INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_row public.auth_rate_limits;
    v_window_interval INTERVAL := pg_catalog.make_interval(secs => GREATEST(1, p_window_seconds));
    v_new_count INTEGER;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtext('rate:' || p_rate_key));

    SELECT * INTO v_row
    FROM public.auth_rate_limits
    WHERE rate_key = p_rate_key
    FOR UPDATE;

    IF NOT FOUND OR v_row.window_started_at + v_window_interval <= p_now THEN
        INSERT INTO public.auth_rate_limits (
            rate_key, window_started_at, request_count, blocked_until, updated_at
        ) VALUES (
            p_rate_key, p_now, 1, NULL, p_now
        )
        ON CONFLICT (rate_key) DO UPDATE SET
            window_started_at = p_now,
            request_count = 1,
            blocked_until = NULL,
            updated_at = p_now;

        RETURN QUERY SELECT true, 1, 0;
        RETURN;
    END IF;

    IF v_row.request_count >= p_max_requests THEN
        RETURN QUERY SELECT
            false,
            v_row.request_count,
            GREATEST(
                1,
                CEIL(EXTRACT(EPOCH FROM ((v_row.window_started_at + v_window_interval) - p_now)))::INTEGER
            );
        RETURN;
    END IF;

    v_new_count := v_row.request_count + 1;
    UPDATE public.auth_rate_limits
    SET request_count = v_new_count,
        updated_at = p_now
    WHERE rate_key = p_rate_key;

    RETURN QUERY SELECT true, v_new_count, 0;
END;
$$;

REVOKE ALL ON FUNCTION public.check_ip_rate_limit(TEXT, INTEGER, INTEGER, TIMESTAMPTZ) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.check_ip_rate_limit(TEXT, INTEGER, INTEGER, TIMESTAMPTZ) TO service_role;

-- ---------------------------------------------------------------------------
-- 4. Atomic OAuth CSRF State Consumption RPC (service_role only)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.consume_oauth_csrf_state(
    p_state_id TEXT,
    p_client_nonce TEXT,
    p_provider TEXT,
    p_redirect_uri TEXT,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_consumed_id TEXT;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.oauth_csrf_states
    SET consumed_at = p_now
    WHERE state_id = p_state_id
      AND client_nonce = p_client_nonce
      AND provider = p_provider
      AND redirect_uri = p_redirect_uri
      AND consumed_at IS NULL
      AND expires_at > p_now
    RETURNING state_id INTO v_consumed_id;

    RETURN v_consumed_id IS NOT NULL;
END;
$$;

REVOKE ALL ON FUNCTION public.consume_oauth_csrf_state(TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_oauth_csrf_state(TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ) TO service_role;

-- ---------------------------------------------------------------------------
-- 5. Atomic Refresh-Token Rotation & Reuse Detection RPCs (service_role only)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rotate_encrypted_auth_token(
    p_record_id UUID,
    p_user_id UUID,
    p_expected_rotation_count INTEGER,
    p_previous_token_hash TEXT,
    p_new_token_hash TEXT,
    p_new_key_version TEXT,
    p_new_iv_b64 TEXT,
    p_new_ciphertext_b64 TEXT,
    p_new_aad TEXT,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    outcome TEXT,
    token_family_id UUID,
    rotation_count INTEGER,
    rotated_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_row public.encrypted_auth_tokens;
    v_next_count INTEGER;
    v_reuse_detected BOOLEAN := false;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_row
    FROM public.encrypted_auth_tokens
    WHERE id = p_record_id
      AND user_id = p_user_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN QUERY SELECT 'NOT_FOUND'::TEXT, NULL::UUID, NULL::INTEGER, NULL::TIMESTAMPTZ;
        RETURN;
    END IF;

    IF v_row.revoked_at IS NOT NULL THEN
        UPDATE public.encrypted_auth_tokens
        SET revoked_at = p_now
        WHERE token_family_id = v_row.token_family_id
          AND revoked_at IS NULL;

        INSERT INTO public.auth_security_audit_logs (
            actor_user_id, event_type, status, metadata
        ) VALUES (
            p_user_id, 'TOKEN_REUSE_DETECTED', 'DENIED',
            pg_catalog.jsonb_build_object('token_family_id', v_row.token_family_id, 'reason', 'already_revoked')
        );

        RETURN QUERY SELECT 'REVOKED'::TEXT, v_row.token_family_id, v_row.rotation_count, v_row.rotated_at;
        RETURN;
    END IF;

    IF v_row.expires_at <= p_now THEN
        UPDATE public.encrypted_auth_tokens
        SET revoked_at = p_now
        WHERE id = v_row.id;

        RETURN QUERY SELECT 'EXPIRED'::TEXT, v_row.token_family_id, v_row.rotation_count, v_row.rotated_at;
        RETURN;
    END IF;

    -- Detect concurrent rotation race, stale rotation count, or replay of previously rotated token.
    IF (p_expected_rotation_count IS NOT NULL AND v_row.rotation_count <> p_expected_rotation_count)
       OR (v_row.current_token_hash IS NOT NULL AND p_previous_token_hash IS DISTINCT FROM v_row.current_token_hash)
       OR (p_previous_token_hash IS NOT NULL AND p_previous_token_hash = ANY(v_row.rotated_token_hashes))
       OR (p_new_token_hash IS NOT NULL AND p_new_token_hash = ANY(v_row.rotated_token_hashes))
    THEN
        v_reuse_detected := true;
    END IF;

    IF v_reuse_detected THEN
        UPDATE public.encrypted_auth_tokens
        SET revoked_at = p_now
        WHERE token_family_id = v_row.token_family_id
          AND revoked_at IS NULL;

        INSERT INTO public.auth_security_audit_logs (
            actor_user_id, event_type, status, metadata
        ) VALUES (
            p_user_id,
            'TOKEN_REUSE_DETECTED',
            'DENIED',
            pg_catalog.jsonb_build_object(
                'token_family_id', v_row.token_family_id,
                'stored_rotation_count', v_row.rotation_count,
                'expected_rotation_count', p_expected_rotation_count
            )
        );

        RETURN QUERY SELECT 'REUSE_DETECTED'::TEXT, v_row.token_family_id, v_row.rotation_count, v_row.rotated_at;
        RETURN;
    END IF;

    v_next_count := COALESCE(v_row.rotation_count, 0) + 1;

    UPDATE public.encrypted_auth_tokens
    SET key_version = p_new_key_version,
        iv_b64 = p_new_iv_b64,
        ciphertext_b64 = p_new_ciphertext_b64,
        aad = p_new_aad,
        current_token_hash = p_new_token_hash,
        rotated_token_hashes = CASE
            WHEN v_row.current_token_hash IS NOT NULL
                THEN pg_catalog.array_append(COALESCE(v_row.rotated_token_hashes, '{}'::text[]), v_row.current_token_hash)
            ELSE COALESCE(v_row.rotated_token_hashes, '{}'::text[])
        END,
        rotation_count = v_next_count,
        rotated_at = p_now
    WHERE id = v_row.id
      AND user_id = p_user_id;

    INSERT INTO public.auth_security_audit_logs (
        actor_user_id, event_type, status, metadata
    ) VALUES (
        p_user_id,
        'TOKEN_ROTATED',
        'SUCCESS',
        pg_catalog.jsonb_build_object('token_record_id', v_row.id, 'rotation_count', v_next_count)
    );

    RETURN QUERY SELECT 'ROTATED'::TEXT, v_row.token_family_id, v_next_count, p_now;
END;
$$;

REVOKE ALL ON FUNCTION public.rotate_encrypted_auth_token(
    UUID, UUID, INTEGER, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ
) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rotate_encrypted_auth_token(
    UUID, UUID, INTEGER, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ
) TO service_role;

CREATE OR REPLACE FUNCTION public.rekey_encrypted_auth_token(
    p_record_id UUID,
    p_user_id UUID,
    p_expected_key_version TEXT,
    p_expected_rotation_count INTEGER,
    p_new_key_version TEXT,
    p_new_iv_b64 TEXT,
    p_new_ciphertext_b64 TEXT,
    p_new_aad TEXT,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_updated_id UUID;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.encrypted_auth_tokens
    SET key_version = p_new_key_version,
        iv_b64 = p_new_iv_b64,
        ciphertext_b64 = p_new_ciphertext_b64,
        aad = p_new_aad,
        rotated_at = p_now
    WHERE id = p_record_id
      AND user_id = p_user_id
      AND revoked_at IS NULL
      AND key_version = p_expected_key_version
      AND rotation_count = p_expected_rotation_count
    RETURNING id INTO v_updated_id;

    RETURN v_updated_id IS NOT NULL;
END;
$$;

REVOKE ALL ON FUNCTION public.rekey_encrypted_auth_token(
    UUID, UUID, TEXT, INTEGER, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ
) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rekey_encrypted_auth_token(
    UUID, UUID, TEXT, INTEGER, TEXT, TEXT, TEXT, TEXT, TIMESTAMPTZ
) TO service_role;

-- ---------------------------------------------------------------------------
-- 6. Atomic Brute-Force Lockout RPCs (service_role only)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.check_auth_lockout_status(
    p_subject_key TEXT,
    p_max_attempts INTEGER,
    p_window_seconds INTEGER,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    is_locked BOOLEAN,
    failed_attempts INTEGER,
    remaining_attempts INTEGER,
    remaining_lockout_seconds INTEGER,
    locked_until TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_row public.auth_lockouts;
    v_window_interval INTERVAL := pg_catalog.make_interval(secs => GREATEST(1, p_window_seconds));
    v_effective_failures INTEGER;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_row
    FROM public.auth_lockouts
    WHERE subject_key = p_subject_key;

    IF NOT FOUND THEN
        RETURN QUERY SELECT false, 0, GREATEST(1, p_max_attempts), 0, NULL::TIMESTAMPTZ;
        RETURN;
    END IF;

    IF v_row.locked_until IS NOT NULL AND v_row.locked_until > p_now THEN
        RETURN QUERY SELECT
            true,
            v_row.failed_attempts,
            0,
            GREATEST(1, CEIL(EXTRACT(EPOCH FROM (v_row.locked_until - p_now)))::INTEGER),
            v_row.locked_until;
        RETURN;
    END IF;

    IF (v_row.locked_until IS NOT NULL AND v_row.locked_until <= p_now)
       OR (v_row.last_failed_at IS NOT NULL AND v_row.last_failed_at + v_window_interval <= p_now)
    THEN
        v_effective_failures := 0;
    ELSE
        v_effective_failures := COALESCE(v_row.failed_attempts, 0);
    END IF;

    RETURN QUERY SELECT
        false,
        v_effective_failures,
        GREATEST(0, p_max_attempts - v_effective_failures),
        0,
        NULL::TIMESTAMPTZ;
END;
$$;

REVOKE ALL ON FUNCTION public.check_auth_lockout_status(TEXT, INTEGER, INTEGER, TIMESTAMPTZ) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.check_auth_lockout_status(TEXT, INTEGER, INTEGER, TIMESTAMPTZ) TO service_role;

CREATE OR REPLACE FUNCTION public.check_and_record_auth_failure(
    p_subject_key TEXT,
    p_action_type TEXT,
    p_max_attempts INTEGER,
    p_lockout_seconds INTEGER,
    p_window_seconds INTEGER,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    is_locked BOOLEAN,
    failed_attempts INTEGER,
    remaining_attempts INTEGER,
    remaining_lockout_seconds INTEGER,
    locked_until TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_row public.auth_lockouts;
    v_window_interval INTERVAL := pg_catalog.make_interval(secs => GREATEST(1, p_window_seconds));
    v_lockout_interval INTERVAL := pg_catalog.make_interval(secs => GREATEST(1, p_lockout_seconds));
    v_base_failures INTEGER;
    v_next_failures INTEGER;
    v_should_lock BOOLEAN;
    v_locked_until TIMESTAMPTZ;
    v_first_failed TIMESTAMPTZ;
    v_lockout_count INTEGER;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtext('lockout:' || p_subject_key));

    SELECT * INTO v_row
    FROM public.auth_lockouts
    WHERE subject_key = p_subject_key
    FOR UPDATE;

    IF FOUND AND v_row.locked_until IS NOT NULL AND v_row.locked_until > p_now THEN
        RETURN QUERY SELECT
            true,
            v_row.failed_attempts,
            0,
            GREATEST(1, CEIL(EXTRACT(EPOCH FROM (v_row.locked_until - p_now)))::INTEGER),
            v_row.locked_until;
        RETURN;
    END IF;

    IF NOT FOUND
       OR (v_row.locked_until IS NOT NULL AND v_row.locked_until <= p_now)
       OR (v_row.last_failed_at IS NOT NULL AND v_row.last_failed_at + v_window_interval <= p_now)
    THEN
        v_base_failures := 0;
        v_first_failed := p_now;
        v_lockout_count := COALESCE(v_row.lockout_count, 0);
    ELSE
        v_base_failures := COALESCE(v_row.failed_attempts, 0);
        v_first_failed := COALESCE(v_row.first_failed_at, p_now);
        v_lockout_count := COALESCE(v_row.lockout_count, 0);
    END IF;

    v_next_failures := v_base_failures + 1;
    v_should_lock := v_next_failures >= GREATEST(1, p_max_attempts);
    v_locked_until := CASE WHEN v_should_lock THEN p_now + v_lockout_interval ELSE NULL END;
    IF v_should_lock THEN
        v_lockout_count := v_lockout_count + 1;
    END IF;

    INSERT INTO public.auth_lockouts (
        subject_key, action_type, failed_attempts, first_failed_at,
        last_failed_at, locked_until, lockout_count, updated_at
    ) VALUES (
        p_subject_key, p_action_type, v_next_failures, v_first_failed,
        p_now, v_locked_until, v_lockout_count, p_now
    )
    ON CONFLICT (subject_key) DO UPDATE SET
        action_type = EXCLUDED.action_type,
        failed_attempts = EXCLUDED.failed_attempts,
        first_failed_at = EXCLUDED.first_failed_at,
        last_failed_at = EXCLUDED.last_failed_at,
        locked_until = EXCLUDED.locked_until,
        lockout_count = EXCLUDED.lockout_count,
        updated_at = EXCLUDED.updated_at;

    RETURN QUERY SELECT
        v_should_lock,
        v_next_failures,
        GREATEST(0, p_max_attempts - v_next_failures),
        CASE WHEN v_should_lock THEN GREATEST(1, p_lockout_seconds) ELSE 0 END,
        v_locked_until;
END;
$$;

REVOKE ALL ON FUNCTION public.check_and_record_auth_failure(
    TEXT, TEXT, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.check_and_record_auth_failure(
    TEXT, TEXT, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) TO service_role;

-- ---------------------------------------------------------------------------
-- 7. Atomic Email OTP Challenge Issue & Verification RPCs (service_role only)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.issue_email_otp_challenge(
    p_email TEXT,
    p_purpose TEXT,
    p_expiration_seconds INTEGER,
    p_cooldown_seconds INTEGER,
    p_max_resends INTEGER,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    outcome TEXT,
    challenge_id UUID,
    expires_at TIMESTAMPTZ,
    resend_available_at TIMESTAMPTZ,
    resend_count INTEGER,
    retry_after_seconds INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_latest public.email_otp_challenges;
    v_next_resend INTEGER;
    v_expires_at TIMESTAMPTZ := p_now + pg_catalog.make_interval(secs => GREATEST(60, p_expiration_seconds));
    v_resend_at TIMESTAMPTZ := p_now + pg_catalog.make_interval(secs => GREATEST(15, p_cooldown_seconds));
    v_created public.email_otp_challenges;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtext('otp_send:' || p_email || ':' || p_purpose));

    SELECT * INTO v_latest
    FROM public.email_otp_challenges
    WHERE email = p_email
      AND purpose = p_purpose
      AND verified_at IS NULL
    ORDER BY created_at DESC
    LIMIT 1
    FOR UPDATE;

    IF FOUND THEN
        IF v_latest.resend_available_at > p_now THEN
            RETURN QUERY SELECT
                'COOLDOWN'::TEXT,
                v_latest.id,
                v_latest.expires_at,
                v_latest.resend_available_at,
                v_latest.resend_count,
                GREATEST(1, CEIL(EXTRACT(EPOCH FROM (v_latest.resend_available_at - p_now)))::INTEGER);
            RETURN;
        END IF;

        IF v_latest.expires_at > p_now AND v_latest.resend_count >= p_max_resends THEN
            RETURN QUERY SELECT
                'MAX_RESENDS'::TEXT,
                v_latest.id,
                v_latest.expires_at,
                v_latest.resend_available_at,
                v_latest.resend_count,
                GREATEST(1, CEIL(EXTRACT(EPOCH FROM (v_latest.expires_at - p_now)))::INTEGER);
            RETURN;
        END IF;

        v_next_resend := CASE
            WHEN v_latest.expires_at > p_now THEN v_latest.resend_count + 1
            ELSE 0
        END;
    ELSE
        v_next_resend := 0;
    END IF;

    INSERT INTO public.email_otp_challenges (
        email, purpose, resend_count, last_sent_at, resend_available_at, expires_at
    ) VALUES (
        p_email, p_purpose, v_next_resend, p_now, v_resend_at, v_expires_at
    )
    RETURNING * INTO v_created;

    RETURN QUERY SELECT
        'ISSUED'::TEXT,
        v_created.id,
        v_created.expires_at,
        v_created.resend_available_at,
        v_created.resend_count,
        0;
END;
$$;

REVOKE ALL ON FUNCTION public.issue_email_otp_challenge(
    TEXT, TEXT, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.issue_email_otp_challenge(
    TEXT, TEXT, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) TO service_role;

CREATE OR REPLACE FUNCTION public.record_otp_verification_result(
    p_email TEXT,
    p_challenge_id UUID,
    p_success BOOLEAN,
    p_max_attempts INTEGER,
    p_lockout_seconds INTEGER,
    p_window_seconds INTEGER,
    p_now TIMESTAMPTZ DEFAULT pg_catalog.now()
)
RETURNS TABLE (
    outcome TEXT,
    is_locked BOOLEAN,
    remaining_attempts INTEGER,
    remaining_lockout_seconds INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_subject_key TEXT := 'otp_verify:' || p_email;
    v_challenge public.email_otp_challenges;
    v_lockout RECORD;
BEGIN
    IF COALESCE(auth.role(), '') <> 'service_role' THEN
        RAISE EXCEPTION 'service_role required' USING ERRCODE = '42501';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtext('otp_verify:' || p_email));

    IF p_challenge_id IS NOT NULL THEN
        SELECT * INTO v_challenge
        FROM public.email_otp_challenges
        WHERE id = p_challenge_id
          AND email = p_email
        FOR UPDATE;
    END IF;

    IF p_success THEN
        DELETE FROM public.auth_lockouts WHERE subject_key = v_subject_key;

        IF p_challenge_id IS NOT NULL THEN
            UPDATE public.email_otp_challenges
            SET verified_at = p_now
            WHERE id = p_challenge_id
              AND email = p_email
              AND verified_at IS NULL;

            IF NOT FOUND THEN
                RETURN QUERY SELECT 'ALREADY_USED'::TEXT, false, 0, 0;
                RETURN;
            END IF;
        END IF;

        RETURN QUERY SELECT 'VERIFIED'::TEXT, false, p_max_attempts, 0;
        RETURN;
    END IF;

    IF p_challenge_id IS NOT NULL AND v_challenge.id IS NOT NULL THEN
        UPDATE public.email_otp_challenges
        SET failed_attempts = failed_attempts + 1
        WHERE id = v_challenge.id;
    END IF;

    SELECT * INTO v_lockout
    FROM public.check_and_record_auth_failure(
        v_subject_key,
        'otp_verify',
        p_max_attempts,
        p_lockout_seconds,
        p_window_seconds,
        p_now
    );

    RETURN QUERY SELECT
        CASE WHEN v_lockout.is_locked THEN 'LOCKED'::TEXT ELSE 'FAILED'::TEXT END,
        v_lockout.is_locked,
        v_lockout.remaining_attempts,
        v_lockout.remaining_lockout_seconds;
END;
$$;

REVOKE ALL ON FUNCTION public.record_otp_verification_result(
    TEXT, UUID, BOOLEAN, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.record_otp_verification_result(
    TEXT, UUID, BOOLEAN, INTEGER, INTEGER, INTEGER, TIMESTAMPTZ
) TO service_role;

COMMIT;
