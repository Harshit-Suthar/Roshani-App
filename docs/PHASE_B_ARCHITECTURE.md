# Phase B — Cloud CRUD & Offline Synchronization Architecture

## Overview

Phase B extends the existing Phase 1–4 LearnHub / Roshani LMS Android application and Supabase PostgreSQL schema with reliable cloud-backed CRUD and offline-first synchronization across all 7 in-scope LMS modules:

1. Courses (`COURSE`)
2. Curriculum (`COURSE_SECTION`, `LESSON`, `LESSON_RESOURCE`)
3. Enrollments (`ENROLLMENT`)
4. Lesson Progress (`LESSON_PROGRESS`)
5. Quizzes & Results (`QUIZ`, `QUIZ_QUESTION`, `QUIZ_OPTION`, `QUIZ_ATTEMPT`)
6. Assignments & Submissions (`ASSIGNMENT`, `ASSIGNMENT_SUBMISSION`)
7. Announcements (`ANNOUNCEMENT`)

**Source-of-Truth Contract:**
- **Room (`LearnHubDatabase` v15)** is the local UI source of truth for offline reads and optimistic/durable mutation staging.
- **Supabase (PostgreSQL + RLS + SECURITY DEFINER RPCs)** is the authoritative cloud backend for persistence, multi-user visibility, authorization, grading, quiz scoring, and enrollment approval rules.
- A feature is never treated as cloud-synchronized merely because a Room write succeeded; cloud sync state is tracked explicitly in `sync_operations` and per-entity `syncStatus` fields (`PENDING`, `SYNCED`, `SYNC_FAILED`).

## Component Architecture

```text
UI (MainActivity / Compose Screens)
        │
        ▼
Repositories (CourseCatalogRepository, CurriculumRepository,
              EnrollmentRepository, QuizRepository,
              AssignmentRepository, AnnouncementRepository)
        │
        ├──► Room DAOs (local source of truth, v15)
        │
        └──► LmsSyncEnqueuer (implemented by SyncEngine)
                    │
                    ▼
             sync_operations table (Room v15, MIGRATION_14_15)
                    │
                    ▼
         SyncSchedulerImpl (WorkManager)
          • One-time unique: "roshani_cloud_sync_now" (KEEP, CONNECTED)
          • Periodic unique: "roshani_cloud_sync_periodic" (15m, KEEP, CONNECTED)
                    │
                    ▼
             CloudSyncWorker (CoroutineWorker)
                    │
                    ▼
        SyncEngine (Mutex-serialized push + pull)
          • Per-op session UUID verification
          • Stuck PROCESSING crash recovery
          • Optimistic timestamp conflict checks
          • Retry/backoff classification
          • PostgREST / RPC dispatch
                    │
        ┌───────────┴────────────┐
        ▼                        ▼
CourseRemoteDataSource    LmsRemoteDataSource
(PostgrestCourseRemote...) (PostgrestLmsRemote...)
        │                        │
        └───────────┬────────────┘
                    ▼
       Supabase PostgreSQL (RLS + RPCs)
```

## Key Source Files

- `app/src/main/java/com/example/learnhub/sync/SyncEntities.kt` — `SyncEntityType`, `SyncOpType`, `SyncOpStatus`, `SyncErrorCategory`, `SyncOperationEntity`, `SyncStateSummary`.
- `app/src/main/java/com/example/learnhub/sync/SyncOperationDao.kt` — atomic `enqueueOrCoalesce`, `recoverStuckProcessing`, `claimOperation`, status transitions, unresolved entity lookups, and 7-day pruning of `SYNCED` rows.
- `app/src/main/java/com/example/learnhub/sync/SyncPayloads.kt` — kotlinx-serialization payloads for all entity operations.
- `app/src/main/java/com/example/learnhub/sync/SyncPolicies.kt` — `BackoffCalculator`, `SyncPayloadSanitizer`, `RetryClassifier`, `ConflictResolver`.
- `app/src/main/java/com/example/learnhub/sync/LmsSyncEnqueuer.kt` — repository-facing interface decoupling enqueueing from Room/WorkManager for JVM unit tests.
- `app/src/main/java/com/example/learnhub/sync/SyncEngine.kt` — queue execution engine, conflict resolution helpers, account lifecycle hooks (`onUserSignedIn`, `onUserSignedOut`), and `pullCloudStateForUser`.
- `app/src/main/java/com/example/learnhub/sync/CloudSyncWorker.kt` — `CoroutineWorker` and `SyncSchedulerImpl` using WorkManager `2.12.0`.
- `app/src/main/java/com/example/learnhub/sync/SyncServiceLocator.kt` — process-scoped singleton initialized in `LearnHubApplication.onCreate()`.

## Room Schema Evolution (v14 → v15)

- Added `SyncOperationEntity` (`sync_operations` table) to `LearnHubDatabase` (`version = 15`).
- Added `MIGRATION_14_15` creating `sync_operations` and 3 indexes (`idempotencyKey` unique, `(ownerUserId, status, nextAttemptAt)`, `(ownerUserId, entityType, entityId)`), followed by `PRAGMA foreign_key_check`.
- Exported Room schema snapshot: `app/schemas/com.example.learnhub.data.LearnHubDatabase/15.json`.
- Zero destructive migrations; existing v8–v14 data is preserved.

## Account Isolation & Auth Lifecycle

- Every row in `sync_operations` requires a non-blank `ownerUserId` (Supabase user UUID).
- Before executing **each** operation inside `SyncEngine.processPendingOperations`, the active session UUID from `SyncSessionProvider` is re-verified against `op.ownerUserId`.
- If the user is signed out (`pausedForAuth`) or another account is active (`pausedForAccountMismatch`), execution halts immediately without running or deleting the queued row.
- `onUserSignedOut()` cancels WorkManager jobs while leaving User A's queued operations intact under User A's `ownerUserId`.
- `onUserSignedIn(userId)` recovers stuck `PROCESSING` rows strictly for `userId`, registers periodic sync, and schedules immediate sync if runnable ops exist for `userId`.

## Security Controls Preserved

- No service-role credentials embedded in Android code.
- Error messages persisted in `sync_operations.lastErrorMessage` pass through `SyncPayloadSanitizer.sanitizeErrorMessage(...)` to redact tokens, keys, cookies, passwords, and OTPs.
- Student quiz submissions use server-side RPC `submit_quiz_attempt_idempotent` and never fabricate scores locally or read answer keys (`is_correct`).
- `SupabaseSubmissionInsertDto` intentionally omits `id`, `score`, `feedback`, `graded_by`, and `graded_at`; `SupabaseSubmissionUpdateDto` exposes non-grading fields only.
- Authorization-sensitive mutations (enrollment approval, grading, course/quiz/assignment/announcement management) enforce existing Phase A2 PostgreSQL RLS and server-side RBAC.

## Out of Scope

- Supabase Storage binary file upload.
- FCM / push notifications.
- Major UI redesign (sync status feedback reuses `CourseCatalogueScreen`'s existing `cloudSyncMessage` slot).
- Deploying migrations or Edge Functions to production (`kwglzrrtjukqjdwzcprn`).
