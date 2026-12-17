# Phase C-B: Android Test Report

- **Branch:** `integration/phase-c-storage` (merged from `phase-c-android-files`)
- **Base Commit:** `8a28bdb784f7c24467f74b9dcec6e845952e1778`
- **Android Source Commit:** `0c8d217`
- **Final Commit:** `f4abec2`
- **Verification Scope:** Executed JVM unit tests, Android instrumented tests (API 34), Room v16 migration, and live staging E2E tests.

## 1. Test Suite Summary & Categorization

| Category | Suite / Command | Scope / Description | Result |
|---|---|---|---|
| **JVM Unit Tests** | `.\gradlew.bat :app:testDebugUnitTest` | Unit validation of file signatures, magic bytes, extension matching, contract config | **PASSED (81 / 81)** |
| **Android Fake-Gateway Tests** | `FileTransferManagerTest` | Simulated offline queueing, validation, error retries, and account isolation | **PASSED (8 / 8)** |
| **Android Instrumented Tests** | `connectedDebugAndroidTest` | Room v16 migration (`Migration15To16Test`), WorkManager integration, UI state tests | **PASSED (90 / 90)** |
| **Android Live Staging E2E Tests** | Live App on Staging (`jnkvtexlalmgmgmjnvec`) | Student A submission, attachment staging, WorkManager live upload (`SYNCED`), in-place update | **PASSED** |

## 2. Phase C-B JVM Unit Tests (`PhaseCAndroidFilesUnitTest`: 8 / 8 Passed)

- `validateAndStageStream_acceptsValidPdfAndStagesToDisk`
- `validateAndStageStream_rejectsEmptyFile`
- `validateAndStageStream_rejectsOversizedFileAndCleansPartialStage`
- `validateAndStageStream_rejectsExtensionMimeMismatch`
- `validateAndStageStream_rejectsExecutableSignatureDisguisedAsPdf`
- `validateAndStageStream_rejectsInvalidFilenamesAndUnsupportedFormats`
- `unconfiguredStorageGateway_failsClosedWithoutHardcodedBuckets`
- `supabaseStorageContractConfig_matchesBackendContractPathsAndBuckets`

All existing JVM suites passed (`AuthSecurityTest`: 12, `ExampleUnitTest`: 1, `Phase3CoreLearningTest`: 8, `Phase4RbacAndSecurityTest`: 5, `Phase4WorkspaceViewModelsTest`: 4, `PhaseB42DefectRemediationTest`: 8, `PhaseBRepositorySyncTest`: 2, `PhaseBSyncPoliciesAndQueueTest`: 6, `RoleAndAuthMappingTest`: 4, `SupabaseCourseCrudTest`: 11, `SupabaseCourseTest`: 6, `SupabaseEnvironmentTest`: 6).

## 3. Phase C-B Instrumented Tests (90 / 90 Passed)

- `Migration15To16Test`: **1 / 1 passed** — verifies v15 -> v16 schema validation, preservation of existing `courses` and `sync_operations` rows, `PRAGMA foreign_key_check`, and `file_transfers` DAO round-trip.
- `PhaseCAndroidFilesInstrumentedTest`: **7 / 7 passed**:
  1. `offlineQueue_preservesLocalFileAcrossRestartAndRecoversAfterRestart` (simulated process restart, offline failure retention, recovery on reconnect, idempotent re-run, post-upload staged file cleanup)
  2. `accountIsolation_blocksCrossUserProcessingRetryAndDeletion` (User A queue isolated from User B session, `pausedForAccountMismatch`, unauthorized retry/delete rejected)
  3. `assignmentAttachment_resubmissionPreservesSubmissionUuidAndDeleteRemovesRemote` (resubmission preserves `AssignmentSubmissionEntity.id`, multiple attachments linked cleanly, remote + local deletion verified)
  4. `curriculumManagementUi_displaysQueuedFailedUploadRetryAndRemove` (Compose UI verification of queued/failed resource card with `Retry` and `Remove` actions)
  5. `enhancedLessonViewerUi_displaysStudentDownloadButton` (Compose UI verification of student resource `Download` button)
  6. `assignmentsScreenUi_studentShowsQueuedAttachmentAndResubmit` (Compose UI verification of `Resubmit` and queued attachment filename)
  7. `assignmentsScreenUi_facultyShowsReviewSubmissionsAndDownload` (Compose UI verification of faculty `Review Submissions` and `Download` action)

## 4. Live Staging Verification Results
- **Resubmission In-Place Update:** Confirmed single-row in-place update for Student A submission (`COUNT: 1`, `id: 275c51b1-c226-4697-a341-ca3bc0a94e3f`, `updatedAt: 1797500568566`).
- **WorkManager Live Recovery:** Attachment state transitioned to `SYNCED` on live staging server (`https://jnkvtexlalmgmgmjnvec.supabase.co`).
- **Staging Cleanup:** All synthetic test data removed cleanly.
