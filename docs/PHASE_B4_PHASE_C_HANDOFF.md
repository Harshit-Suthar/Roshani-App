# Phase B.4 → Phase C Handoff

## Current Verified Baseline (Post Phase B.4.1)

- **Branch:** `phase-b4-live-integration` (base commit prior to B.4.1: `61d5676291edfe13dd028b66483df895edc24702`; NOT merged into `main`)
- **Staging Backend:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — **7/7** migrations applied (`20261211000001`–`20261218000001`), **9/9** Edge Functions `ACTIVE`, **`0`** leftover synthetic `b4000000-%` or `b4100000-%` rows across all 13 verified tables.
- **Production Backend:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**.
- **GitHub Actions CI (`database-rls-verification.yml` on `61d5676`):** Run [`49519766393`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49519766393) — `success` (Path A `job/152455858576`: `success`, Path B `job/152455858916`: `success`). *Re-verify on the final B.4.1 pushed commit.*

## Defects Fixed & Verified in Phase B.4.1

- **`B4.1-01` (HIGH):** Guarded pre-auth `anon` `syncCoursesToRoom` with `currentSupabaseUserId.isNotBlank()`; hardened `SyncPayloadSanitizer.sanitizeErrorMessage` to strip `URL:` / `Headers:` lines and redact URLs (`SupabaseCourseRepository.kt`, `SyncPolicies.kt`, `MainActivity.kt`).
- **`B4.1-02` (MEDIUM):** Wrapped `Create Announcement` button in `if (AuthRoles.isStaff(normalizeUserRole(userRole)))` (`MainActivity.kt`); updated `RoleAccessControlTest#student_doesNotSeeManageUsers` expectation to `assertDoesNotExist()`.
- **`B4.1-03` (HIGH):** Added `SyncEngine.pullCourseContent(courseId, activeUserId)` pulling sections, lessons, resources, quizzes, student-safe questions/options (`isCorrect = null`), and assignments while skipping unresolved local edits; wired on enrollment and lesson navigation (`SyncEngine.kt`, `MainActivity.kt`). Covered by `PhaseBSyncInstrumentedTest#b41_pullCourseContentPopulatesAllModulesAndSkipsUnresolvedLocalEdits`.
- **`B4.1-05` (LOW):** Added `secondaryActionLabel = "Assignments"` for Phase 3 cloud courses in `LessonCatalogueScreen` (`MainActivity.kt`).
- **`B4.1-06` (HIGH):** Passed `PostgrestLmsRemoteDataSource()` to `QuizRepository` (`MainActivity.kt`) and `preferServerGrading = true` in `QuizViewModel.submitActiveQuiz` (`LmsViewModels.kt`), restoring immediate online server-side quiz grading.

## Open Minor / UX / Performance Items for Phase C

| ID | Severity | Description & Recommended Fix |
|---|---|---|
| `B4.1-04` | LOW (UX) | System Back keyevent (`keyevent 4`) exits the app to Launcher instead of popping Compose `currentScreen` (no `BackHandler`). Add screen-stack Back handling. |
| `B4.1-07` | MEDIUM (UX/Sync) | `AssignmentsScreen` shows `Submit` instead of `Resubmit` after reopening/cold restart, causing offline resubmit to issue a new `CREATE` row in staging DB alongside the prior submission while Room replaces locally with the latest row. Hydrate existing submission state reliably and use `UPDATE` / upsert semantics when resubmitting. |
| `B4.1-08` | LOW (Security/UX) | When offline cold-launch `restoreSession` fails and falls back to Login without explicit `Logout`, switching directly to another user leaves the prior user's `SYNCED` announcements visible until explicit `Logout`. Call `clearAccountScopedCachesOnSignOut()` in `onUserSignedIn(newUid)` when the signed-in user ID changes. |
| `B4.1-09` | LOW (Perf/ANR) | One transient cold-start ANR occurred on first post-install launch on a heavily loaded emulator (`No response to onStartJob for #CloudSyncWorker#`, `Displayed +23s65ms`, `Skipped 860 frames`); did not reproduce on subsequent reinstall/launch. Audit cold-start main-thread / `WorkManager` init. |
| `B4.1-10` | MEDIUM (UX) | Optimistic-concurrency `CONFLICT` detection and snapshot preservation work live (`sync_operations.status = 'CONFLICT'`, `conflictServerJson`), but `CourseManagementScreen` does not yet display a conflict badge or expose `resolveConflictUseServer` / `resolveConflictRetryLocal` buttons to users. |

## Remaining Items Before Production Rollout

1. **Email OTP Staging Verification:** Configure a staging SMTP/email sandbox provider, run `auth-otp-send` → inbox → `auth-otp-verify`, and verify resend cooldown / expiration live.
2. **Google OAuth Staging Verification:** Configure Google OAuth client ID/secret and redirect URIs in `jnkvtexlalmgmgmjnvec` (`external.google = true`) and verify full PKCE sign-in end-to-end on device.
3. **Physical Two-Device Conflict Test:** Repeat the two-session conflict test on two physical devices once `B4.1-10` conflict resolution UI controls are wired.
4. **Supabase Auth Hardening:** Enable leaked password protection (`auth_leaked_password_protection`) in Supabase Auth settings where supported by plan.
5. **Production Release Gate (Separate Approved Task):** Never apply `20261218000001` (or earlier pending migrations) to `kwglzrrtjukqjdwzcprn` until backups, dry-run upgrade verification, and explicit release approval are complete.

## Engineering Notes

- Consider updating `LmsAuthorization.canManageCourse` on Android if `CO_INSTRUCTOR` users need client-side edit controls (currently conservative: `isAdmin || course.instructorId == actorUserId`).
- Keep passing `--remote=jnkvtexlalmgmgmjnvec` to `supabase` CLI commands while `supabase/.temp/project-ref` points to production (`kwglzrrtjukqjdwzcprn`), or unlink `.temp`.
- Preserve `B4-02` (`replaceLocalSubmissionWithServer`) and `B4-03` (`clearAccountScopedCachesOnSignOut`) patterns for any new offline-created entities or non-user-scoped caches.
