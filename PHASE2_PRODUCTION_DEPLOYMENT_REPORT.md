# Roshani LMS – Phase 1 + Phase 2 Production Deployment & Verification Report

- **Repository:** `Harshit-Suthar/Roshani-App`
- **Branch:** `integration/phase1-phase2-consolidation`
- **Production Supabase Project:** `Roshani App` (`kwglzrrtjukqjdwzcprn`, Northeast Asia / Tokyo, PostgreSQL `17.12.0.002`)
- **Date:** 2026-12-14
- **Overall Status:** **PARTIALLY COMPLETE** *(Backend database migrations, Auth config sync, all 11 backend secrets, and all 7 Edge Functions are deployed and verified live on `kwglzrrtjukqjdwzcprn`; all Android unit, lint, and emulator instrumented tests plus Deno tests/type-checks pass. Two external Supabase Dashboard / Google Cloud Console manual actions remain: enabling Google OAuth Client ID/Secret and enabling HaveIBeenPwned leaked-password protection.)*

---

## 1. Pre-Deployment Backup & Production Safety

- **WALG Backups:** Verified `WALG=true`, `PITR=false` via `supabase backups list --project-ref kwglzrrtjukqjdwzcprn`.
- **Full Recoverable JSON Snapshot (Pre-Migration):** Captured complete read-only snapshot via `supabase db query --remote --read-only -o json` prior to running any migration (`profiles`, `courses`, `announcements`, `enrollments`, `lesson_progress`, `quiz_results`, `pg_policies`, `pg_constraint`, `pg_proc`, `pg_trigger`, `relacl`, `attacl`), stored outside the Git repository.
- **No Destructive Commands Used:** Zero `--force`, zero `db reset`, zero `migration repair`, zero table truncations/drops.

---

## 2. Database Migrations & Live Verification

| Migration | Status | Key Changes Verified Live |
| --- | --- | --- |
| `20261211000001_phase2_auth_security.sql` | Applied & Synced (`Local == Remote`) | Preserved column-level least privilege on `public.profiles` (`authenticated` can `INSERT`/`UPDATE` only `id, full_name, phone, bio`, never `role`), updated `profiles_role_check` to `('Student', 'Instructor', 'Faculty', 'Admin')`, dropped 5 overlapping legacy profile policies & redundant `protect_profile_role_trigger`, created 6 RLS-enabled security tables (`auth_lockouts`, `auth_security_audit_logs`, `email_otp_challenges`, `encrypted_auth_tokens`, `oauth_csrf_states`) and hardened `SECURITY DEFINER` helpers/triggers (`SET search_path = ''`). |
| `20261211000002_phase2_security_hardening.sql` | Applied & Synced (`Local == Remote`) | Added token rotation/reuse detection columns on `encrypted_auth_tokens`, created `auth_rate_limits` (service_role only), and deployed atomic `SECURITY DEFINER` RPCs (`check_ip_rate_limit`, `consume_oauth_csrf_state`, `rotate_encrypted_auth_token`, `rekey_encrypted_auth_token`, `check_auth_lockout_status`, `check_and_record_auth_failure`, `issue_email_otp_challenge`, `record_otp_verification_result`). |

### Data Preservation (Before vs. After)

| Table | Before | After | Status |
| --- | --- | --- | --- |
| `public.profiles` | 2 (`Admin`: 1, `Student`: 1) | 2 (`Admin`: 1, `Student`: 1) | Preserved 100% |
| `public.courses` | 0 | 0 | Preserved 100% |
| `public.announcements` | 0 | 0 | Preserved 100% |
| `public.enrollments` | 0 | 0 | Preserved 100% |
| `public.lesson_progress` | 0 | 0 | Preserved 100% |
| `public.quiz_results` | 0 | 0 | Preserved 100% |

---

## 3. Edge Functions & Secrets Deployed (`kwglzrrtjukqjdwzcprn`)

All 7 Edge Functions were deployed via `supabase functions deploy --use-api` matching `supabase/config.toml` and verified `ACTIVE` (version `1`) via `supabase functions list`:

| Function | `verify_jwt` | Live Endpoint Probe Result |
| --- | --- | --- |
| `auth-oauth-init` | `false` | `400 INVALID_REDIRECT_URI`, `400 PKCE_CHALLENGE_REQUIRED`, `200` valid PKCE + `learnhub://auth-callback` + `Cache-Control: no-store` + `X-Content-Type-Options: nosniff`; `OPTIONS` evil origin `403 CORS_ORIGIN_FORBIDDEN` |
| `auth-oauth-callback` | `true` | Unauthenticated `401 MISSING_TOKEN` |
| `auth-otp-send` | `false` | `400 INVALID_EMAIL` |
| `auth-otp-verify` | `false` | `400 INVALID_OTP_FORMAT`, `400 OTP_CHALLENGE_NOT_FOUND` |
| `auth-login-guard` | `false` | `403 DIRECT_FAILURE_REPORT_FORBIDDEN` (`record_failure`), `401 MISSING_TOKEN` (`check` unauth), `401` (`login` bad credentials + lockout tracking) |
| `auth-token-session` | `true` | Unauthenticated `401 MISSING_TOKEN` |
| `admin-update-role` | `true` | Unauthenticated `401 MISSING_TOKEN` |

**Secrets Configured (Names Only):**
`TOKEN_ENCRYPTION_KEY` (32-byte AES-256-GCM key), `TOKEN_ENCRYPTION_KEY_VERSION` (`v1`), `CSRF_HMAC_SECRET` (64-byte UTF-8 HMAC secret), `OAUTH_REDIRECT_URI`, `ALLOWED_OAUTH_REDIRECT_URIS`, `AUTH_MAX_FAILED_ATTEMPTS`, `AUTH_LOCKOUT_DURATION_MINUTES`, `AUTH_ATTEMPT_WINDOW_MINUTES`, `OTP_EXPIRATION_SECONDS`, `OTP_RESEND_COOLDOWN_SECONDS`, `OTP_MAX_RESENDS`.

**Supabase Auth Config Synced (`supabase config push`):**
- `auth.additional_redirect_urls`: `["learnhub://auth-callback"]`
- `auth.email.enable_confirmations`: `true` (`/auth/v1/settings` confirmed `"mailer_autoconfirm": false`)
- `auth.email.otp_expiry`: `600`

---

## 4. Verification Summary

- **Deno Tests:** `14 passed | 0 failed` (`crypto_test.ts`: 4, `security_functions_test.ts`: 10)
- **Deno Type Check (`deno check`):** `0` errors across all `_shared/*.ts`, `auth-*/index.ts`, and `admin-*/index.ts`
- **Android Unit Tests (`.\gradlew.bat testDebugUnitTest --rerun-tasks`):** `33 passed | 0 failed` (`AuthSecurityTest`: 12, `ExampleUnitTest`: 1, `RoleAndAuthMappingTest`: 4, `SupabaseCourseCrudTest`: 10, `SupabaseCourseTest`: 6)
- **Android Lint (`.\gradlew.bat lintDebug`):** `BUILD SUCCESSFUL`
- **Android Instrumented Tests (`.\gradlew.bat :app:connectedDebugAndroidTest` on `Medium_Phone(AVD) - 15`):** `46 passed | 0 failed` (`AuthSecurityInstrumentedTest`: 3, `CourseDeletionCleanupTest`: 1, `ExampleInstrumentedTest`: 1, `Migration8To9Test`: 4, `Migration9To10Test`: 3, `Migration10To11Test`: 4, `Migration11To12Test`: 10, `MigrationRuntimeFixesTest`: 6, `RoleAccessControlTest`: 14)

---

## 5. Remaining Manual External Actions (`PENDING`)

1. **Google OAuth Provider (Supabase Dashboard + Google Cloud Console):** `/auth/v1/settings` currently reports `external.google: false`. Configure Web OAuth Client ID & Client Secret in Supabase Dashboard -> Authentication -> Providers -> Google with Authorized Redirect URI `https://kwglzrrtjukqjdwzcprn.supabase.co/auth/v1/callback`.
2. **Leaked Password Protection (Supabase Dashboard):** `supabase db advisors` reports `auth_leaked_password_protection: WARN`. Enable HaveIBeenPwned password protection under Authentication -> Providers -> Email / Password Security in the Supabase Dashboard.
