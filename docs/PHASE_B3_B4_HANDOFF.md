# Phase B.3 → Phase B.4 Handoff

## 1. Current Readiness Summary

| Prerequisite for Phase B.4 Live Android-to-Supabase Testing | Status | Notes |
|---|---|---|
| Phase B.2 sync defect remediation & full instrumented tests (`72/72`) | **READY** | Complete at `c03b1c2f67e52af381bbb188b1e633d3b680fdd2` |
| Dual-path SQL migrations verified on ephemeral PostgreSQL | **READY** | CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) (Path A & Path B **success**) |
| Android `staging` buildType + fail-closed guards (build-time + runtime) | **READY** | Rejects `kwglzrrtjukqjdwzcprn`, non-HTTPS, host mismatch, and `sb_secret_*` |
| Staging `.env.staging.example` & `supabase/.env.staging.example` templates | **READY** | Tracked, credential-free; real `.env.staging` files git-ignored |
| Dedicated Supabase staging project provisioned | **BLOCKED (Owner Action)** | Only production (`kwglzrrtjukqjdwzcprn`) exists |
| Migrations `20261211000001`–`20261217000001` applied to staging | **BLOCKED** | Waiting on staging project |
| All 9 Edge Functions & fresh secrets deployed to staging | **BLOCKED** | Waiting on staging project |
| Staging Auth settings & 5 synthetic role accounts created | **BLOCKED** | Waiting on staging project |
| Live staging RLS SQL verification re-run | **BLOCKED** | Waiting on staging project |

## 2. Exact Steps to Unblock Phase B.4

1. Project owner creates `learnhub-staging` in the Supabase Dashboard (see [`docs/PHASE_B3_STAGING_SETUP.md`](PHASE_B3_STAGING_SETUP.md)).
2. Verify `<STAGING_PROJECT_REF>` != `kwglzrrtjukqjdwzcprn`.
3. Follow [`docs/PHASE_B3_MIGRATION_DEPLOYMENT.md`](PHASE_B3_MIGRATION_DEPLOYMENT.md) to apply the Phase 1 baseline (if empty) + 6 ordered migrations and run all SQL verification scripts inside `BEGIN; ... ROLLBACK;`.
4. Follow [`docs/PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md`](PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md) to upload fresh staging secrets and deploy all 9 Edge Functions.
5. Follow [`docs/PHASE_B3_AUTH_CONFIGURATION.md`](PHASE_B3_AUTH_CONFIGURATION.md) to configure Auth and create the 5 synthetic identities (`Admin`, `Faculty`, `Reviewer`, `Student A`, `Student B`).
6. Copy `.env.staging.example` → `.env.staging` with the staging ref, URL, and publishable key, then build:
   ```powershell
   .\gradlew.bat :app:assembleStaging --console=plain
   ```
7. Confirm the installed app package is `com.example.learnhub.staging` (`BuildConfig.APP_ENV == "staging"`, `BuildConfig.SUPABASE_PROJECT_REF == "<STAGING_PROJECT_REF>"`) before running Phase B.4 live CRUD, offline queue, reconnect, conflict, and cross-account isolation tests.

## 3. Do Not Run Yet
- Do **NOT** execute Phase B.4 live write/offline/reconnect tests until every **BLOCKED** item in Section 1 is completed and positively verified against `<STAGING_PROJECT_REF>`.
- Do **NOT** touch production project `kwglzrrtjukqjdwzcprn`.
