# PHASE B.3 — Final Report: Staging Environment Provisioning & Safe Backend Deployment

## A. Overall Status
**COMPLETED** — Dedicated non-production Supabase staging project **`learnhub-staging`** (`jnkvtexlalmgmgmjnvec`) is provisioned, isolated from production (`kwglzrrtjukqjdwzcprn`), migrated (all 6 migrations `Local == Remote`, `29/29` RLS tables), verified live (all 5 applicable SQL verification scripts passed, `0` advisor `ERROR`s), deployed with all 9 Edge Functions (`ACTIVE` v1) and 11 fresh custom staging secrets, configured with staging Auth settings and 5 synthetic role accounts, and built into a verified side-by-side Android staging APK (`app/build/outputs/apk/staging/app-staging.apk`).

Optional manual Dashboard enhancements (Google OAuth provider, HIBP toggle, staging SMTP sandbox, `otp_length = 8` alignment, and non-blocking `db advisors` `WARN` cleanup) are transparently documented below and in [`docs/PHASE_B3_AUTH_CONFIGURATION.md`](docs/PHASE_B3_AUTH_CONFIGURATION.md) and [`docs/PHASE_B3_SECURITY_VERIFICATION.md`](docs/PHASE_B3_SECURITY_VERIFICATION.md).

## B. Git Status
- **Branch:** `phase-b3-staging-setup` (recreated from `0a60d73c5f9df7f267711cb20671e3346e5430f7`, matching `main` / `origin/main`)
- **Protected branches (`main` and divergent remote branches):** Untouched during Phase B.3 live deployment; **not merged into `main`**
- **Push status:** Committed and pushed to `origin/phase-b3-staging-setup` (exact HEAD SHA reported in final session summary).

## C. Staging Project
- **Provisioned & verified distinct?** **YES** (confirmed via `supabase projects list`, CLI `3.6.0`)
- **Staging:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`, `https://jnkvtexlalmgmgmjnvec.supabase.co`, West EU / Ireland, Org `fnpschleomjzxdgqrops`, created `2026-12-15 07:27:08 UTC`)
- **Production *(untouched)*:** `Roshani App` (`kwglzrrtjukqjdwzcprn`, `https://kwglzrrtjukqjdwzcprn.supabase.co`, Northeast Asia / Tokyo, created `2026-12-10 03:54:37 UTC`)
- **CLI targeting safety:** Supabase CLI `3.6.0` used explicit `--remote=jnkvtexlalmgmgmjnvec` on every remote command (`Target: project jnkvtexlalmgmgmjnvec (not the linked project)`). Local `supabase/.temp/project-ref` still points to production (`kwglzrrtjukqjdwzcprn`) and was intentionally not used or modified.
- **Details:** [`docs/PHASE_B3_STAGING_SETUP.md`](docs/PHASE_B3_STAGING_SETUP.md).

## D. Environment Separation & Staging APK
- Root `.env.staging` created (git-ignored; public staging publishable key only, verified does not start with `sb_secret_`).
- `supabase/.env.staging` created (git-ignored; fresh CSPRNG staging Edge Function secrets only).
- `staging` buildType uses `applicationIdSuffix = ".staging"` and `versionNameSuffix = "-staging"`, with build-time (`:app:validateStagingConfig`) and runtime (`SupabaseEnvironment.kt`) fail-closed guards.
- **Staging APK built:** `.\gradlew.bat :app:assembleStaging --console=plain` → **`BUILD SUCCESSFUL in 3m 47s`** (`40 actionable tasks: 40 executed`, configuration cache stored).
- **Artifact:** `app/build/outputs/apk/staging/app-staging.apk` (**`21,000,393` bytes**).
- **Verified `BuildConfig`:** `APPLICATION_ID="com.example.learnhub.staging"`, `BUILD_TYPE="staging"`, `VERSION_NAME="1.0-staging"`, `APP_ENV="staging"`, `PRODUCTION_PROJECT_REF="kwglzrrtjukqjdwzcprn"`, `SUPABASE_PROJECT_REF="jnkvtexlalmgmgmjnvec"`, `SUPABASE_URL="https://jnkvtexlalmgmgmjnvec.supabase.co"` (publishable key redacted).
- **Details:** [`docs/PHASE_B3_ENVIRONMENT_SEPARATION.md`](docs/PHASE_B3_ENVIRONMENT_SEPARATION.md).

## E. Migration Deployment & Recovery Incident
- **Initial staging state:** Empty (`public_table_count = 0`, 0 migrations, 0 functions, 0 secrets).
- **Applied:** `phase1_fresh_baseline.sql` + all **6 ordered migrations** (`20261211000001` through `20261217000001`). Verified via `supabase migration list --remote=jnkvtexlalmgmgmjnvec`: **all 6 `Local == Remote`**.
- **Public table RLS:** **`29/29`** public tables with `rowsecurity = true`.
- **Incident & recovery (reported honestly):** `supabase db push --remote=jnkvtexlalmgmgmjnvec --yes` applied `20261211000001` and `20261211000002`, then hit a transient `effect/sql/SqlError: Connection error` inside `20261214000001_phase3_core_learning.sql` at statement 123 (`CREATE TRIGGER trg_quizzes_updated_at`). The migration rolled back cleanly, leaving orphaned `idle in transaction` session PID **`11542`** holding a DDL lock (causing a subsequent statement timeout `SQLSTATE 57014`). PID `11542` was diagnosed via `pg_stat_activity`, safely terminated with `pg_terminate_backend(11542)`, and the remaining 4 migrations were applied atomically via single-file `supabase db query --remote=jnkvtexlalmgmgmjnvec --yes --file` and recorded in `supabase_migrations.schema_migrations` (`38s` total).
- **Details:** [`docs/PHASE_B3_MIGRATION_DEPLOYMENT.md`](docs/PHASE_B3_MIGRATION_DEPLOYMENT.md).

## F. Edge Functions & Staging Secrets
- **Deployed:** **9/9** Edge Functions **`ACTIVE` v1** on `jnkvtexlalmgmgmjnvec` via `--use-api --yes`:
  - `verify_jwt = false`: `auth-oauth-init`, `auth-otp-send`, `auth-otp-verify`, `auth-login-guard`
  - `verify_jwt = true`: `auth-oauth-callback`, `auth-token-session`, `admin-update-role`, `admin-user-management`, `admin-management`
- **Secrets (names only — zero values/digests exposed):** **11 custom staging secrets** (fresh CSPRNG `TOKEN_ENCRYPTION_KEY` 32B & `CSRF_HMAC_SECRET` 48B) + **7 Supabase-managed runtime secrets**.
- **Details:** [`docs/PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md`](docs/PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md).

## G. Authentication, Synthetic Accounts & Security Advisors
- **Auth config pushed (`exit 0`):** `auth.additional_redirect_urls = ["learnhub://auth-callback"]`, `auth.email.otp_expiry = 600`. Live `/auth/v1/settings`: `external.email = True`, `mailer_autoconfirm = False`, `external.google = False`.
- **5 synthetic accounts verified live** (unique CSPRNG passwords used in memory only — reset in Staging Dashboard for manual Phase B.4 login):
  - `staging-admin@example.test` (`63e398d9-b8ca-4883-8a04-d2218d148eb3`): `Admin`, `ACTIVE` *(bootstrapped once via DB)*
  - `staging-faculty@example.test` (`a9d2a075-57be-4b50-89ab-5df8ebaefc84`): `Faculty`, `ACTIVE` *(promoted via live `admin-update-role`)*
  - `staging-reviewer@example.test` (`3dba3b15-3769-4e6c-8a5e-1259aea5b3af`): `Faculty`, `ACTIVE` *(promoted via live `admin-update-role`)*
  - `staging-student-a@example.test` (`a75434a7-6f1e-4148-97cd-7157eb94ac85`): `Student`, `ACTIVE`
  - `staging-student-b@example.test` (`519a7b0c-f1c0-4872-b0d6-81fe2031195e`): `Student`, `ACTIVE`
- **DB Security Advisors:** **`0` `ERROR`s**; `WARN`s: `anon_security_definer_function_executable: 1` (`enforce_enrollment_status_transition`), `authenticated_security_definer_function_executable: 15`, `multiple_permissive_policies: 24`.
- **Optional manual Dashboard follow-ups (non-blocking for Phase B.4 email/password tests):** Google OAuth provider, HIBP leaked-password toggle, staging SMTP sandbox, `auth.email.otp_length = 8` alignment vs `6` schema default, `auth.email.enable_signup` CLI v4 deprecation notice, and `db advisors` `WARN` cleanup.
- **Details:** [`docs/PHASE_B3_AUTH_CONFIGURATION.md`](docs/PHASE_B3_AUTH_CONFIGURATION.md), [`docs/PHASE_B3_SECURITY_VERIFICATION.md`](docs/PHASE_B3_SECURITY_VERIFICATION.md).

## H. Test Results (Categorized Honestly)

### Passed (Live Staging Execution)
- `supabase migration list --remote=jnkvtexlalmgmgmjnvec`: **6/6 `Local == Remote`**, **`29/29`** public tables with RLS enabled.
- Live SQL verification (`BEGIN; ... ROLLBACK;`):
  - `phase3_rls_verification.sql`: **PASS (`exit 0`)**
  - `phase4_rls_verification.sql`: **PASS (`exit 0`)**
  - `phase_a2_upgrade_and_authz_verification.sql`: **PASS (`exit 0`)**
  - `phase_b_idempotency_verification.sql`: **PASS (`exit 0`)**
  - `phase_b2_atomic_quiz_options_verification.sql`: **PASS (`exit 0`)**
  - Post-rollback check: `auth_users: 0, profiles: 0, courses: 0, quizzes: 0`.
- Live REST/RPC/EF smoke checks:
  - `GET /rest/v1/profiles?select=id,role` (anon) → **`401`**
  - `POST /rest/v1/rpc/replace_quiz_options` (anon) → **`401`**
  - `POST /functions/v1/admin-management` (anon) → **`401`**
  - `POST /functions/v1/admin-user-management` (anon) → **`401`**
  - `GET /rest/v1/courses?select=id,title&limit=5` (Admin JWT) → **`200 []`**
  - `POST /functions/v1/admin-update-role` (Admin JWT) → **`200 OK`** (promoted Faculty & Reviewer)
- `.\gradlew.bat :app:assembleStaging --console=plain`: **`BUILD SUCCESSFUL in 3m 47s`** (`app-staging.apk`, `21,000,393` bytes).
- `supabase db advisors --remote=jnkvtexlalmgmgmjnvec`: **`0` `ERROR`s** (`WARN` counts above).

### Passed (Earlier in Same Session on Identical Source Code)
- `deno check`: **`9/9` passed, `0` failed**; `deno test --allow-env supabase/functions`: **`28 passed | 0 failed`**.
- `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks :app:lintDebug :app:assembleDebug --console=plain`: **`BUILD SUCCESSFUL in 9m 8s`**; JVM unit **`64/64`** (`0` fail / `0` err / `0` skip, incl. `6/6` `SupabaseEnvironmentTest`); lint **`0` fatal / `0` errors / `39` warnings**; `assembleDebug` **PASS**.
- `:app:validateStagingConfig` negative safety tests: missing config (`exit 1`), prod ref `kwglzrrtjukqjdwzcprn` (`exit 1`), `sb_secret_` prefix (`exit 1`).

### Previously Verified (Earlier Phases / CI)
- Full Android instrumented suite (`Medium_Phone(AVD) - 17`, Phase B.2): **`72/72` passed**.
- GitHub Actions Dual-Path SQL CI (run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) on `3b4256a`): **Path A & Path B both `success`** (covers `phase_a2_legacy_preservation_verification.sql`, which is N/A on fresh staging DB).

### Not Applicable / Manual Follow-Up
- `phase_a2_legacy_preservation_verification.sql`: N/A on fresh staging DB (Path B legacy-upgrade fixture only; verified in CI).
- Optional Dashboard items listed in Section G (non-blocking for Phase B.4 email/password tests).

## I. Deliverables
- [PHASE_B3_FINAL_REPORT.md](PHASE_B3_FINAL_REPORT.md)
- [docs/PHASE_B3_STAGING_SETUP.md](docs/PHASE_B3_STAGING_SETUP.md)
- [docs/PHASE_B3_MIGRATION_DEPLOYMENT.md](docs/PHASE_B3_MIGRATION_DEPLOYMENT.md)
- [docs/PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md](docs/PHASE_B3_EDGE_FUNCTION_DEPLOYMENT.md)
- [docs/PHASE_B3_AUTH_CONFIGURATION.md](docs/PHASE_B3_AUTH_CONFIGURATION.md)
- [docs/PHASE_B3_SECURITY_VERIFICATION.md](docs/PHASE_B3_SECURITY_VERIFICATION.md)
- [docs/PHASE_B3_ENVIRONMENT_SEPARATION.md](docs/PHASE_B3_ENVIRONMENT_SEPARATION.md)
- [docs/PHASE_B3_B4_HANDOFF.md](docs/PHASE_B3_B4_HANDOFF.md)

## J. Production Safety Confirmation
Production Supabase project **`kwglzrrtjukqjdwzcprn`** (`https://kwglzrrtjukqjdwzcprn.supabase.co`) remained **completely untouched**: zero migrations, zero DDL/DML, zero Edge Function deployments, zero Auth changes, zero secret changes, zero RLS changes, zero record modifications.

## K. Phase B.4 Handoff
Staging is **READY** for Phase B.4 live Android-to-Supabase integration testing. See [`docs/PHASE_B3_B4_HANDOFF.md`](docs/PHASE_B3_B4_HANDOFF.md) for password reset, course fixture/`faculty_course_assignments` seeding, side-by-side APK installation (`com.example.learnhub.staging`), and the live CRUD/offline/conflict/isolation test matrix.

PHASE B.3 COMPLETED
