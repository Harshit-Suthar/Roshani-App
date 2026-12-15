# Phase B — Conflict Detection & Resolution Policy

## Core Principle

Never silently overwrite newer server state or lose local offline work. Conflict handling is deterministic, entity-type-aware, and preserves authorization boundaries.

## 1. Mutable Shared Content (Optimistic Timestamp Check)

Applies to `UPDATE` operations on:
- `COURSE`
- `COURSE_SECTION`
- `LESSON`
- `ASSIGNMENT`
- `ANNOUNCEMENT`
- (and `QUIZ` metadata updates when remote timestamps are returned)

`ConflictResolver.checkOptimisticTimestamp(baseLocalUpdatedAtMs, remoteUpdatedAtMs, remoteSnapshot, entityLabel)`:
- Compares the server's current `updatedAt` (parsed from ISO-8601) against `op.baseUpdatedAt` captured when the local edit was queued.
- Uses a **1,000 ms clock-skew tolerance**.
- If `remoteUpdatedAtMs > baseLocalUpdatedAtMs + 1000`:
  - Returns `ConflictOutcome.UnresolvedConflict`.
  - `SyncEngine` transitions the queue row to `CONFLICT`, saves the full remote DTO JSON into `conflictServerJson`, marks the entity `syncStatus = SYNC_FAILED`, and leaves the local edit intact.
- If timestamps match within tolerance (or either is absent), returns `ConflictOutcome.ProceedLocal`.

### Resolution Operations
- **`resolveConflictUseServer`**: Applies the saved `conflictServerJson` snapshot into Room with `syncStatus = SYNCED` and marks the queued operation `SYNCED` (or removes conflict state).
- **`resolveConflictRetryLocal`**: Resets the queued operation to `PENDING` with `retryCount = 0`, allowing an explicit user retry after review.

## 2. Student Lesson Progress (Monotonic Merge)

`ConflictResolver.mergeLessonProgress(...)` guarantees student progress never regresses across devices:
- `completed = localCompleted || remoteCompleted`
- `completedAtMs = minOf(localCompletedAtMs, remoteCompletedAtMs)` (when completed, preserving earliest verified completion timestamp)
- `lastAccessedAtMs = maxOf(localLastAccessedMs, remoteLastAccessedMs)`

During `pullCloudStateForUser`, remote `lesson_progress` rows are merged monotonically instead of blindly overwriting local completion.

## 3. Pull Guard for Unresolved Local Edits

Before `pullCloudStateForUser` applies remote rows into Room, it queries `SyncOperationDao.getUnresolvedEntityIds(ownerUserId, entityType)` (`PENDING`, `PROCESSING`, `RETRY_SCHEDULED`, `CONFLICT`). Entities with unresolved local operations are skipped on pull so in-flight offline edits or conflicted records are never clobbered before push/resolution.

## 4. Idempotent Student Submissions & Quiz Attempts

- **Quiz attempts (`QUIZ_ATTEMPT`):** Keyed by stable `clientRequestId` via `public.submit_quiz_attempt_idempotent(p_quiz_id, p_answers, p_client_request_id)`. Replaying the same request returns the original server-scored `attempt_id` without creating a duplicate row or consuming `max_attempts`.
- **Assignment submissions (`ASSIGNMENT_SUBMISSION`):** Keyed by stable `clientRequestId` with a per-user partial unique index. If a retry after a dropped response triggers SQLSTATE `23505` (or duplicate-key error), `SyncEngine` treats the create as `SYNCED` rather than failing or duplicating.

## 5. Server-Authoritative Authorization Fields

The server is always authoritative for:
- Enrollment approval/status transitions (`active`, `pending`, `rejected`, `cancelled`, `completed`).
- Quiz scores, pass/fail outcomes, and answer keys.
- Assignment grades, feedback, `graded_by`, and `graded_at`.
- User roles and `account_status`.
