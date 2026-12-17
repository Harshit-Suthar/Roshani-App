# Phase C-B: Android File Management Architecture Audit

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Branch:** `phase-c-android-files`
- **Starting Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Date:** 2026-12-17
- **Scope:** Android-only audit (zero backend/SQL/Edge Function changes)

---

## 1. Supabase SDK & Dependencies (`app/build.gradle.kts`)

- **Supabase BOM:** `io.github.jan-tennert.supabase:bom:3.5.0`
- **Installed modules:** `auth-kt`, `postgrest-kt` (`storage-kt` is **not** currently included in `app/build.gradle.kts`).
- **HTTP client:** `io.ktor:ktor-client-android:3.0.3`
- **Media playback:** `androidx.media3:media3-exoplayer:1.9.0`, `androidx.media3:media3-ui:1.9.0`
- **Persistence & background execution:** Room `2.8.5` (`room-runtime`, `room-compiler` via KSP, schema export enabled in `app/schemas/`), WorkManager `2.12.0` (`androidx.work:work-runtime-ktx`).

---

## 2. Existing Course Resource & Assignment Models

### Room Entities (`app/src/main/java/com/example/learnhub/data/phase3/Phase3Entities.kt`)
- **`LessonResourceEntity` (`lesson_resources`):**
  - `id: String` (PK, UUID), `lessonId: String`, `courseId: String`, `title: String`, `resourceType: String` (`pdf`, `document`, `video`, `link`), `url: String`, `mimeType: String?`, `sortOrder: Int`, `createdAt: Long`, `updatedAt: Long`, `syncStatus: String`.
- **`AssignmentSubmissionEntity` (`assignment_submissions`):**
  - `id: String` (PK, UUID), `assignmentId: String`, `courseId: String`, `userEmail: String`, `userId: String?`, `submissionText: String`, `attachmentUrl: String?`, `attachmentName: String?`, `status: String`, `score: Int?`, `feedback: String?`, `gradedByUserId: String?`, `submittedAt: Long`, `gradedAt: Long?`, `updatedAt: Long`, `syncStatus: String`.

### Remote DTOs (`app/src/main/java/com/example/learnhub/lms/SupabaseLmsDtos.kt`)
- `SupabaseLessonResourceDto` / `SupabaseLessonResourceWriteDto`
- `SupabaseAssignmentSubmissionDto` / `SupabaseSubmissionInsertDto` / `SupabaseSubmissionUpdateDto`

### Database Version (`app/src/main/java/com/example/learnhub/data/LearnHubDatabase.kt`)
- Current Room version: **`15`** (`MIGRATION_1_2` through `MIGRATION_14_15` registered; `8.json`–`15.json` exported).
- `sync_operations` table (`SyncOperationEntity`, added in v15) stores durable per-user offline metadata sync operations.

---

## 3. Repositories, Sync Engine & Account Isolation

- **`CurriculumRepository`** (`CurriculumAndEnrollmentRepositories.kt`):
  - `observeResourcesForLesson(lessonId)`, `addResource(...)`, `deleteResource(...)` validate authorization via `LmsAuthorization.canManageCurriculum` and HTTPS URLs via `HttpsUrlValidator`, persist to Room, and enqueue `LessonResourceSyncPayload` into `LmsSyncEnqueuer`.
- **`AssignmentRepository`** (`AssessmentAndContentRepositories.kt`):
  - `submitAssignment(...)` checks published status + active enrollment, blocks resubmission when `status == "graded"`, updates existing ungraded rows in place (preserving `id` and `submittedAt`), and enqueues `AssignmentSubmissionSyncPayload` (`isCreate` vs `UPDATE` coalescing).
- **`SyncEngine` & `CloudSyncWorker`** (`sync/SyncEngine.kt`, `sync/CloudSyncWorker.kt`, `sync/SyncServiceLocator.kt`):
  - Enforces `ownerUserId` ownership on every `SyncOperationEntity`, pauses if session is unauthenticated or `activeUid != op.ownerUserId`, cancels WorkManager on sign-out without deleting another user's pending queue, and clears account-agnostic caches via `AccountScopeStore` on account switch.
  - `CloudSyncWorker` executes on `Dispatchers.IO` with `NetworkType.CONNECTED` and exponential backoff.

---

## 4. Existing UI & Gaps Identified

1. **`CurriculumManagementScreen.kt`:** `+ Resource` dialog only accepts manual HTTPS URLs and displays `"Direct binary file upload is unavailable (Supabase Storage is not configured). Attach a validated HTTPS link instead."`
2. **`EnhancedLessonViewerScreen.kt`:** Displays `LessonResourceEntity` items with an `Open` button launching external `ACTION_VIEW` intents; has no local download progress, caching, or Storage download integration.
3. **`AssignmentsScreen.kt`:** Student submit/resubmit dialog only accepts manual HTTPS URLs (`"Direct binary file upload is unavailable..."`); faculty review section displays submission text/URL and `Grade` button, without attachment download UI.
4. **Missing Infrastructure:**
   - No `StorageFileGateway` / contract abstraction for uploads, downloads, deletions, authorized download references, and upload state queries.
   - No streaming `ContentResolver` document picker + MIME/magic-byte/size/extension validator.
   - No Room `file_transfers` queue table (with local staged file path, progress, retries, and `ownerUserId` isolation) or `WorkManager` file transfer worker.
