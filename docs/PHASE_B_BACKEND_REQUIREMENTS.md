# Phase B — Backend Requirements & Migration Status

## Production Safety Notice

- **Production Supabase project (`kwglzrrtjukqjdwzcprn`) was NOT modified.**
- No migrations or Edge Functions were deployed to production during Phase B.
- All backend verification ran on ephemeral CI PostgreSQL instances (GitHub Actions run `49475001411`).

## New Phase B Migration

- File: `supabase/migrations/20261216000001_phase_b_sync_idempotency.sql`
- Verification script: `supabase/tests/phase_b_idempotency_verification.sql`
- CI workflow: `.github/workflows/database-rls-verification.yml` (executes in both **Path A** fresh baseline replay and **Path B** legacy production upgrade + consecutive idempotency rerun).

### What `20261216000001_phase_b_sync_idempotency.sql` Adds
1. **`public.quiz_attempts.client_request_id`** (`TEXT NULL`, length check `1..128` trimmed) + partial unique index `idx_quiz_attempts_user_client_req` on `(user_id, client_request_id) WHERE client_request_id IS NOT NULL`.
2. **`public.submit_quiz_attempt_idempotent(UUID, JSONB, TEXT)`** (`SECURITY DEFINER`, `SET search_path = ''`):
   - Requires `auth.uid()` (throws `42501` if unauthenticated).
   - Validates `p_client_request_id` (1..128 chars).
   - Serializes concurrent retries via `pg_catalog.pg_advisory_xact_lock`.
   - Returns the existing attempt on replay (rejecting reuse across a different `quiz_id` with `22000`).
   - Otherwise delegates scoring to `public.submit_quiz_attempt(p_quiz_id, p_answers)` and stores `client_request_id`.
   - `REVOKE ALL` from `PUBLIC, anon`; `GRANT EXECUTE` to `authenticated, service_role`.
3. **`public.assignment_submissions.client_request_id`** (`TEXT NULL`, length check `1..128` trimmed) + partial unique index `idx_assignment_submissions_user_client_req` on `(user_id, client_request_id) WHERE client_request_id IS NOT NULL`.
4. **Least-privilege grant:** `GRANT INSERT (client_request_id) ON TABLE public.assignment_submissions TO authenticated;` while keeping `id`, `score`, `feedback`, `graded_by`, and `graded_at` strictly revoked from client writes (and `UPDATE (client_request_id)` revoked).

## Migration Prerequisite Chain (Target Environment Rollout Order)

Before enabling live Phase B sync against any staging or production Supabase project, apply in order (after explicit backup, staging rehearsal, and approval):

1. `20261211000001_phase2_auth_security.sql`
2. `20261211000002_phase2_security_hardening.sql`
3. `20261214000001_phase3_core_learning.sql`
4. `20261215000001_phase4_admin_faculty.sql`
5. `20261216000001_phase_b_sync_idempotency.sql`

## Live Production Schema Gap

- Production `public.courses` currently contains only Phase 1 columns until the Phase A2 / Phase 3–4 / Phase B migrations are deployed.
- To preserve backward compatibility, `SupabaseCourse` keeps all Phase 3 columns nullable/defaulted and `SupabaseCourseRepository` preserves Phase 1 `createCourse` alongside Phase B's `upsertCoursePhase3` / `updateCoursePhase3`.

## Verification Against Ephemeral Postgres (CI)

- GitHub Actions CI run `49475001411` on commit `91ea1717ed370341633c09bd572ae663672e396f`: **completed / success**.
- Verified both Path A (fresh baseline) and Path B (legacy upgrade + idempotency rerun):
  - `phase3_rls_verification.sql`
  - `phase4_rls_verification.sql`
  - `phase_a2_upgrade_and_authz_verification.sql`
  - `phase_b_idempotency_verification.sql`
