# Phase C-A: Backend & Storage Test Report

- **Branch:** `phase-c-backend-storage`
- **Base Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Staging Target:** `jnkvtexlalmgmgmjnvec` (`learnhub-staging`)
- **Production Target:** `kwglzrrtjukqjdwzcprn` (**UNTOUCHED**)

---

## 1. Staging Migration Deployment & Idempotency

| Step | Target | Result |
|---|---|---|
| Initial apply: `supabase/migrations/20261220000001_phase_c_storage_backend.sql` | `jnkvtexlalmgmgmjnvec` | **PASS (`EXIT=0`)** |
| Recorded `20261220000001` in `supabase_migrations.schema_migrations` | `jnkvtexlalmgmgmjnvec` | **PASS (`20261211000001`–`20261220000001` present)** |
| Re-apply idempotency test (`20261220000001_phase_c_storage_backend.sql`) | `jnkvtexlalmgmgmjnvec` | **PASS (`EXIT=0`)** |

---

## 2. Staging SQL Verification Suites (`--remote=jnkvtexlalmgmgmjnvec --yes`, `BEGIN; ... ROLLBACK;`)

| Verification Script | Result | Coverage |
|---|---|---|
| `supabase/tests/phase_c_storage_verification.sql` | **PASS (`EXIT=0`)** | Buckets, private/MIME/size settings, `anon` zero access, `SET search_path = ''`, column revokes, cross-user/course denials, overwrite/delete blocks, `REVIEWER` read-only, suspended student denial, `?token=` rejection, Admin RPC & management |
| `supabase/tests/phase_a2_upgrade_and_authz_verification.sql` | **PASS (`EXIT=0`)** | Existing authz/trigger invariants preserved |
| `supabase/tests/phase_b_idempotency_verification.sql` | **PASS (`EXIT=0`)** | Sync idempotency & `assignment_submissions` column grants intact |
| `supabase/tests/phase_b2_atomic_quiz_options_verification.sql` | **PASS (`EXIT=0`)** | Atomic quiz options RPC intact |
| `supabase/tests/phase_b4_enrollment_guard_verification.sql` | **PASS (`EXIT=0`)** | Enrollment completion guard intact |
| `supabase/tests/phase3_rls_verification.sql` | **PASS (`EXIT=0`)** | Phase 3 RLS & RPCs intact |
| `supabase/tests/phase4_rls_verification.sql` | **PASS (`EXIT=0`)** | Phase 4 Admin/Faculty/Reviewer RLS intact |

*(Fresh baseline Path A and Legacy upgrade Path B CI jobs in `.github/workflows/database-rls-verification.yml` were updated to replay `20261220000001_phase_c_storage_backend.sql` and execute `phase_c_storage_verification.sql`; CI executes on GitHub Actions upon branch push because Docker is not installed locally.)*

---

## 3. Live Staging HTTP Storage & PostgREST Verification (`39/39 PASS`)

Executed live against `https://jnkvtexlalmgmgmjnvec.supabase.co` using real synthetic user JWTs signed in with `SUPABASE_PUBLISHABLE_KEY` (`anon`, `Admin`, `Faculty A`, `Faculty B`, `REVIEWER`, `Student A`, `Student B`):

| Test Group | Assertions Executed | Result |
|---|---|---|
| `course-resources` faculty upload & metadata attach | Authorized PDF upload (`200`) to published & unpublished lessons, `POST /rest/v1/lesson_resources` (`201`) | **PASS (3/3)** |
| Overwrite, duplicate UUID & MIME enforcement | `x-upsert: false` duplicate UUID (`400`), `x-upsert: true` overwrite (`400`), `PUT` overwrite (`400`), disallowed `.exe` upload (`400`) | **PASS (4/4)** |
| `course-resources` student & anon access | `anon` download denied (`400`), enrolled Student A download (`200`, exact 67 bytes), Student A signed URL (`200`, `expiresIn=900`, download exact 67 bytes), unpublished lesson denied (`400`), Student A upload/delete denied (`400`), cross-course Student B download & sign denied (`400`) | **PASS (8/8)** |
| `course-resources` faculty scoping & REVIEWER | Unassigned Faculty B upload/download/delete denied (`400`), Faculty A cross-course upload denied (`400`), `REVIEWER` download allowed (`200`), `REVIEWER` upload/delete denied (`400`) | **PASS (7/7)** |
| `assignment-submissions` upload, metadata & protections | Student A own-path upload (`200`), cross-student spoof upload denied (`400`), unenrolled Student B upload denied (`400`), `POST /rest/v1/assignment_submissions` (`201`), post-submit delete denied (`400`), cross-student Student B download denied (`400`) | **PASS (6/6)** |
| `assignment-submissions` faculty scoping | Assigned Faculty A download (`200`), Faculty A delete of student submission denied (`400`), unassigned Faculty B download denied (`400`) | **PASS (3/3)** |
| Resource replacement lifecycle | Upload new UUID object (`200`), `PATCH /rest/v1/lesson_resources` (`200`), delete old UUID object (`200`) | **PASS (3/3)** |
| Administrative file management | Admin `POST /storage/v1/object/list/course-resources` (`200`), Admin RPC `list_storage_objects_admin` (`200`), non-admin Faculty A RPC denied (`403`), Admin delete submission object (`200`) | **PASS (4/4)** |

Total live HTTP assertions: **`39 passed | 0 failed`** (`100%`).

---

## 4. Staging Cleanup Verification

After completing all live HTTP tests, all ephemeral synthetic accounts, courses, enrollments, `lesson_resources`, `assignment_submissions`, and Storage objects created by the run were deleted and verified via read-only SQL on `jnkvtexlalmgmgmjnvec`:

- `storage.objects`: **`0`**
- `public.lesson_resources`: **`0`**
- `public.assignment_submissions`: **`0`**
- `public.course_enrollments`: **`0`**
- `public.courses`: **`65`** (pre-existing catalogue courses untouched)
- `public.profiles`: **`6`** (pre-existing staging profiles untouched)
