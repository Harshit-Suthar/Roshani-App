# Phase C-B: Android File Management Implementation Report

- **Branch:** `phase-c-android-files`
- **Starting Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Scope:** Android file management, document picker & streaming validation, Room schema v16 + `MIGRATION_15_16`, WorkManager queue, UI integration, and unit/instrumented tests. Zero backend (`supabase/`) files were modified.

## 1. Architecture Summary

1. **Storage Abstraction (`app/src/main/java/com/example/learnhub/files/StorageFileGateway.kt`)**
   - `StorageFileGateway`: Interface defining `uploadFile`, `downloadFile`, `deleteFile`, `getAuthorizedDownloadReference`, and `queryUploadState` with `suspend (Float) -> Unit` progress callbacks.
   - `StorageContractConfig`: Abstraction for verified bucket names, object path builders, and canonical object URL construction.
   - `UnconfiguredStorageContractConfig` & `UnconfiguredStorageFileGateway`: Active default implementation in `SyncServiceLocator` that fails closed with `StorageErrorCode.CONTRACT_NOT_CONFIGURED` until `PHASE_C_ANDROID_STORAGE_CONTRACT.md` is published.
   - `HttpStorageFileGateway`: Ktor-based streaming implementation prepared to consume `StorageContractConfig` and authenticated Supabase user JWT tokens without embedding any privileged credentials.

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

## 2. Backend Contract Dependencies (`PHASE_C_ANDROID_STORAGE_CONTRACT.md`)

Because the backend collaborator is implementing Storage independently on `phase-c-backend-storage`, the following items remain unconfigured in `SyncServiceLocator` (`UnconfiguredStorageContractConfig`) until `PHASE_C_ANDROID_STORAGE_CONTRACT.md` is available:
- Exact private bucket names for course resources and assignment submission attachments.
- Exact Storage object path format and canonical object URL / signed URL endpoint contract.
- Server-side MIME / max-size limits if different from Android defaults (`50 MiB` / `25 MiB`).
- Metadata table column mapping / RPC contract if Storage objects require dedicated metadata table rows beyond `lesson_resources` and `assignment_submissions`.
- Idempotent overwrite/duplicate status code handling (`409` / `alreadyExisted`) on retry.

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
- Created tests: `Migration15To16Test.kt`, `PhaseCAndroidFilesUnitTest.kt`, `PhaseCAndroidFilesInstrumentedTest.kt`
- Updated migration tests for v16: `Migration8To9Test.kt`, `Migration12To13Test.kt`, `Migration13To14Test.kt`, `Migration14To15Test.kt`
- Created docs: `PHASE_C_ANDROID_AUDIT.md`, `PHASE_C_ANDROID_IMPLEMENTATION_REPORT.md`, `PHASE_C_ANDROID_TEST_REPORT.md`, `PHASE_C_ANDROID_OFFLINE_SYNC_REPORT.md`
