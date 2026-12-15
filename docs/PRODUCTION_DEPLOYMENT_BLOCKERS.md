# Roshani LMS — Production Deployment Blockers (`kwglzrrtjukqjdwzcprn`)

> **Status:** **PRODUCTION DEPLOYMENT BLOCKED**  
> **Target Project:** `kwglzrrtjukqjdwzcprn` (`Roshani App`)  
> **Scope:** Read-only assessment based on exported production database catalogs (`readable_db_exports.txt` / [`PHASE1_HISTORICAL_RECONSTRUCTION.md`](./PHASE1_HISTORICAL_RECONSTRUCTION.md)). Zero live connections or mutations were performed during this audit.

---

## 1. Executive Summary

While the codebase at `56a6bb73bc6f4c86ddad6d242082b157218e109b` passes all isolated checks (`Android`, `Deno`, and **clean** ephemeral PostgreSQL replay + Phase 3/4 RLS verification), it **cannot be safely pushed directly to production `kwglzrrtjukqjdwzcprn`** without an explicit, maintainer-approved pre-deployment reconciliation step.

---

## 2. Verified Production Blockers (Must Be Resolved Before Prod Rollout)

### Blocker 1 (CRITICAL): Legacy Prototype Schema Collision on `public.lesson_progress` & `public.announcements`

Read-only post-Phase-2 production exports confirm that `kwglzrrtjukqjdwzcprn` currently still contains four **unversioned Pre-Phase-2 Dashboard prototype tables** (currently `0` rows at export time):

| Live Production Table | Exported Live Schema (`kwglzrrtjukqjdwzcprn`) | Phase 3 (`20261214000001`) Expected Schema | Exact Failure Mode if Phase 3 Runs Directly |
|---|---|---|---|
| `public.lesson_progress` (`0` rows) | `id uuid PK`, `user_id uuid`, `course_id uuid`, **`lesson_id integer NOT NULL`**, `lesson_title text NOT NULL`, `completed boolean`, `completed_at timestamptz`, `UNIQUE (user_id, course_id, lesson_id)` | Composite PK `(user_id, lesson_id)` with **`lesson_id UUID`**, FK to `public.lessons(id)`, **`last_accessed_at TIMESTAMPTZ`**, **`updated_at TIMESTAMPTZ`**, no `lesson_title` | `CREATE TABLE IF NOT EXISTS public.lesson_progress` silently no-ops; immediately fails at `CREATE INDEX idx_lesson_progress_last_accessed ON public.lesson_progress (user_id, last_accessed_at DESC)` (missing column `last_accessed_at`, plus type incompatibility `integer` vs `UUID`). |
| `public.announcements` (`0` rows) | `id uuid PK`, `title text`, `message text`, `course_id uuid NULL`, `created_by uuid NULL`, `created_at timestamptz` | Adds **`target_audience text`**, **`status text`**, **`published_at timestamptz`**, **`updated_at timestamptz`** | `CREATE TABLE IF NOT EXISTS public.announcements` silently no-ops; immediately fails at `CREATE INDEX idx_announcements_course_status ON public.announcements (course_id, status, published_at DESC)` and `announcements_select_targeted` policy (missing `status` & `target_audience` columns). |

### Blocker 2 (HIGH): Dead Prototype Tables, Triggers, Unindexed FKs & Broad Grants

Two additional unversioned Dashboard prototype tables and trigger artifacts remain live on `kwglzrrtjukqjdwzcprn`:

- **`public.enrollments` (`0` rows):** Unreferenced by Phase 2–4 migrations (Phase 3 uses `public.course_enrollments`). Constraints: `enrollments_pkey`, `enrollments_user_id_fkey`, `enrollments_course_id_fkey`, `enrollments_user_id_course_id_key`, `enrollments_progress_check`.
- **`public.quiz_results` (`0` rows):** Unreferenced by Phase 2–4 migrations (Phase 3 uses `quizzes`, `quiz_questions`, `quiz_options`, `quiz_attempts`, `quiz_answers`). Constraints: `quiz_results_pkey`, `quiz_results_user_id_fkey`, `quiz_results_course_id_fkey`.
- **Legacy triggers & function:** `public.protect_record_ownership()` attached to `protect_enrollment_ownership`, `protect_lesson_ownership`, and `protect_quiz_ownership`.
- **Excessive table ACLs & overlapping policies:** All 4 prototype tables currently carry `authenticated=arwdxm/postgres, anon=xm/postgres` and legacy permissive policy pairs (`Admins manage ...` + `Users ... own ...` / `"Authenticated users view announcements"`), triggering 10+ `multiple_permissive_policies` (`0006`) and 5 `unindexed_foreign_keys` (`0001`) advisor warnings:
  - `announcements_created_by_fkey`
  - `enrollments_course_id_fkey`
  - `lesson_progress_course_id_fkey`
  - `quiz_results_course_id_fkey`
  - `quiz_results_user_id_fkey`

### Blocker 3 (HIGH): Missing `20261210000001` Entry in Production `schema_migrations`

- Live post-Phase-2 `supabase migration list --remote` on `kwglzrrtjukqjdwzcprn` recorded **only**:
  - `20261211000001`
  - `20261211000002`
- It does **not** record `20261210000001` (because Phase 1 baseline was reconstructed later in `24602f7`).
- Running `supabase db push` without first verifying live `profiles`/`courses` parity and running `supabase migration repair --status applied 20261210000001` will fail/mismatch when `20261210000001` tries to create existing Phase 1 policies/triggers or mismatch migration order.

### Blocker 4 (MEDIUM — SECURITY ADVISORS): Live `handle_new_user()` ACL & Auth Leaked Password Protection

Post-Phase-2 Supabase Advisor scan on `kwglzrrtjukqjdwzcprn` flagged:
1. **`public.handle_new_user()` (`proacl = NULL`, lint `0028` & `0029`):** Callable via `/rest/v1/rpc/handle_new_user` unless `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;` is applied in a follow-up hardening migration (not added to historical `20261210000001` to maintain exact production parity).
2. **`public.current_user_role()` & `public.is_admin()` (`authenticated=X`, lint `0029`):** Expected because RLS policies invoke them under `authenticated`, though `anon`/`PUBLIC` are already revoked.
3. **`auth_leaked_password_protection`:** HaveIBeenPwned leaked-password checking is **disabled** in Supabase Dashboard Auth settings for `kwglzrrtjukqjdwzcprn`.

### Blocker 5 (HIGH — DEPLOYMENT SYNC): Un-deployed Phase 3 & Phase 4 Edge Functions and Migrations

- Production `kwglzrrtjukqjdwzcprn` currently runs only Phase 1–2 schema + Phase 2 Edge Functions.
- Phase 4 Android clients (`AdminBackendClient`, Admin/Faculty screens) depend on Phase 3 + Phase 4 SQL migrations **and** deploying `admin-management`, `admin-user-management`, hardened `admin-update-role`, and updated `_shared/authz.ts`, `_shared/redaction.ts`, and `auth-token-session` (`account_status` enforcement). Deploying Android clients against production before backend migrations + Edge Functions are deployed will break Phase 3/4 flows.

---

## 3. Mandatory Data-Preservation & Reconciliation Protocol (For Future Approved Maintenance Window)

Before any Phase 3–4 deployment against `kwglzrrtjukqjdwzcprn` is ever approved:

1. **Read-Only Live Row-Count Recheck (Never Assume Still Zero):**
   - Re-query `COUNT(*)` on `announcements`, `enrollments`, `lesson_progress`, `quiz_results`, `courses`, `profiles` immediately prior to the maintenance window.
2. **Backup / Archive Before Any `DROP` or Schema Reconciliation:**
   - Even when row counts are confirmed `0`, export full DDL + data snapshot via `pg_dump` / Supabase backup before dropping or renaming legacy prototype tables (`lesson_progress`, `announcements`, `enrollments`, `quiz_results`) and `protect_record_ownership()`.
   - If **any** non-zero rows exist at maintenance time, archive into a separate `legacy_archive` schema before creating Phase 3 tables—never silently discard user data.
3. **Migration History Repair:**
   - Verify live `public.profiles`, `public.courses`, `on_auth_user_created`, and `20261211000001`/`20261211000002` parity, then mark `20261210000001` as applied (`supabase migration repair --status applied 20261210000001`).
4. **Ordered Deployment & Post-Deploy Hardening:**
   - Apply `20261214000001_phase3_core_learning.sql` and `20261215000001_phase4_admin_faculty.sql`.
   - Confirm `"Authenticated users view courses"` is dropped on live `public.courses`.
   - Harden `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;` and enable Leaked Password Protection in Supabase Auth settings.
   - Deploy all updated Edge Functions (`auth-*`, `admin-update-role`, `admin-management`, `admin-user-management`).
