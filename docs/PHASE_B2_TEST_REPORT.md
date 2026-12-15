# Phase B.2 — Test & Verification Report

## Summary of Executed Checks

| Suite | Command / Target | Result | Exact Counts |
|---|---|---|---|
| **Deno type-check** | `deno check supabase/functions/**/index.ts` | **PASS** | `9/9` Edge Functions, `0` failures |
| **Deno unit tests** | `deno test --allow-env supabase/functions` | **PASS** | `28 passed | 0 failed` (`crypto_test.ts`: 4, `phase4_admin_faculty_test.ts`: 13, `security_functions_test.ts`: 11) |
| **Android JVM unit tests** | `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --console=plain` | **PASS** | `58/58` passed (`0` failures, `0` errors, `0` skipped; up from `55` in B.1) |
| **Android Lint** | `.\gradlew.bat :app:lintDebug --console=plain` | **PASS** | `0` errors, `39` warnings (`0` new warnings vs B.1) |
| **Android Debug Build** | `.\gradlew.bat :app:assembleDebug --console=plain` | **PASS** | `BUILD SUCCESSFUL` |
| **Instrumented tests (Full Suite — Final Re-run)** | `.\gradlew.bat :app:connectedDebugAndroidTest --console=plain` (`Medium_Phone(AVD) - 17`, `emulator-5554`) | **PASS** | **`72/72` passed** (`0` failures, `0` errors, `0` skipped; `BUILD SUCCESSFUL in 5m 38s`) |
| *Prior Instrumented History — Initial Full Run* | `.\gradlew.bat :app:connectedDebugAndroidTest --console=plain` (`Medium_Phone(AVD) - 17`, `emulator-5554`) | *71/72 (superseded)* | `1` failure: assertion typo in new test `b104_atomicQuizOptionsRpc_passesScope_handlesFailureAndRetry` expected `1` RPC call instead of `2` (initial failed call + manual retry). Zero production code modified. |
| *Prior Instrumented History — Targeted Re-run* | `.\gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.learnhub.PhaseBSyncInstrumentedTest --console=plain` | *PASS (superseded by full run)* | `12/12` passed (`0` failures, `0` errors, `0` skipped) after fixing only the `b104` assertion. |
| **Local PostgreSQL SQL replay** | N/A | **UNAVAILABLE** | Neither `docker` nor `psql` is installed locally |
| **GitHub Actions Dual-Path SQL CI** *(previously verified)* | `.github/workflows/database-rls-verification.yml` (Run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883), commit `3b4256a2ed67538a1efc99dc869c131cbdb1cb5d`) | **PASS** | Path A (job `152364587997`): **success**; Path B (job `152364588490`): **success** (incl. B.2 atomic quiz options RPC & idempotency re-run) |
| **Live Supabase staging integration** | N/A | **BLOCKED (Env)** | No non-production staging project configured (**B1-12**); production `kwglzrrtjukqjdwzcprn` untouched |

## Unit Test Breakdown (`app/build/test-results/testDebugUnitTest/`)

| Test Class | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| `com.example.learnhub.AuthSecurityTest` | 12 | 0 | 0 | 0 |
| `com.example.learnhub.ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `com.example.learnhub.Phase3CoreLearningTest` | 8 | 0 | 0 | 0 |
| `com.example.learnhub.Phase4RbacAndSecurityTest` | 5 | 0 | 0 | 0 |
| `com.example.learnhub.Phase4WorkspaceViewModelsTest` | 4 | 0 | 0 | 0 |
| `com.example.learnhub.PhaseBRepositorySyncTest` | 2 | 0 | 0 | 0 |
| `com.example.learnhub.PhaseBSyncPoliciesAndQueueTest` | 6 | 0 | 0 | 0 |
| `com.example.learnhub.RoleAndAuthMappingTest` | 4 | 0 | 0 | 0 |
| `com.example.learnhub.SupabaseCourseCrudTest` | 10 | 0 | 0 | 0 |
| `com.example.learnhub.SupabaseCourseTest` | 6 | 0 | 0 | 0 |
| **Total** | **58** | **0** | **0** | **0** |

## New Phase B.2 Regression Coverage

### JVM Unit Tests
- `PhaseBSyncPoliciesAndQueueTest.parseIsoToEpochMs_handlesUtcZAndPostgresOffsetTimestamps` — verifies `Z`, `+00:00`, `+05:30`, microseconds, blank, and invalid timestamps (**B2-A1**).
- `Phase4WorkspaceViewModelsTest.adminViewModel_disposeCancelsScopeAndAvoidsDuplicateCollectors` — verifies repeated `configureActor` avoids duplicate collectors, sign-out clears state and cancels observation, and `dispose()` cancels coroutine scope cleanly (**B1-10**).
- `Phase4WorkspaceViewModelsTest.facultyViewModel_disposeCancelsScopeSafely` — verifies `dispose()` cancels coroutine scope cleanly (**B1-10**).

### Android Instrumented Tests (`PhaseBSyncInstrumentedTest`)
- `b104_atomicQuizOptionsRpc_passesScope_handlesFailureAndRetry` — verifies `quizId`/`courseId`/`options` scope forwarding, permanent failure on `false` return (`quiz_questions.syncStatus = SYNC_FAILED`), manual retry call count (`2` total calls), and `SYNCED` recovery (**B1-04**).
- `b105_offlineCreateDeleteCoalescing_handlesAllEdgeCasesAndOwnerIsolation` — verifies never-attempted `CREATE + DELETE` cancels outright without `scheduleImmediate()`, `CREATE + UPDATE + DELETE` cancels cleanly, cross-user isolation protects User A's pending `CREATE`, already-attempted `RETRY_SCHEDULED` `CREATE + DELETE` converts to `DELETE`, in-flight `PROCESSING` `CREATE + DELETE` preserves `PROCESSING` and queues `DELETE`, `UPDATE + UPDATE` keeps original `baseUpdatedAt`, and `UPDATE + DELETE` replaces with `DELETE` (**B1-05**).
- `b106_courseDaoMutations_updateRoomTimestampConsistently_andPreserveNullServerTimestamp` — verifies `updateCourseDetailsById`, `archiveCourse`, and `restoreCourse` persist `updatedAt`, `updatedAt = null` preserves prior timestamp without fabricating local time, and chained enqueue keeps prior `baseUpdatedAt` (**B1-06**).
- `b109_markEntitySyncFailed_updatesAllSupportedEntities_andRespectsOwnershipAndRetryability` — verifies `SYNC_FAILED` across all 11 supported entities (`COURSE_SECTION`, `LESSON`, `LESSON_RESOURCE`, `QUIZ`, `QUIZ_QUESTION`, `QUIZ_ATTEMPT`, `ASSIGNMENT`, `ASSIGNMENT_SUBMISSION`, `ENROLLMENT`, `LESSON_PROGRESS`, `ANNOUNCEMENT`), `ownerEmail` isolation on `ASSIGNMENT_SUBMISSION`, and non-marking of retryable transient failures (**B1-09**).

## Final Instrumented Test Breakdown (`TEST-Medium_Phone(AVD) - 17.xml`)

| Test Class | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| `com.example.learnhub.AuthSecurityInstrumentedTest` | 3 | 0 | 0 | 0 |
| `com.example.learnhub.CourseDeletionCleanupTest` | 1 | 0 | 0 | 0 |
| `com.example.learnhub.ExampleInstrumentedTest` | 1 | 0 | 0 | 0 |
| `com.example.learnhub.LearningDashboardTest` | 4 | 0 | 0 | 0 |
| `com.example.learnhub.Migration10To11Test` | 4 | 0 | 0 | 0 |
| `com.example.learnhub.Migration11To12Test` | 10 | 0 | 0 | 0 |
| `com.example.learnhub.Migration12To13Test` | 1 | 0 | 0 | 0 |
| `com.example.learnhub.Migration13To14Test` | 2 | 0 | 0 | 0 |
| `com.example.learnhub.Migration14To15Test` | 2 | 0 | 0 | 0 |
| `com.example.learnhub.Migration8To9Test` | 4 | 0 | 0 | 0 |
| `com.example.learnhub.Migration9To10Test` | 3 | 0 | 0 | 0 |
| `com.example.learnhub.MigrationRuntimeFixesTest` | 6 | 0 | 0 | 0 |
| `com.example.learnhub.Phase4RoleAndDashboardUiTest` | 5 | 0 | 0 | 0 |
| `com.example.learnhub.PhaseBSyncInstrumentedTest` | 12 | 0 | 0 | 0 |
| `com.example.learnhub.RoleAccessControlTest` | 14 | 0 | 0 | 0 |
| **Total** | **72** | **0** | **0** | **0** |

## Honest Caveats & Test History
- The initial full instrumented run (`71/72`) failed solely on an incorrect expected RPC call count (`1` instead of `2`) in the new `b104_atomicQuizOptionsRpc_passesScope_handlesFailureAndRetry` test. After fixing only that assertion (zero production code changes), the targeted `PhaseBSyncInstrumentedTest` suite passed `12/12`, and the subsequent complete full-suite run passed **`72/72`** (`0` failures, `0` errors, `0` skipped, `BUILD SUCCESSFUL in 5m 38s`).
- Deno checks/tests, JVM unit tests, Android lint, debug APK build, and GitHub Actions CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) were previously verified and were not re-run in this documentation/instrumented-verification pass.
- New SQL migration `20261217000001_phase_b2_atomic_quiz_options.sql` could not be executed locally because Docker and `psql` are absent; it was verified on ephemeral PostgreSQL via GitHub Actions CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) (Path A & Path B both **success**).
- Note: documentation-only commits recording CI and full-suite test results do not alter SQL/workflow paths and do not re-trigger the path-filtered SQL workflow.
