# Phase B.4 → Phase C Handoff

## Current Verified Baseline (Post Phase B.4.2)

- **Branch:** `phase-b4-2-final-defect-remediation` (branched from verified Phase B.4.1 HEAD `74f652dcb559b4a229ce5a50ff13259e9f46f370`; NOT merged into `main`)
- **Staging Backend:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — **7/7** migrations applied (`20261211000001`–`20261218000001`), **9/9** Edge Functions `ACTIVE`, **`0`** leftover synthetic `b4100000-%` or `b4200000-%` rows across all 12 checked staging tables.
- **Production Backend:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**.
- **GitHub Actions CI (`database-rls-verification.yml` on `61d5676`):** Run [`49519766393`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49519766393) — `success` (Path A `job/152455858576`: `success`, Path B `job/152455858916`: `success`). Note: B.4.2 made no changes under `supabase/` or `.github/workflows/`.

## Defects Fixed in Phase B.4.1

- **`B4.1-01` (HIGH):** Guarded pre-auth `anon` `syncCoursesToRoom` with `currentSupabaseUserId.isNotBlank()`; hardened `SyncPayloadSanitizer.sanitizeErrorMessage` (`SupabaseCourseRepository.kt`, `SyncPolicies.kt`, `MainActivity.kt`).
- **`B4.1-02` (MEDIUM):** Wrapped `Create Announcement` button in `if (AuthRoles.isStaff(normalizeUserRole(userRole)))` (`MainActivity.kt`); updated `RoleAccessControlTest#student_doesNotSeeManageUsers` to `assertDoesNotExist()`.
- **`B4.1-03` (HIGH):** Added `SyncEngine.pullCourseContent(courseId, activeUserId)` (`SyncEngine.kt`, `MainActivity.kt`).
- **`B4.1-05` (LOW):** Added `secondaryActionLabel = "Assignments"` for Phase 3 cloud courses in `LessonCatalogueScreen` (`MainActivity.kt`).
- **`B4.1-06` (HIGH):** Passed `PostgrestLmsRemoteDataSource()` to `QuizRepository` (`MainActivity.kt`) and `preferServerGrading = true` in `QuizViewModel.submitActiveQuiz` (`LmsViewModels.kt`).

## Defects Fixed / Hardened in Phase B.4.2

- **`B4.1-08` (HIGH — Offline Cold-Launch Account Isolation):** Added `AccountScopeStore` (`SharedPreferencesAccountScopeStore` in `SyncServiceLocator.kt`) and updated `SyncEngine.onUserSignedIn` to clear account-agnostic server caches and `SYNCED` announcements when switching accounts without explicit logout (preserving `sync_operations` and unsynced rows). Gated `MainActivity.announcementsFlow` and `LmsAnnouncementsScreen` to fail closed on blank/unresolved user identity.
- **`B4.1-07` (MEDIUM — Assignment Resubmission After Cold Restart):** Added `AssignmentDao.getLatestSubmissionForAssignmentAndUserOnce`, added `isCreate: Boolean = true` to `enqueueAssignmentSubmission` with coalescing for `CREATE` and `UPDATE`, blocked resubmission of `GRADED` submissions, and updated `AssignmentsScreen` to show `Resubmit` with prefilled existing values and double-tap protection.
- **`B4.1-10` (HIGH — Course Conflict Resolution UI):** Added conflict summary banner, `"Sync Conflict"` badge, local-vs-server snapshot comparison dialog, malformed-snapshot safety, and explicit `"Use Server Version"`, `"Retry My Local Version"`, and `"Keep Unresolved"` actions in `CourseManagementScreen.kt`, wired to existing `SyncEngine.resolveConflictUseServer` / `resolveConflictRetryLocal` in `MainActivity.kt`. Live staging testing also caught and fixed a launch-sync overwrite bug by adding `excludedCourseIds` to `SupabaseCourseRepository.syncCoursesToRoom` and passing unresolved `COURSE` IDs from `MainActivity.kt` (unit tested in `SupabaseCourseCrudTest` and live verified).
- **`B4.1-04` (LOW — System Back Navigation):** Added `resolveBackDestination(currentScreen, phase3ReturnScreen)` and `BackHandler` in `MainActivity.kt` covering all Compose routes while keeping root exit and dialog Back behavior intact.
- **`B4.1-09` (INVESTIGATIVE — Cold-Start ANR):** Moved `CloudSyncWorker.doWork()` body onto `withContext(Dispatchers.IO)` and verified 5 repeated cold starts on `com.example.learnhub.staging` with `ANR_CRASH_HITS=0`.
- **Instrumented Test Stability:** Replaced `@Before`/`@After` DB teardown in `Phase4RoleAndDashboardUiTest.kt` with `RuleChain.outerRule(databaseRule).around(composeRule)` and verified single-pass `:app:connectedDebugAndroidTest` `82/82 PASS` (executed prior to the 2-file `excludedCourseIds` launch-sync fix).

## Live Staging Verification Status (Post B.4.2 Rebuilt `app-staging.apk`)

- **`B4.1-04`, `B4.1-07`, `B4.1-08`, `B4.1-10`:** All **PASS** interactively on `com.example.learnhub.staging` vs `jnkvtexlalmgmgmjnvec` (see `PHASE_B4_2_TEST_REPORT.md`).
- **Staging Hygiene:** Verified exact `Content-Range=*/0` across all 12 tables after cleanup.
- **JVM Unit Tests / Lint:** `73/73 PASS` (`12` suites), `lintDebug`: `0` errors, `39` warnings.

## Remaining Items Before Production Rollout

1. **Email OTP Staging Verification (External Provider):** Configure a staging SMTP/email sandbox provider, run `auth-otp-send` → inbox → `auth-otp-verify`, and verify resend cooldown / expiration live.
2. **Google OAuth Staging Verification (External Provider):** Configure Google OAuth client ID/secret and redirect URIs in `jnkvtexlalmgmgmjnvec` (`external.google = true`) and verify full PKCE sign-in end-to-end on device.
3. **Physical Two-Device Conflict Test:** Repeat the two-session conflict test on two physical devices using the new `CourseManagementScreen` conflict UI controls.
4. **Post-`excludedCourseIds` Full Instrumented Re-Run (CI/Release QA):** Optional full re-run of `:app:connectedDebugAndroidTest` on the final commit HEAD (the single-pass `82/82` run executed immediately before the 2-file `excludedCourseIds` fix).
5. **Supabase Auth Hardening:** Enable leaked password protection (`auth_leaked_password_protection`) in Supabase Auth settings where supported by plan.
6. **Production Release Gate (Separate Approved Task):** Never apply pending migrations to `kwglzrrtjukqjdwzcprn` until backups, dry-run upgrade verification, and explicit release approval are complete.

## Engineering Notes

- Keep passing `--remote=jnkvtexlalmgmgmjnvec --yes` to `supabase` CLI commands while `supabase/.temp/project-ref` points to production (`kwglzrrtjukqjdwzcprn`).
- Preserve `B4-02` (`replaceLocalSubmissionWithServer`), `B4-03` (`clearAccountScopedCachesOnSignOut`), and `B4.1-08` (`AccountScopeStore`) patterns for any new offline-created entities or non-user-scoped caches.
- In `MainActivity.kt`, keep all new routes registered inside `resolveBackDestination(...)`.
