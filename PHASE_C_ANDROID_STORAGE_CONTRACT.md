# Phase C: Android ↔ Supabase Storage API Contract

- **Backend Branch:** `phase-c-backend-storage`
- **Target Collaborator Branch:** `phase-c-android-files`
- **Migration:** `supabase/migrations/20261220000001_phase_c_storage_backend.sql`
- **Staging Endpoint:** `https://jnkvtexlalmgmgmjnvec.supabase.co`
- **Client Auth Key:** `BuildConfig.SUPABASE_PUBLISHABLE_KEY` + user's short-lived Supabase `access_token` JWT (never `service_role`)
- **Client Dependency Note:** `app/build.gradle.kts` currently includes `supabase-kt:bom:3.5.0` (`auth-kt`, `postgrest-kt`). The Android collaborator may either add `io.github.jan-tennert.supabase:storage-kt` from the same `3.5.0` BOM or invoke the Storage HTTP endpoints below using the existing Ktor `HttpClient`.

---

## 1. Private Storage Buckets

Both buckets are **strictly private** (`public = false`, zero `anon` policies, zero unauthenticated access).

| Bucket ID | Purpose | Visibility | Max File Size | Overwrite (`x-upsert: true` / `PUT`) |
|---|---|---|---|---|
| `course-resources` | Faculty/Admin lesson materials | Private (`public = false`) | `52428800` bytes (**50 MiB**) | **Forbidden** (immutable UUID objects) |
| `assignment-submissions` | Student assignment attachments | Private (`public = false`) | `26214400` bytes (**25 MiB**) | **Forbidden** (immutable UUID objects) |

### Allowed MIME Types & Safe Extensions

| Extension (lowercase) | MIME Type | `course-resources` | `assignment-submissions` |
|---|---|---|---|
| `.pdf` | `application/pdf` | Allowed | Allowed |
| `.doc` | `application/msword` | Allowed | Allowed |
| `.docx` | `application/vnd.openxmlformats-officedocument.wordprocessingml.document` | Allowed | Allowed |
| `.ppt` | `application/vnd.ms-powerpoint` | Allowed | Allowed |
| `.pptx` | `application/vnd.openxmlformats-officedocument.presentationml.presentation` | Allowed | Allowed |
| `.xls` | `application/vnd.ms-excel` | Allowed | Allowed |
| `.xlsx` | `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` | Allowed | Allowed |
| `.txt` | `text/plain` | Allowed | Allowed |
| `.csv` | `text/csv` | Allowed | Allowed |
| `.png` | `image/png` | Allowed | Allowed |
| `.jpg`, `.jpeg` | `image/jpeg` | Allowed | Allowed |
| `.webp` | `image/webp` | Allowed | Allowed |
| `.mp4` | `video/mp4` | Allowed | **Rejected** |

Android MUST enforce extension `[a-z0-9]{1,10}`, lowercase normalization, exact MIME allowlist checks, and pre-upload byte-size checks before starting network transfers.

---

## 2. Canonical Storage Object Path Formats (UUID-Only)

Never embed user-typed filenames, spaces, `..`, leading `/`, or arbitrary path segments in Storage object keys. Original display filenames go only into database metadata (`lesson_resources.file_name` / `assignment_submissions.attachment_name`).

### 2.1 `course-resources` Object Path
```text
courses/{course_id}/lessons/{lesson_id}/{file_uuid}.{ext}
```
- Regex enforced by PostgreSQL (`public.is_valid_course_resource_object_path`):
  `^courses/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/lessons/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.[a-z0-9]{1,10}$`
- All UUIDs MUST be lowercase hyphenated UUIDv4 strings.
- `{lesson_id}` MUST exist in `public.lessons` with `course_id = {course_id}`.

### 2.2 `assignment-submissions` Object Path
```text
courses/{course_id}/assignments/{assignment_id}/students/{student_id}/{file_uuid}.{ext}
```
- Regex enforced by PostgreSQL (`public.is_valid_assignment_submission_object_path`):
  `^courses/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/assignments/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/students/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.[a-z0-9]{1,10}$`
- `{student_id}` MUST equal the caller's authenticated `auth.uid()` (unless caller is `Admin`). The database ignores client identity claims on authorization and verifies `(SELECT auth.uid()) = {student_id}`, active profile status, active course enrollment, and published assignment membership.

---

## 3. Database Metadata Schema & Room Alignment

### 3.1 `public.lesson_resources` (PostgREST `/rest/v1/lesson_resources`)

| Column | PostgreSQL Type | Nullable / Default | Notes & Constraints |
|---|---|---|---|
| `id` | `UUID` | PK, `gen_random_uuid()` | Matches `LessonResourceEntity.id` |
| `lesson_id` | `UUID` | `NOT NULL` | FK → `public.lessons(id)` ON DELETE CASCADE; must belong to `course_id` |
| `course_id` | `UUID` | `NOT NULL` | FK → `public.courses(id)` ON DELETE CASCADE |
| `title` | `TEXT` | `NOT NULL` | Display title |
| `resource_type` | `TEXT` | `NOT NULL DEFAULT 'link'` | `'pdf' \| 'document' \| 'video' \| 'link'` |
| `url` | `TEXT` | `NOT NULL` | Must match `^https://` and MUST NOT contain `?token=` (`!~* '[\?&]token='`). For Storage-backed rows, set to canonical authenticated URL: `https://<project>.supabase.co/storage/v1/object/authenticated/course-resources/{storage_path}` |
| `mime_type` | `TEXT` | `NULL` | **Required** (allowlisted MIME) when `storage_bucket = 'course-resources'` |
| `storage_bucket` | `TEXT` | `NULL` | `NULL` (external link) or `'course-resources'` |
| `storage_path` | `TEXT` | `NULL` | `NULL` (external link) or canonical path; trigger verifies object exists in `storage.objects` and matches `(course_id, lesson_id)` |
| `file_name` | `TEXT` | `NULL` | Original sanitized filename shown in UI |
| `file_size_bytes` | `BIGINT` | `NULL` | `> 0 AND <= 52428800` when provided |
| `uploaded_by` | `UUID` | `NULL` | Trigger auto-fills / validates `auth.uid()` for non-admins |
| `sort_order` | `INTEGER` | `NOT NULL DEFAULT 0` | `>= 0` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | Read-only server timestamp |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | Trigger-maintained |

### 3.2 `public.assignment_submissions` (PostgREST `/rest/v1/assignment_submissions`)

| Column | PostgreSQL Type | Nullable / Default | Client `INSERT` / `UPDATE` | Notes & Constraints |
|---|---|---|---|---|
| `id` | `UUID` | PK | **Revoked** (SELECT only) | Server-generated UUID |
| `assignment_id` | `UUID` | `NOT NULL` | `INSERT` only | Must belong to `course_id` and be `is_published = true` |
| `course_id` | `UUID` | `NOT NULL` | `INSERT` only | Active enrollment required |
| `user_id` | `UUID` | `NOT NULL` | `INSERT` only | Must equal `auth.uid()` |
| `submission_text` | `TEXT` | `NOT NULL DEFAULT ''` | `INSERT`, `UPDATE` | Text body |
| `attachment_url` | `TEXT` | `NULL` | `INSERT`, `UPDATE` | Optional `^https://` without `?token=`; set to `https://<project>.supabase.co/storage/v1/object/authenticated/assignment-submissions/{attachment_path}` |
| `attachment_name` | `TEXT` | `NULL` | `INSERT`, `UPDATE` | Original display filename |
| `attachment_bucket` | `TEXT` | `NULL` | `INSERT`, `UPDATE` | `NULL` or `'assignment-submissions'` |
| `attachment_path` | `TEXT` | `NULL` | `INSERT`, `UPDATE` | Canonical path matching `(course_id, assignment_id, user_id)`; trigger enforces Storage object existence & owner match |
| `attachment_mime_type` | `TEXT` | `NULL` | `INSERT`, `UPDATE` | **Required** (allowlisted MIME) when `attachment_bucket = 'assignment-submissions'` |
| `attachment_size_bytes` | `BIGINT` | `NULL` | `INSERT`, `UPDATE` | `> 0 AND <= 26214400` |
| `status` | `TEXT` | `NOT NULL DEFAULT 'submitted'` | `INSERT`, `UPDATE` | Student allowed: `'draft' \| 'submitted' \| 'late'` (cannot update `'graded'` rows) |
| `client_request_id` | `TEXT` | `NULL` | `INSERT` only | Idempotency key (`1..128` chars), partial unique per `(user_id, client_request_id)` |
| `score`, `feedback`, `graded_by`, `graded_at` | — | `NULL` | **Revoked** (SELECT only) | Graded exclusively via `grade_assignment_submission(...)` RPC |

---

## 4. Storage Operations (Exact HTTP & SDK Contracts)

All requests MUST include:
- `apikey: <SUPABASE_PUBLISHABLE_KEY>`
- `Authorization: Bearer <USER_ACCESS_TOKEN>`

### 4.1 Upload Operation (`INSERT`, Immutable UUID Path)

1. **Generate stable UUID & canonical path locally:**
   - Resource: `courses/{courseId}/lessons/{lessonId}/{fileUuid}.{ext}`
   - Submission: `courses/{courseId}/assignments/{assignmentId}/students/{authUid}/{fileUuid}.{ext}`
   - Persist `{fileUuid}` / `storagePath` locally (e.g., Room entity + `SyncOperationEntity`) BEFORE network transfer so offline retries remain deterministic.
2. **Upload file bytes to Supabase Storage:**
   - **HTTP:**
     `POST https://<ref>.supabase.co/storage/v1/object/{bucket}/{storage_path}`
     Headers:
     - `Authorization: Bearer <user_jwt>`
     - `apikey: <publishable_key>`
     - `Content-Type: <mime_type>`
     - `x-upsert: false` *(CRITICAL: `true` / `PUT` is blocked by RLS `UPDATE` denial)*
     Body: raw binary file bytes (`<= bucket limit`).
   - **`supabase-kt`:**
     ```kotlin
     supabase.storage.from(bucket).upload(path = storagePath, data = bytes) {
         upsert = false
         contentType = ContentType.parse(mimeType)
     }
     ```
3. **Persist DB Metadata AFTER Upload Succeeds (2-Phase Commit):**
   - For faculty resource: `POST /rest/v1/lesson_resources` (or `upsert` via `postgrest-kt`) with `storage_bucket`, `storage_path`, `mime_type`, `file_name`, `file_size_bytes`, `url = "https://<ref>.supabase.co/storage/v1/object/authenticated/course-resources/$storagePath"`.
   - For student submission:
     - New submission / `LOCAL_ONLY`: `POST /rest/v1/assignment_submissions` (`SupabaseSubmissionInsertDto`) with `attachment_bucket`, `attachment_path`, `attachment_mime_type`, `attachment_size_bytes`, `attachment_name`, `attachment_url`, `client_request_id`.
     - Existing ungraded submission resubmission (`B4.1-07`): `PATCH /rest/v1/assignment_submissions?id=eq.<submission_id>` (`SupabaseSubmissionUpdateDto`) updating `attachment_*` columns to the newly uploaded `{new_file_uuid}.{ext}` path.
   - If the Storage upload succeeded (`200 OK`) or already succeeded earlier (`409 Duplicate` for the same deterministic `{fileUuid}` when retrying metadata write — see Section 8), proceed directly to Step 3 metadata write!

### 4.2 Direct Authenticated Download (Recommended for App File Downloads / Caching)

- **HTTP:**
  `GET https://<ref>.supabase.co/storage/v1/object/authenticated/{bucket}/{storage_path}`
  Headers: `Authorization: Bearer <user_jwt>`, `apikey: <publishable_key>`.
- **`supabase-kt`:**
  ```kotlin
  val bytes = supabase.storage.from(bucket).downloadAuthenticated(storagePath)
  ```
- Streams or downloads private file bytes under live RLS authorization without temporary tokens.

### 4.3 Short-Lived Signed URL Generation (For Media3 / External PDF Intent)

- **Policy:** Signed URLs are strictly ephemeral (**recommended `expiresIn = 900` seconds = 15 minutes**, maximum `3600` seconds). Android MUST **never** store signed `?token=` URLs in Room or send them to PostgreSQL (`CHECK` constraint blocks `?token=` persistence).
- **HTTP:**
  `POST https://<ref>.supabase.co/storage/v1/object/sign/{bucket}/{storage_path}`
  Headers: `Authorization: Bearer <user_jwt>`, `apikey: <publishable_key>`, `Content-Type: application/json`
  Body:
  ```json
  { "expiresIn": 900 }
  ```
- **Response (`200 OK`):**
  ```json
  {
    "signedURL": "/object/sign/{bucket}/{storage_path}?token=<jwt>"
  }
  ```
- **Full playback/download URI:** `https://<ref>.supabase.co/storage/v1` + `signedURL`.
- **`supabase-kt`:**
  ```kotlin
  val signedUrl = supabase.storage.from(bucket).createSignedUrl(
      path = storagePath,
      expiresIn = 15.minutes
  )
  ```

### 4.4 Replace Operation (Resource Update or Assignment Resubmission)

Because in-place overwrites (`x-upsert: true`, `PUT`) are denied on `storage.objects`:
1. Generate a **new** `{new_file_uuid}.{ext}` path and upload the new object (`upsert = false`).
2. `UPDATE` `lesson_resources` (or `assignment_submissions`) to reference the new `storage_path` / `attachment_path`.
3. **(Optional cleanup for resources / draft submissions):**
   - For `lesson_resources`, Faculty/Admin may then call `DELETE` on the old `storage_path`.
   - For `assignment_submissions`, once submitted, the student CANNOT `DELETE` an object previously linked to `'submitted'`/`'late'`/`'graded'`; simply point the resubmission row at the new `{new_file_uuid}.{ext}` path (note: after `UPDATE` detaches the old path, only `Admin` should purge historical objects if needed, or draft deletions are allowed before submission).

### 4.5 Delete Operation

- **HTTP:**
  `DELETE https://<ref>.supabase.co/storage/v1/object/{bucket}/{storage_path}`
  Headers: `Authorization: Bearer <user_jwt>`, `apikey: <publishable_key>`.
- **Mandatory Client Ordering:**
  1. First `DELETE` (or clear `attachment_*` / `storage_*` on) the database metadata row (`lesson_resources` or draft `assignment_submissions`) so UI never displays a dangling broken resource.
  2. Then issue `DELETE` on Storage object `{bucket}/{storage_path}`.

### 4.6 Administrative File Management

1. **List objects in a bucket (Storage API):**
   `POST https://<ref>.supabase.co/storage/v1/object/list/{bucket}`
   Body: `{ "prefix": "courses/", "limit": 100, "offset": 0, "sortBy": { "column": "created_at", "order": "desc" } }`
2. **Global file audit listing (Admin-only SQL RPC):**
   `POST https://<ref>.supabase.co/rest/v1/rpc/list_storage_objects_admin`
   Body: `{ "p_bucket_id": null, "p_limit": 100, "p_offset": 0 }`
   Returns `object_id`, `bucket_id`, `object_path`, `owner_user_id`, `size_bytes`, `mime_type`, `created_at`, `updated_at`. Rejected (`42501`) for non-Admin callers.
3. **Admin download / delete:** Admins pass `is_admin()` on both buckets (`course-resources` and `assignment-submissions`) for `SELECT`, `INSERT`, and `DELETE`.

---

## 5. Role & Authorization Matrix

| Role / Caller | `course-resources` Upload | `course-resources` Download / Sign | `course-resources` Delete | `assignment-submissions` Upload | `assignment-submissions` Download / Sign | `assignment-submissions` Delete | Any Bucket Overwrite (`PUT` / `x-upsert: true`) |
|---|---|---|---|---|---|---|---|
| `anon` (Unauthenticated) | Deny | Deny | Deny | Deny | Deny | Deny | Deny |
| `Student` (Active, Enrolled in Course) | Deny | Allow (published lessons only) | Deny | Allow (own `auth.uid()` folder, published assignment) | Allow (own files only) | Allow ONLY for unsubmitted/returned/unlinked objects; **Deny** once `'submitted'`/`'late'`/`'graded'` | Deny |
| `Student` (Not Enrolled / Cross-Course) | Deny | Deny | Deny | Deny | Deny | Deny | Deny |
| `Faculty` (`PRIMARY` / `CO_INSTRUCTOR` / Batch / Owner) | Allow (assigned courses, valid lesson) | Allow (assigned courses) | Allow (assigned courses) | Deny (cannot impersonate student) | Allow (assigned courses for grading) | Deny (cannot destroy student evidence) | Deny |
| `Faculty` (`REVIEWER`) | Deny | Allow (assigned courses) | Deny | Deny | Allow (assigned courses) | Deny | Deny |
| `Faculty` (Unassigned / Cross-Course) | Deny | Deny | Deny | Deny | Deny | Deny | Deny |
| `SUSPENDED` Account (any role) | Deny | Deny | Deny | Deny | Deny | Deny | Deny |
| `Admin` (`ACTIVE`) | Allow | Allow | Allow | Allow (existing student profile & assignment) | Allow | Allow | Deny (replace via new UUID) |

---

## 6. Expected Error Responses

| Scenario | Layer | HTTP Status | Error Payload / SQLSTATE |
|---|---|---|---|
| Unauthenticated request | Storage / PostgREST | `400` / `401` / `403` | `Unauthorized` / RLS policy violation |
| Cross-course, cross-student, `REVIEWER` write, `SUSPENDED`, or `x-upsert: true` overwrite | Storage RLS | `403` *(Storage API wraps as 400/403 with `new row violates row-level security policy` or `409 Duplicate`)* | RLS violation (`42501`) |
| Download/Sign unauthorized or non-existent object | Storage RLS | `400` / `404` | `Object not found` *(fail-closed without leaking existence)* |
| File exceeds `50 MiB` (`course-resources`) or `25 MiB` (`assignment-submissions`) | Storage Bucket Limit | `413` / `400` | `Payload too large` / `The object exceeded the maximum allowed size` |
| Disallowed MIME type (e.g., `application/x-msdownload`, `video/mp4` in submissions) | Storage Bucket Limit / DB Trigger | `415` / `400` | `mime type ... is not supported` / `22023` |
| Duplicate upload on same UUID path (`upsert = false`) | Storage Objects PK | `409` / `400` | `The resource already exists` (`Duplicate`) |
| Signed `?token=` persisted into `url` or `attachment_url` | DB Check Constraint | `400` | `23514 check_violation` |
| Path `(course_id, lesson_id / assignment_id, user_id)` mismatch or missing `storage.objects` row | DB Trigger | `400` / `403` | `42501` / `23503` / `23514` |

---

## 7. Authentication & Offline Sync / Idempotency Behavior

1. **Authentication:** Every Storage request MUST pass a valid non-expired user JWT (refreshed via `EncryptedSessionManager` / `auth-token-session`) and `BuildConfig.SUPABASE_PUBLISHABLE_KEY`. Never fall back to anonymous keys or store a static service key.
2. **Idempotent Retries on Unstable Networks:**
   - Pre-generate `{file_uuid}` once when queuing an offline upload/submission and store `{file_uuid}`, `storage_bucket`, and canonical `storage_path` locally in Room before attempting network I/O.
   - If Step 1 (`POST /storage/v1/object/...` with `x-upsert: false`) returns **`409` (`The resource already exists` / `"Duplicate"`)** for the app's own deterministic `{file_uuid}` path generated for that queued operation, verify the caller can `SELECT` / sign or inspect the object and proceed idempotently to Step 2 (PostgREST metadata `upsert` or `assignment_submissions` insert with the same `client_request_id`).
   - Do **not** generate a fresh `{file_uuid}` on transient network retries after a completed upload unless the user intentionally picks a new file or performs a resubmission/replacement.
   - Never enqueue an offline DB metadata row as `SYNCED` before its Storage object upload has returned `200 OK` (or verified `409` idempotent match) AND PostgREST metadata write has succeeded.
