# Phase B.3 — Migration Inventory & Staging Deployment Plan

## 1. Deployment Status: **PENDING STAGING PROVISIONING (NOT EXECUTED)**
- Production (`kwglzrrtjukqjdwzcprn`) was **NOT** touched.
- No separate staging database exists yet, so **0** migrations were deployed to staging in Phase B.3.
- All 6 migrations plus the Phase 1 fresh baseline were previously verified on ephemeral PostgreSQL via GitHub Actions CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) (Path A job `152364587997` and Path B job `152364588490`, both **success**).

## 2. Complete Chronological Migration Inventory

| Order | Filename | Version | Purpose | Dependencies | Fresh DB? | Legacy Upgrade? | Destructive SQL Scan | Staging Status |
|---|---|---|---|---|---|---|---|---|
| 0 *(fresh only)* | `supabase/tests/fixtures/phase1_fresh_baseline.sql` | Fixture | Provisions Phase 1 base tables (`profiles`, `courses`, `announcements`) on an empty database | `auth.users` | **Yes** | No *(use `phase1_legacy_prod_baseline.sql` only in upgrade tests)* | None | PENDING |
| 1 | `20261211000001_phase2_auth_security.sql` | `20261211000001` | Phase 2 RLS integrity, role constraints (`Student`/`Instructor`/`Faculty`/`Admin`), non-recursive `SECURITY DEFINER` helpers, `oauth_csrf_states`, `email_otp_challenges`, `auth_lockouts`, `encrypted_auth_tokens`, `auth_security_audit_logs` | Phase 1 `profiles` | Yes | Yes | `DROP CONSTRAINT IF EXISTS profiles_role_check` (replaced immediately) | PENDING |
| 2 | `20261211000002_phase2_security_hardening.sql` | `20261211000002` | Token rotation/reuse columns, `auth_rate_limits`, atomic RPCs for OAuth CSRF consumption, refresh-token rotation, brute-force lockout updates, OTP challenge rate/attempt limits, IP sliding-window rate limiting | `20261211000001` | Yes | Yes | Row-level `DELETE FROM public.auth_lockouts WHERE subject_key = v_subject_key` inside unlock RPC (runtime DML, not DDL) | PENDING |
| 3 | `20261214000001_phase3_core_learning.sql` | `20261214000001` | Phase 3 LMS schema (`course_sections`, `lessons`, `lesson_resources`, `course_enrollments`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_options`, `quiz_attempts`, `assignments`, `assignment_submissions`, `announcements` extensions) + **integrated Phase A2 remediation** (collisions, RLS, triggers, column grants) | Phase 1 + Phase 2 | Yes | Yes *(idempotent re-run verified)* | None | PENDING |
| 4 | `20261215000001_phase4_admin_faculty.sql` | `20261215000001` | Phase 4 Admin/Faculty schema (`faculty_course_assignments`, `batches`, `batch_memberships`, `course_oversight_metadata`, `announcement_oversight`, `management_notifications`, `admin_organization_settings`, `course_categories`) + **integrated Phase A2 remediation** (`REVIEWER` read-only enforcement, ownership protection) | Phase 1–3 | Yes | Yes *(idempotent re-run verified)* | None | PENDING |
| 5 | `20261216000001_phase_b_sync_idempotency.sql` | `20261216000001` | Adds `client_request_id` + partial unique indexes on `quiz_attempts` and `assignment_submissions`; adds `submit_quiz_attempt_idempotent(UUID, JSONB, TEXT)` RPC; column-level `INSERT (client_request_id)` grant | Phase 3 | Yes | Yes *(idempotent re-run verified)* | None | PENDING |
| 6 | `20261217000001_phase_b2_atomic_quiz_options.sql` | `20261217000001` | Adds transactional `SECURITY DEFINER` RPC `public.replace_quiz_options(UUID, UUID, UUID, JSONB)` with `can_manage_course` check, cross-quiz/course scope checks, pre-delete payload validation, row lock, and `REVOKE ALL FROM PUBLIC, anon` | Phase 3 + Phase 4 | Yes | Yes *(idempotent re-run verified)* | Row-level `DELETE FROM public.quiz_options` inside atomic validated RPC (runs only after validation passes; rolls back on error) | PENDING |

**Duplicate / conflicting versions:** None (`20261211000001`, `20261211000002`, `20261214000001`, `20261215000001`, `20261216000001`, `20261217000001` are strictly increasing and unique).
**Note:** Phase A2 remediation fixes are integrated directly inside `20261214000001` and `20261215000001` — there is no standalone Phase A2 migration file.

## 3. Verification SQL Scripts Ready for Staging

All verification scripts execute inside `BEGIN; ... ROLLBACK;` so no synthetic fixtures persist:
1. `supabase/tests/phase3_rls_verification.sql`
2. `supabase/tests/phase4_rls_verification.sql`
3. `supabase/tests/phase_a2_upgrade_and_authz_verification.sql`
4. `supabase/tests/phase_a2_legacy_preservation_verification.sql` *(upgrade path only)*
5. `supabase/tests/phase_b_idempotency_verification.sql`
6. `supabase/tests/phase_b2_atomic_quiz_options_verification.sql`

## 4. Exact Staging Deployment Procedure (Once Staging Exists)

1. Verify `<STAGING_PROJECT_REF>` != `kwglzrrtjukqjdwzcprn`.
2. Inspect staging `supabase_migrations.schema_migrations` and `information_schema.tables` to confirm empty/fresh vs existing schema.
3. For a brand-new empty Supabase staging project:
   - Apply `supabase/tests/fixtures/phase1_fresh_baseline.sql` first **if** `public.profiles`, `public.courses`, and `public.announcements` do not exist yet.
   - Apply migrations `20261211000001` → `20261217000001` in exact chronological order via `supabase db push --project-ref <STAGING_PROJECT_REF>` (or `psql` with `ON_ERROR_STOP=1` using the staging connection string privately — **never** `supabase db reset`).
4. Stop immediately on any SQL error; inspect partial state and record the exact failing migration/SQLSTATE before retrying.
5. Run all 5 applicable verification SQL scripts inside `BEGIN; ... ROLLBACK;` against staging and confirm every pass marker prints.
6. Confirm `supabase_migrations.schema_migrations` lists all 6 versions cleanly.
