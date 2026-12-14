# Roshani LMS – Phase 1 + Phase 2 Backend Verification & Staging Readiness Report

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Working Branch:** `integration/phase1-phase2-consolidation`
- **Base Code Commit Verified:** `c1e7e73` (plus additional Deno test coverage in `supabase/functions/_shared/security_functions_test.ts` and this report)
- **Protected Branches Untouched:** `main`, `harshit`, `harshil`, `refs/backups/*`
- **Date:** 2026-12-14
- **Final Status:** **`BLOCKED – SECURITY OR CONFIGURATION ISSUES`** *(Code & migration artifacts are hardened and aligned, but staging deployment is currently blocked by local/environment configuration & verification prerequisites: `DENO_NOT_INSTALLED`, `SUPABASE_CLI_NOT_INSTALLED`, no staging `project-ref` or `supabase/.env` configured, and uninspected live `pg_policies` on the target database.)*

---

## 1. Environment Verification (Step 1)

All checks were performed strictly read-only without printing or logging any secret values.

| Check | Result | Details |
| --- | --- | --- |
| **Git Branch & Cleanliness** | **PASS** | Active branch is `integration/phase1-phase2-consolidation`. `supabase/config.toml` has zero diff against `HEAD` (`c1e7e73`). |
| **Deno CLI** | **MISSING (`DENO_NOT_INSTALLED`)** | `deno` not found on `PATH` or standard Windows user/package-manager paths (`%USERPROFILE%\.deno\bin`, WinGet, Scoop, Chocolatey). |
| **Supabase CLI** | **MISSING** | `supabase` not found on `PATH` or standard Windows paths (`npx` is available at `C:\Program Files\nodejs\npx.ps1`, but project is unlinked). |
| **Root `.env` (Android client)** | **PRESENT (Client-only)** | Contains `SUPABASE_URL` (no `staging`/`stage`/`dev`/`local` hint in host) and `SUPABASE_PUBLISHABLE_KEY` (`len=46`, publishable format). No backend secrets present. |
| **`supabase/.env` (Backend secrets)** | **MISSING** | Only `supabase/.env.example` exists. Backend secrets (`SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, etc.) are not provisioned locally. |
| **`supabase/.temp/project-ref`** | **MISSING** | Workspace is not linked to any Supabase CLI project. |
| **Process Environment Variables** | **UNSET** | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_PUBLISHABLE_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, `SUPABASE_ACCESS_TOKEN`, `SUPABASE_DB_PASSWORD`, `SUPABASE_PROJECT_REF` are all unset. |
| **Target Environment Identification** | **UNIDENTIFIED / STOPPED** | Because no `supabase/.temp/project-ref` or `supabase/.env` exists and the root `.env` URL carries no staging indicator, no remote project can be positively identified as staging. Per safety rules, **zero remote commands were executed**. |

---

## 2. Deno Backend Test Execution & Static Coverage Audit (Step 2)

- **Execution Status:** **NOT EXECUTED (`DENO_NOT_INSTALLED`)** — Deno tests were not run locally and no test output was fabricated.
- **Static Audit & Coverage Additions:** Audited `supabase/functions/_shared/crypto_test.ts` (4 tests) and `supabase/functions/_shared/security_functions_test.ts` (previously 7 tests, expanded to 10 tests) against all required backend behaviors:

| Requirement | Test Coverage Location | Static Coverage Status | Execution Status |
| --- | --- | --- | --- |
| OAuth PKCE & nonce enforcement | `security_functions_test.ts` (`OAuth init requires valid PKCE...`, `OAuth callback rejects ... missing nonce`) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| Invalid / tampered / expired / reused OAuth state | `crypto_test.ts` + `security_functions_test.ts` (added explicit `CSRF_SIGNATURE_MISMATCH` callback test) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| OTP expiration & resend limits (`COOLDOWN` + `MAX_RESENDS`) | `security_functions_test.ts` (added `auth-otp-send & auth-otp-verify enforce OTP max resends and expiration`) | Covered (429 `OTP_MAX_RESENDS_EXCEEDED`, 410 `OTP_EXPIRED`) | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| Login brute-force protection & 15m lockout | `crypto_test.ts` + `security_functions_test.ts` (`auth-login-guard blocks record_failure DoS, scopes IP+email 15m lockout...`) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| AES-256-GCM encryption, decryption, AAD & key rotation | `crypto_test.ts` (`AES-256-GCM encrypts, decrypts, and rejects tampered ciphertext`) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| Token rotation, reuse detection & concurrent requests | `security_functions_test.ts` (added `Promise.all` concurrent `rotate` race test verifying `200` + `401 TOKEN_REUSE_DETECTED` family revocation) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| Unauthorized role updates (`Student` / `Faculty` -> `Admin`) | `crypto_test.ts` + `security_functions_test.ts` (`admin-update-role enforces strict RBAC without leaking caller role`) | Covered | `NOT EXECUTED (DENO_NOT_INSTALLED)` |
| RLS / cross-user authorization expectations | `security_functions_test.ts` (added cross-user `rotate` `404` & cross-user `login-guard check` `403` isolation tests; live DB RLS requires PostgreSQL check) | Edge isolation covered; live SQL RLS pending | `NOT EXECUTED (DENO_NOT_INSTALLED)` |

**Required Command Once Deno Is Available:**
```bash
deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts
```

---

## 3. SQL Migration & Policy Audit (Step 3)

Reviewed both migration files in `supabase/migrations/`:
- `supabase/migrations/20261211000001_phase2_auth_security.sql` (364 lines)
- `supabase/migrations/20261211000002_phase2_security_hardening.sql` (692 lines)

*(Note: Phase 1 remote tables such as `public.profiles` and `public.courses` do not have creation SQL files in `supabase/migrations/`; they are assumed pre-existing in the target Supabase project.)*

### 3.1 RLS, Grants, `SECURITY DEFINER`, Triggers & Policy Summary

| Object | RLS Enabled | Grants (`PUBLIC` / `anon` / `authenticated` / `service_role`) | Key Protections & Findings |
| --- | --- | --- | --- |
| `public.profiles` | Yes | `PUBLIC`/`anon`: Revoked; `authenticated`: `SELECT, INSERT, UPDATE` (no `DELETE`); `service_role`: `ALL` | Non-recursive `is_admin()` & `current_user_role()` (`STABLE SECURITY DEFINER SET search_path = ''`); `profiles_role_check` enforces `('Student','Instructor','Faculty','Admin')`; `profiles_insert_own_student` enforces `role = 'Student'`; `profiles_update_own_no_role_change` blocks self-escalation; `trg_prevent_unauthorized_role_insert` & `trg_prevent_unauthorized_role_change` block unauthorized role writes at DB trigger level while permitting `service_role`, `is_admin()`, and direct DBA SQL Editor sessions (`request.jwt.claims = ''`). |
| `public.auth_security_audit_logs` | Yes | `PUBLIC`/`anon`: Revoked; `authenticated`: `SELECT` only (`audit_logs_admin_select` requires `public.is_admin()`); `service_role`: `ALL` | Append-only from `service_role` / `SECURITY DEFINER` triggers; non-admins cannot read or write audit logs. |
| `public.auth_lockouts` | Yes | `PUBLIC`/`anon`/`authenticated`: Revoked; `service_role`: `ALL` | Zero PostgREST policies; accessed exclusively via `service_role` / `SECURITY DEFINER` RPCs (`check_auth_lockout_status`, `check_and_record_auth_failure`). |
| `public.oauth_csrf_states` | Yes | `PUBLIC`/`anon`/`authenticated`: Revoked; `service_role`: `ALL` | Zero PostgREST policies; atomic single-use consumption via `consume_oauth_csrf_state(...)`. |
| `public.email_otp_challenges` | Yes | `PUBLIC`/`anon`/`authenticated`: Revoked; `service_role`: `ALL` | Zero PostgREST policies; advisory-locked `issue_email_otp_challenge(...)` and `record_otp_verification_result(...)`. |
| `public.encrypted_auth_tokens` | Yes | `PUBLIC`/`anon`/`authenticated`: Revoked; `service_role`: `ALL` | Zero PostgREST policies; atomic `rotate_encrypted_auth_token(...)` (`FOR UPDATE`) and optimistic `rekey_encrypted_auth_token(...)`. |
| `public.auth_rate_limits` | Yes | `PUBLIC`/`anon`/`authenticated`: Revoked; `service_role`: `ALL` | Zero PostgREST policies; advisory-locked `check_ip_rate_limit(...)`. |

### 3.2 `SECURITY DEFINER` Functions Audit
All 12 functions across both migrations (`is_admin`, `current_user_role`, `prevent_unauthorized_role_change`, `admin_update_user_role`, `check_ip_rate_limit`, `consume_oauth_csrf_state`, `rotate_encrypted_auth_token`, `rekey_encrypted_auth_token`, `check_auth_lockout_status`, `check_and_record_auth_failure`, `issue_email_otp_challenge`, `record_otp_verification_result`) set `SET search_path = ''`, schema-qualify all objects (`public.*`, `pg_catalog.*`, `auth.*`), revoke `EXECUTE` from `PUBLIC` and `anon`, and (for all 9 privileged RPCs + trigger function) revoke `EXECUTE` from `authenticated` and assert `auth.role() = 'service_role'`.

### 3.3 Potential Conflicts with Existing Live Database Policies (Must Verify Before `db push`)
1. **Unlisted Legacy Permissive Policies (`OR` Semantics Risk):** `20261211000001_phase2_auth_security.sql` safely avoids blind `FOR pol IN pg_policies` loops and drops only explicit known policy names (`"Public profiles are viewable by everyone."`, `"Users can insert their own profile."`, `"Users can update own profile."`, plus Phase 2 policy names). If the target database has any **other** pre-existing `PERMISSIVE` policy on `public.profiles` (e.g., `"Allow individual read access"` or `"Enable read access for all users"`), PostgreSQL evaluates permissive policies with `OR`, which could leave broader `SELECT` or `UPDATE` access active.
2. **Pre-existing `public.profiles` Table & Legacy `role` Values:** `20261211000001_phase2_auth_security.sql` alters `public.profiles` and adds `CHECK (role IN ('Student', 'Instructor', 'Faculty', 'Admin'))`. `public.profiles` must already exist on staging, and any legacy rows with lowercase/null/non-conforming `role` values will cause `ADD CONSTRAINT profiles_role_check` to fail and roll back the migration.
3. **Unmigrated Phase 1 `public.courses` Policies:** `public.courses` RLS and policies are managed outside `supabase/migrations/` and must be verified live in staging (read access vs Admin/Staff-only write restrictions).
4. **Signup Trigger Compatibility (`auth.users` -> `public.profiles`):** If a `handle_new_user()` trigger inserts `NEW.role = 'Student'`, `trg_prevent_unauthorized_role_insert` permits it cleanly; any trigger attempting to assign a non-`Student` role without `service_role` will be rejected (`42501`).

**Required Read-Only Pre-Flight SQL Inspection (Run in Staging SQL Editor BEFORE `supabase db push`):**
```sql
SELECT relname, relrowsecurity, relforcerowsecurity
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public' AND relkind = 'r'
ORDER BY relname;

SELECT schemaname, tablename, policyname, permissive, roles, cmd, qual, with_check
FROM pg_policies
WHERE schemaname = 'public'
  AND tablename IN (
    'profiles', 'courses', 'auth_security_audit_logs',
    'auth_lockouts', 'oauth_csrf_states', 'email_otp_challenges',
    'encrypted_auth_tokens', 'auth_rate_limits'
  )
ORDER BY tablename, policyname;

SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee IN ('anon', 'authenticated')
ORDER BY table_name, grantee, privilege_type;

-- Verify no existing profiles rows violate profiles_role_check:
SELECT id, role FROM public.profiles
WHERE role IS NULL OR role NOT IN ('Student', 'Instructor', 'Faculty', 'Admin');
```

---

## 4. Supabase Staging Deployment Preparation (Step 4)

### 4.1 Edge Functions & `supabase/config.toml` Verification

| Function | `config.toml` `verify_jwt` | Handler Auth & Protections | Android Client Caller | Status |
| --- | --- | --- | --- | --- |
| `auth-oauth-init` | `false` | Pre-login; strict redirect URI allowlist, mandatory S256 PKCE `codeChallenge`, HMAC-SHA256 CSRF state + `clientNonce`, IP rate limit (20/min) | `GoogleOAuthManager` -> `SupabaseEdgeSecurityService.initGoogleOAuth` | **Verified** |
| `auth-oauth-callback` | `true` | `requireAuthenticatedUser`, rejects spoofed identity/token fields, timing-safe nonce check, atomic `consume_oauth_csrf_state`, GoTrue refresh-token ownership check, AES-256-GCM encryption | `GoogleOAuthManager` -> `SupabaseEdgeSecurityService.verifyOAuthCallback` | **Verified** |
| `auth-otp-send` | `false` | Pre-login; IP rate limit (10/min), lockout pre-check, advisory-locked 60s cooldown & 5-resend cap, enumeration-safe dispatch | `SupabaseOtpGateway` -> `SupabaseEdgeSecurityService.sendEmailOtp` | **Verified** |
| `auth-otp-verify` | `false` | Pre-login; IP rate limit (15/min), lockout check, active challenge & 10m expiry validation, atomic challenge consumption, AES-256-GCM storage, strips `refresh_token` from response | `SupabaseOtpGateway` -> `SupabaseEdgeSecurityService.verifyEmailOtp` | **Verified** |
| `auth-login-guard` | `false` | Pre-login `login` action verifies password with GoTrue, IP+email 5-attempt/15m lockout + per-account burst limit; blocks `record_failure` (`403`); `check`/`record_success` enforce matching JWT email | `LearnHubAuthRepository` -> `SupabaseEdgeSecurityService.loginWithPasswordGuard` / `checkLoginGuard` | **Verified** |
| `auth-token-session` | `true` | `requireAuthenticatedUser`, IP rate limit (30/min), `store`/`rotate`/`rotate_key`/`revoke`, reuse detection + family revocation, `409 KEY_ROTATION_CONFLICT`, `404` on unowned revoke | `LearnHubAuthRepository` -> `storeEncryptedToken` / `rotateEncryptedToken` / `revokeEncryptedTokens` | **Verified** |
| `admin-update-role` | `true` | `requireAuthenticatedUser`, IP rate limit (20/min), `requireRole(["Admin"])`, `admin_update_user_role` `service_role` RPC + audit logging | `LearnHubAuthRepository.updateUserRole` -> `SupabaseEdgeSecurityService.adminUpdateUserRole` | **Verified** |

### 4.2 CORS, Redirect URIs & Secrets Check
- **CORS (`_shared/cors.ts`):** Strict allowlist via `ALLOWED_CORS_ORIGINS`; wildcard `*` explicitly ignored; browser preflight from non-allowlisted origins rejected with `403 CORS_ORIGIN_FORBIDDEN`; native Android requests without `Origin` allowed cleanly.
- **Redirect URIs (`supabase/config.toml` & `AndroidManifest.xml`):** Both configure `learnhub://auth-callback`. Staging Supabase Dashboard (**Authentication -> URL Configuration -> Redirect URLs**) must include `learnhub://auth-callback` and staging Google OAuth provider credentials must be enabled.
- **Required Staging Secrets (set via `supabase secrets set --env-file supabase/.env`):**
  - `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`
  - `TOKEN_ENCRYPTION_KEY` (32-byte base64), `TOKEN_ENCRYPTION_KEY_VERSION=v1`, optional `TOKEN_ENCRYPTION_KEYRING`
  - `CSRF_HMAC_SECRET` (>= 32 bytes random)
  - `OAUTH_REDIRECT_URI=learnhub://auth-callback`, `ALLOWED_OAUTH_REDIRECT_URIS=learnhub://auth-callback`
  - `ALLOWED_CORS_ORIGINS` (explicit staging web origins or empty for mobile-only)
  - `AUTH_MAX_FAILED_ATTEMPTS=5`, `AUTH_LOCKOUT_DURATION_MINUTES=15`, `AUTH_ATTEMPT_WINDOW_MINUTES=15`
  - `OTP_EXPIRATION_SECONDS=600`, `OTP_RESEND_COOLDOWN_SECONDS=60`, `OTP_MAX_RESENDS=5`

### 4.3 Staging Deployment Checklist & Exact Commands (DO NOT RUN WITHOUT HUMAN APPROVAL)
1. **Install local CLIs & run Deno unit/handler tests:**
   ```powershell
   # Install Deno & Supabase CLI in operator environment, then run:
   deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts
   ```
2. **Confirm staging project ref & create `supabase/.env` from `supabase/.env.example` (never commit `supabase/.env`).**
3. **Run the pre-flight `pg_policies` / `profiles` SQL inspection queries (Section 3.3) on the staging project.**
4. **Link & push migrations to the confirmed STAGING project ref:**
   ```bash
   supabase login
   supabase link --project-ref <STAGING_PROJECT_REF>
   supabase db push --dry-run
   supabase db push
   ```
5. **Provision Edge Function secrets on STAGING:**
   ```bash
   supabase secrets set --env-file supabase/.env --project-ref <STAGING_PROJECT_REF>
   ```
6. **Deploy all 7 Edge Functions to STAGING (respecting `verify_jwt` in `supabase/config.toml`):**
   ```bash
   supabase functions deploy auth-oauth-init --no-verify-jwt --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy auth-oauth-callback --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy auth-otp-send --no-verify-jwt --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy auth-otp-verify --no-verify-jwt --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy auth-login-guard --no-verify-jwt --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy auth-token-session --project-ref <STAGING_PROJECT_REF>
   supabase functions deploy admin-update-role --project-ref <STAGING_PROJECT_REF>
   ```
7. **Configure Staging Auth Dashboard & point Android root `.env` at Staging `SUPABASE_URL` + `SUPABASE_PUBLISHABLE_KEY` before building staging APK.**

---

## 5. Staging Functional Test Plan (Step 5)

All 13 staging test cases below are ready for execution once staging deployment is approved and completed.

| ID | Scenario | Executable Test Steps / Preconditions | Expected Result | Actual Result |
| --- | --- | --- | --- | --- |
| **STG-01** | **Google OAuth login** | Precondition: Staging Google provider enabled & `learnhub://auth-callback` allowlisted. In app, tap **Continue with Google**, complete Google sign-in in Custom Tab, return via `learnhub://auth-callback`. | `auth-oauth-init` issues HMAC state + S256 PKCE URL; PKCE code exchanges for session; `auth-oauth-callback` consumes single-use state and stores encrypted token; user lands on role-mapped dashboard. Replaying callback URL fails closed (`403`). | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-02** | **Email/password login** | Precondition: Existing confirmed staging user `student@roshani.edu`. Enter valid email + password and tap **Sign In**. | `auth-login-guard` (`action="login"`) verifies credentials via GoTrue, resets lockout row, stores encrypted refresh token (`tokenRecordId`), app imports session and loads Room profile by `supabaseUserId`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-03** | **Email OTP verification** | On OTP screen, enter valid email, tap **Send OTP**, retrieve 6-digit code from staging inbox, enter code and tap **Verify OTP**. | `auth-otp-send` creates active challenge and returns `cooldownSeconds=60`; `auth-otp-verify` verifies code, marks `verified_at`, strips `refresh_token` from response, stores encrypted token, signs user into app. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-04** | **OTP expiration & resend cooldown** | 1) Request OTP and immediately tap **Resend OTP** within 60s. 2) Repeat valid resends after 60s 5 times; attempt 6th resend within 600s. 3) Wait >600s and submit expired OTP. | 1) Immediate resend rejected `429 OTP_RESEND_COOLDOWN`. 2) 6th resend rejected `429 OTP_MAX_RESENDS_EXCEEDED`. 3) Expired verification rejected `410 OTP_EXPIRED`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-05** | **Invalid password lockout** | From fixed IP, submit 5 consecutive wrong passwords for `student@roshani.edu` via app / `auth-login-guard`; then submit the *correct* password on attempt 6 within 15 min, and again after 15 min. | Attempts 1–4 return `401` with `remainingAttempts` decrementing; attempt 5+ returns `429 ACCOUNT_LOCKED` (`15m`) even with correct password; succeeds after 15m expires; `auth_security_audit_logs` records `LOGIN_LOCKOUT_TRIGGERED`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-06** | **Token storage & refresh** | After login, inspect `encrypted_auth_tokens` via staging SQL Editor; trigger `refreshSession()` in app and inspect row again. | Row contains ciphertext + IV + `aad` binding (`roshani:supabase_refresh:user=...`), never plaintext token; refresh increments `rotation_count` (`0 -> 1`) and appends prior hash to `rotated_token_hashes`. Replaying old refresh token returns `401 TOKEN_REUSE_DETECTED` and revokes family. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-07** | **Session restoration after app restart** | Sign in cleanly, force-stop and relaunch Android app without network auth prompts. | `EncryptedSessionManager` decrypts AES-256-GCM stored session using user+key-version AAD; `restoreSession()` refreshes/revalidates session and restores user directly to authenticated screen. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-08** | **Logout & token revocation** | Tap **Logout** in app, inspect `encrypted_auth_tokens.revoked_at` in staging SQL Editor, and attempt `auth-token-session` `rotate` with old `tokenRecordId`. | `revoked_at` is populated; local `EncryptedSessionManager` & Supabase session are cleared; subsequent `rotate` returns `401 TOKEN_REVOKED`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-09** | **Student restrictions** | Sign in as `Student` user. Verify course management, user role management, and admin screens/actions; attempt direct `POST` to `admin-update-role` and `courses` insert via REST with Student JWT. | Student cannot create/edit/delete courses or access Admin user management in UI; `admin-update-role` returns `403 FORBIDDEN_ROLE`; PostgREST write to `courses` denied by RLS (`42501`). | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-10** | **Instructor / Faculty permissions** | Sign in as `Faculty` (and `Instructor`) user. Verify course management & lesson/announcement workflows vs Admin user-role management. | Allowed course/content flows operate per Phase 1 role rules; Admin-only user-role promotion/audit log access remains blocked (`403`). | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-11** | **Admin role updates** | Sign in as `Admin`, open User Management, promote a test `Student` to `Faculty`, and query `profiles` + `auth_security_audit_logs`. | `admin-update-role` invokes `admin_update_user_role` RPC, updates `profiles.role = 'Faculty'`, and writes `ROLE_CHANGED` entry to `auth_security_audit_logs` with Admin `actor_user_id`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-12** | **Unauthorized direct Edge Function calls** | Using `curl` without JWT (or with Student JWT): 1) `POST /auth-login-guard` `{"email":"...","action":"record_failure"}` 2) `POST /auth-token-session` without Bearer 3) `POST /admin-update-role` with Student Bearer 4) `POST /auth-oauth-callback` with `userId` field. | 1) `403 DIRECT_FAILURE_REPORT_FORBIDDEN` 2) `401` 3) `403 FORBIDDEN_ROLE` 4) `403 FORBIDDEN_CLIENT_IDENTITY_FIELDS`. | `NOT EXECUTED – Awaiting Staging Deployment` |
| **STG-13** | **Database RLS isolation between users** | Using staging REST API with `apikey=<PUBLISHABLE_KEY>` + User A JWT (and anon key alone): attempt `SELECT`/`UPDATE` on User B's `profiles`, `UPDATE profiles SET role='Admin' WHERE id=userA`, and `SELECT` on `encrypted_auth_tokens`, `auth_lockouts`, `oauth_csrf_states`, `email_otp_challenges`, `auth_security_audit_logs`. | `anon` gets 0 rows / permission denied; User A cannot read/modify User B's profile; self role escalation fails with `42501`; all 5 server-only security tables reject both `anon` and `authenticated` (`42501`), and `auth_security_audit_logs` allows `SELECT` only for `Admin`. | `NOT EXECUTED – Awaiting Staging Deployment` |

---

## 6. Android Regression Status (Step 6)

- **Android Code Changes in This Task:** **None** (`0` Android source, resource, manifest, schema, or Gradle files modified; only `supabase/functions/_shared/security_functions_test.ts` and this report were updated).
- **Latest Verified Android Results (on commit `c1e7e73`):**
  - `.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=2`: **33 / 33 PASSED**
  - `.\gradlew.bat assembleDebug assembleDebugAndroidTest --no-daemon --max-workers=2`: **PASSED**
  - `.\gradlew.bat lintDebug --no-daemon --max-workers=2`: **PASSED (0 errors)**
  - Instrumented tests on `Medium_Phone` (`emulator-5554`): **46 / 46 PASSED** (`58.045s`)
  - *Note:* When staging `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` are placed into `.env`, rebuild and run the staging APK for live functional validation (Section 5).

---

## 7. Blockers & Recommended Next Actions

1. **Install Deno & Supabase CLI** in the verification/CI environment and run `deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts`.
2. **Provision & Identify Dedicated Staging Project:** Create/confirm a dedicated staging Supabase project ref (`<STAGING_PROJECT_REF>`), populate `supabase/.env` from `supabase/.env.example`, and explicitly approve remote staging deployment.
3. **Run Pre-Flight Staging DB SQL Checks (Section 3.3)** to verify `public.profiles`, `public.courses`, and legacy `pg_policies` before applying `supabase db push`.
4. **Deploy Migrations & Edge Functions to Staging** (Section 4.3), execute all 13 staging test cases (`STG-01` through `STG-13`), and only then re-evaluate for `STAGING VERIFIED – READY FOR FINAL MERGE REVIEW`.
