# Phase B.4 — Offline Sync, Retry & Idempotency Results

## Summary

Offline queuing, persistence across force-stop/cold restart, automatic reconnect sync via `CloudSyncWorker`, retry semantics, server idempotency, provisional-ID replacement (`B4-02`), and logout cache hygiene (`B4-03`) were verified through **live manual Android UI testing on `emulator-5554` against staging (`jnkvtexlalmgmgmjnvec`)**, live staging RPC/PostgREST checks, and automated Room/WorkManager instrumented tests (`PhaseBSyncInstrumentedTest`: **`15/15` passing**, including new `b41_pullCourseContentPopulatesAllModulesAndSkipsUnresolvedLocalEdits`).

## Verified Behaviors

| Area | Verification Method | Evidence | Status |
|---|---|---|---|
| Quiz submit idempotency | Live staging `submit_quiz_attempt_idempotent` | Two calls with identical `client_request_id` → `HTTP 200/200`, `sameId=True`, `passed=True` (no duplicate row) | **PASS** (Live API) |
| Assignment submit idempotency | Live staging `POST /rest/v1/assignment_submissions` | Duplicate `client_request_id` → `HTTP 409`, Postgres `23505` | **PASS** (Live API) |
| Atomic quiz option replacement + rollback | Live staging `replace_quiz_options` | Valid call replaced 2 options (`200`); invalid call rolled back (`400`) preserving 2 surviving options | **PASS** (Live API) |
| Offline UI write, force-stop persistence & reconnect auto-sync | **Manual UI** (`com.example.learnhub.staging`, `emulator-5554`) | Disabled network (`wifi_on=0, mobile_data=0`); submitted `B4.1_offline_resubmit_ok` → Room `assignment_submissions`: `('1d1be3a8-...', 'submitted', 'PENDING_UPLOAD', 'B4.1_offline_resubmit_ok')`, `sync_operations`: `('ASSIGNMENT_SUBMISSION', '1d1be3a8-...', 'CREATE', 'PENDING', 0)`. Force-stopped & reopened offline → exact pending row & op retained. Re-enabled network (`1/1`) → after 15s, `CloudSyncWorker` auto-synced to staging (`cba92d7f-...`); Room replaced provisional `1d1be3a8-...` with `cba92d7f-...` (`SYNCED`), **6/6** `sync_operations` = `SYNCED` | **PASS** (Manual UI) |
| Provisional local submission ID replacement (`B4-02`) | Manual UI + `PhaseBSyncInstrumentedTest#b402_submissionSync_replacesProvisionalLocalIdWithoutDuplicate` | Online submit replaced provisional `4bee83ce-...` → `4c62756e-...` (`SYNCED`); offline submit replaced `1d1be3a8-...` → `cba92d7f-...` (`SYNCED`); `0` duplicate local rows | **PASS** (Manual UI + Instrumented) |
| Account isolation & explicit Logout cache cleanup (`B4-03`) | Manual UI + `PhaseBSyncInstrumentedTest#b403_...` | Student B saw `0 Enrolled`, `0 Active`, `0 Done`, `0% Avg`. Explicit Logout deleted `SYNCED` announcements (leaving only 3 `LOCAL_ONLY` seeded rows) and preserved all `sync_operations` (`[('CONFLICT', 1), ('SYNCED', 6)]` after conflict test) | **PASS** (Manual UI + Instrumented) |
| Course content pull (`B4.1-03`) | Manual UI + `PhaseBSyncInstrumentedTest#b41_pullCourseContentPopulatesAllModulesAndSkipsUnresolvedLocalEdits` | Populates sections, lessons, resources, quizzes, student-safe questions/options (`isCorrect = null`), and assignments while skipping unresolved local edits | **PASS** (Manual UI + Instrumented) |
| Queue coalescing & stuck-`PROCESSING` recovery | `PhaseBSyncInstrumentedTest` (`15/15`) | Passed on `Medium_Phone(AVD) - 17` | **PASS** (Instrumented) |
| Retryable vs permanent error marking (`B1-09`) | `PhaseBSyncInstrumentedTest#b109_...` | Transient `IOException` keeps `PENDING_UPLOAD`; permanent `42501` marks `SYNC_FAILED` across all 11 entity types | **PASS** (Instrumented) |
| Room migrations `8→15` | 32 migration instrumented tests on API 37 | `32/32` passed | **PASS** (Instrumented) |

## Observed Minor Edge Cases (Open for Phase C)

- **`B4.1-07` (MEDIUM — UX/Sync):** `AssignmentsScreen` displayed `Submit` instead of `Resubmit` after reopening/cold restart, causing the offline resubmit to issue a new `CREATE` (`cba92d7f-...`) alongside the prior server submission (`4c62756e-...`) in staging DB while Room replaced locally with `cba92d7f-...` (`SYNCED`).
- **`B4.1-08` (LOW — Security/UX):** When offline cold-launch `restoreSession` fails and falls back to Login without explicit `Logout`, signing directly in as another user (`stu_b`) did not clear the prior user's `SYNCED` announcements until explicit `Logout` ran. Call `clearAccountScopedCachesOnSignOut()` in `onUserSignedIn(newUid)` when the user ID changes.

## Fix Delivered (`B4-02`)

Because `SupabaseSubmissionInsertDto` intentionally omits `id` for least privilege, the server assigns a new UUID on `POST /rest/v1/assignment_submissions`. Previously, `SyncEngine.executeSubmissionOp` upserted the server UUID without removing `payload.localSubmissionId`, leaving a permanent duplicate `PENDING_UPLOAD` row in Room. This is now fixed via `@Transaction AssignmentDao.replaceLocalSubmissionWithServer(localSubmissionId, serverSubmission)` in [`Phase3Daos.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/data/phase3/Phase3Daos.kt) and invoked from [`SyncEngine.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/sync/SyncEngine.kt).
