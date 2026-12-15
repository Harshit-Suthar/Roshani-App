# Phase B.4 — Offline Sync, Retry & Idempotency Results

## Summary

Offline queuing, retry semantics, server idempotency, and provisional-ID replacement were verified through both live staging RPC/PostgREST checks and automated Android Room/WorkManager instrumented tests (`PhaseBSyncInstrumentedTest`: `14/14` passing).

## Verified Behaviors

| Area | Verification Method | Evidence | Status |
|---|---|---|---|
| Quiz submit idempotency | Live staging `submit_quiz_attempt_idempotent` | Two calls with identical `client_request_id` → `HTTP 200/200`, `sameId=True`, `passed=True` (no duplicate row) | PASS |
| Assignment submit idempotency | Live staging `POST /rest/v1/assignment_submissions` | Duplicate `client_request_id` → `HTTP 409`, Postgres `23505` | PASS |
| Atomic quiz option replacement + rollback | Live staging `replace_quiz_options` | Valid call replaced 2 options (`200`); invalid call rolled back (`400`) preserving 2 surviving options | PASS |
| Provisional local submission ID replacement (`B4-02`) | `PhaseBSyncInstrumentedTest#b402_submissionSync_replacesProvisionalLocalIdWithoutDuplicate` | Provisional `sub-local-provisional-b402` deleted atomically and replaced by server row `sub-srv-1` (`SYNCED`); `0` pending ops remaining | PASS |
| Queue coalescing & stuck-`PROCESSING` recovery | `PhaseBSyncInstrumentedTest` (`14/14`) | Passed on `emulator-5554` (API 37) | PASS |
| Retryable vs permanent error marking (`B1-09`) | `PhaseBSyncInstrumentedTest#b109_markEntitySyncFailed_updatesAllSupportedEntities_andRespectsOwnershipAndRetryability` | Transient `IOException` keeps `PENDING_UPLOAD`; permanent `42501` marks `SYNC_FAILED` across all 11 entity types | PASS |
| Room migrations `8→15` | 32 migration instrumented tests on API 37 | `32/32` passed | PASS |
| Live emulator airplane-mode toggle + UI sync round-trip | Not manually executed | Covered via instrumented `SyncEngine` + live staging API tests; manual UI airplane-mode toggle deferred | NOT TESTED |

## Fix Delivered (`B4-02`)

Because `SupabaseSubmissionInsertDto` intentionally omits `id` for least privilege, the server assigns a new UUID on `POST /rest/v1/assignment_submissions`. Previously, `SyncEngine.executeSubmissionOp` upserted the server UUID without removing `payload.localSubmissionId`, leaving a permanent duplicate `PENDING_UPLOAD` row in Room. This is now fixed via `@Transaction AssignmentDao.replaceLocalSubmissionWithServer(localSubmissionId, serverSubmission)` in [`Phase3Daos.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/data/phase3/Phase3Daos.kt) and invoked from [`SyncEngine.kt`](file:///D:/Android_Studio/LearnHub/app/src/main/java/com/example/learnhub/sync/SyncEngine.kt).
