# Phase B — Verification & Test Report

## Summary Matrix

| Suite | Environment | Result | Notes |
|---|---|---|---|
| Backend SQL Dual-Path & Idempotency | GitHub Actions CI run `49475001411` (`91ea1717ed370341633c09bd572ae663672e396f`) | **PASS (`completed / success`)** | Path A fresh replay + Path B legacy upgrade + consecutive idempotency rerun + Phase 3/4/A2/B SQL checks |
| Deno Edge Function Tests | Local (`deno 2.9.9`) | **28 passed / 0 failed** (`765ms`) | `crypto_test.ts` (4), `phase4_admin_faculty_test.ts` (13), `security_functions_test.ts` (11) |
| Android Unit Tests (`:app:testDebugUnitTest --rerun-tasks`) | Local JVM | **55 / 55 passed** (0 fail, 0 err, 0 skip) | Zero production/unit code changed after this run |
| Android Lint (`:app:lintDebug`) | Local Gradle | **0 errors, 39 warnings** | Same warning count as Phase A2 (0 new warnings) |
| Android Debug Build (`:app:assembleDebug`) | Local Gradle | **BUILD SUCCESSFUL** | Verified with Room v15 schema export (`15.json`) |
| Android Instrumented Tests (`:app:connectedDebugAndroidTest`) | `Medium_Phone(AVD) - 17` (`emulator-5554`) | **67 / 67 passed** (0 fail, 0 err, 0 skip) | Full regression including v14→v15, v12→v15, and all 7 Phase B sync tests |
| Live Supabase Integration Test | Staging / Production | **NOT RUN** | Production (`kwglzrrtjukqjdwzcprn`) is intentionally untouched and un-migrated |

## Android Unit Test Breakdown (55 / 55)

- `AuthSecurityTest`: 12 passed
- `ExampleUnitTest`: 1 passed
- `Phase3CoreLearningTest`: 8 passed
- `Phase4RbacAndSecurityTest`: 5 passed
- `Phase4WorkspaceViewModelsTest`: 2 passed
- `PhaseBRepositorySyncTest`: 2 passed
  - `allSevenModules_enqueueDurableSyncOpsWithCorrectOwnershipAndRejectUnauthorized`
  - `enrollmentStaffApproval_enqueuesWithStaffOwnerAndTargetUserId`
- `PhaseBSyncPoliciesAndQueueTest`: 5 passed (backoff bounds, payload secret redaction, retry classification, optimistic timestamp conflict checks, monotonic progress merge)
- `RoleAndAuthMappingTest`: 4 passed
- `SupabaseCourseCrudTest`: 10 passed
- `SupabaseCourseTest`: 6 passed

## Android Instrumented Test Breakdown (67 / 67)

- `AuthSecurityInstrumentedTest`: 3 passed
- `CourseDeletionCleanupTest`: 1 passed
- `ExampleInstrumentedTest`: 1 passed
- `LearningDashboardTest`: 4 passed
- `Migration8To9Test`: 4 passed *(updated to include `MIGRATION_14_15`)*
- `Migration9To10Test`: 3 passed
- `Migration10To11Test`: 4 passed
- `Migration11To12Test`: 10 passed *(fixed teardown race in `admin_canAccessLegacyReconciliation_viaNavigationRoute`)*
- `Migration12To13Test`: 1 passed *(updated to include `MIGRATION_14_15`)*
- `Migration13To14Test`: 2 passed *(updated to include `MIGRATION_14_15`)*
- `Migration14To15Test`: 2 passed *(v14→v15 and v12→v15 with `PRAGMA foreign_key_check`)*
- `MigrationRuntimeFixesTest`: 6 passed
- `Phase4RoleAndDashboardUiTest`: 5 passed
- `PhaseBSyncInstrumentedTest`: 7 passed
  - `offlineQueue_coalescesEdits_recoversStuckProcessing_andSyncsWhenOnline`
  - `retryClassification_transientRetriesWithBackoff_andPermanentFailsWithoutLoop`
  - `accountIsolation_logoutPauses_andUserBNeverExecutesUserAQueue`
  - `conflictDetection_preservesServerSnapshot_andUseServerResolutionWorks`
  - `idempotentQuizAndSubmissionRetries_neverDuplicate`
  - `pullCloudState_skipsUnresolvedLocalEdits_andMergesProgressMonotonically`
  - `workManager_enqueuesConnectedUniqueSyncWorker`
- `RoleAccessControlTest`: 14 passed

## Issues Encountered & Fixed During Verification

1. **Older Room migration tests missing `MIGRATION_14_15`:** After bumping `LearnHubDatabase` to v15, `Migration8To9Test`, `Migration12To13Test`, and `Migration13To14Test` threw `A migration from X to 15 was required but not found`. Added `LearnHubDatabase.MIGRATION_14_15` to all three test suites.
2. **Compose teardown race in `Migration11To12Test#admin_canAccessLegacyReconciliation_viaNavigationRoute`:** `AdminWorkspaceViewModel.configureActor` triggered local Room fallback query `getAuditLogsOnce()` on `Dispatchers.IO` while the test closed `adminDb` immediately after asserting `"Legacy Reconciliation"`. Added `composeRule.waitForIdle()` + settle wait before closing `adminDb`.
3. **Existing unit test fakes:** Updated `Phase4TestFakes.kt` and `SupabaseCourseCrudTest.kt` for newly added DAO methods (`updateCloudCourseMetadata` optional Phase 3 fields, `getAllCoursesOnce`, Announcement `remoteId` helpers).
4. **PostgREST duplicate-key fallback:** Added `"23505" in lower || "duplicate key" in lower` classification in `RetryClassifier` so both direct `PostgrestRestException` and wrapped duplicate exceptions classify as `DUPLICATE`.
5. **Note on CI trigger paths:** `.github/workflows/database-rls-verification.yml` runs on changes under `supabase/**` or the workflow file itself. Subsequent commits touching only Android code and docs do not re-trigger it; SQL verification remains anchored at CI run `49475001411` (`91ea1717ed370341633c09bd572ae663672e396f`).
