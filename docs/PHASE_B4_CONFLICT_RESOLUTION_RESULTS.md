# Phase B.4 — Conflict Resolution Results

## Summary

Optimistic concurrency detection (`updated_at` timestamp comparison) was validated both live on staging (`jnkvtexlalmgmgmjnvec`) and via automated Android tests (`PhaseBSyncInstrumentedTest`).

## Results

| Scenario | Method | Observed Evidence | Status |
|---|---|---|---|
| Concurrent Course A update advances server `updated_at` | Live staging `PATCH /rest/v1/courses` | `base=2026-12-15T10:05:51.612189+00:00`, server advanced `remote > base + 1000ms` (triggers optimistic timestamp conflict check in `ConflictResolver.checkOptimisticTimestamp`) | PASS |
| Chained local edits preserve `baseUpdatedAt` in Room | `PhaseBSyncInstrumentedTest` (`14/14`) | Local queue preserves original `baseUpdatedAt` across re-edits so remote drift is not silently masked | PASS |
| `quiz_options` concurrent/malformed replacement rollback | Live staging `replace_quiz_options` | Invalid payload returned `HTTP 400`, leaving 2 existing options intact (no partial delete/write corruption) | PASS |
| Duplicate offline quiz submission conflict | Live staging `submit_quiz_attempt_idempotent` | Same `client_request_id` returned identical `attempt_id` (`sameId=True`, `HTTP 200/200`) | PASS |
| Duplicate offline assignment submission conflict | Live staging `POST /rest/v1/assignment_submissions` | Same `client_request_id` returned `HTTP 409` (`23505`) | PASS |
| Manual two-device UI conflict dialog resolution | Not executed | Automated/API contract verified; two-device interactive UI check deferred | NOT TESTED |
