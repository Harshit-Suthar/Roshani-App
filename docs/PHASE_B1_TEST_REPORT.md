# Phase B.1 — Automated Regression & Live Verification Test Report

## Summary Matrix by Verification Layer

| Layer | Suite | Environment | Result |
|---|---|---|---|
| **Local automated verification** | `deno check` (all 9 Edge Functions) | Local (`deno 2.9.9`) | **9 / 9 passed** (`failures=0`) |
| **Local automated verification** | `deno test --allow-env` (3 test suites) | Local (`deno 2.9.9`) | **28 passed / 0 failed** (`783ms`) |
| **Local automated verification** | `:app:testDebugUnitTest --rerun-tasks` | Local JVM | **55 / 55 passed** (`0` fail, `0` err, `0` skip) |
| **Local automated verification** | `:app:lintDebug` | Local Gradle | **0 errors, 39 warnings** |
| **Local automated verification** | `:app:assembleDebug` | Local Gradle | **BUILD SUCCESSFUL** |
| **Local automated verification** | `:app:connectedDebugAndroidTest` | `Medium_Phone(AVD) - 17` (`emulator-5554`) | **68 / 68 passed** (`0` fail, `0` err, `0` skip) |
| **Ephemeral PostgreSQL verification** | Phase A2 dual-path + Phase B idempotency SQL | GitHub Actions CI run `49475001411` (`91ea1717ed370341633c09bd572ae663672e396f`) | **PASS (`completed / success`)** *(no SQL/workflow changes in B.1)* |
| **Actual staging database verification** | Migrations + RLS scripts on staging | Non-production staging Supabase | **NOT EXECUTED (BLOCKED — no staging project exists)** |
| **Actual Android-to-Supabase integration** | Live CRUD, offline sync, conflict, account switch | Non-production staging Supabase | **NOT EXECUTED (BLOCKED — no staging project exists)** |
| **Manual Dashboard configuration** | Auth, OTP, Google OAuth, secrets | Staging Dashboard | **NOT EXECUTED (BLOCKED — no staging project exists)** |
| **Production deployment status** | `kwglzrrtjukqjdwzcprn` | Production Supabase | **UNTOUCHED (prohibited)** |

## Instrumented Test Breakdown (68 / 68)

- `AuthSecurityInstrumentedTest`: 3 / 0 / 0 / 0
- `CourseDeletionCleanupTest`: 1 / 0 / 0 / 0
- `ExampleInstrumentedTest`: 1 / 0 / 0 / 0
- `LearningDashboardTest`: 4 / 0 / 0 / 0
- `Migration8To9Test`: 4 / 0 / 0 / 0
- `Migration9To10Test`: 3 / 0 / 0 / 0
- `Migration10To11Test`: 4 / 0 / 0 / 0
- `Migration11To12Test`: 10 / 0 / 0 / 0
- `Migration12To13Test`: 1 / 0 / 0 / 0
- `Migration13To14Test`: 2 / 0 / 0 / 0
- `Migration14To15Test`: 2 / 0 / 0 / 0
- `MigrationRuntimeFixesTest`: 6 / 0 / 0 / 0
- `Phase4RoleAndDashboardUiTest`: 5 / 0 / 0 / 0
- `PhaseBSyncInstrumentedTest`: **8 / 0 / 0 / 0** *(added `missingVersionMetadata_flagsConflict_andManualRetryResetsQueue`)*
- `RoleAccessControlTest`: 14 / 0 / 0 / 0

## Deno Edge Function Type Check (9 / 9)

- `admin-management/index.ts` — OK
- `admin-update-role/index.ts` — OK
- `admin-user-management/index.ts` — OK
- `auth-login-guard/index.ts` — OK
- `auth-oauth-callback/index.ts` — OK
- `auth-oauth-init/index.ts` — OK
- `auth-otp-send/index.ts` — OK
- `auth-otp-verify/index.ts` — OK
- `auth-token-session/index.ts` — OK

## New / Updated Assertions in Phase B.1

1. `PhaseBSyncPoliciesAndQueueTest#conflictResolver_detectsNewerRemoteVersionWithSkewTolerance` — verifies `baseLocalUpdatedAtMs == null`, `baseLocalUpdatedAtMs == 0L`, and `remoteUpdatedAtMs == null` all fail closed with `ConflictOutcome.UnresolvedConflict` (no existing assertion weakened).
2. `PhaseBSyncInstrumentedTest#missingVersionMetadata_flagsConflict_andManualRetryResetsQueue` — verifies missing server `updatedAt` flags `CONFLICT` without overwriting remote data, and `resolveConflictRetryLocal` resets to `PENDING` (`retryCount = 0`).
