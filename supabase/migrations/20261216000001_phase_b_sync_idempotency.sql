-- Roshani LMS - Phase B: Cloud Sync Idempotency Hardening
-- Additive, idempotent PostgreSQL migration.
-- DO NOT apply to production (kwglzrrtjukqjdwzcprn) without explicit review/approval.
--
-- Scope:
--   1. Add optional client_request_id + per-user partial unique index on public.quiz_attempts
--      so network retries cannot duplicate quiz attempts or exhaust max_attempts.
--   2. Add public.submit_quiz_attempt_idempotent(UUID, JSONB, TEXT) SECURITY DEFINER RPC
--      reusing public.submit_quiz_attempt(UUID, JSONB) with advisory lock serialization.
--   3. Add optional client_request_id + per-user partial unique index on public.assignment_submissions
--      and grant column-level INSERT (client_request_id) to authenticated (keeping id, score,
--      feedback, graded_by, graded_at strictly revoked from client writes).

BEGIN;

-- ---------------------------------------------------------------------------
-- 1. Idempotency key on public.quiz_attempts
-- ---------------------------------------------------------------------------
ALTER TABLE public.quiz_attempts
    ADD COLUMN IF NOT EXISTS client_request_id TEXT NULL;

ALTER TABLE public.quiz_attempts
    DROP CONSTRAINT IF EXISTS quiz_attempts_client_request_id_len_check;
ALTER TABLE public.quiz_attempts
    ADD CONSTRAINT quiz_attempts_client_request_id_len_check
    CHECK (
        client_request_id IS NULL
        OR (pg_catalog.length(pg_catalog.btrim(client_request_id)) BETWEEN 1 AND 128)
    );

CREATE UNIQUE INDEX IF NOT EXISTS idx_quiz_attempts_user_client_req
    ON public.quiz_attempts (user_id, client_request_id)
    WHERE client_request_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- 2. Idempotent server-side quiz submission RPC
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.submit_quiz_attempt_idempotent(
    p_quiz_id UUID,
    p_answers JSONB,
    p_client_request_id TEXT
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
    v_req_id TEXT := NULLIF(pg_catalog.btrim(COALESCE(p_client_request_id, '')), '');
    v_existing public.quiz_attempts;
    v_new RECORD;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    IF v_req_id IS NULL OR pg_catalog.length(v_req_id) > 128 THEN
        RAISE EXCEPTION 'A valid client_request_id (1..128 chars) is required' USING ERRCODE = '22000';
    END IF;

    -- Serialize concurrent duplicate retries for the same (user, client_request_id)
    PERFORM pg_catalog.pg_advisory_xact_lock(
        pg_catalog.hashtextextended(v_uid::TEXT || ':quiz:' || v_req_id, 0)
    );

    SELECT * INTO v_existing
    FROM public.quiz_attempts qa
    WHERE qa.user_id = v_uid
      AND qa.client_request_id = v_req_id
    LIMIT 1;

    IF FOUND THEN
        IF v_existing.quiz_id <> p_quiz_id THEN
            RAISE EXCEPTION 'client_request_id already used for a different quiz' USING ERRCODE = '22000';
        END IF;

        RETURN QUERY SELECT
            v_existing.id,
            v_existing.total_questions,
            v_existing.correct_answers,
            v_existing.incorrect_answers,
            v_existing.unanswered,
            v_existing.score_points,
            v_existing.max_points,
            v_existing.percentage,
            v_existing.passed,
            v_existing.submitted_at;
        RETURN;
    END IF;

    SELECT * INTO v_new
    FROM public.submit_quiz_attempt(p_quiz_id, p_answers)
    LIMIT 1;

    UPDATE public.quiz_attempts
    SET client_request_id = v_req_id
    WHERE id = v_new.attempt_id;

    RETURN QUERY SELECT
        v_new.attempt_id,
        v_new.total_questions,
        v_new.correct_answers,
        v_new.incorrect_answers,
        v_new.unanswered,
        v_new.score_points,
        v_new.max_points,
        v_new.percentage,
        v_new.passed,
        v_new.submitted_at;
END;
$$;

REVOKE ALL ON FUNCTION public.submit_quiz_attempt_idempotent(UUID, JSONB, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_quiz_attempt_idempotent(UUID, JSONB, TEXT) TO authenticated, service_role;

-- ---------------------------------------------------------------------------
-- 3. Idempotency key on public.assignment_submissions (least-privilege column grant)
-- ---------------------------------------------------------------------------
ALTER TABLE public.assignment_submissions
    ADD COLUMN IF NOT EXISTS client_request_id TEXT NULL;

ALTER TABLE public.assignment_submissions
    DROP CONSTRAINT IF EXISTS assignment_submissions_client_request_id_len_check;
ALTER TABLE public.assignment_submissions
    ADD CONSTRAINT assignment_submissions_client_request_id_len_check
    CHECK (
        client_request_id IS NULL
        OR (pg_catalog.length(pg_catalog.btrim(client_request_id)) BETWEEN 1 AND 128)
    );

CREATE UNIQUE INDEX IF NOT EXISTS idx_assignment_submissions_user_client_req
    ON public.assignment_submissions (user_id, client_request_id)
    WHERE client_request_id IS NOT NULL;

-- Preserve revoked id, score, feedback, graded_by, graded_at while allowing client_request_id on INSERT only.
GRANT INSERT (client_request_id) ON TABLE public.assignment_submissions TO authenticated;

COMMIT;
