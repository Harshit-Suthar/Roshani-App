# Phase B.4.2 Final Report — Final Defect Remediation Before Phase C

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Branch:** `phase-b4-2-final-defect-remediation` (branched from verified Phase B.4.1 HEAD `74f652dcb559b4a229ce5a50ff13259e9f46f370`)
- **Staging Supabase:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — ONLY remote target used
- **Production Supabase:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**
- **Merge status:** Not merged into `main`. Phase C not started.
- **Verdict:** **COMPLETED (Application & Staging-Verifiable Scope)** — all 5 application defects (`B4.1-08`, `B4.1-07`, `B4.1-10`, `B4.1-04`, `B4.1-09`) remediated, plus a live-testing launch-sync overwrite bug (`syncCoursesToRoom` `excludedCourseIds`) discovered and fixed; single-pass `82/82` instrumented suite, `73/73` JVM unit tests, lint (`0` errors), Deno checks, staging SQL checks, cold-start ANR checks, and live staging UI acceptance (`B4.1-04`, `B4.1-07`, `B4.1-08`, `B4.1-10`) all PASSED; staging cleaned to `0` leftover rows across all 12 tables. External provider/hardware dependencies (Email OTP SMTP, Google OAuth PKCE, physical two-device validation) remain open outside repository control.

## Summary of Changes

1. **`B4.1-08` (HIGH) — Offline Cold-Launch Account Isolation**
   - Added `AccountScopeStore` (`InMemoryAccountScopeStore` default for unit/instrumented tests, `SharedPreferencesAccountScopeStore` in `SyncServiceLocator.kt`) storing only the last active non-sensitive Supabase user UUID.
   - Updated `SyncEngine.onUserSignedIn(userId)` to call `clearAccountScopedCachesOnSignOut()` whenever the incoming user UUID differs from the previously active user UUID (closing the direct account-switch gap without explicit logout), while keeping the same user's cache intact on offline cold launch and preserving all `sync_operations` and unsynced local rows.
   - Updated `MainActivity.kt` so `announcementsFlow` returns `emptyList()` when `currentSupabaseUserId.isBlank()`, and filters `rawAnnouncements` through `LmsAuthorization.canViewAnnouncement(...)` only after `isProfileResolved` is true.
   - Updated `LmsAnnouncementsScreen.kt` to fail closed when `actorUserId.isNullOrBlank()` and added `actorRole` / `actorUserId` to the `remember(...)` keys.

2. **`B4.1-07` (MEDIUM) — Assignment Resubmission After Cold Restart**
   - Added `AssignmentDao.getLatestSubmissionForAssignmentAndUserOnce(assignmentId, userEmail)` in `Phase3Daos.kt`.
   - Added defaulted `isCreate: Boolean = true` parameter to `LmsSyncEnqueuer.enqueueAssignmentSubmission(...)` and implemented `CREATE` vs `UPDATE` with `allowCoalesce = true` in `SyncEngine.kt`.
   - Updated `AssignmentRepository.submitAssignment(...)` to update the existing submission row in place (preserving `id` and `submittedAt`), block resubmission of `GRADED` submissions with `LmsErrorCode.VALIDATION`, reuse `existing.id` (`isCreate = true` only when new or `LOCAL_ONLY`), and enqueue `UPDATE` / coalesced `CREATE`.
   - Updated `AssignmentsScreen.kt` to pass `existingSubmission` into the dialog, display `Resubmit: <title>` / `Resubmit`, pre-fill existing text and attachments, show `"Graded"` (disabled) for graded submissions, and add an `isSubmitting` double-tap guard.
   - Verified staging `public.assignment_submissions` RLS (`submissions_update_own_ungraded`) permits authenticated student `UPDATE` on own `draft`, `submitted`, and `returned` submissions.

3. **`B4.1-10` (HIGH) — Course Conflict Resolution UI**
   - Extended `CourseManagementScreen.kt` with conflict summary banner, red border + `"Sync Conflict"` pill badge on conflicted course cards, `"Resolve Conflict"` action, and an explicit `AlertDialog` showing local vs parsed server snapshot (`SupabaseCourse`), handling null/malformed snapshots safely.
   - Exposed explicit non-default buttons: **`Use Server Version`**, **`Retry My Local Version`**, and **`Keep Unresolved`**.
   - Wired `MainActivity.kt` to observe `database.syncOperationDao().observeAllForOwner(currentSupabaseUserId)` filtered to `COURSE` + `CONFLICT` and invoke the existing `SyncEngine.resolveConflictUseServer` / `resolveConflictRetryLocal` methods with `AuthRoles.canManageCourses` and owner-ID checks.
   - Live staging UI testing caught an additional launch-sync race/overwrite bug where `MainActivity.kt` called `SupabaseCourseRepository().syncCoursesToRoom(courseDao)` without excluding unresolved course IDs. Fixed by adding defaulted `excludedCourseIds: Set<String> = emptySet()` to `SupabaseCourseRepository.syncCoursesToRoom(...)` (filtered after `seenIds.add` so pagination never stops early) and passing `database.syncOperationDao().getUnresolvedEntityIds(currentSupabaseUserId, SyncEntityType.COURSE).toSet()` from `MainActivity.kt`. Added regression test `SupabaseCourseCrudTest#syncCoursesToRoom_skipsExcludedCourseIdsWithoutStoppingPagination`.

4. **`B4.1-04` (LOW) — Android System Back Navigation**
   - Added `resolveBackDestination(currentScreen, phase3ReturnScreen)` in `MainActivity.kt` covering all routes (root screens `"login"` and `"dashboard"` return `null` so Android exits normally; nested screens pop cleanly; `phase3ReturnScreen` prevents self-loops).
   - Added `BackHandler(enabled = backDestination != null)` inside `LearnHubApp`. Compose `AlertDialog` / modal sheets continue to intercept Back first.

5. **`B4.1-09` (INVESTIGATIVE) — Cold-Start ANR Investigation**
   - Audited `LearnHubApplication.kt`, `MainActivity.kt`, `SyncServiceLocator.kt`, `LearnHubDatabase.kt`, and `CloudSyncWorker.kt`.
   - Wrapped `CloudSyncWorker.doWork()` body in `withContext(Dispatchers.IO)` so lazy `SyncServiceLocator.syncEngine` / Room initialization never executes on WorkManager's compute dispatcher.
   - Executed 5 repeated cold-start launches on `com.example.learnhub.staging` (`Medium_Phone` AVD, SwiftShader GPU): **0 ANRs, 0 crashes** (`ANR_CRASH_HITS=0`). First post-install launch took `WaitTime=10857ms` (`status=timeout`, ART/dex cold compile); launches 2–5 were `status=ok`, `TotalTime=7119–7970ms`.

6. **Instrumented Test Stability (`Phase4RoleAndDashboardUiTest.kt`)**
   - Fixed teardown race where closing Room DB in `@After` raced with `createComposeRule()` Activity disposal (`IllegalStateException: Cannot perform this operation because the connection pool has been closed.`). Replaced `@Before`/`@After` DB lifecycle with `RuleChain.outerRule(databaseRule).around(composeRule)` (`ExternalResource`).

## Verification Summary

- **JVM Unit Tests (`:app:testDebugUnitTest`):** `73/73 PASS` (12 suites, 0 failures, 0 errors, 0 skipped; includes new `SupabaseCourseCrudTest#syncCoursesToRoom_skipsExcludedCourseIdsWithoutStoppingPagination`).
- **Android Lint (`:app:lintDebug`):** `0 errors`, `39 warnings` (`app/build/reports/lint-results-debug.sarif`).
- **APK Builds:** `app-debug.apk` (`21,888,211` bytes, prior to `excludedCourseIds` fix), `app-staging.apk` (`21,264,870` bytes, includes `excludedCourseIds` fix) — both built cleanly.
- **Android Instrumented Tests (`:app:connectedDebugAndroidTest`):**
  - **Single-Pass Run (`82/82 PASS`):** `BUILD SUCCESSFUL in 5m 19s`, `tests=82 failures=0 errors=0 skipped=0` (including `Phase4RoleAndDashboardUiTest: 5/5`, `PhaseB42RemediationInstrumentedTest: 7/7`, `PhaseBSyncInstrumentedTest: 15/15`, `RoleAccessControlTest: 14/14`). Executed after the `RuleChain` teardown fix and prior to the 2-file `excludedCourseIds` launch-sync fix.
- **Live Staging UI Acceptance (`com.example.learnhub.staging` vs `jnkvtexlalmgmgmjnvec`):**
  - **`B4.1-04` (System Back Navigation):** PASS (`details` → `catalogue`, `AlertDialog` dismiss stayed on `Assignments`, nested route pop chain to `My Dashboard`).
  - **`B4.1-07` (Assignment Resubmission Across Cold Restart):** PASS (`B42_Live_Answer_V1` → cold restart `TotalTime=3823ms` → `Resubmit` dialog prefilled → `B42_Live_Answer_V1_V2`, staging REST kept `SUBMISSION_COUNT=1` with same UUID `0af6a8f5-d419-424e-a086-7a7c6d830e1b`).
  - **`B4.1-08` (Offline Cold-Launch Account Isolation & Direct Switch):** PASS (`stu_a` offline cold launch failed closed to `LOGIN`; direct switch to `stu_b` showed `Enrolled: 0`, `Notifications (2 unread)`, `B4.1 Course Update` NOT visible).
  - **`B4.1-10` (Course Conflict Resolution UI):** PASS (`adb install -r` preserved `PENDING` `COURSE` `UPDATE` row `B4.1 Live UI Course_SERVER_LOCAL`; relaunch detected server update `B4.1 Live UI Course_SERVER_V2` without clobbering local title, showed conflict banner + `"Sync Conflict"` badge + `"Resolve Conflict"` dialog; `Keep Unresolved` kept conflict; `Use Server Version` updated to `B4.1 Live UI Course_SERVER_V2`, cleared badge/button, transitioned `sync_operations` row to `SYNCED`, persisted across cold restart `TotalTime=7053ms`).
- **Deno Edge Functions:** `deno check` passed on `14/14` non-test `.ts` files (`EXIT=0`); `deno test --allow-env supabase/functions` passed `28/28` (`0` failed).
- **Staging SQL Verification (`--remote=jnkvtexlalmgmgmjnvec --yes`, wrapped in `BEGIN; … ROLLBACK;`):** `6/6 EXIT=0` (`phase_a2_upgrade_and_authz_verification.sql`, `phase_b_idempotency_verification.sql`, `phase_b2_atomic_quiz_options_verification.sql`, `phase_b4_enrollment_guard_verification.sql`, `phase3_rls_verification.sql`, `phase4_rls_verification.sql`). `phase_a2_legacy_preservation_verification.sql` requires CI pre-seeded legacy rows (fails on fresh staging as expected with `Expected 2 legacy announcements preserved, got 0`).
- **Staging Fixture Hygiene:** Cleaned via `ui_staging_helper.ps1 -CleanupFixtures` and verified exact `Content-Range=*/0` via REST `HEAD` (`Prefer: count=exact`) across all 12 staging tables (`courses`, `course_sections`, `lessons`, `lesson_resources`, `course_enrollments`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_attempts`, `assignments`, `assignment_submissions`, `announcements`).
- **Production Safety:** `kwglzrrtjukqjdwzcprn` was never targeted or modified.
- **GitHub Actions CLI check:** `gh` CLI is not installed in this Windows environment; CI run status should be checked in GitHub UI after push.

## Remaining External Dependencies / Follow-Up Items

1. **Email OTP live delivery (External Provider):** No staging SMTP/email sandbox configured on `jnkvtexlalmgmgmjnvec`.
2. **Google OAuth PKCE live sign-in (External Provider):** `external.google = false` in staging (`jnkvtexlalmgmgmjnvec`).
3. **Physical two-device conflict validation:** Pending real devices.
4. **Post-`excludedCourseIds` full instrumented re-run (optional CI/QA):** Single-pass `82/82` ran immediately before the 2-file `excludedCourseIds` launch-sync fix (covered by JVM unit tests + live staging UI acceptance).
