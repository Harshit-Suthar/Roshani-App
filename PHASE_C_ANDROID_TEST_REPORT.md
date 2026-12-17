# Phase C-B: Android Test Report

- **Branch:** `phase-c-android-files`
- **Verification Scope:** All checks executed after the final code edit (`SupabaseStorageContractConfig`, `SyncServiceLocator`, DTO/payload alignment, and `PhaseCAndroidFilesUnitTest`).

## 1. Gradle Tasks Executed

| Check | Command | Result | Notes |
|---|---|---|---|
| JVM Unit Tests | `.\gradlew.bat :app:testDebugUnitTest --console=plain` | **PASSED (81 / 81)** | 0 failures, 0 errors, 0 skipped |
| Android Lint | `.\gradlew.bat :app:lintDebug --console=plain` | **PASSED** | Reports generated in `app/build/reports/lint-results-debug.html` |
| Debug Build | `.\gradlew.bat :app:assembleDebug --console=plain` | **PASSED** | APK assembled cleanly |
| Staging Build | `.\gradlew.bat :app:assembleStaging --console=plain` | **PASSED** | Staging APK assembled cleanly |
| Instrumented Tests | `.\gradlew.bat :app:connectedDebugAndroidTest --console=plain` | **PASSED (90 / 90)** | Executed on `Medium_Phone(AVD) - 17` (`emulator-5554`); 0 failures, 0 errors, 0 skipped |

## 2. Phase C-B JVM Unit Tests (`PhaseCAndroidFilesUnitTest`: 8 / 8 Passed)

- `validateAndStageStream_acceptsValidPdfAndStagesToDisk`
- `validateAndStageStream_rejectsEmptyFile`
- `validateAndStageStream_rejectsOversizedFileAndCleansPartialStage`
- `validateAndStageStream_rejectsExtensionMimeMismatch`
- `validateAndStageStream_rejectsExecutableSignatureDisguisedAsPdf`
- `validateAndStageStream_rejectsInvalidFilenamesAndUnsupportedFormats`
- `unconfiguredStorageGateway_failsClosedWithoutHardcodedBuckets`
- `supabaseStorageContractConfig_matchesBackendContractPathsAndBuckets`

All existing JVM suites also passed (`AuthSecurityTest`: 12, `ExampleUnitTest`: 1, `Phase3CoreLearningTest`: 8, `Phase4RbacAndSecurityTest`: 5, `Phase4WorkspaceViewModelsTest`: 4, `PhaseB42DefectRemediationTest`: 8, `PhaseBRepositorySyncTest`: 2, `PhaseBSyncPoliciesAndQueueTest`: 6, `RoleAndAuthMappingTest`: 4, `SupabaseCourseCrudTest`: 11, `SupabaseCourseTest`: 6, `SupabaseEnvironmentTest`: 6).

## 3. Phase C-B Instrumented Tests (90 / 90 Passed)

- `Migration15To16Test`: **1 / 1 passed** — verifies v15 -> v16 schema validation, preservation of existing `courses` and `sync_operations` rows, `PRAGMA foreign_key_check`, and `file_transfers` DAO round-trip.
- `PhaseCAndroidFilesInstrumentedTest`: **7 / 7 passed**:
  1. `offlineQueue_preservesLocalFileAcrossRestartAndRecoversAfterRestart` (simulated process restart by closing/reopening `LearnHubDatabase`, offline failure retention, recovery on reconnect, idempotent re-run, post-upload staged file cleanup)
  2. `accountIsolation_blocksCrossUserProcessingRetryAndDeletion` (User A queue isolated from User B session, `pausedForAccountMismatch`, unauthorized retry/delete rejected)
  3. `assignmentAttachment_resubmissionPreservesSubmissionUuidAndDeleteRemovesRemote` (resubmission preserves `AssignmentSubmissionEntity.id`, multiple attachments linked cleanly, remote + local deletion verified)
  4. `curriculumManagementUi_displaysQueuedFailedUploadRetryAndRemove` (Compose UI verification of queued/failed resource card with `Retry` and `Remove` actions)
  5. `enhancedLessonViewerUi_displaysStudentDownloadButton` (Compose UI verification of student resource `Download` button)
  6. `assignmentsScreenUi_studentShowsQueuedAttachmentAndResubmit` (Compose UI verification of `Resubmit` and queued attachment filename)
  7. `assignmentsScreenUi_facultyShowsReviewSubmissionsAndDownload` (Compose UI verification of faculty `Review Submissions` and `Download` action)
- Existing migration suites updated for v16 (`Migration8To9Test`: 4/4, `Migration9To10Test`: 3/3, `Migration10To11Test`: 4/4, `Migration11To12Test`: 10/10, `Migration12To13Test`: 1/1, `Migration13To14Test`: 2/2, `Migration14To15Test`: 2/2) and all existing functional/security/sync suites (`AuthSecurityInstrumentedTest`: 3/3, `CourseDeletionCleanupTest`: 1/1, `ExampleInstrumentedTest`: 1/1, `LearningDashboardTest`: 4/4, `MigrationRuntimeFixesTest`: 6/6, `Phase4RoleAndDashboardUiTest`: 5/5, `PhaseB42RemediationInstrumentedTest`: 7/7, `PhaseBSyncInstrumentedTest`: 15/15, `RoleAccessControlTest`: 14/14) passed.

## 4. Notes & Testing Scope

- Android Storage integration (`SupabaseStorageContractConfig`, `HttpStorageFileGateway`, DTOs, sync payloads, and delete ordering) is now wired directly to `PHASE_C_ANDROID_STORAGE_CONTRACT.md` (`origin/phase-c-backend-storage`).
- Automated unit and instrumented Storage tests verify HTTP request/response handling, validation, offline queue persistence, idempotency, account isolation, and Compose UI states using `FakeStorageFileGateway` and `FakeContractConfig` (no live staging network calls are performed during automated CI/unit runs).
- System `ActivityResultContracts.OpenDocument()` picker launch is wired in `CurriculumManagementScreen` and `AssignmentsScreen`; automated instrumented tests exercise `FileValidator.stageFromContentUri` / `validateAndStageStream` and the resulting UI states directly rather than driving the external Android DocumentsUI process.
