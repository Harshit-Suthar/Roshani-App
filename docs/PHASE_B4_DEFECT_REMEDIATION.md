# Phase B.4 — Defect Remediation Log

## B4-01 — Student Enrollment Self-Completion Privilege Escalation (**CRITICAL / P0**)

- **Discovery:** Confirmed live on staging (`jnkvtexlalmgmgmjnvec`). An enrolled `Student` ran `PATCH /rest/v1/course_enrollments?user_id=eq.<id>&course_id=eq.<course_a>` with `{"status":"completed"}` and received `HTTP 200` (`status: "completed", progress: 0`).
- **Root Cause:**
  1. `enrollments_update_own_or_manager` in `20261214000001_phase3_core_learning.sql` allowed non-managers to write `status IN ('active', 'cancelled', 'completed')`.
  2. `enforce_enrollment_status_transition()` blocked `pending`/`rejected`/`cancelled` → `active`/`completed`, but omitted blocking `active` → `completed` and mutations away from `'completed'`.
  3. `enforce_enrollment_status_transition()` lacked an explicit `REVOKE ALL ... FROM PUBLIC, anon, authenticated`.
  4. Earlier `phase3_rls_verification.sql` only tested `pending -> completed`.
- **Fix (without editing previously applied migrations):**
  - Added [`supabase/migrations/20261218000001_phase_b4_enrollment_completion_guard.sql`](file:///D:/Android_Studio/LearnHub/supabase/migrations/20261218000001_phase_b4_enrollment_completion_guard.sql):
    - Tightens policy `WITH CHECK` for non-managers to `status IN ('active', 'cancelled')`.
    - Tightens trigger to block non-manager `NEW.status = 'completed'`, block any non-manager mutation away from `OLD.status = 'completed'`, and allow only same-status updates or `pending`/`active` → `cancelled`.
    - Adds `REVOKE ALL ON FUNCTION public.enforce_enrollment_status_transition() FROM PUBLIC, anon, authenticated;`.
  - Added [`supabase/tests/phase_b4_enrollment_guard_verification.sql`](file:///D:/Android_Studio/LearnHub/supabase/tests/phase_b4_enrollment_guard_verification.sql) and wired both migration and test into Path A and Path B of [`.github/workflows/database-rls-verification.yml`](file:///D:/Android_Studio/LearnHub/.github/workflows/database-rls-verification.yml).
- **Verification:**
  - Applied to **staging only** (`jnkvtexlalmgmgmjnvec`); `supabase migration list` shows **7/7** `Local == Remote`.
  - `phase_b4_enrollment_guard_verification.sql` passed (`EXIT=0`) inside `BEGIN; … ROLLBACK;`.
  - Live staging tests confirmed `pending -> completed` (`403`), `active -> completed` (`403`), faculty `active -> completed` (`200`), `completed -> active` (`403`), and `completed -> cancelled` (`403`).
  - `supabase db advisors` confirmed `anon_security_definer_function_executable = 0`.

## B4-02 — Duplicate Assignment Submission Row in Room (**HIGH**)

- **Discovery:** Code review of `SyncEngine.executeSubmissionOp` (`CREATE` branch) during Phase B.4.
- **Root Cause:** Local offline submissions are inserted with provisional `id = payload.localSubmissionId` (`PENDING_UPLOAD`). `SupabaseSubmissionInsertDto` intentionally omits `id` for least privilege, so the server assigns a different UUID (`saved.id`). `SyncEngine` called `upsertSubmission(saved)` without deleting `payload.localSubmissionId`, leaving a stale duplicate row permanently in Room.
- **Fix:**
  - Added `deleteSubmissionById(submissionId: String)` and `@Transaction replaceLocalSubmissionWithServer(localSubmissionId, serverSubmission)` in [`Phase3Daos.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/data/phase3/Phase3Daos.kt).
  - Updated `SyncEngine.executeSubmissionOp` (`CREATE` branch) in [`SyncEngine.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/sync/SyncEngine.kt) to replace the provisional row atomically.
  - Updated unit test stub in [`PhaseBRepositorySyncTest.kt`](file:///D:/Android_Studio/LearnHub/app/src/test/java/com/example/learnhub/PhaseBRepositorySyncTest.kt).
- **Verification:** Added and passed `PhaseBSyncInstrumentedTest#b402_submissionSync_replacesProvisionalLocalIdWithoutDuplicate` on `emulator-5554` (API 37).

## B4-03 — Account-Agnostic Caches Not Cleared on Sign-Out (**MEDIUM**)

- **Discovery:** Code review of `MainActivity.kt` `onLogout` handler.
- **Root Cause:** `onLogout` cancelled WorkManager and cleared Compose state, but left server-only `Phase4CacheDao` tables (7 tables including `admin_settings_cache`, `audit_logs_cache`, `management_alerts_cache`) and `SYNCED` rows in `AnnouncementDao` (no `userEmail` column) intact for the next user signing in on the same device.
- **Fix:**
  - Added `clearSettings()` and `@Transaction clearAllCaches()` to [`Phase4CacheDao.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/admin/data/Phase4CacheDao.kt).
  - Added `deleteSyncedAnnouncements()` (`WHERE syncStatus = 'SYNCED'`) to [`AnnouncementDao.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/data/AnnouncementDao.kt).
  - Added `SyncEngine.clearAccountScopedCachesOnSignOut()` in [`SyncEngine.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/sync/SyncEngine.kt) and invoked it best-effort in [`MainActivity.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/MainActivity.kt) `onLogout`'s `finally` block.
  - Updated unit test stubs in [`Phase4TestFakes.kt`](file:///D:/Android_Studio/LearnHub/app/src/test/java/com/example/learnhub/Phase4TestFakes.kt) and [`PhaseBRepositorySyncTest.kt`](file:///D:/Android_Studio/LearnHub/app/src/test/java/com/example/learnhub/PhaseBRepositorySyncTest.kt).
- **Verification:** Added and passed `PhaseBSyncInstrumentedTest#b403_clearAccountScopedCachesOnSignOut_clearsPhase4CachesAndSyncedAnnouncements_preservesPendingAndQueue` on `emulator-5554` (API 37).

## Non-Defect Test Script Adjustments Noted During Phase B.4

1. `lesson_type: "article"` → `"text"` (matching DB CHECK `'video'|'text'|'document'`).
2. `POST /rest/v1/quiz_questions` updated to explicit column list `?select=id,quiz_id,course_id,question_text,question_type,points,sort_order` (matching Android `LmsRemoteDataSources.kt`, omitting revoked `explanation` column).
3. `admin-management` test split into faculty-scoped `dashboard_metrics` (Admin/Faculty `200`, Student `403`) and admin-only `get_settings` (Admin `200`, Faculty/Reviewer/Student `403`).
