# Phase B.3 — Database Security & Authorization Verification

## 1. Execution Status Summary

| Verification Layer | Status | Evidence |
|---|---|---|
| **Ephemeral PostgreSQL Dual-Path CI** *(previously verified in Phase B.2)* | **PASS** | GitHub Actions run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) on `3b4256a` — Path A (job `152364587997`) & Path B (job `152364588490`) both **success** |
| **Deno Edge Function Security Unit Tests** *(freshly re-run in Phase B.3)* | **PASS** | `deno check` **9/9**; `deno test --allow-env supabase/functions` **28 passed | 0 failed** |
| **Android Fail-Closed Environment Tests** *(freshly run in Phase B.3)* | **PASS** | `SupabaseEnvironmentTest` **6/6** + `:app:validateStagingConfig` blocked missing config, `kwglzrrtjukqjdwzcprn`, and `sb_secret_` prefix |
| **Live Staging Database RLS & Authz Execution** | **BLOCKED (Env)** | No separate non-production staging project exists yet |
| **Production Isolation** | **VERIFIED UNTOUCHED** | Zero remote commands executed against `kwglzrrtjukqjdwzcprn` |

## 2. Security Controls Verified by CI Scripts (`phase3_rls`, `phase4_rls`, `phase_a2`, `phase_b`, `phase_b2`)

All controls below passed on ephemeral PostgreSQL in run `49493173883` (both Path A fresh baseline and Path B legacy upgrade + consecutive idempotency re-run) and **must be re-run against the live staging DB** once provisioned:

1. **RLS enabled on all public tables** (`profiles`, `courses`, `announcements`, Phase 2 security tables, Phase 3 LMS tables, Phase 4 Admin/Faculty tables).
2. **Anonymous access restricted** (zero write access; `replace_quiz_options` execution revoked from `PUBLIC` and `anon`; security tables revoked from `anon`/`authenticated`).
3. **Cross-user data isolation** (students cannot read/modify other students' `lesson_progress`, `quiz_attempts`, `assignment_submissions`, or `encrypted_auth_tokens`).
4. **Reviewer read-only enforcement** (`REVIEWER` faculty cannot mutate courses, lessons, quizzes, quiz options, announcements, or alerts, including via batch escalation).
5. **Faculty scoping** (restricted to assigned courses/batches; unrelated and suspended faculty denied).
6. **Admin-only authorization** (`admin-update-role`, account status suspension, org settings, categories require active `Admin`; self-role modification and self-suspension blocked).
7. **Ownership & column-level least privilege** (co-instructors cannot reassign course ownership; students cannot read `quiz_options.is_correct` or `quiz_questions.explanation` or forge `score`/`feedback`/`graded_by`/`graded_at`).
8. **Enrollment & resource gating** (enrollment status transitions protected; lesson resources require valid enrollment and published lessons).
9. **Atomic quiz-option replacement RPC** (`public.replace_quiz_options` enforces `SET search_path = ''`, `can_manage_course`, cross-quiz/course checks, pre-delete payload validation, row lock, and transactional rollback on error; idempotent on retry).
10. **No unexpected permissive legacy policies** (verified on Path B legacy upgrade replay).
11. **Android client key hygiene** (no `service_role`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, or `sb_secret_*` key allowed in `.env.staging`, `BuildConfig`, or runtime client).

## 3. Required Live Staging Checks (Execute Once Staging Exists)

```powershell
# Re-run all 6 verification SQL scripts against STAGING inside BEGIN ... ROLLBACK
# Confirm supabase_migrations.schema_migrations has all 6 versions
# Run read-only security advisor check against STAGING:
supabase db advisors --project-ref <STAGING_PROJECT_REF>
```
