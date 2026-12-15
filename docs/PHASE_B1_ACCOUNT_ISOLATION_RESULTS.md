# Phase B.1 — Account Isolation Verification Results

## Summary

| Verification Layer | Status | Details |
|---|---|---|
| Local Room + `SyncEngine` fake-remote isolation | **PASS** | Verified in `PhaseBSyncInstrumentedTest#accountIsolation_logoutPauses_andUserBNeverExecutesUserAQueue` |
| Ephemeral PostgreSQL RLS cross-user isolation | **PASS** | Verified in GitHub Actions CI run `49475001411` (`phase3_rls_verification.sql`, `phase4_rls_verification.sql`, `phase_b_idempotency_verification.sql`) |
| Deno Edge Function cross-user isolation | **PASS** | Verified in local Deno regression (`28 / 28`) |
| Live Staging Android ↔ Supabase multi-account isolation | **NOT RUN (BLOCKED)** | No non-production staging Supabase project exists |

## Verified Local Isolation Guarantees (`SyncEngine` & `SyncOperationDao`)

1. Every `sync_operations` row stores a non-blank `ownerUserId` (Supabase user UUID).
2. `SyncEngine.processPendingOperations` checks `sessionProvider.isAuthenticated()` and matches `expectedOwnerUserId` against the active session UUID before starting.
3. Before **each individual operation**, `SyncEngine` re-verifies `sessionProvider.currentUserId() == op.ownerUserId`; any sign-out or account switch halts execution immediately without deleting or executing the row.
4. `onUserSignedOut()` cancels WorkManager jobs while leaving User A's queued operations intact under User A's `ownerUserId`.
5. `onUserSignedIn(userId)` recovers stuck `PROCESSING` rows strictly scoped to `ownerUserId = userId` and schedules WorkManager only if runnable ops exist for `userId`.
6. `pullCloudStateForUser` verifies `sessionProvider.isAuthenticated() && sessionProvider.currentUserId() == activeUserId` before pulling any data.

## Pending Live Staging Account-Switch Checklist (Section 8)

All steps below are ready to run once staging accounts (`Admin`, `Faculty`, `Reviewer`, `Student A`, `Student B`) are provisioned:
1. Sign in as Student A → create pending offline ops → log out.
2. Sign in as Student B → trigger sync → confirm Student A's ops do **not** execute under Student B and remain intact in `sync_operations`.
3. Confirm Student B cannot query Student A's remote records via staging REST/PostgREST RLS.
4. Sign back in as Student A → confirm Student A's pending ops resume and succeed.
5. Repeat with Faculty/Reviewer/Student role boundaries (including Reviewer read-only enforcement).
