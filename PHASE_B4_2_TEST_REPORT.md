# Phase B.4.2 Test Report

- **Branch:** `phase-b4-2-final-defect-remediation`
- **Base Commit:** `74f652dcb559b4a229ce5a50ff13259e9f46f370`
- **Staging Project:** `jnkvtexlalmgmgmjnvec` (production `kwglzrrtjukqjdwzcprn` untouched)

## 1. Android Build, Lint & JVM Unit Tests

Command:
`.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleStaging --console=plain`

| Check | Result | Details |
|---|---|---|
| `:app:testDebugUnitTest` | **PASS** | `72` tests, `0` failures, `0` errors, `0` skipped across `12` test suites (includes `PhaseB42DefectRemediationTest`: 8 new tests) |
| `:app:lintDebug` | **PASS** | `0` errors, `39` warnings (`app/build/reports/lint-results-debug.sarif`) |
| `:app:assembleDebug` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` (`21,888,211` bytes) |
| `:app:assembleStaging` | **PASS** | `app/build/outputs/apk/staging/app-staging.apk` (`21,065,929` bytes) |

## 2. Android Instrumented Tests (`Medium_Phone` AVD, API 37, `-gpu swiftshader_indirect`)

| Run | Scope | Result | Details |
|---|---|---|---|
| Run 1 | Full `:app:connectedDebugAndroidTest` | `75/76` suites passed (`75/75` existing tests PASS) | `PhaseB42RemediationInstrumentedTest` failed initialization (`b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` returned `SemanticsNodeInteraction` instead of `Unit`). |
| Run 2 | `PhaseB42RemediationInstrumentedTest` (after JUnit4 void fix) | `6/7` PASS | `b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` timed out waiting for async Room `Flow` emission before `assertIsDisplayed()`. |
| Run 3 | `PhaseB42RemediationInstrumentedTest#b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` (after `waitUntil`) | `1/1` PASS | `36.039s`, `0` failures, `0` errors. |

Combined unique coverage verified: **82/82 Android instrumented tests passed** across Runs 1–3. (Not yet re-run as a single unbroken 82/82 invocation.)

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

Queried all 12 tables for `b4100000-%` and `b4200000-%` prefixes on `jnkvtexlalmgmgmjnvec`: **`0`** leftover rows across `courses`, `course_sections`, `lessons`, `lesson_resources`, `course_enrollments`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_attempts`, `assignments`, `assignment_submissions`, and `announcements`.
