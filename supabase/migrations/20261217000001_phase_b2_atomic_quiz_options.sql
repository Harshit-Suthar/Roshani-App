-- Roshani LMS - Phase B.2: Atomic Quiz Option Replacement RPC (B1-04)
-- Additive, idempotent PostgreSQL migration.
-- DO NOT apply to production (kwglzrrtjukqjdwzcprn) without explicit review/approval.
--
-- Scope:
--   Add public.replace_quiz_options(UUID, UUID, UUID, JSONB) SECURITY DEFINER RPC
--   so replacing a question's options runs inside a single database transaction with
--   server-side authorization, cross-quiz/cross-course validation, option integrity checks,
--   and answer-key confidentiality preserved (direct SELECT on quiz_options.is_correct
--   remains revoked from authenticated).

BEGIN;

CREATE OR REPLACE FUNCTION public.replace_quiz_options(
    p_question_id UUID,
    p_quiz_id UUID,
    p_course_id UUID,
    p_options JSONB
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := (SELECT auth.uid());
    v_question public.quiz_questions;
    v_quiz public.quizzes;
    v_opt JSONB;
    v_opt_id UUID;
    v_opt_question_id_txt TEXT;
    v_opt_course_id_txt TEXT;
    v_opt_text TEXT;
    v_opt_is_correct BOOLEAN;
    v_opt_sort_order INTEGER;
    v_total_count INTEGER := 0;
    v_correct_count INTEGER := 0;
    v_seen_ids UUID[] := ARRAY[]::UUID[];
    v_inserted_count INTEGER := 0;
    v_existing_owner_question UUID;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    IF p_question_id IS NULL OR p_quiz_id IS NULL OR p_course_id IS NULL THEN
        RAISE EXCEPTION 'question_id, quiz_id, and course_id are required' USING ERRCODE = '22000';
    END IF;

    SELECT * INTO v_question
    FROM public.quiz_questions qq
    WHERE qq.id = p_question_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Quiz question not found' USING ERRCODE = 'P0002';
    END IF;

    SELECT * INTO v_quiz
    FROM public.quizzes q
    WHERE q.id = p_quiz_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Quiz not found' USING ERRCODE = 'P0002';
    END IF;

    -- Prevent cross-quiz or cross-course mismatch / hijacking
    IF v_question.quiz_id <> p_quiz_id
       OR v_question.course_id <> p_course_id
       OR v_quiz.course_id <> p_course_id THEN
        RAISE EXCEPTION 'Question, quiz, and course identifiers do not match' USING ERRCODE = '22000';
    END IF;

    -- Enforces active account, blocks students/anon/suspended staff, unrelated faculty, and REVIEWERs
    IF NOT public.can_manage_course(p_course_id) THEN
        RAISE EXCEPTION 'Not authorized to manage quiz options for this course' USING ERRCODE = '42501';
    END IF;

    IF p_options IS NULL OR jsonb_typeof(p_options) <> 'array' THEN
        RAISE EXCEPTION 'p_options must be a JSON array' USING ERRCODE = '22000';
    END IF;

    v_total_count := jsonb_array_length(p_options);
    IF v_total_count < 2 THEN
        RAISE EXCEPTION 'At least 2 options are required for a quiz question' USING ERRCODE = '22000';
    END IF;

    IF v_question.question_type = 'true_false' AND v_total_count <> 2 THEN
        RAISE EXCEPTION 'True/false questions must have exactly 2 options' USING ERRCODE = '22000';
    END IF;

    -- Pre-validate every option BEFORE touching existing rows
    FOR v_opt IN SELECT value FROM jsonb_array_elements(p_options)
    LOOP
        IF jsonb_typeof(v_opt) <> 'object' THEN
            RAISE EXCEPTION 'Each quiz option must be a JSON object' USING ERRCODE = '22000';
        END IF;

        -- Validate optional explicit question_id / course_id fields match target scope
        v_opt_question_id_txt := NULLIF(pg_catalog.btrim(COALESCE(v_opt ->> 'question_id', '')), '');
        IF v_opt_question_id_txt IS NOT NULL THEN
            BEGIN
                IF v_opt_question_id_txt::UUID <> p_question_id THEN
                    RAISE EXCEPTION 'Option question_id does not match target question' USING ERRCODE = '22000';
                END IF;
            EXCEPTION WHEN invalid_text_representation THEN
                RAISE EXCEPTION 'Option question_id must be a valid UUID' USING ERRCODE = '22P02';
            END;
        END IF;

        v_opt_course_id_txt := NULLIF(pg_catalog.btrim(COALESCE(v_opt ->> 'course_id', '')), '');
        IF v_opt_course_id_txt IS NOT NULL THEN
            BEGIN
                IF v_opt_course_id_txt::UUID <> p_course_id THEN
                    RAISE EXCEPTION 'Option course_id does not match target course' USING ERRCODE = '22000';
                END IF;
            EXCEPTION WHEN invalid_text_representation THEN
                RAISE EXCEPTION 'Option course_id must be a valid UUID' USING ERRCODE = '22P02';
            END;
        END IF;

        -- Validate option id (required UUID or generated if absent) and prevent duplicates/hijacking
        IF NULLIF(pg_catalog.btrim(COALESCE(v_opt ->> 'id', '')), '') IS NOT NULL THEN
            BEGIN
                v_opt_id := (v_opt ->> 'id')::UUID;
            EXCEPTION WHEN invalid_text_representation THEN
                RAISE EXCEPTION 'Option id must be a valid UUID' USING ERRCODE = '22P02';
            END;

            IF v_opt_id = ANY(v_seen_ids) THEN
                RAISE EXCEPTION 'Duplicate option id in payload: %', v_opt_id USING ERRCODE = '22000';
            END IF;
            v_seen_ids := pg_catalog.array_append(v_seen_ids, v_opt_id);

            SELECT qo.question_id INTO v_existing_owner_question
            FROM public.quiz_options qo
            WHERE qo.id = v_opt_id;

            IF FOUND AND v_existing_owner_question <> p_question_id THEN
                RAISE EXCEPTION 'Option id already belongs to a different question' USING ERRCODE = '22000';
            END IF;
        END IF;

        -- Validate option_text
        v_opt_text := pg_catalog.btrim(COALESCE(v_opt ->> 'option_text', ''));
        IF v_opt_text = '' THEN
            RAISE EXCEPTION 'Option text cannot be empty' USING ERRCODE = '22000';
        END IF;

        -- Validate is_correct is an explicit boolean
        IF NOT (v_opt ? 'is_correct') OR jsonb_typeof(v_opt -> 'is_correct') <> 'boolean' THEN
            RAISE EXCEPTION 'Option is_correct must be a boolean' USING ERRCODE = '22000';
        END IF;
        v_opt_is_correct := (v_opt ->> 'is_correct')::BOOLEAN;
        IF v_opt_is_correct THEN
            v_correct_count := v_correct_count + 1;
        END IF;

        -- Validate sort_order if provided
        IF (v_opt ? 'sort_order') AND jsonb_typeof(v_opt -> 'sort_order') <> 'null' THEN
            IF jsonb_typeof(v_opt -> 'sort_order') <> 'number' THEN
                RAISE EXCEPTION 'Option sort_order must be a non-negative integer' USING ERRCODE = '22000';
            END IF;
            BEGIN
                v_opt_sort_order := (v_opt ->> 'sort_order')::INTEGER;
            EXCEPTION WHEN others THEN
                RAISE EXCEPTION 'Option sort_order must be a valid integer' USING ERRCODE = '22000';
            END;
            IF v_opt_sort_order < 0 THEN
                RAISE EXCEPTION 'Option sort_order must be >= 0' USING ERRCODE = '22000';
            END IF;
        END IF;
    END LOOP;

    IF v_correct_count <> 1 THEN
        RAISE EXCEPTION 'Exactly 1 option must be marked as correct (got %)', v_correct_count USING ERRCODE = '22000';
    END IF;

    -- Lock the target question row to serialize concurrent option replacements
    PERFORM 1
    FROM public.quiz_questions qq
    WHERE qq.id = p_question_id
    FOR UPDATE;

    -- Atomic DELETE + INSERT inside this single function transaction
    DELETE FROM public.quiz_options
    WHERE question_id = p_question_id;

    INSERT INTO public.quiz_options (
        id,
        question_id,
        course_id,
        option_text,
        is_correct,
        sort_order
    )
    SELECT
        COALESCE(NULLIF(pg_catalog.btrim(COALESCE(elem.value ->> 'id', '')), '')::UUID, pg_catalog.gen_random_uuid()),
        p_question_id,
        p_course_id,
        pg_catalog.btrim(elem.value ->> 'option_text'),
        (elem.value ->> 'is_correct')::BOOLEAN,
        COALESCE((elem.value ->> 'sort_order')::INTEGER, (elem.ordinality - 1)::INTEGER)
    FROM jsonb_array_elements(p_options) WITH ORDINALITY AS elem(value, ordinality);

    GET DIAGNOSTICS v_inserted_count = ROW_COUNT;

    RETURN jsonb_build_object(
        'question_id', p_question_id,
        'quiz_id', p_quiz_id,
        'course_id', p_course_id,
        'replaced_count', v_inserted_count
    );
END;
$$;

REVOKE ALL ON FUNCTION public.replace_quiz_options(UUID, UUID, UUID, JSONB) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.replace_quiz_options(UUID, UUID, UUID, JSONB) TO authenticated, service_role;

COMMIT;
