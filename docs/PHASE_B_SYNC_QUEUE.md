# Phase B — Durable Sync Queue & Retry Specification

## Table: `sync_operations` (Room v15)

| Column | Type | Purpose |
|---|---|---|
| `id` | `TEXT PK` | Stable operation UUID |
| `ownerUserId` | `TEXT NOT NULL` | Authenticated Supabase user UUID owning this operation |
| `ownerEmail` | `TEXT NOT NULL` | Normalized lowercase email for aligning local Room queries |
| `entityType` | `TEXT NOT NULL` | `COURSE`, `COURSE_SECTION`, `LESSON`, `LESSON_RESOURCE`, `ENROLLMENT`, `LESSON_PROGRESS`, `QUIZ`, `QUIZ_QUESTION`, `QUIZ_OPTION`, `QUIZ_ATTEMPT`, `ASSIGNMENT`, `ASSIGNMENT_SUBMISSION`, `ANNOUNCEMENT` |
| `entityId` | `TEXT NOT NULL` | Local/remote stable entity identifier |
| `operationType` | `TEXT NOT NULL` | `CREATE`, `UPDATE`, `DELETE`, `RPC_ENROLL`, `RPC_SUBMIT_QUIZ`, `RPC_GRADE_SUBMISSION` |
| `payloadJson` | `TEXT NOT NULL` | Serialized DTO payload |
| `idempotencyKey` | `TEXT NOT NULL` | Unique deduplication key (`UNIQUE` index) |
| `status` | `TEXT NOT NULL` | State machine value (default `PENDING`) |
| `retryCount` | `INTEGER NOT NULL` | Attempts consumed so far (default `0`) |
| `maxRetries` | `INTEGER NOT NULL` | Maximum retryable attempts (default `5`) |
| `nextAttemptAt` | `INTEGER NOT NULL` | Epoch ms when next retry becomes eligible |
| `lastAttemptAt` | `INTEGER NULL` | Last claim timestamp |
| `lastErrorCategory` | `TEXT NULL` | Classified `SyncErrorCategory` |
| `lastErrorMessage` | `TEXT NULL` | Redacted diagnostic message (max 240 chars) |
| `baseUpdatedAt` | `INTEGER NULL` | Local `updatedAt` captured at enqueue time for conflict detection |
| `conflictServerJson` | `TEXT NULL` | Preserved remote snapshot JSON on conflict |
| `createdAt` | `INTEGER NOT NULL` | Creation timestamp |
| `updatedAt` | `INTEGER NOT NULL` | Last mutation timestamp |

### Indexes
1. `index_sync_operations_idempotencyKey` (`UNIQUE` on `idempotencyKey`)
2. `index_sync_operations_ownerUserId_status_nextAttemptAt` (ready queue scan)
3. `index_sync_operations_ownerUserId_entityType_entityId` (coalescing & dirty-entity pull guard)

## State Machine

```text
   ┌──────────┐
   │ PENDING  │◄────────── recoverStuckProcessing (on sign-in / sync start)
   └────┬─────┘
        │ claimOperation (atomic status guard)
        ▼
  ┌────────────┐
  │ PROCESSING │
  └──┬──┬──┬──┬┘
     │  │  │  │
     │  │  │  ├──► SYNCED (success, or 23505 duplicate on submission CREATE)
     │  │  │  │      └─ pruned after 7 days
     │  │  │  │
     │  │  │  ├──► CONFLICT (optimistic timestamp mismatch; server snapshot saved)
     │  │  │  │      └─ manual resolution: Use Server or Retry Local
     │  │  │  │
     │  │  │  ├──► RETRY_SCHEDULED (transient network/server, retryCount <= maxRetries)
     │  │  │  │      └─ becomes runnable when nextAttemptAt <= now
     │  │  │  │
     │  │  │  └──► FAILED_PERMANENT (401/403/42501/400/422/404/unknown or retries exhausted)
     │  │  │
     └─────┴── CancellationException -> revert to RETRY_SCHEDULED (nextAttemptAt = 0)
```

## Coalescing & Deduplication Rules

`SyncOperationDao.enqueueOrCoalesce(operation, allowCoalesce)` runs inside a Room `@Transaction`:
1. If an entry with the same `idempotencyKey` already exists, return the existing row unchanged.
2. When `allowCoalesce = true`, look for an existing `PENDING` or `RETRY_SCHEDULED` row matching `(ownerUserId, entityType, entityId)`:
   - Preserve `CREATE` as the `operationType` if a queued `CREATE` is followed by an offline `UPDATE`.
   - Update `payloadJson`, reset `status = 'PENDING'`, `nextAttemptAt = 0`, clear previous error fields, and refresh `updatedAt`.
3. Non-coalesced operations (`allowCoalesce = false`): `RPC_ENROLL` (`REQUEST`), `QUIZ_ATTEMPT` (`RPC_SUBMIT_QUIZ`), `ASSIGNMENT_SUBMISSION` (`CREATE` & `RPC_GRADE_SUBMISSION`). These rely on explicit `idempotencyKey` values (`quiz_attempt:<clientRequestId>`, `submission:<clientRequestId>`).

## Retry Classification & Bounded Backoff

`BackoffCalculator.nextDelayMs(retryCount)` computes bounded exponential backoff:
- Base delay: `15,000 ms` (15 s)
- Progression: `15 s → 30 s → 60 s → 120 s → 240 s`
- Hard cap: `900,000 ms` (15 min)

| Category | Examples | Retryable? |
|---|---|---|
| `TRANSIENT_NETWORK` | `IOException`, `SocketTimeoutException`, `UnknownHostException`, `ConnectException`, `HttpRequestException` | Yes (up to `maxRetries`) |
| `TRANSIENT_SERVER` | HTTP `408`, `429`, `5xx`; SQLSTATE `40001`, `40P01`, `57P03`, `08*` | Yes (up to `maxRetries`) |
| `PERMISSION_DENIED` | `SecurityException`, HTTP `403`, SQLSTATE `42501` | No (`FAILED_PERMANENT`) |
| `AUTH_REQUIRED` | HTTP `401` | No (`FAILED_PERMANENT`) |
| `VALIDATION` | `IllegalArgumentException`, HTTP `400`/`422`, SQLSTATE `22P02`, `22000`, `23514`, `23503` | No (`FAILED_PERMANENT`) |
| `NOT_FOUND` | HTTP `404`, SQLSTATE `P0002` | No (`FAILED_PERMANENT`) |
| `CONFLICT` | HTTP `409` or optimistic timestamp check | No (`CONFLICT`) |
| `DUPLICATE` | SQLSTATE `23505` or duplicate-key message | Handled as `SYNCED` for `ASSIGNMENT_SUBMISSION` `CREATE`; otherwise non-retryable |
| `UNKNOWN` | Unclassified exception | No (`FAILED_PERMANENT`) |

## WorkManager Scheduling

- `UNIQUE_ONE_TIME_WORK = "roshani_cloud_sync_now"` (`ExistingWorkPolicy.KEEP`, `NetworkType.CONNECTED`, exponential backoff starting at 15 s).
- `UNIQUE_PERIODIC_WORK = "roshani_cloud_sync_periodic"` (`15 minutes`, `ExistingPeriodicWorkPolicy.KEEP`, `NetworkType.CONNECTED`, exponential backoff starting at 15 s).
- `CloudSyncWorker` checks `sessionProvider.isAuthenticated()` before invoking `SyncEngine.processPendingOperations(expectedOwnerUserId = activeUserId)`.
- If `hasMoreReady == true`, the worker schedules another immediate pass.
- `CancellationException` is rethrown after reverting the claimed operation so WorkManager handles cancellation and resumption safely.
