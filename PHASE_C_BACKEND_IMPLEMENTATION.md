# Phase C-A: Supabase Storage Backend Implementation

- **Branch:** `phase-c-backend-storage`
- **Base Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Migration:** `supabase/migrations/20261220000001_phase_c_storage_backend.sql`
- **Target Backend:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — Production (`kwglzrrtjukqjdwzcprn`) untouched.
- **Android Code Modified:** None (strictly backend/docs scope; Android collaborator implements against `PHASE_C_ANDROID_STORAGE_CONTRACT.md` on `phase-c-android-files`).

---

## 1. Private Storage Buckets Implemented

| Bucket ID | Visibility | File Size Limit | Allowed MIME Types |
|---|---|---|---|
| `course-resources` | `public = false` | `52,428,800` bytes (50 MiB) | `application/pdf`, `application/msword`, `application/vnd.openxmlformats-officedocument.wordprocessingml.document`, `application/vnd.ms-powerpoint`, `application/vnd.openxmlformats-officedocument.presentationml.presentation`, `application/vnd.ms-excel`, `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, `text/plain`, `text/csv`, `image/png`, `image/jpeg`, `image/webp`, `video/mp4` |
| `assignment-submissions` | `public = false` | `26,214,400` bytes (25 MiB) | Same document/text/image MIME allowlist (excludes `video/mp4`) |

---

## 2. Canonical UUID Path Architecture

1. **`course-resources`:** `courses/<course_uuid>/lessons/<lesson_uuid>/<file_uuid>.<ext>`
   - Enforced by `public.is_valid_course_resource_object_path(TEXT)` (`^[a-z0-9-]` lowercase UUID segments + `[a-z0-9]{1,10}` extension, exact 5 segments).
2. **`assignment-submissions`:** `courses/<course_uuid>/assignments/<assignment_uuid>/students/<student_uuid>/<file_uuid>.<ext>`
   - Enforced by `public.is_valid_assignment_submission_object_path(TEXT)` (exact 7 segments).
3. Safe PL/pgSQL extractors (`extract_course_resource_course_id`, `extract_course_resource_lesson_id`, `extract_submission_course_id`, `extract_submission_assignment_id`, `extract_submission_student_id`) validate regex format BEFORE casting to `UUID`, preventing `22P02` cast errors from SQL planner predicate reordering.

---

## 3. Database Schema & Integrity Extensions

1. **`public.lesson_resources`:**
   - Added `storage_bucket`, `storage_path`, `file_name`, `file_size_bytes`, `uploaded_by` + index `idx_lesson_resources_storage_path`.
   - Added constraints: pair consistency (`lesson_resources_storage_pair_check`), bucket allowlist, canonical path check, byte-size bounds (`1..52428800`), and `lesson_resources_no_signed_token_url_check` (blocks persisting `?token=` signed URLs).
   - Updated `resources_select_accessible` policy to enforce `public.is_active_account()`.
   - Added `trg_lesson_resources_storage_integrity` trigger validating lesson-to-course ownership, path UUID alignment, allowlisted MIME types, existence of referenced `storage.objects` row, and `uploaded_by` identity integrity.
2. **`public.assignment_submissions`:**
   - Added `attachment_bucket`, `attachment_path`, `attachment_mime_type`, `attachment_size_bytes` + index `idx_assignment_submissions_attachment_path`.
   - Granted column-level `INSERT` and `UPDATE` strictly on these 4 columns to `authenticated` (leaving `id`, `score`, `feedback`, `graded_by`, `graded_at` revoked).
   - Added constraints: pair consistency, bucket allowlist, canonical path check, byte-size bounds (`1..26214400`), and `assignment_submissions_no_signed_token_url_check`.
   - Added `trg_assignment_submissions_storage_integrity` trigger enforcing active account status, `(course_id, assignment_id, user_id)` path matching, MIME allowlist, and `storage.objects` existence + ownership.
3. **Admin Global Listing RPC:**
   - Added `public.list_storage_objects_admin(p_bucket_id, p_limit, p_offset)` (`SECURITY DEFINER`, `SET search_path = ''`) gated strictly by `public.is_admin()`.

---

## 4. Storage RLS Policies Deployed

- `storage.buckets`: `buckets_select_learnhub_authenticated` (SELECT for `authenticated` with active account on `'course-resources'`, `'assignment-submissions'`).
- `storage.objects` (`course-resources`):
  - `course_resources_select_authorized` (`can_select_course_resource_object`)
  - `course_resources_insert_faculty_or_admin` (`can_insert_course_resource_object`)
  - `course_resources_delete_faculty_or_admin` (`can_delete_course_resource_object`)
- `storage.objects` (`assignment-submissions`):
  - `assignment_submissions_select_authorized` (`can_select_assignment_submission_object`)
  - `assignment_submissions_insert_owner_or_admin` (`can_insert_assignment_submission_object`)
  - `assignment_submissions_delete_unsubmitted_owner_or_admin` (`can_delete_assignment_submission_object`)
- Zero `anon` policies on `storage.*`; zero `UPDATE` (overwrite) policies on `storage.objects`.

---

## 5. CI / Verification Updates

- Added `supabase/tests/phase_c_storage_verification.sql`.
- Updated `.github/workflows/database-rls-verification.yml` Path A (fresh baseline) and Path B (legacy upgrade + re-run idempotency) to include `20261220000001_phase_c_storage_backend.sql`, `phase_c_storage_verification.sql`, and active `storage-api` initialization during CI verification.
