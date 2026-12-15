# Phase B.4 — Account Isolation Results

## Backend Cross-Account Isolation (Live on `jnkvtexlalmgmgmjnvec`)

| Test | Actor → Target | Observed | Status |
|---|---|---|---|
| Read other student's profile | Student B → Student A | `HTTP 200`, `rows=0` | PASS |
| Read other student's enrollment | Student B → Student A | `HTTP 200`, `rows=0` | PASS |
| Read other student's lesson progress | Student B → Student A | `HTTP 200`, `rows=0` | PASS |
| Update other student's lesson progress | Student B → Student A | `HTTP 200`, `rows=0` | PASS |
| Read other student's assignment submission | Student B → Student A | `HTTP 200`, `rows=0` | PASS |
| Announcement scoping | Enrolled Student A vs unenrolled Student B | `stuA=2` (org + course), `stuB=1` (org only) | PASS |
| Restricted resource visibility | Enrolled Student A vs unenrolled Student B | `stuA=1`, `stuB=0` | PASS |

## Client Logout Cache Isolation (`B4-03` Fix)

Previously, `MainActivity.kt`'s `onLogout` cancelled WorkManager (`syncEngine.onUserSignedOut()`) and reset in-memory Compose state, but left server-only caches in `Phase4CacheDao` and `SYNCED` rows in `AnnouncementDao` (which has no `userEmail` column).

Remediation:
- Added `clearSettings()` and `@Transaction clearAllCaches()` to [`Phase4CacheDao.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/admin/data/Phase4CacheDao.kt) covering all 7 Phase 4 cache tables (`faculty_course_assignments_cache`, `batches_cache`, `batch_memberships_cache`, `course_categories_cache`, `admin_settings_cache`, `audit_logs_cache`, `management_alerts_cache`).
- Added `deleteSyncedAnnouncements()` (`DELETE FROM announcements WHERE syncStatus = 'SYNCED'`) to [`AnnouncementDao.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/data/AnnouncementDao.kt), preserving unsynced local rows.
- Added `SyncEngine.clearAccountScopedCachesOnSignOut()` in [`SyncEngine.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/sync/SyncEngine.kt) and called it in `MainActivity.kt`'s `onLogout` `finally` block (best-effort; never blocks logout UI transition).
- Verified via `PhaseBSyncInstrumentedTest#b403_clearAccountScopedCachesOnSignOut_clearsPhase4CachesAndSyncedAnnouncements_preservesPendingAndQueue`: all 7 Phase 4 caches empty, synced announcement deleted, pending offline announcement preserved, and owner-scoped `sync_operations` entry preserved (`countRunnableForOwner == 1`).

## Queue Ownership Isolation

- `PhaseBSyncInstrumentedTest#b109_markEntitySyncFailed_updatesAllSupportedEntities_andRespectsOwnershipAndRetryability` confirmed that User B's `updateSubmissionSyncStatus` call cannot modify User A's submission row.
- `PhaseBSyncInstrumentedTest` (`14/14`) passed on `emulator-5554`.
