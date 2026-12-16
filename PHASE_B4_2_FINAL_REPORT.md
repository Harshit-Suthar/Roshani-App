# Phase B.4.2 Final Report — Final Defect Remediation Before Phase C

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Branch:** `phase-b4-2-final-defect-remediation` (branched from verified Phase B.4.1 HEAD `74f652dcb559b4a229ce5a50ff13259e9f46f370`)
- **Staging Supabase:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — ONLY remote target used
- **Production Supabase:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**
- **Merge status:** Not merged into `main`. Phase C not started.
- **Verdict:** **PARTIALLY COMPLETED** (all 5 application defects remediated, unit/instrumented/Deno/SQL/cold-start checks executed and passed; live manual two-account staging UI walkthrough on the newly built APK and external SMTP/Google OAuth provider setup remain outside this run's completion).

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

4. **`B4.1-04` (LOW) — Android System Back Navigation**
   - Added `resolveBackDestination(currentScreen, phase3ReturnScreen)` in `MainActivity.kt` covering all routes (root screens `"login"` and `"dashboard"` return `null` so Android exits normally; nested screens pop cleanly; `phase3ReturnScreen` prevents self-loops).
   - Added `BackHandler(enabled = backDestination != null)` inside `LearnHubApp`. Compose `AlertDialog` / modal sheets continue to intercept Back first.

5. **`B4.1-09` (INVESTIGATIVE) — Cold-Start ANR Investigation**
   - Audited `LearnHubApplication.kt`, `MainActivity.kt`, `SyncServiceLocator.kt`, `LearnHubDatabase.kt`, and `CloudSyncWorker.kt`.
   - Wrapped `CloudSyncWorker.doWork()` body in `withContext(Dispatchers.IO)` so lazy `SyncServiceLocator.syncEngine` / Room initialization never executes on WorkManager's compute dispatcher.
   - Executed 5 repeated cold-start launches on `com.example.learnhub.staging` (`Medium_Phone` AVD, SwiftShader GPU): **0 ANRs, 0 crashes** (`ANR_CRASH_HITS=0`). First post-install launch took `WaitTime=10857ms` (`status=timeout`, ART/dex cold compile); launches 2–5 were `status=ok`, `TotalTime=7119–7970ms`.

## Verification Summary

- **JVM Unit Tests (`:app:testDebugUnitTest`):** `72/72 PASS` (12 suites, 0 failures, 0 errors, 0 skipped).
- **Android Lint (`:app:lintDebug`):** `0 errors`, `39 warnings` (no new warnings introduced).
- **APK Builds:** `app-debug.apk` (`21,888,211` bytes), `app-staging.apk` (`21,065,929` bytes) — both built cleanly.
- **Android Instrumented Tests (`:app:connectedDebugAndroidTest`):**
  - Full run: `75/75` existing tests PASSED; new `PhaseB42RemediationInstrumentedTest` failed class init due to non-void return type on 1 test method (`assertIsDisplayed()`).
  - Fixed JUnit4 void signature and re-ran `PhaseB42RemediationInstrumentedTest`: `6/7 PASS` (`b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill` needed `waitUntil` for async Room `Flow` emission).
  - Added `waitUntil` and re-ran targeted test: `1/1 PASS`.
  - Combined verified coverage: **`82/82` unique instrumented tests passed** across those runs (documented honestly as separate runs, not a single unbroken 82/82 invocation).
- **Deno Edge Functions:** `deno check` passed on `14/14` non-test `.ts` files (`EXIT=0`); `deno test --allow-env supabase/functions` passed `28/28` (`0` failed).
- **Staging SQL Verification (`--remote=jnkvtexlalmgmgmjnvec --yes`, wrapped in `BEGIN; … ROLLBACK;`):** `6/6 EXIT=0` (`phase_a2_upgrade_and_authz_verification.sql`, `phase_b_idempotency_verification.sql`, `phase_b2_atomic_quiz_options_verification.sql`, `phase_b4_enrollment_guard_verification.sql`, `phase3_rls_verification.sql`, `phase4_rls_verification.sql`). `phase_a2_legacy_preservation_verification.sql` requires CI pre-seeded legacy rows (fails on fresh staging as expected with `Expected 2 legacy announcements preserved, got 0`).
- **Staging Fixture Hygiene:** Verified `0` leftover `b4100000-%` or `b4200000-%` rows across all 12 checked staging tables (`courses`, `course_sections`, `lessons`, `lesson_resources`, `course_enrollments`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_attempts`, `assignments`, `assignment_submissions`, `announcements`).
- **Production Safety:** `kwglzrrtjukqjdwzcprn` was never targeted or modified.
- **GitHub Actions CLI check:** `gh` CLI is not installed in this Windows environment; CI run status should be checked in GitHub UI after push.

## Remaining Blockers / Open Items

1. **Manual live staging UI walkthrough on newly built `app-staging.apk`:** Automated Compose UI + Room + live SQL RLS checks passed, but interactive two-account emulator walkthrough with live staging auth/network was not re-run in this session.
2. **Email OTP live delivery (External Provider):** No staging SMTP/email sandbox configured.
3. **Google OAuth PKCE live sign-in (External Provider):** `external.google = false` in staging (`jnkvtexlalmgmgmjnvec`).
4. **Physical two-device conflict validation:** Pending real devices.
5. **Re-run single-pass full `:app:connectedDebugAndroidTest` (optional polish):** Recommended in CI or before release tag so all 82 tests record in one unbroken XML report.
