# Roshani LMS — Phase 1 Historical Database Reconstruction

## 1. Purpose & Evidence Sources

This document records the forensic reconstruction of the Phase 1 database baseline (`supabase/migrations/20261210000001_phase1_baseline.sql`) from authoritative read-only production catalog exports (`kwglzrrtjukqjdwzcprn`) and Git history (`cbaf874`–`5f18b42`), without modifying production, installing local database tools on Windows, or fabricating unverified DDL.

### Primary Evidence Examined

1. **Pre-Phase-2 Read-Only Production Catalog Exports** (`kwglzrrtjukqjdwzcprn`, collected *before* `20261211000001_phase2_auth_security.sql` was applied, when `supabase_migrations.schema_migrations` had `0` rows):
   - `pg_class` (`relrowsecurity`, `relforcerowsecurity`, `relacl`)
   - `information_schema.columns` (`table_name`, `column_name`, `data_type`, `is_nullable`, `column_default`)
   - `pg_constraint` (`conname`, `contype`, `pg_get_constraintdef`)
   - `pg_trigger` (`pg_get_triggerdef`) on `public` and `auth`
   - `pg_proc` (`proname`, `prosecdef`, `proconfig`, `proacl`, `pg_get_functiondef`)
   - `pg_policies` (`policyname`, `permissive`, `roles`, `cmd`, `qual`, `with_check`)
   - `pg_attribute.attacl` on `public.profiles`
   - `supabase db advisors --remote --level info`
2. **Post-Phase-2 Production Catalog Exports** (`kwglzrrtjukqjdwzcprn`, after `20261211000001` & `20261211000002` applied).
3. **Git History & Phase 1–4 Source Control:**
   - Phase 1 Android commits: `cbaf874`, `207e6c1` (`SupabaseProfile.kt`), `d771ac6` (`SupabaseCourse.kt`), `879367a` (`docs/PHASE_1_*.md`), `e3b772a` (`main`).
   - Phase 2 commits: `8f83244` (earliest `supabase/migrations/20261211000001_phase2_auth_security.sql`), `c1e7e73`, `e9bce2b` (`20261211000002_phase2_security_hardening.sql`), `09c8573`.
   - Phase 3 & Phase 4 commits: `21d6756`–`61e878a` (`20261214000001_phase3_core_learning.sql`), `5724870`–`900fcfb` (`20261215000001_phase4_admin_faculty.sql`), `7deab86` (`integration/phase1-phase2-phase3-phase4`).
   - Security hardening & CI commits: `b88708a`–`0d309ce` (`fix/security-hardening-pre-release`), `4f68522`–`5f18b42` (`ci/github-actions-verification`).

---

## 2. Authoritative Phase 1 Baseline Included in `20261210000001_phase1_baseline.sql`

The following objects are confirmed both by pre-Phase-2 production catalog exports **and** Phase 1 client/audit documentation, and are required by Phase 2 (`20261211000001`) and Phase 3 (`20261214000001`):

1. **`public.profiles`**
   - Exact columns & defaults: `id UUID NOT NULL`, `full_name TEXT NOT NULL DEFAULT ''::text`, `phone TEXT NOT NULL DEFAULT ''::text`, `bio TEXT NOT NULL DEFAULT ''::text`, `role TEXT NOT NULL DEFAULT 'Student'::text`, `created_at TIMESTAMPTZ NOT NULL DEFAULT now()`.
   - Constraints: `profiles_pkey PRIMARY KEY (id)`, `profiles_id_fkey FOREIGN KEY (id) REFERENCES auth.users(id) ON DELETE CASCADE`, and original Phase 1 `profiles_role_check CHECK (role = ANY (ARRAY['Student'::text, 'Instructor'::text, 'Admin'::text]))` (which `20261211000001` later drops and expands to include `'Faculty'`).
   - RLS & pre-Phase-2 column/table grants: `REVOKE ALL`, `GRANT SELECT`, `GRANT UPDATE (full_name, phone, bio)` to `authenticated`, `GRANT ALL` to `service_role`.
   - Legacy policies (`"Admins manage profiles"`, `"Users can view own profile"`, `"Users can update own profile"`, `"Users view own profiles"`, `"Users update own profiles"`), all cleanly dropped and replaced in `20261211000001`.
2. **`public.courses`**
   - Exact columns & defaults: `id UUID NOT NULL DEFAULT gen_random_uuid()`, `title TEXT NOT NULL`, `instructor TEXT NOT NULL`, `description TEXT NOT NULL DEFAULT ''::text`, `duration TEXT NOT NULL DEFAULT ''::text`, `category TEXT NOT NULL DEFAULT ''::text`, `created_at TIMESTAMPTZ NOT NULL DEFAULT now()`.
   - Constraints: `courses_pkey PRIMARY KEY (id)`, `courses_title_key UNIQUE (title)`.
   - RLS & initial grants/policies (`"Admins manage courses"`, `"Authenticated users view courses"`), subsequently expanded and replaced by `20261214000001`.
3. **Functions & Triggers:**
   - `public.is_admin()` (v1: checks `role = 'Admin'`, `STABLE SECURITY DEFINER SET search_path = ''`; upgraded in Phase 2 and Phase 4).
   - `public.handle_new_user()` (`SECURITY DEFINER SET search_path = ''`, inserts `id` and `COALESCE(NEW.raw_user_meta_data ->> 'name', '')` into `public.profiles`) + `auth.users` trigger `on_auth_user_created`.
   - `public.protect_profile_role()` + `protect_profile_role_trigger` on `public.profiles` (later dropped and replaced by `20261211000001` with `prevent_unauthorized_role_change()`).

---

## 3. Excluded Pre-Phase-2 Dashboard Prototype Objects & Fatal Phase 3 Collision

Pre-Phase-2 production exports also showed **four additional empty (`0`-row) tables** and one shared trigger function that were **created manually in Supabase Dashboard before Git SQL migrations began**:

- `public.announcements` (6 columns: `id`, `title`, `message`, `course_id`, `created_by`, `created_at`)
- `public.enrollments` (`id`, `user_id`, `course_id`, `progress`, `enrolled_at`, `UNIQUE(user_id, course_id)`)
- `public.lesson_progress` (`id`, `user_id`, `course_id`, `lesson_id integer`, `lesson_title`, `completed`, `completed_at`, `UNIQUE(user_id, course_id, lesson_id)`)
- `public.quiz_results` (`id`, `user_id`, `course_id`, `total_questions`, `correct_answers`, `incorrect_answers`, `unanswered`, `percentage`, `attempt_date`)
- `public.protect_record_ownership()` + triggers `protect_enrollment_ownership`, `protect_lesson_ownership`, `protect_quiz_ownership`

### Why They Are Excluded from `20261210000001_phase1_baseline.sql`

1. **Not Android Phase 1:** `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` (commit `879367a`) explicitly documents that `enrollments`, `lesson_progress`, `quiz_results`, and `announcements` were **Room-only locally** and had no remote Supabase integration in Phase 1.
2. **Zero Dependencies in Phase 2–4 Migrations:** None of `20261211000001`, `20261211000002`, `20261214000001`, or `20261215000001` reference legacy `enrollments`, `quiz_results`, or `protect_record_ownership()`. Phase 3 instead creates `course_enrollments`, `quizzes`, `quiz_attempts`, `quiz_answers`, `lesson_progress` (new schema), and `announcements` (new schema).
3. **Fatal Schema Collision with `20261214000001_phase3_core_learning.sql`:**
   - Phase 3 executes `CREATE TABLE IF NOT EXISTS public.lesson_progress (... lesson_id UUID ..., last_accessed_at TIMESTAMPTZ, updated_at TIMESTAMPTZ, PRIMARY KEY (user_id, lesson_id))` followed by `CREATE INDEX IF NOT EXISTS idx_lesson_progress_last_accessed ON public.lesson_progress (user_id, last_accessed_at DESC)`.
   - Phase 3 executes `CREATE TABLE IF NOT EXISTS public.announcements (... target_audience TEXT, status TEXT, published_at TIMESTAMPTZ, updated_at TIMESTAMPTZ)` followed by `CREATE INDEX IF NOT EXISTS idx_announcements_course_status ON public.announcements (course_id, status, published_at DESC)`.
   - If the legacy Dashboard `lesson_progress` and `announcements` tables existed prior to `20261214000001`, `CREATE TABLE IF NOT EXISTS` would silently skip creating the Phase 3 tables and `20261214000001` would immediately fail on missing `last_accessed_at`, `status`, and `target_audience` columns.

---

## 4. Defects Discovered & Fixed During Reconstruction

1. **Legacy `public.courses` Policy Name Mismatch in `20261214000001_phase3_core_learning.sql`:**
   - Production `pg_policies` proved the pre-Phase-2 `SELECT` policy on `public.courses` is named **`"Authenticated users view courses"`** (without `"can"`), whereas `20261214000001` only dropped `"Authenticated users can view courses"`.
   - Leaving `"Authenticated users view courses"` (`USING (true)`) intact would let any authenticated student read `draft` and `archived` courses, bypassing `courses_select_accessible`.
   - **Fix applied:** Added `DROP POLICY IF EXISTS "Authenticated users view courses" ON public.courses;` in `20261214000001_phase3_core_learning.sql` and added a draft-course isolation assertion in `supabase/tests/phase3_rls_verification.sql`.
2. **RLS Verification Fixture Compatibility with `on_auth_user_created` Trigger:**
   - Once `on_auth_user_created` (`handle_new_user()`) is active in chronological replay (matching production), inserting fixture rows into `auth.users` in `phase3_rls_verification.sql` and `phase4_rls_verification.sql` automatically inserts default `'Student'` rows into `public.profiles`.
   - Previously both scripts used `INSERT INTO public.profiles ... ON CONFLICT (id) DO NOTHING`, which would silently leave Admin/Faculty/Suspended fixtures as `'Student'`.
   - **Fix applied:** Updated both scripts to `ON CONFLICT (id) DO UPDATE SET full_name = EXCLUDED.full_name, role = EXCLUDED.role` (and `account_status = EXCLUDED.account_status` in Phase 4).

---

## 5. Missing Historical Evidence & Production Deployment Blockers

1. **Missing Pre-Phase-2 `pg_indexes` Catalog Export:** No `pg_indexes` dump was recorded before Phase 2; only PK/UNIQUE constraints (`pg_constraint`) and `supabase db advisors` output (`unindexed_foreign_keys`) exist. No custom secondary Phase 1 indexes were invented.
2. **Exact Provenance of Legacy Dashboard Prototype Tables:** Author/SQL script timestamp for the 4 empty Dashboard prototype tables (`announcements`, `enrollments`, `lesson_progress`, `quiz_results`) is absent from Git.
3. **Production (`kwglzrrtjukqjdwzcprn`) Pre-Phase-3 Blocker:** Production currently still contains the 0-row legacy `public.lesson_progress` and `public.announcements` tables (and legacy `enrollments` / `quiz_results`) plus `"Authenticated users view courses"`. Before Phase 3 (`20261214000001`) can ever be deployed to production (requiring explicit maintainer approval), a pre-Phase-3 production reconciliation step must safely handle the empty legacy `lesson_progress` and `announcements` tables so `20261214000001` does not collide with them.
4. **Advisor Warning on `public.handle_new_user()` (`proacl = NULL`):** Production exports showed `proacl = NULL` on `handle_new_user()` (triggering Supabase advisor lint `0028`). Preserved historically in `20261210000001`; optionally revoking `EXECUTE` from `PUBLIC, anon, authenticated` in a future hardening migration would clear the linter warning without affecting trigger execution.
