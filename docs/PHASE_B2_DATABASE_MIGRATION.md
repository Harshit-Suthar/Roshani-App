# Phase B.2 — Database Migration & Verification Plan

## Safety Guarantee
- Production Supabase project **`kwglzrrtjukqjdwzcprn`** (`Roshani App`) was **NOT** touched (zero DDL, DML, Edge Function deploy, secret/Auth/RLS change, or live writes).
- No historical SQL migration (`20261211000001` through `20261216000001`) or Room migration (`8→15`) was modified.
- **Room schema version:** remains **v15** (no new tables, columns, or Room migration required; all B1-09 helpers are `@Query` methods on existing tables).

## New Additive Migration

- File: `supabase/migrations/20261217000001_phase_b2_atomic_quiz_options.sql`
- Idempotency: `CREATE OR REPLACE FUNCTION`, `REVOKE ALL`, `GRANT EXECUTE` inside `BEGIN; ... COMMIT;`. Safe to re-run consecutively.
- Object added: `public.replace_quiz_options(p_question_id UUID, p_quiz_id UUID, p_course_id UUID, p_options JSONB) RETURNS JSONB`

### Security & Integrity Controls
1. `SECURITY DEFINER` with `SET search_path = ''` and fully qualified schema/catalog references.
2. Rejects unauthenticated calls (`auth.uid() IS NULL` → `42501`).
3. Verifies question and quiz exist (`P0002`), and strictly enforces `qq.quiz_id = p_quiz_id`, `qq.course_id = p_course_id`, and `q.course_id = p_course_id` (`22000`) to prevent cross-quiz/cross-course tampering.
4. Calls `public.can_manage_course(p_course_id)` (`42501`), which requires an active Admin OR active Faculty/Instructor who is NOT an active `REVIEWER` on that course and has write access (course owner, active `PRIMARY`/`CO_INSTRUCTOR`, or batch faculty).
5. Validates `p_options` **before** deleting any existing row:
   - Must be a JSON array of objects with `>= 2` options (`true_false` requires exactly `2`).
   - Rejects mismatched optional `question_id`/`course_id` fields inside option objects.
   - Rejects invalid UUIDs, duplicate option IDs within the payload, and option IDs belonging to a different question.
   - Rejects empty `option_text`, non-boolean `is_correct`, negative/invalid `sort_order`.
   - Requires exactly `1` option with `is_correct = true`.
6. Acquires `FOR UPDATE` row lock on `public.quiz_questions` row to serialize concurrent replacements.
7. Performs `DELETE` + `INSERT` atomically inside the single PL/pgSQL transaction and returns `{ question_id, quiz_id, course_id, replaced_count }`.
8. `REVOKE ALL FROM PUBLIC, anon;` and `GRANT EXECUTE TO authenticated, service_role;`.
9. Direct `SELECT` on `public.quiz_options.is_correct` and `public.quiz_questions.explanation` remains revoked from students (answer-key confidentiality unchanged).
10. Existing table grants remain intact so historical Phase 3 / A2 RLS tests continue passing unchanged.

## Verification Script

- File: `supabase/tests/phase_b2_atomic_quiz_options_verification.sql`
- Runs inside `BEGIN; ... ROLLBACK;` on ephemeral PostgreSQL only.
- Verifies:
  - `anon` cannot execute `replace_quiz_options`.
  - Student denied (`42501`) and direct `SELECT is_correct` stays revoked.
  - Unrelated faculty, active `REVIEWER` faculty, and suspended faculty all denied (`42501`).
  - Cross-quiz mismatch rejected (`22000`).
  - Invalid payloads (`< 2` options, `0` correct, `2` correct, option ID hijacking from another question) rejected and rollback preserves original 2 options untouched.
  - Authorized owner faculty replaces options atomically (`replaced_count = 3`).
  - Repeated identical call is idempotent (3 rows, exact IDs preserved, zero duplicates).

## CI Workflow Update

- File: `.github/workflows/database-rls-verification.yml`
- **Path A (Fresh Baseline):** Replays Phase 1 fresh → Phase 2 → Phase 3 → Phase 4 → Phase B → **Phase B.2**, then executes Phase 3, Phase 4, Phase A2, Phase B, and **Phase B.2** verification scripts.
- **Path B (Legacy Upgrade):** Replays Phase 1 legacy → Phase 2 → legacy seed → Phase 3 → Phase 4 → Phase B → **Phase B.2**, **re-runs** Phase 3, Phase 4, Phase B, and **Phase B.2** for idempotency, then executes legacy preservation, Phase 3, Phase 4, Phase A2, Phase B, and **Phase B.2** verification scripts.

## Local PostgreSQL Availability & CI Verification
- `docker`: **not installed** locally.
- `psql`: **not installed** locally.
- **GitHub Actions CI (ephemeral PostgreSQL):** **PASS** — Run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) on commit `3b4256a2ed67538a1efc99dc869c131cbdb1cb5d`:
  - **Path A (Fresh Baseline):** job [`152364587997`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883/job/152364587997) — **success** (`20261217000001_phase_b2_atomic_quiz_options.sql` + `phase_b2_atomic_quiz_options_verification.sql` + all prior Phase 3/4/A2/B checks).
  - **Path B (Legacy Upgrade + Idempotency Re-run):** job [`152364588490`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883/job/152364588490) — **success** (legacy preservation + consecutive re-run idempotency + all Phase 3/4/A2/B/B.2 checks).
