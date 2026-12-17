# Phase C-B: Android File Management Implementation Report

- **Branch:** `phase-c-android-files`
- **Starting Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Scope:** Android file management, document picker & streaming validation, Room schema v16 + `MIGRATION_15_16`, WorkManager queue, UI integration, and unit/instrumented tests. Zero backend (`supabase/`) files were modified.

## 1. Architecture Summary

1. **Storage Abstraction (`app/src/main/java/com/example/learnhub/files/StorageFileGateway.kt`)**
   - `StorageFileGateway`: Interface defining `uploadFile`, `downloadFile`, `deleteFile`, `getAuthorizedDownloadReference`, and `queryUploadState` with `suspend (Float) -> Unit` progress callbacks.
   - `StorageContractConfig` & `SupabaseStorageContractConfig`: Wired in `SyncServiceLocator` to the verified backend contract (`PHASE_C_ANDROID_STORAGE_CONTRACT.md` on `origin/phase-c-backend-storage`):
     - `course-resources` (`courses/{courseId}/lessons/{lessonId}/{fileUuid}.{ext}`, max `50 MiB`)
     - `assignment-submissions` (`courses/{courseId}/assignments/{assignmentId}/students/{studentId}/{fileUuid}.{ext}`, max `25 MiB`)
     - Canonical authenticated object URLs without `?token=` persistence.
   - `HttpStorageFileGateway`: Active implementation in `SyncServiceLocator` using Ktor streaming, `x-upsert: false`, `409 Duplicate` idempotent retry handling, and authenticated Supabase user JWT tokens without embedding any privileged credentials.

2. **File Selection & Streaming Validation (`app/src/main/java/com/example/learnhub/files/FileSelectionAndValidation.kt`)**
   - `FileValidationPolicy`: Enforces size limits (`50 MiB` for `COURSE_RESOURCE`, `25 MiB` for `ASSIGNMENT_ATTACHMENT`) and allowed MIME-to-extension mappings.
   - `FileValidator.stageFromContentUri` / `validateAndStageStream`: Streams in 8 KB chunks to app-private staging storage (never loading large files into memory), rejects 0-byte files, oversized files, invalid filenames (`..`, slashes, control characters), MIME/extension mismatches, and executable magic-byte signatures (`MZ`, `\x7FELF`, Mach-O).

3. **Room & WorkManager Queue (`FileTransferEntities.kt`, `FileTransferWorker.kt`, `FileTransferManager.kt`)**
   - `LearnHubDatabase` bumped from v15 to **v16** with `file_transfers` table (`FileTransferEntity`, `FileTransferDao`) and `MIGRATION_15_16` (preserving all existing tables and rows; KSP schema exported to `app/schemas/com.example.learnhub.data.LearnHubDatabase/16.json`).
   - `FileTransferWorker`: CoroutineWorker executing `FileTransferManager.processPendingUploads(expectedOwnerUserId)` on `Dispatchers.IO` with `NetworkType.CONNECTED` constraints and unique work name `learnhub_file_transfer_<uid>`.
   - `FileTransferManager`: Enforces strict `ownerUserId` account isolation, idempotent UUID-keyed uploads, backoff retries (`BackoffCalculator`), metadata linking to `LessonResourceEntity` / `AssignmentSubmissionEntity` + `LmsSyncEnqueuer`, submission UUID preservation on resubmission, local file cleanup only after confirmed upload, and `onUserSignedIn` / `onUserSignedOut` lifecycle hooks.

4. **UI Integration**
   - `CurriculumManagementScreen.kt`: Faculty `OpenDocument` picker (`Attach File`), streaming validation feedback, inline resource upload status (`QUEUED`, `UPLOADING`, `RETRY_SCHEDULED`, `FAILED`, `UPLOADED`, `SYNCED`), progress bar, `Retry`, and `Remove`.
   - `EnhancedLessonViewerScreen.kt`: Student `Download` / `Re-download` button (supporting both `FileTransferEntity` metadata and Supabase Storage URLs via `parseStorageUrlReference`), progress bar, error/empty states, and HTTPS fallback.
   - `AssignmentsScreen.kt`: Student `OpenDocument` attachment picker (`Attach File`) supporting multiple staged attachments while preserving the existing `AssignmentSubmissionEntity.id` on resubmission; per-attachment upload status/progress/`Retry`/`Remove`; faculty `Review Submissions` attachment display and `Download` action with progress and error feedback.
   - `MainActivity.kt`: Wires `SyncServiceLocator.fileTransferManager` into `CurriculumManagementScreen`, `EnhancedLessonViewerScreen`, `AssignmentsScreen`, `LaunchedEffect(currentSupabaseUserId, normalizedUserEmail)` (`fileTransferManager.onUserSignedIn`), and sign-out (`fileTransferManager.onUserSignedOut()`).

## 2. Backend Contract Integration (`PHASE_C_ANDROID_STORAGE_CONTRACT.md`)

Adapted to `PHASE_C_ANDROID_STORAGE_CONTRACT.md` (published on `origin/phase-c-backend-storage` without merging branches or modifying `supabase/`):
- `SupabaseStorageContractConfig` + `HttpStorageFileGateway` wired in `SyncServiceLocator.kt`.
- `SupabaseLessonResourceWriteDto` & `LessonResourceSyncPayload` updated with `storage_bucket`, `storage_path`, `file_name`, `file_size_bytes`.
- `SupabaseSubmissionInsertDto`, `SupabaseSubmissionUpdateDto`, & `AssignmentSubmissionSyncPayload` updated with `attachment_bucket`, `attachment_path`, `attachment_mime_type`, `attachment_size_bytes`.
- `CurriculumManagementScreen.kt` delete flow updated to delete DB metadata (`lesson_resources`) prior to deleting the Storage object.

## 3. Files Created or Modified

- Created: `app/src/main/java/com/example/learnhub/files/StorageFileGateway.kt`
- Created: `app/src/main/java/com/example/learnhub/files/FileSelectionAndValidation.kt`
- Created: `app/src/main/java/com/example/learnhub/files/FileTransferEntities.kt`
- Created: `app/src/main/java/com/example/learnhub/files/FileTransferWorker.kt`
- Created: `app/src/main/java/com/example/learnhub/files/FileTransferManager.kt`
- Modified: `app/src/main/java/com/example/learnhub/data/LearnHubDatabase.kt` (v16, `MIGRATION_15_16`)
- Exported: `app/schemas/com.example.learnhub.data.LearnHubDatabase/16.json`
- Modified: `app/src/main/java/com/example/learnhub/sync/SyncServiceLocator.kt`
- Modified: `app/src/main/java/com/example/learnhub/ui/lms/CurriculumManagementScreen.kt`
- Modified: `app/src/main/java/com/example/learnhub/ui/lms/EnhancedLessonViewerScreen.kt`
- Modified: `app/src/main/java/com/example/learnhub/ui/lms/AssignmentsScreen.kt`
- Modified: `app/src/main/java/com/example/learnhub/MainActivity.kt`
- Modified: `app/src/main/java/com/example/learnhub/lms/SupabaseLmsDtos.kt`, `app/src/main/java/com/example/learnhub/sync/SyncPayloads.kt`, `app/src/main/java/com/example/learnhub/sync/SyncEngine.kt`
- Created tests: `Migration15To16Test.kt`, `PhaseCAndroidFilesUnitTest.kt`, `PhaseCAndroidFilesInstrumentedTest.kt`
- Updated migration tests for v16: `Migration8To9Test.kt`, `Migration12To13Test.kt`, `Migration13To14Test.kt`, `Migration14To15Test.kt`
- Created docs: `PHASE_C_ANDROID_AUDIT.md`, `PHASE_C_ANDROID_IMPLEMENTATION_REPORT.md`, `PHASE_C_ANDROID_TEST_REPORT.md`, `PHASE_C_ANDROID_OFFLINE_SYNC_REPORT.md`
