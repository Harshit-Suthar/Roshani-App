# Phase A2 — Database Upgrade Collision & Authorization Remediation

- **Branch:** `phase-a2-database-security-remediation` (based on `phase-a-database-baseline-verification` at `de6bd8b`)
- **Production Project:** `Roshani App` (`kwglzrrtjukqjdwzcprn`) — **STRICTLY UNTOUCHED** (zero DDL, DML, deploys, ACL, policy, secret, or Auth changes)
- **Verified CI Run:** [`49473034934`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934) (`687f110`) — Path A `success`, Path B `success`

---

## 1. Summary of Database & Authorization Fixes

| Defect (from Phase A) | File(s) Modified | Remediation Implemented |
| --- | --- | --- |
| `public.announcements` missing Phase 3 columns (`target_audience`, `status`, `published_at`, `updated_at`) causing `CREATE INDEX` crash | `supabase/migrations/20261214000001_phase3_core_learning.sql` | Explicit `ALTER TABLE public.announcements ADD COLUMN IF NOT EXISTS` block with one-time backfill guards (`v_had_target_audience`, `v_had_published_at`, `v_had_updated_at`). Existing rows, IDs, and timestamps are preserved. `CHECK` constraints and indexes are created *after* columns exist. |
| `public.lesson_progress` incompatible `lesson_id` (`integer` vs `uuid`) | `supabase/migrations/20261214000001_phase3_core_learning.sql` | Data-preserving rename to `public.lesson_progress_legacy_v1` when `udt_name IN ('int2','int4','int8')`. Legacy constraints renamed (`*_legacy_v1_*`). Refuses to proceed (`ERRCODE 55000`) if both integer table and archive table exist simultaneously. Never casts integer IDs to UUIDs. Canonical UUID-keyed `public.lesson_progress` is created cleanly afterward. |
| Broad permissive legacy RLS policies surviving Phase 3 (`announcements`, `courses`, `lesson_progress`) | `supabase/migrations/20261214000001_phase3_core_learning.sql` | Explicit `DROP POLICY IF EXISTS` for exact live policy names on `courses`, `announcements`, `lesson_progress`, and `lesson_progress_legacy_v1`. Archive table locked to Admin `SELECT` + `service_role` only. |
| `public.handle_new_user()` executable by `PUBLIC`, `anon`, and `authenticated` | `supabase/migrations/20261214000001_phase3_core_learning.sql` (line 56) | `DO $$` executes `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;`. `auth.users` signup trigger continues creating default `'Student'` profiles cleanly. |
| `REVIEWER` + `batch_memberships` escalation bug | `supabase/functions/admin-management/index.ts` (lines 84–161) & `supabase/migrations/20261215000001_phase4_admin_faculty.sql` (lines 472–516) | `resolveFacultyScope()` tracks `reviewerCourseIds`, removes them from `writableCourseIds`, and prevents `batch_memberships` from re-adding them. SQL `can_manage_course()` adds `NOT EXISTS` guard against active `REVIEWER` assignment on that course. |
| `CO_INSTRUCTOR` able to reassign `courses.instructor_id` | `supabase/migrations/20261215000001_phase4_admin_faculty.sql` (lines 910–945) | Added `BEFORE UPDATE` trigger `trg_prevent_unauthorized_course_owner_change` calling `public.prevent_unauthorized_course_owner_change()` (`SECURITY DEFINER`, `SET search_path = ''`, revoked from `PUBLIC, anon, authenticated`), blocking non-Admin / non-`service_role` owner reassignment with `ERRCODE = '42501'`. |
| Assigned `REVIEWER` / faculty unable to read published course announcements | `supabase/migrations/20261215000001_phase4_admin_faculty.sql` (line 718) | Added `announcements_faculty_assigned_select` RLS policy scoped to assigned faculty reading published course announcements. |

---

## 2. Exact Legacy RLS Policies Removed

- **`public.courses`:** `"Anyone can view courses"`, `"Authenticated users can view courses"`, `"Authenticated users view courses"`, `"Admins manage courses"`
- **`public.announcements`:** `"Admins manage announcements"`, `"Authenticated users view announcements"`
- **`public.lesson_progress` & `public.lesson_progress_legacy_v1`:** `"Admins manage lesson progress"`, `"Users create own lesson progress"`, `"Users delete own lesson progress"`, `"Users update own lesson progress"`, `"Users view own lesson progress"`

---

## 3. `public.announcements` Upgrade Backfill Logic

When upgrading an existing Phase 1 `public.announcements` table:
1. Checks `information_schema.columns` before altering (`v_had_target_audience`, `v_had_published_at`, `v_had_updated_at`).
2. Adds missing columns via `ADD COLUMN IF NOT EXISTS`.
3. Backfills once:
   - `target_audience = 'course'` where `course_id IS NOT NULL` (otherwise default `'all'`).
   - `published_at = COALESCE(created_at, pg_catalog.now())` where `published_at IS NULL AND status = 'published'`.
   - `updated_at = COALESCE(created_at, pg_catalog.now())` where `updated_at IS NULL`.
4. Sets defaults and `NOT NULL` on `updated_at`, then applies `announcements_target_audience_check`, `announcements_status_check`, and indexes.
5. Re-running the migration on an already-upgraded database is a verified no-op (Path B idempotency re-run passed in CI).

---

## 4. `public.lesson_progress_legacy_v1` Preservation & Manual Reconciliation Procedure

- **Automated migration behavior:**
  - If `public.lesson_progress.lesson_id` is `int2`/`int4`/`int8`, the table is renamed intact to `public.lesson_progress_legacy_v1` (preserving rows, IDs, titles, timestamps, and constraints renamed to `*_legacy_v1_*`).
  - `anon` and `PUBLIC` privileges are revoked; `authenticated` loses `INSERT`/`UPDATE`/`DELETE` and can only read via `lesson_progress_legacy_v1_admin_select` (`USING (public.is_admin())`). `service_role` retains full access.
  - Canonical UUID-keyed `public.lesson_progress` starts empty — **no guessed UUID casts or synthetic mappings are performed.**
- **Manual reconciliation procedure (when legacy rows exist in an environment):**
  1. Prepare a verified explicit mapping table linking legacy integer `(course_id, lesson_id)` to canonical `public.lessons(id)` UUIDs (reviewed by course owner/Admin).
  2. Preview matched rows and unmatched rows before writing:
     ```sql
     -- Example template (DO NOT run without verified mapping table!)
     INSERT INTO public.lesson_progress (user_id, course_id, lesson_id, completed, completed_at, last_accessed_at, updated_at)
     SELECT
         lp.user_id,
         lp.course_id,
         m.canonical_lesson_id,
         lp.completed,
         CASE WHEN lp.completed THEN lp.completed_at ELSE NULL END,
         lp.completed_at,
         pg_catalog.now()
     FROM public.lesson_progress_legacy_v1 lp
     INNER JOIN public.legacy_lesson_id_map m
         ON m.course_id = lp.course_id
        AND m.legacy_lesson_id = lp.lesson_id
     ON CONFLICT (user_id, lesson_id) DO NOTHING;
     ```
  3. Confirm zero unintended drops and archive/export `lesson_progress_legacy_v1` prior to any future retirement decision.

---

## 5. `public.handle_new_user()` Privilege Change (Before vs. After)

- **Before (live `kwglzrrtjukqjdwzcprn` Phase A export):** `proacl = NULL` (PostgreSQL default grants `EXECUTE` to `PUBLIC`, exposing a `SECURITY DEFINER` function to `anon` and `authenticated`).
- **After (Phase 3 migration line 56):** `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;`.
  - Direct `SELECT public.handle_new_user()` by `anon` or `authenticated` fails with `insufficient_privilege` (`42501`).
  - `auth.users` `AFTER INSERT` trigger `on_auth_user_created` executes successfully in PostgreSQL trigger context and creates the corresponding `public.profiles` row with default `role = 'Student'`.

---

## 6. Idempotency, Retry & Rollback Notes

- **Idempotency:** Path B CI executed both `20261214000001_phase3_core_learning.sql` and `20261215000001_phase4_admin_faculty.sql` **twice sequentially** with `ON_ERROR_STOP=1` and passed cleanly.
- **Transactional safety:** Both migrations wrap DDL inside `BEGIN; ... COMMIT;`. Any error rolls back cleanly in PostgreSQL without leaving half-renamed tables or half-applied policies.
- **Safety guard on retry:** If a database somehow contains *both* an integer-keyed `public.lesson_progress` and an existing `public.lesson_progress_legacy_v1`, the migration aborts with `ERRCODE = '55000'` instead of overwriting archive data.
- **Rollback strategy (if ever needed in staging/prod after deployment):** Take a full `pg_dump` snapshot prior to running Phase 3/4. Because `lesson_progress_legacy_v1`, `enrollments`, and `quiz_results` retain original Phase 1 records intact, rolling back requires dropping Phase 3/4 objects and renaming `lesson_progress_legacy_v1` back to `lesson_progress` (plus restoring pre-migration policies/ACLs from backup).
