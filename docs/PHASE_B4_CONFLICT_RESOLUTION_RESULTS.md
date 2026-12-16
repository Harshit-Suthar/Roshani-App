# Phase B.4 — Conflict Resolution Results

## Summary

Optimistic concurrency detection (`updated_at` timestamp comparison) and zero-data-loss conflict preservation were validated via:
1. **Live staging simulated two-session UI conflict test** on 1 emulator (`com.example.learnhub.staging`, `emulator-5554`) + independent staging SQL server update (`jnkvtexlalmgmgmjnvec`). *(Honest note: this used a single emulator + independent SQL session as the reproducible two-session alternative, not two physical Android devices.)*
2. **Live staging API/RPC checks** (`jnkvtexlalmgmgmjnvec`).
3. **Automated Room/SyncEngine instrumented tests** (`PhaseBSyncInstrumentedTest`: `15/15` passing).

## Results

| Scenario | Method | Observed Evidence | Status |
|---|---|---|---|
| **Live two-session Course edit conflict** | **Manual UI** (offline edit) + **independent server SQL session** on staging `jnkvtexlalmgmgmjnvec` | 1. Offline (`wifi_on=0, mobile_data=0`), Admin edited `B4.1 Live UI Course` → `B4.1 Live UI Course_LocalOffline` in `Course Management`; Room queued `('COURSE', 'b4100000-0000-4000-8000-000000000001', 'UPDATE', 'PENDING', baseUpdatedAt=1797331663453)`. 2. Independent server session executed `UPDATE public.courses SET title = 'B4.1 Server Concurrent Edit', updated_at = NOW()` (`2026-12-15 12:14:52.282072+00`). 3. Re-enabled network (`1/1`) → after 20s, `CloudSyncWorker` transitioned the queued op to **`CONFLICT`** (`retryCount=0`, `lastErrorCategory='CONFLICT'`, `lastErrorMessage="Course 'B4.1 Server Concurrent Edit' was updated on the server after your local edit."`, `conflictServerJson` preserved the full server JSON snapshot). Staging DB retained `B4.1 Server Concurrent Edit` (**no silent overwrite**); Room retained `B4.1 Live UI Course_LocalOffline` (**no silent local loss**). Explicit Logout preserved the `CONFLICT` queue row (`[('CONFLICT', 1), ('SYNCED', 6)]`). | **PASS** (Simulated two-session on 1 emulator) |
| Concurrent Course A update advances server `updated_at` | Live staging `PATCH /rest/v1/courses` | `base=2026-12-15T10:05:51.612189+00:00`, server advanced `remote > base + 1000ms` | **PASS** (Live API) |
| Chained local edits preserve `baseUpdatedAt` in Room | `PhaseBSyncInstrumentedTest` (`15/15`) | Local queue preserves original `baseUpdatedAt` across re-edits so remote drift is not silently masked | **PASS** (Instrumented) |
| `resolveConflictUseServer` / `resolveConflictRetryLocal` | `PhaseBSyncInstrumentedTest` (`15/15`) | Applying server snapshot and retrying local edit both verified programmatically | **PASS** (Instrumented) |
| `quiz_options` concurrent/malformed replacement rollback | Live staging `replace_quiz_options` | Invalid payload returned `HTTP 400`, leaving 2 existing options intact | **PASS** (Live API) |
| Duplicate offline quiz submission conflict | Live staging `submit_quiz_attempt_idempotent` | Same `client_request_id` returned identical `attempt_id` (`sameId=True`, `HTTP 200/200`) | **PASS** (Live API) |
| Duplicate offline assignment submission conflict | Live staging `POST /rest/v1/assignment_submissions` | Same `client_request_id` returned `HTTP 409` (`23505`) | **PASS** (Live API) |
| In-app Conflict resolution dialog / banner UI | Code inspection + live UI check | `CourseManagementScreen` does **not** yet render a conflict badge or expose `resolveConflictUseServer` / `resolveConflictRetryLocal` buttons; both methods are currently invoked only from instrumented tests (**tracked as `B4.1-10` for Phase C**) | **GAP — Phase C** |
