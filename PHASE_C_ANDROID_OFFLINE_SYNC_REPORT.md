# Phase C-B: Android Offline File Synchronization Report

- **Branch:** `phase-c-android-files`
- **Components:** `FileTransferEntity`, `FileTransferDao`, `FileTransferManager`, `FileTransferWorker`, `FileTransferSchedulerImpl`, `SyncServiceLocator`

## 1. Durable Queue & Process-Death Recovery

- Binary files are **never** stored in Room. `FileValidator` streams user-selected `content://` URIs in 8 KB chunks into app-private staging files (`filesDir/staged_uploads/<ownerUserId>/<fileUuid>.<ext>`).
- `FileTransferEntity` (Room table `file_transfers` in `LearnHubDatabase` v16) persists:
  - `id` (stable UUID = `fileUuid`), `ownerUserId`, `ownerEmail`
  - `scopeType` (`COURSE_RESOURCE` or `ASSIGNMENT_ATTACHMENT`), `courseId`, `targetEntityId`, `linkedRecordId`
  - `localFilePath`, `originalFileName`, `mimeType`, `fileExtension`, `fileSizeBytes`
  - `storageBucket`, `storagePath`, `remoteReferenceUrl`
  - `status` (`QUEUED`, `UPLOADING`, `RETRY_SCHEDULED`, `UPLOADED`, `SYNCED`, `FAILED`, `CANCELLED`)
  - `progress`, `retryCount`, `maxRetries`, `nextAttemptAt`, `lastErrorMessage`
- `FileTransferWorker` is scheduled via WorkManager (`ExistingWorkPolicy.REPLACE` keyed by `learnhub_file_transfer_<uid>`) with `NetworkType.CONNECTED`. On sign-in / app launch (`MainActivity`), `fileTransferManager.onUserSignedIn(uid)` schedules immediate WorkManager execution if due uploads exist for that user.

## 2. Idempotency & Duplicate Prevention

- Each staged file receives a single UUID (`fileUuid`) at selection time, used as both `FileTransferEntity.id` and the Storage object filename component.
- `FileTransferManager.processPendingUploads(expectedOwnerUserId)` queries only `ACTIONABLE_UPLOADS` (`QUEUED`, `RETRY_SCHEDULED`) where `nextAttemptAt <= now`.
- Already `UPLOADED` or `SYNCED` transfers are never re-uploaded.
- On `ASSIGNMENT_ATTACHMENT` resubmission, `enqueueAssignmentAttachmentUpload` looks up `getLatestSubmissionForAssignmentAndUserOnce(assignmentId, cleanEmail)` and reuses the existing `AssignmentSubmissionEntity.id`, preventing duplicate submission rows across retries, multiple attachments, and restarts.
- Local staged files are retained across `RETRY_SCHEDULED` and `FAILED` states and deleted **only** after upload confirmation (`UPLOADED` / `SYNCED`) or explicit user cancellation (`cancelOrDeleteTransfer`).

## 3. Account Isolation

- Every `FileTransferEntity` is scoped by `ownerUserId`.
- Before and during `processPendingUploads`, `FileTransferManager` checks `sessionProvider.isAuthenticated()` and `sessionProvider.currentUserId() == expectedOwnerUserId`. On mismatch, execution immediately halts (`pausedForAccountMismatch = true`) without touching another user's queued files.
- `retryTransfer` and `cancelOrDeleteTransfer` enforce `existing.ownerUserId == ownerUserId.trim()`, returning `LmsErrorCode.UNAUTHORIZED` on cross-account access.
- `onUserSignedOut()` cancels active `FileTransferWorker` jobs while preserving all users' Room `file_transfers` rows and local staged files for future sign-in recovery.

## 4. Retry & Failure Preservation

- When `UnconfiguredStorageContractConfig` is active (`isConfigured == false`), uploads transition cleanly to `RETRY_SCHEDULED` with `BackoffCalculator.nextDelayMs(retryCount)` and retain local staged files.
- Transient network/server errors (`StorageGatewayResult.Failure(retryable = true)`) increment `retryCount` and schedule backoff retries until `maxRetries` is reached, then transition to `FAILED` while preserving `lastErrorMessage` and the staged file so the user can tap `Retry` in the UI.
- Non-retryable failures (`UNAUTHORIZED`, `VALIDATION`, missing local file) transition to `FAILED` with diagnostic `lastErrorMessage` preserved for UI display.
