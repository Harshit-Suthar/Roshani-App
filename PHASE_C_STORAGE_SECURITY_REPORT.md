# Phase C-A: Storage Security Verification Report

- **Branch:** `phase-c-backend-storage`
- **Target Backend:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`)
- **Production Backend:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**
- **Verification Date:** 2026-12-17

---

## 1. Security Controls Verified

| Control | Mechanism | Verification Result |
|---|---|---|
| Private bucket isolation | `storage.buckets.public = false` for `course-resources` and `assignment-submissions`; zero `anon` policies | **PASS** (`anon` HTTP download/list denied `400`, SQL `anon` count = `0`) |
| Client identity spoofing resistance | Path `student_uuid` ignored as proof; policies check `(SELECT auth.uid())`, `is_active_account()`, `has_active_enrollment(course_id)`, `can_manage_course(course_id)` | **PASS** (Student A upload under Student B path rejected; SQL + HTTP verified) |
| Cross-course isolation | Faculty and Student access scoped via `can_manage_course`, `is_assigned_to_course`, `has_active_enrollment` tied to `lessons.course_id` / `assignments.course_id` | **PASS** (Faculty B and Student B denied on Course A; Faculty A denied on Course B) |
| Path traversal & invalid key prevention | Regex locks exact 5- and 7-segment lowercase UUID paths; PL/pgSQL extractors guard `::UUID` casts | **PASS** (`../` and non-UUID paths denied cleanly with zero `22P02` cast errors) |
| Immutable UUID objects (overwrite denial) | Zero `UPDATE` RLS policies on `storage.objects`; `x-upsert: false` enforced | **PASS** (`PUT`, `x-upsert: true`, and `x-upsert: false` duplicate UUID retries rejected by API & SQL) |
| Delete restrictions | `course-resources`: Admin or course manager only (`REVIEWER` & Student denied); `assignment-submissions`: Student denied once linked to `'submitted'`, `'late'`, or `'graded'`; Faculty denied deleting student files; Admin allowed | **PASS** (Verified across Student, Faculty, REVIEWER, and Admin) |
| Suspended account lock-out | `public.is_active_account()` enforced across buckets, Storage helpers, `lesson_resources`, and submission storage trigger | **PASS** (Verified in SQL security suite) |
| Signed URL token hygiene | DB CHECK constraints reject `?token=` URLs; Storage API `POST /sign/` respects `SELECT` RLS (`expiresIn = 900s`) | **PASS** (`check_violation` triggered on `?token=` insert; unauthorized sign requests rejected) |
| File size & MIME allowlists | Bucket limits (`50 MiB` / `25 MiB`) + `allowed_mime_types` + DB trigger allowlists | **PASS** (`application/x-msdownload` `.exe` upload rejected live on staging; `video/mp4` excluded from submissions) |
| Least-privilege preservation | Grading columns (`score`, `feedback`, `graded_by`, `graded_at`) & `id` remain revoked from `authenticated`; new `SECURITY DEFINER` functions enforce `SET search_path = ''` | **PASS** (`phase_c_storage_verification.sql` & `phase_b_idempotency_verification.sql` passed) |

---

## 2. Live Staging Storage Edge Note Observed During SQL Testing

- Supabase Storage enforces a statement-level `storage.protect_delete()` trigger on `storage.objects` requiring `storage.allow_delete_query = 'true'` for direct SQL deletes so production admins don't leave orphaned blobs by running ad-hoc `DELETE FROM storage.objects`.
- Normal HTTP calls (`DELETE /storage/v1/object/...`) set this guard internally and evaluate `storage.objects` `DELETE` RLS policies automatically.
- `supabase/tests/phase_c_storage_verification.sql` sets `set_config('storage.allow_delete_query', 'true', true)` strictly inside its rolled-back test transaction (`BEGIN; ... ROLLBACK;`) so PostgreSQL exercises every `DELETE` RLS policy across all roles.
