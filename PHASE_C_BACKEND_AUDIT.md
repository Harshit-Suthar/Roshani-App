# Phase C-A: Backend & Storage Pre-Implementation Audit

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Branch:** `phase-c-backend-storage`
- **Starting Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Staging Project Audited (Read-Only):** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`)
- **Production Project (`kwglzrrtjukqjdwzcprn`):** **UNTOUCHED** (never targeted)
- **Date:** 2026-12-17

---

## 1. Audited Migrations & Baseline Schema

### Local Migrations on `8a28bdb784f7c24467f74b9dcec6e845952e1778`
1. `20261211000001_phase2_auth_security.sql` — Least-privilege `public.profiles` column grants, `is_admin()`, OTP/OAuth/lockout security tables, tightened triggers.
2. `20261211000002_phase2_security_hardening.sql` — Atomic lockout/OTP/CSRF/token-rotation RPCs and `auth_rate_limits`.
3. `20261214000001_phase3_core_learning.sql` — Core LMS tables (`courses` extensions, `course_enrollments`, `course_sections`, `lessons`, `lesson_resources`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_options`, `quiz_attempts`, `quiz_answers`, `assignments`, `assignment_submissions`, `announcements`) + RLS + `can_manage_course`, `has_active_enrollment`, `is_staff`, `grade_assignment_submission`.
4. `20261215000001_phase4_admin_faculty.sql` — `profiles.account_status` (`ACTIVE`/`SUSPENDED`), `faculty_course_assignments` (`PRIMARY`, `CO_INSTRUCTOR`, `REVIEWER`), `batches`, `batch_memberships`, `management_notifications`, `admin_organization_settings`; hardened `is_admin()`, `is_faculty_or_instructor()`, `is_staff()`, `is_assigned_to_course(UUID)`, and `can_manage_course(UUID)` (excludes `REVIEWER` and `SUSPENDED` staff).
5. `20261216000001_phase_b_sync_idempotency.sql` — `client_request_id` columns/partial unique indexes on `quiz_attempts` and `assignment_submissions` (`GRANT INSERT (client_request_id)`).
6. `20261217000001_phase_b2_atomic_quiz_options.sql` — Atomic quiz question/option RPCs.
7. `20261218000001_phase_b4_enrollment_completion_guard.sql` — Closed student self-completion privilege escalation on `course_enrollments`.

### Live Staging Migration & Data State (`jnkvtexlalmgmgmjnvec`)
- **Applied migrations on staging:** `20261211000001` through `20261218000001` plus `20261219000001_phase_c_course_catalogue` (`courses = 65`, `profiles = 6`, `lesson_resources = 0`, `assignment_submissions = 0`).
- **Existing Storage buckets:** `0` buckets (`storage.buckets` empty).
- **Existing Storage objects:** `0` objects (`storage.objects` empty).
- **Existing Storage RLS policies:** `0` policies on `storage.buckets` or `storage.objects` (`relrowsecurity = true` on both tables; owner = `supabase_storage_admin`).

---

## 2. Course Resources & Assignment Submissions Audit

### `public.lesson_resources`
- Columns: `id` (UUID PK), `lesson_id` (UUID FK → `lessons.id` CASCADE), `course_id` (UUID FK → `courses.id` CASCADE), `title` (TEXT), `resource_type` (`'pdf' | 'document' | 'video' | 'link'`), `url` (TEXT `NOT NULL CHECK (url ~* '^https://')`), `mime_type` (TEXT NULL), `sort_order` (INTEGER >= 0), `created_at`, `updated_at`.
- RLS:
  - `SELECT`: `can_manage_course(course_id)` OR (`has_active_enrollment(course_id)` AND published lesson exists).
  - `INSERT/UPDATE/DELETE`: `can_manage_course(course_id)`.
- **Gaps identified for Phase C Storage:**
  - `url` currently captures only a single HTTPS string with no authoritative `storage_bucket`, `storage_path`, `file_name`, `file_size_bytes`, or `uploaded_by` metadata.
  - Note: Phase 4 added read-only `REVIEWER` support (`is_assigned_to_course(UUID)`), whereas `resources_select_accessible` only checked `can_manage_course(course_id)` or `has_active_enrollment(course_id)`; `REVIEWER` and suspended students need clear treatment.
  - No constraint prevents a lesson resource from storing a temporary `?token=` signed URL in `url`.

### `public.assignment_submissions`
- Columns: `id` (UUID PK), `assignment_id` (UUID FK → `assignments.id` CASCADE), `course_id` (UUID FK → `courses.id` CASCADE), `user_id` (UUID FK → `profiles.id` CASCADE), `submission_text` (TEXT), `attachment_url` (TEXT NULL `CHECK (attachment_url ~* '^https://')`), `attachment_name` (TEXT NULL), `status` (`'draft' | 'submitted' | 'late' | 'graded' | 'returned'`), `score`, `feedback`, `graded_by`, `submitted_at`, `graded_at`, `updated_at`, `client_request_id`.
- Column-level least privilege:
  - `authenticated` has `SELECT` all columns, `INSERT` only on `(assignment_id, course_id, user_id, submission_text, attachment_url, attachment_name, status, client_request_id)`, and `UPDATE` only on `(submission_text, attachment_url, attachment_name, status)`.
  - `id`, `score`, `feedback`, `graded_by`, `graded_at` are strictly revoked from client `INSERT`/`UPDATE`.
- RLS:
  - `SELECT`: `user_id = auth.uid()` OR `can_manage_course(course_id)`.
  - `INSERT`: `user_id = auth.uid()` AND `status IN ('draft', 'submitted', 'late')` AND `has_active_enrollment(course_id)` AND published assignment belongs to `course_id`.
  - `UPDATE`: `user_id = auth.uid()` AND `status IN ('draft', 'submitted', 'returned')` → `status IN ('draft', 'submitted', 'late')`.
- **Gaps identified for Phase C Storage:**
  - `attachment_url` / `attachment_name` lack authoritative `attachment_bucket`, `attachment_path`, `attachment_mime_type`, `attachment_size_bytes`.
  - No validation binds an attachment path to `(course_id, assignment_id, user_id)` or prevents attaching another student's file path.
  - No `storage.objects` existence/integrity validation when Storage metadata is supplied.

---

## 3. Existing Authorization Helpers & Edge Cases Found

1. **Staff / Admin helpers (`is_admin()`, `is_staff()`, `is_faculty_or_instructor()`, `is_assigned_to_course(UUID)`, `can_manage_course(UUID)`):**
   - Already fail closed for `SUSPENDED` profiles (`COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`).
   - `can_manage_course(UUID)` already excludes `REVIEWER` assignments (even when combined with `batch_memberships`), while `is_assigned_to_course(UUID)` permits read access for `PRIMARY`, `CO_INSTRUCTOR`, `REVIEWER`, and batch `FACULTY`.
2. **Student enrollment helper (`has_active_enrollment(UUID)`):**
   - Checks `course_enrollments.status IN ('active', 'completed')` and `user_id = auth.uid()`, **but does not check `profiles.account_status = 'ACTIVE'`**.
   - Phase C Storage must enforce an explicit `is_active_account()` guard so `SUSPENDED` students cannot upload, sign, or download Storage objects even while historical `course_enrollments` rows exist.
3. **Android Room & DTO Alignment (`Phase3Entities.kt`, `SupabaseLmsDtos.kt`, `LmsModels.kt`):**
   - `LessonResourceEntity` (`url: String` non-null) and `HttpsUrlValidator` require valid `https://` URLs. Storing canonical Supabase Storage authenticated object HTTPS URLs (`https://<ref>.supabase.co/storage/v1/object/authenticated/<bucket>/<path>`) in `url` / `attachment_url` alongside `storage_bucket`/`storage_path` maintains 100% backward compatibility with existing Phase 3 schema constraints without ever persisting temporary signed tokens.
   - `app/build.gradle.kts` currently includes `auth-kt` and `postgrest-kt` from `supabase:bom:3.5.0` (the Android collaborator on `phase-c-android-files` will add `storage-kt` or Ktor Storage client calls per the API contract).

---

## 4. Verification of SQL Permission Compatibility on Staging

- Verified via read-only inspection on `jnkvtexlalmgmgmjnvec`:
  - `storage.buckets` and `storage.objects` have `relrowsecurity = true` and `owner = supabase_storage_admin`.
  - Default columns on `storage.buckets` allow minimal additive insert `(id, name, public, file_size_limit, allowed_mime_types)`.
  - Verified inside a rolled-back probe transaction (`BEGIN; CREATE POLICY ... ON storage.objects ...; ROLLBACK;`) that `supabase db query` / `supabase db push` has DDL permission to create/drop Storage RLS policies on `jnkvtexlalmgmgmjnvec`.
