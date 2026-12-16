# Phase B.4.2 Test Report

- **Branch:** `phase-b4-2-final-defect-remediation`
- **Base Commit:** `74f652dcb559b4a229ce5a50ff13259e9f46f370`
- **Staging Project:** `jnkvtexlalmgmgmjnvec` (production `kwglzrrtjukqjdwzcprn` untouched)

## 1. Android Build, Lint & JVM Unit Tests

Command:
`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleStaging --console=plain` (after `excludedCourseIds` launch-sync fix)

| Check | Result | Details |
|---|---|---|
| `:app:testDebugUnitTest` | **PASS** | `73` tests, `0` failures, `0` errors, `0` skipped across `12` test suites (includes `PhaseB42DefectRemediationTest`: 8 tests, plus new `SupabaseCourseCrudTest#syncCoursesToRoom_skipsExcludedCourseIdsWithoutStoppingPagination`) |
| `:app:lintDebug` | **PASS** | `0` errors, `39` warnings (`app/build/reports/lint-results-debug.sarif`) |
| `:app:assembleDebug` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` (`21,888,211` bytes, prior to `excludedCourseIds` fix) |
| `:app:assembleStaging` | **PASS** | `app/build/outputs/apk/staging/app-staging.apk` (`21,264,870` bytes, includes `excludedCourseIds` fix) |

## 2. Android Instrumented Tests (`Medium_Phone` AVD, API 37, `-gpu swiftshader_indirect`)

| Run | Scope | Result | Details |
|---|---|---|---|
| Run 1 | Full `:app:connectedDebugAndroidTest` | `75/76` suites passed (`75/75` existing tests PASS) | `PhaseB42RemediationInstrumentedTest` failed initialization (`b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` returned `SemanticsNodeInteraction` instead of `Unit`). |
| Run 2 | `PhaseB42RemediationInstrumentedTest` (after JUnit4 void fix) | `6/7` PASS | `b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` timed out waiting for async Room `Flow` emission before `assertIsDisplayed()`. |
| Run 3 | `PhaseB42RemediationInstrumentedTest#b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` (after `waitUntil`) | `1/1` PASS | `36.039s`, `0` failures, `0` errors. |
| Run 4 (Single-Pass) | Full `:app:connectedDebugAndroidTest` (after `Phase4RoleAndDashboardUiTest` `RuleChain` teardown fix) | **`82/82` PASS** | **`BUILD SUCCESSFUL in 5m 19s` (`failures=0 errors=0 skipped=0`)**, including `Phase4RoleAndDashboardUiTest: 5/5`, `PhaseB42RemediationInstrumentedTest: 7/7`, `PhaseBSyncInstrumentedTest: 15/15`, `RoleAccessControlTest: 14/14`. Note: executed prior to the 2-file `excludedCourseIds` launch-sync fix in `SupabaseCourseRepository.kt` / `MainActivity.kt`, which was subsequently verified by JVM unit test (`73/73`) and live staging UI acceptance (`B4.1-10`). |

Single-pass full instrumented suite verified: **82/82 Android instrumented tests passed** in Run 4.

## 2b. Live Staging UI Acceptance (`com.example.learnhub.staging` vs `jnkvtexlalmgmgmjnvec`)

| Defect ID | Scenario | Result | Observed Evidence |
|---|---|---|---|
| `B4.1-04` | System Back navigation across nested routes and dialogs | **PASS** | `details` → Back → `catalogue`; Assignment Submit `AlertDialog` → Back → closed dialog, stayed on `Assignments`; `Assignments` → `Course Lessons` → `Course Details` → `Catalogue` → `My Dashboard`. |
| `B4.1-07` | Assignment submit, force-stop cold restart, resubmit as `stu_a` | **PASS** | Submitted `B42_Live_Answer_V1` (`SUBMISSION_COUNT=1`, `id=0af6a8f5-d419-424e-a086-7a7c6d830e1b`, `status=submitted`). Cold relaunch (`TotalTime=3823ms`) showed `Your status: SUBMITTED`, `Resubmit` button, prefilled `B42_Live_Answer_V1`. Appended `_V2` and resubmitted → `"Assignment resubmitted."`, staging REST still **`SUBMISSION_COUNT=1`** with same UUID and `submission_text=B42_Live_Answer_V1_V2`. |
| `B4.1-08` | Offline cold launch without logout + direct switch `stu_a` → `stu_b` | **PASS** | As `stu_a`, Notifications showed `3 unread updates` (including `B4.1 Course Update`). Disabled Wi-Fi + mobile data, force-stopped without Logout, cold relaunched (`TotalTime=3867ms`) → failed closed to `LOGIN`. Re-enabled network and signed in directly as `stu_b` → `Enrolled: 0`, `Notifications (2 unread)`, `B4.1 Course Update` NOT visible. |
| `B4.1-10` | Offline course edit, server PATCH, relaunch conflict detection & UI resolution as `admin` | **PASS** | First run caught launch-sync overwrite bug (`MainActivity.kt` called `syncCoursesToRoom` without excluding unresolved course IDs). After adding `excludedCourseIds` filter and reinstalling with `adb install -r` (preserving `PENDING` `COURSE` `UPDATE` row for `B4.1 Live UI Course_SERVER_LOCAL`): relaunch preserved local title in Room, transitioned `sync_operations` row to `CONFLICT`, showed banner `"1 course sync conflict(s) require manual resolution before changes can finish syncing."`, `"Sync Conflict"` badge, and `"Resolve Conflict"` dialog comparing `B4.1 Live UI Course_SERVER_LOCAL` vs `B4.1 Live UI Course_SERVER_V2`. **`Keep Unresolved`** retained conflict state; **`Use Server Version`** showed `"Applied server version for course."`, updated title to `B4.1 Live UI Course_SERVER_V2`, cleared badge/button, transitioned Room `sync_operations` row to `SYNCED`, and persisted across force-stop + cold restart (`TotalTime=7053ms`, `Status: ok`). |

### New Instrumented Tests (`PhaseB42RemediationInstrumentedTest`)
- `b42_08_onUserSignedIn_differentUserClearsCachesAndSyncedAnnouncements_preservesQueueAndSameUserCache` — PASS (`9.456s`)
- `b42_08_lmsAnnouncementsScreen_blankUserIdFailsClosed` — PASS (`9.281s`)
- `b42_07_offlineResubmit_coalescesIntoSingleCreateAndSyncedResubmitCoalescesUpdates` — PASS (`18.839s`)
- `b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` — PASS (`36.039s` on targeted re-run)
- `b42_10_courseManagementScreen_conflictBadgeComparisonAndExplicitResolutionActions` — PASS (`41.504s`)
- `b42_10_courseManagementScreen_malformedSnapshotDisablesUseServerSafely` — PASS (`14.527s`)
- `b42_10_resolveConflictUseServerAndRetryLocal_persistInRoom` — PASS (`8.506s`)

## 3. Cold-Start ANR Check (`B4.1-09`)

Target: `com.example.learnhub.staging/com.example.learnhub.MainActivity` on `Medium_Phone` (`-gpu swiftshader_indirect`), using `am force-stop` + `am start -W -S`.

| Run | Status | TotalTime | WaitTime |
|---|---|---|---|
| Cold Start 1 (first post-install) | `timeout` | — | `10857ms` |
| Cold Start 2 | `ok` | `7496ms` | `7518ms` |
| Cold Start 3 | `ok` | `7119ms` | `7126ms` |
| Cold Start 4 | `ok` | `7970ms` | `7975ms` |
| Cold Start 5 | `ok` | `7351ms` | `7358ms` |

Logcat check (`adb logcat -d -s ActivityManager:E AndroidRuntime:E` filtered for `ANR|FATAL|learnhub`): **`ANR_CRASH_HITS=0`**.

## 4. Deno Edge Function Checks

| Command | Result | Details |
|---|---|---|
| `deno check` (non-test `.ts` files in `supabase/functions`) | **PASS** | `14/14` checked, `EXIT=0` |
| `deno test --allow-env supabase/functions` | **PASS** | `28 passed | 0 failed` (`5s`) |

## 5. Staging Database SQL Verification (`--remote=jnkvtexlalmgmgmjnvec --yes`, `BEGIN; … ROLLBACK;`)

| Script | Result | Notes |
|---|---|---|
| `phase_a2_upgrade_and_authz_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase_b_idempotency_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase_b2_atomic_quiz_options_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase_b4_enrollment_guard_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase3_rls_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase4_rls_verification.sql` | **PASS (`EXIT=0`)** | Rolled back cleanly |
| `phase_a2_legacy_preservation_verification.sql` | **N/A on fresh staging (`EXIT=1`)** | Asserts 2 pre-seeded legacy announcements (CI Path B only) |

Additional live staging check: `pg_policies` on `public.assignment_submissions` confirmed `submissions_update_own_ungraded` (`UPDATE`, `authenticated`, `USING: user_id = auth.uid() AND status IN ('draft','submitted','returned')`, `WITH CHECK: user_id = auth.uid() AND status IN ('draft','submitted','late')`).

## 6. Staging Hygiene Check

Cleaned synthetic fixtures via `ui_staging_helper.ps1 -CleanupFixtures` and verified exact `Content-Range=*/0` via REST `HEAD` (`Prefer: count=exact`) across all 12 staging tables on `jnkvtexlalmgmgmjnvec`: `courses`, `course_sections`, `lessons`, `lesson_resources`, `course_enrollments`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_attempts`, `assignments`, `assignment_submissions`, and `announcements` (`TOTAL_LEFTOVER=0`).
