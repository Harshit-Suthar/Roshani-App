# Roshani LMS — Phase 1 Object Origin Matrix

> **Scope:** Forensic origin classification of all database objects observed in read-only production catalog exports (`kwglzrrtjukqjdwzcprn`) before and after Phase 2 deployment, reconciled against Git history (`cbaf874` through `5f18b42`) and `supabase/migrations/*.sql`.
>
> **Legend — Historical Phases:**
> - **Phase 1 (Core Client Schema):** Provisioned in Supabase prior to Git SQL versioning (`8f83244`) and actively consumed by the Phase 1 Android client (`207e6c1`, `d771ac6`, `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md`).
> - **Pre-Phase-2 Unversioned Dashboard LMS Prototype:** Observed with `0` rows in production `kwglzrrtjukqjdwzcprn` *before* `20261211000001_phase2_auth_security.sql` ran (`supabase_migrations.schema_migrations` was empty), but explicitly recorded in Phase 1 `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` as **Room-only / not yet provisioned or queried remotely by Android Phase 1**. Collides with Phase 3 (`20261214000001_phase3_core_learning.sql`) on `lesson_progress` and `announcements`.
> - **Phase 2 (`20261211000001` / `20261211000002`):** Versioned SQL migrations deployed to production (`kwglzrrtjukqjdwzcprn`).
> - **Phase 3 (`20261214000001`):** Core Learning Management migration (on integration/hardening branches; **not** yet applied to production `kwglzrrtjukqjdwzcprn`).
> - **Phase 4 (`20261215000001`):** Admin & Faculty Management migration (on integration/hardening branches; **not** yet applied to production `kwglzrrtjukqjdwzcprn`).
> - **Security Hardening (`fix/security-hardening-pre-release`, `b88708a`):** Hardening updates applied to Phase 3 & Phase 4 SQL migrations prior to Phase 1 reconstruction.

---

## 1. Tables

| Database object | Historical phase | Evidence | Confidence |
|---|---|---|---|
| `public.profiles` | Phase 1 (Core Client Schema) | Present in pre-Phase-2 `pg_class`/`information_schema.columns` export (2 rows); mapped in Phase 1 Android `SupabaseProfile.kt` (`207e6c1`); altered by `20261211000001` | **High** |
| `public.courses` | Phase 1 (Core Client Schema) | Present in pre-Phase-2 `pg_class`/`information_schema.columns` export (0 rows); mapped in Phase 1 Android `SupabaseCourse.kt` (`d771ac6`); altered by `20261214000001` | **High** |
| `public.announcements` (legacy 6-column schema) | Pre-Phase-2 Unversioned Dashboard Prototype | Present in pre-Phase-2 export (0 rows); `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` states `announcements` is Room-only (`Local Room only`); incompatible with Phase 3 `announcements` schema (`target_audience`, `status`, `published_at`, `updated_at`) | **High** (origin: Dashboard prototype; **NOT** Android Phase 1 or Phase 3) |
| `public.enrollments` | Pre-Phase-2 Unversioned Dashboard Prototype | Present in pre-Phase-2 export (0 rows); `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` & `PHASE_1_DATABASE_AUDIT.md` confirm remote enrollment sync does not exist in Phase 1; unreferenced by Phase 2–4 migrations (Phase 3 introduces `course_enrollments`) | **High** |
| `public.lesson_progress` (legacy `id` PK, `lesson_id integer`) | Pre-Phase-2 Unversioned Dashboard Prototype | Present in pre-Phase-2 export (0 rows); `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` confirms Room-only in Phase 1; incompatible with Phase 3 `lesson_progress` schema (`lesson_id uuid`, `last_accessed_at`, `updated_at`, composite PK `(user_id, lesson_id)`) | **High** |
| `public.quiz_results` | Pre-Phase-2 Unversioned Dashboard Prototype | Present in pre-Phase-2 export (0 rows); `docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` confirms Room-only in Phase 1; unreferenced by Phase 2–4 migrations (Phase 3 introduces `quizzes`, `quiz_attempts`, `quiz_answers`) | **High** |
| `public.auth_security_audit_logs` | Phase 2 (`20261211000001`) | Created by `20261211000001_phase2_auth_security.sql`; absent in pre-Phase-2 export, present in post-Phase-2 export | **High** |
| `public.auth_lockouts` | Phase 2 (`20261211000001`) | Created by `20261211000001_phase2_auth_security.sql`; absent pre-Phase-2, present post-Phase-2 | **High** |
| `public.oauth_csrf_states` | Phase 2 (`20261211000001`) | Created by `20261211000001_phase2_auth_security.sql`; absent pre-Phase-2, present post-Phase-2 | **High** |
| `public.email_otp_challenges` | Phase 2 (`20261211000001`) | Created by `20261211000001_phase2_auth_security.sql`; absent pre-Phase-2, present post-Phase-2 | **High** |
| `public.encrypted_auth_tokens` | Phase 2 (`20261211000001`) | Created by `20261211000001_phase2_auth_security.sql`; absent pre-Phase-2, present post-Phase-2 | **High** |
| `public.auth_rate_limits` | Phase 2 (`20261211000002`) | Created by `20261211000002_phase2_security_hardening.sql`; absent pre-Phase-2, present post-Phase-2 | **High** |
| `public.course_enrollments` | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.course_enrollments` in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.course_sections` | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.course_sections` in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.lessons` | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.lessons` in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.lesson_resources` | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.lesson_resources` in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.lesson_progress` (Phase 3 `(user_id, lesson_id)` UUID schema) | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.lesson_progress` in `20261214000001_phase3_core_learning.sql` (collides with legacy Dashboard table if present!) | **High** |
| `public.quizzes`, `public.quiz_questions`, `public.quiz_options`, `public.quiz_attempts`, `public.quiz_answers` | Phase 3 (`20261214000001`) | Defined in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.assignments`, `public.assignment_submissions` | Phase 3 (`20261214000001`) | Defined in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.announcements` (Phase 3 extended schema) | Phase 3 (`20261214000001`) | `CREATE TABLE IF NOT EXISTS public.announcements` in `20261214000001_phase3_core_learning.sql` (collides with legacy Dashboard table if present!) | **High** |
| `public.course_categories` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.faculty_course_assignments` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.batches`, `public.batch_memberships` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.course_oversight_metadata` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.announcement_oversight` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.management_notifications` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.admin_organization_settings` | Phase 4 (`20261215000001`) | Defined in `20261215000001_phase4_admin_faculty.sql` | **High** |

---

## 2. Columns (Phase 1 vs Later Additions)

| Database object | Historical phase | Evidence | Confidence |
|---|---|---|---|
| `public.profiles` (`id uuid NOT NULL`, `full_name text NOT NULL DEFAULT ''`, `phone text NOT NULL DEFAULT ''`, `bio text NOT NULL DEFAULT ''`, `role text NOT NULL DEFAULT 'Student'`, `created_at timestamptz NOT NULL DEFAULT now()`) | Phase 1 (Core Client Schema) | Verified verbatim in pre-Phase-2 `information_schema.columns` export; matches `SupabaseProfile.kt` (`207e6c1`) | **High** |
| `public.profiles` (`account_status`, `status_reason`, `status_updated_at`, `status_updated_by`) | Phase 4 (`20261215000001`) | `ALTER TABLE public.profiles ADD COLUMN IF NOT EXISTS ...` in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.courses` (`id uuid NOT NULL DEFAULT gen_random_uuid()`, `title text NOT NULL`, `instructor text NOT NULL`, `description text NOT NULL DEFAULT ''`, `duration text NOT NULL DEFAULT ''`, `category text NOT NULL DEFAULT ''`, `created_at timestamptz NOT NULL DEFAULT now()`) | Phase 1 (Core Client Schema) | Verified verbatim in pre-Phase-2 `information_schema.columns` export; matches `SupabaseCourse.kt` (`d771ac6`) | **High** |
| `public.courses` (`status`, `thumbnail_url`, `instructor_id`, `enrollment_type`, `updated_at`) | Phase 3 (`20261214000001`) | `ALTER TABLE public.courses ADD COLUMN IF NOT EXISTS ...` in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.encrypted_auth_tokens` (`current_token_hash`, `rotated_token_hashes`) | Phase 2 (`20261211000002`) | `ALTER TABLE public.encrypted_auth_tokens ADD COLUMN IF NOT EXISTS ...` in `20261211000002_phase2_security_hardening.sql` | **High** |
| `public.announcements` legacy (`id uuid DEFAULT gen_random_uuid()`, `title text NOT NULL`, `message text NOT NULL`, `course_id uuid NULL`, `created_by uuid NULL`, `created_at timestamptz NOT NULL DEFAULT now()`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verified in pre-Phase-2 `information_schema.columns` export; missing Phase 3 columns (`target_audience`, `status`, `published_at`, `updated_at`) | **High** |
| `public.enrollments` (`id uuid DEFAULT gen_random_uuid()`, `user_id uuid`, `course_id uuid`, `progress real DEFAULT 0`, `enrolled_at timestamptz DEFAULT now()`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verified in pre-Phase-2 `information_schema.columns` export | **High** |
| `public.lesson_progress` legacy (`id uuid DEFAULT gen_random_uuid()`, `user_id uuid`, `course_id uuid`, `lesson_id integer`, `lesson_title text`, `completed boolean DEFAULT true`, `completed_at timestamptz DEFAULT now()`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verified in pre-Phase-2 `information_schema.columns` export; incompatible with Phase 3 `lesson_id uuid` / `last_accessed_at` / `updated_at` | **High** |
| `public.quiz_results` (`id uuid DEFAULT gen_random_uuid()`, `user_id uuid`, `course_id uuid`, `total_questions integer`, `correct_answers integer`, `incorrect_answers integer`, `unanswered integer DEFAULT 0`, `percentage real`, `attempt_date timestamptz DEFAULT now()`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verified in pre-Phase-2 `information_schema.columns` export | **High** |

---

## 3. Constraints & Indexes

| Database object | Historical phase | Evidence | Confidence |
|---|---|---|---|
| `public.profiles`: `profiles_pkey PRIMARY KEY (id)` | Phase 1 (Core Client Schema) | Verified in pre-Phase-2 `pg_constraint` export | **High** |
| `public.profiles`: `profiles_id_fkey FOREIGN KEY (id) REFERENCES auth.users(id) ON DELETE CASCADE` | Phase 1 (Core Client Schema) | Verified in pre-Phase-2 `pg_constraint` export | **High** |
| `public.profiles`: `profiles_role_check CHECK (role = ANY (ARRAY['Student'::text, 'Instructor'::text, 'Admin'::text]))` | Phase 1 (Core Client Schema) | Verified in pre-Phase-2 `pg_constraint` export (original 3-role check prior to Phase 2 adding `'Faculty'`) | **High** |
| `public.profiles`: `profiles_role_check CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin'))` | Phase 2 (`20261211000001`) | Upgraded in `20261211000001_phase2_auth_security.sql` and verified in post-Phase-2 `pg_constraint` export | **High** |
| `public.profiles`: `profiles_account_status_check CHECK (account_status IN ('ACTIVE', 'SUSPENDED'))` | Phase 4 (`20261215000001`) | Added in `20261215000001_phase4_admin_faculty.sql` | **High** |
| `public.courses`: `courses_pkey PRIMARY KEY (id)`, `courses_title_key UNIQUE (title)` | Phase 1 (Core Client Schema) | Verified in pre-Phase-2 `pg_constraint` export | **High** |
| `public.courses`: `courses_status_check`, `courses_enrollment_type_check` | Phase 3 (`20261214000001`) | Added in `20261214000001_phase3_core_learning.sql` | **High** |
| `public.courses` indexes: `idx_courses_status`, `idx_courses_category`, `idx_courses_instructor_id`, `idx_courses_created_id` | Phase 3 (`20261214000001`) | Created in `20261214000001_phase3_core_learning.sql` | **High** |
| Legacy prototype constraints (`announcements_pkey`, `announcements_course_id_fkey`, `announcements_created_by_fkey`, `enrollments_pkey`, `enrollments_user_id_fkey`, `enrollments_course_id_fkey`, `enrollments_user_id_course_id_key`, `enrollments_progress_check`, `lesson_progress_pkey`, `lesson_progress_user_id_fkey`, `lesson_progress_course_id_fkey`, `lesson_progress_user_id_course_id_lesson_id_key`, `quiz_results_pkey`, `quiz_results_user_id_fkey`, `quiz_results_course_id_fkey`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verified in pre-Phase-2 `pg_constraint` export | **High** |
| Explicit `pg_indexes` export of any custom non-constraint secondary indexes on pre-Phase-2 `profiles` / `courses` | **MISSING EVIDENCE** | No `pg_indexes` query was exported in the transcript; `supabase db advisors` reported no missing FK indexes on `profiles` or `courses`, and reported unindexed FKs on `announcements`, `enrollments`, `lesson_progress`, `quiz_results` | **Low** (for custom secondary indexes beyond PK/UNIQUE) |
| Phase 2 indexes (`idx_oauth_csrf_states_expires_at`, `idx_email_otp_challenges_email_purpose`, `idx_encrypted_auth_tokens_user_family`) | Phase 2 (`20261211000001`) | Created in `20261211000001_phase2_auth_security.sql` | **High** |
| Phase 3 & Phase 4 explicit indexes (`idx_course_enrollments_*`, `idx_course_sections_*`, `idx_lessons_*`, `idx_quizzes_*`, `idx_assignments_*`, `idx_course_categories_*`, `idx_faculty_assignments_*`, `idx_batches_*`, `idx_batch_memberships_*`, `idx_audit_logs_*`, etc.) | Phase 3 (`20261214000001`) / Phase 4 (`20261215000001`) | Defined directly in respective migration files | **High** |

---

## 4. Functions & Triggers

| Database object | Historical phase | Evidence | Confidence |
|---|---|---|---|
| `public.handle_new_user()` (`SECURITY DEFINER SET search_path TO ''`) | Phase 1 (Core Client Schema) | Verbatim body recovered from pre-Phase-2 `pg_get_functiondef` export; untouched by Phase 2/3/4 | **High** |
| `auth.users` trigger `on_auth_user_created` (`AFTER INSERT ON auth.users FOR EACH ROW EXECUTE FUNCTION handle_new_user()`) | Phase 1 (Core Client Schema) | Verbatim definition recovered from pre-Phase-2 `pg_get_triggerdef` export; matches prompt spec | **High** |
| `public.is_admin()` (v1: checks `role = 'Admin'`) | Phase 1 (Core Client Schema) | Verbatim body recovered from pre-Phase-2 `pg_get_functiondef` export; later replaced by `20261211000001` (same logic + explicit grants) and `20261215000001` (adds `account_status = 'ACTIVE'`) | **High** |
| `public.protect_profile_role()` + `public.profiles` trigger `protect_profile_role_trigger` | Phase 1 (Core Client Schema) | Verbatim body & trigger definition recovered from pre-Phase-2 exports; explicitly dropped and replaced by `20261211000001` | **High** |
| `public.protect_record_ownership()` + triggers (`protect_enrollment_ownership`, `protect_lesson_ownership`, `protect_quiz_ownership`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verbatim body & trigger definitions recovered from pre-Phase-2 exports; attached exclusively to legacy Dashboard tables | **High** |
| `public.current_user_role()`, `public.prevent_unauthorized_role_change()`, `trg_prevent_unauthorized_role_change`, `trg_prevent_unauthorized_role_insert`, `public.admin_update_user_role(UUID, TEXT, UUID)` | Phase 2 (`20261211000001`) | Created in `20261211000001_phase2_auth_security.sql`; hardened by `20261215000001` (self-role check + `account_status`) | **High** |
| Atomic Auth RPCs (`check_ip_rate_limit`, `consume_oauth_csrf_state`, `rotate_encrypted_auth_token`, `rekey_encrypted_auth_token`, `check_auth_lockout_status`, `check_and_record_auth_failure`, `issue_email_otp_challenge`, `record_otp_verification_result`) | Phase 2 (`20261211000002`) | Created in `20261211000002_phase2_security_hardening.sql` | **High** |
| Phase 3 functions & triggers (`phase3_set_updated_at`, `is_staff`, `can_manage_course`, `has_active_enrollment`, `enforce_enrollment_status_transition`, `enroll_in_course`, `submit_quiz_attempt`, `get_quiz_for_staff`, `grade_assignment_submission`, `trg_*_updated_at`) | Phase 3 (`20261214000001`) + Security Hardening (`b88708a`) | Defined in `20261214000001_phase3_core_learning.sql`; `can_manage_course` hardened in `b88708a` & `20261215000001` | **High** |
| Phase 4 functions & triggers (`set_row_updated_at`, `is_faculty_or_instructor`, `is_assigned_to_course`, `is_assigned_to_batch`, updated `is_admin`/`is_staff`/`can_manage_course`/`prevent_unauthorized_role_change`/`admin_update_user_role`, `trg_*_updated_at`) | Phase 4 (`20261215000001`) + Security Hardening (`b88708a`) | Defined in `20261215000001_phase4_admin_faculty.sql`; hardened in `b88708a` | **High** |

---

## 5. RLS Policies & Grants

| Database object | Historical phase | Evidence | Confidence |
|---|---|---|---|
| `public.profiles` RLS enabled + legacy policies (`"Admins manage profiles"`, `"Users can view own profile"`, `"Users can update own profile"`, `"Users view own profiles"`, `"Users update own profiles"`) | Phase 1 (Core Client Schema) | Verbatim in pre-Phase-2 `pg_policies` export; all 5 dropped by name in `20261211000001` | **High** |
| `public.profiles` pre-Phase-2 grants (`authenticated`: `SELECT` + `UPDATE (full_name, phone, bio)`; `anon`: no table/column CRUD) | Phase 1 (Core Client Schema) | Verified via pre-Phase-2 `pg_class.relacl` (`authenticated=rxm`, `anon=xm`) & `pg_attribute.attacl` (`full_name`, `phone`, `bio` = `authenticated=w`) | **High** |
| `public.profiles` hardened policies (`profiles_select_own_or_admin`, `profiles_insert_own_student`, `profiles_update_own_no_role_change`) + `INSERT (id, full_name, phone, bio)` grant | Phase 2 (`20261211000001`) | Created in `20261211000001_phase2_auth_security.sql`; verified in post-Phase-2 `pg_policies` & `pg_attribute.attacl` exports | **High** |
| `public.courses` RLS enabled + policies (`"Admins manage courses"`, `"Authenticated users view courses"`) + grants (`authenticated`: `SELECT, INSERT, UPDATE, DELETE`; `anon`: no CRUD) | Phase 1 (Core Client Schema) | Verbatim in pre-Phase-2 & post-Phase-2 exports (`pg_policies`, `pg_class.relacl`). **Critical Finding:** `20261214000001` dropped `"Authenticated users can view courses"` (with `can`), missing actual prod name `"Authenticated users view courses"` | **High** |
| `public.courses` Phase 3 policies (`courses_select_accessible`, `courses_insert_staff`, `courses_update_owner_or_admin`, `courses_delete_owner_or_admin`) & Phase 4 (`courses_faculty_assigned_select`) | Phase 3 (`20261214000001`) & Phase 4 (`20261215000001`) | Defined in `20261214000001` and `20261215000001` | **High** |
| Legacy prototype table policies & grants (`announcements`, `enrollments`, `lesson_progress`, `quiz_results`: `Admins manage ...`, `Users ... own ...`, `authenticated=arwdxm`, `anon=xm`) | Pre-Phase-2 Unversioned Dashboard Prototype | Verbatim in pre-Phase-2 & post-Phase-2 `pg_policies` & `relacl` exports; excluded from Phase 1 baseline reconstruction to prevent Phase 3 schema collision | **High** |
| `public.handle_new_user()` `proacl = NULL` | Phase 1 (Core Client Schema) | Verified in pre- & post-Phase-2 `pg_proc.proacl` export; triggers advisor lint `0028` (`PUBLIC`/`anon` default execute on `pg_proc`) | **High** |
| Phase 2 `service_role`-only grants & `audit_logs_admin_select` | Phase 2 (`20261211000001`, `20261211000002`) | Defined in Phase 2 migrations; verified in post-Phase-2 `relacl` & `pg_policies` exports | **High** |
| Phase 3 & Phase 4 RLS policies, column-level `GRANT SELECT` (`quiz_questions`, `quiz_options`, `admin_organization_settings`), column-level `INSERT`/`UPDATE` (`assignment_submissions`, `management_notifications`), and function `REVOKE ALL`/`GRANT EXECUTE` | Phase 3 (`20261214000001`), Phase 4 (`20261215000001`), Security Hardening (`b88708a`) | Defined in respective SQL migrations and verified by `phase3_rls_verification.sql` and `phase4_rls_verification.sql` | **High** |
