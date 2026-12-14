# Roshani LMS – Phase 2: Authentication & Security Hardening Documentation

Branch: `integration/phase1-phase2-consolidation`

## 1. Environment Variables

### Android Client (`.env` -> `BuildConfig`)
Only public client configuration is exposed to the Android application:

| Variable | Where Set | Purpose |
| --- | --- | --- |
| `SUPABASE_URL` | Root `.env` | Supabase project HTTPS URL |
| `SUPABASE_PUBLISHABLE_KEY` | Root `.env` | Supabase anon/publishable client key |

> **Security Rule:** Never add `SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, or `GOOGLE_OAUTH_CLIENT_SECRET` to `.env`, `BuildConfig`, or Kotlin/Java source files.

### Backend Edge Functions (`supabase/.env` -> Supabase Secrets)
Set exclusively on the Supabase backend using `supabase secrets set --env-file supabase/.env`:

| Variable | Default | Purpose |
| --- | --- | --- |
| `SUPABASE_URL` | — | Supabase project URL |
| `SUPABASE_ANON_KEY` | — | Supabase anon key (used for server-side token ownership verification) |
| `SUPABASE_SERVICE_ROLE_KEY` | — | Privileged service role key (Edge Functions only) |
| `TOKEN_ENCRYPTION_KEY` | — | 32-byte (256-bit) base64 AES-256-GCM master key |
| `TOKEN_ENCRYPTION_KEY_VERSION` | `v1` | Active key version for encryption & rotation |
| `TOKEN_ENCRYPTION_KEYRING` | optional | Comma-separated `version:base64Key` map for multi-version decryption during key rotation |
| `CSRF_HMAC_SECRET` | — | >= 32-byte random secret for HMAC-SHA256 OAuth CSRF `state` signing |
| `GOOGLE_OAUTH_CLIENT_ID` | — | Google Cloud OAuth 2.0 Web Client ID |
| `GOOGLE_OAUTH_CLIENT_SECRET` | — | Google Cloud OAuth 2.0 Client Secret (backend only) |
| `OAUTH_REDIRECT_URI` | `learnhub://auth-callback` | Primary Android PKCE deep-link redirect URI |
| `ALLOWED_OAUTH_REDIRECT_URIS` | `learnhub://auth-callback` | Comma-separated exact-match allowlist of permitted OAuth redirect URIs |
| `ALLOWED_CORS_ORIGINS` | empty | Comma-separated exact-match browser CORS origins (never `*`; native mobile clients do not require CORS) |
| `AUTH_MAX_FAILED_ATTEMPTS` | `5` | Max failed login/OTP attempts before lockout |
| `AUTH_LOCKOUT_DURATION_MINUTES` | `15` | Brute-force lockout duration in minutes |
| `AUTH_ATTEMPT_WINDOW_MINUTES` | `15` | Rolling window for counting failed attempts |
| `OTP_EXPIRATION_SECONDS` | `600` | Email OTP validity window (10 minutes) |
| `OTP_RESEND_COOLDOWN_SECONDS` | `60` | Minimum wait between OTP resends |
| `OTP_MAX_RESENDS` | `5` | Max OTP resends allowed per active challenge window |

## 2. Google OAuth 2.0 Setup

1. **Google Cloud Console:**
   - Create an **OAuth 2.0 Client ID** (Web application type for Supabase Auth callback).
   - Add Supabase callback URL `https://<YOUR_PROJECT_REF>.supabase.co/auth/v1/callback` to **Authorized redirect URIs**.
2. **Supabase Dashboard -> Authentication -> Providers -> Google:**
   - Enable **Google** provider and configure Client ID & Client Secret.
   - Under **URL Configuration -> Redirect URLs**, add `learnhub://auth-callback`.
3. **Android Manifest & `SupabaseClientProvider`:**
   - `AndroidManifest.xml` registers `learnhub://auth-callback` on `MainActivity` with `android:launchMode="singleTask"`.
   - `SupabaseClientProvider` installs `Auth` with `FlowType.PKCE`, `scheme = "learnhub"`, `host = "auth-callback"`, and `ExternalAuthAction.CustomTabs()`.
4. **Hardened OAuth PKCE & Callback Security (`auth-oauth-init`, `auth-oauth-callback`):**
   - `auth-oauth-init` requires a valid PKCE S256 `codeChallenge` (`^[A-Za-z0-9_-]{43,128}$`), binds it to `oauth_csrf_states`, and passes `code_challenge` + `code_challenge_method=s256` to `/auth/v1/authorize`.
   - `GoogleOAuthManager` invokes `preparePkceOAuth()` once (populating `supabase-kt`'s PKCE `codeVerifier` cache) and fails closed if `auth-oauth-init` or `auth-oauth-callback` is unavailable or returns conflicting callback parameters.
   - `auth-oauth-callback` requires a valid Supabase user JWT (`verify_jwt = true` + `requireAuthenticatedUser`), derives `user_id` exclusively from the verified JWT session, rejects client-supplied `userId`/`accountId`/`email`/`providerRefreshToken` with HTTP `403`, requires `clientNonce`, verifies HMAC signature + expiry + provider + exact allowlisted `redirectUri`, and consumes the state atomically via `public.consume_oauth_csrf_state(...)`.

## 3. Email OTP & Password Login Guard Configuration

1. In **Supabase Dashboard -> Authentication -> Email Templates**, ensure the **Magic Link / Email OTP** and **Confirm Signup** templates include `{{ .Token }}` (6-digit numeric OTP code).
2. Set OTP expiry to `600` seconds (10 minutes) in Supabase Auth settings (reflected in `supabase/config.toml`).
3. Client (`EmailOtpManager` + `SupabaseOtpGateway`) and backend (`auth-otp-send`, `auth-otp-verify`) enforce:
   - End-to-end backend Edge Function routing (`auth-otp-send` and `auth-otp-verify`) rather than direct unguarded GoTrue OTP calls
   - Atomic resend cooldown (`issue_email_otp_challenge` advisory lock) & max 5 resends per challenge window (closed against `isResend = false` resets while unexpired)
   - 10-minute OTP expiration check, active challenge & purpose verification (`OTP_CHALLENGE_NOT_FOUND` on unissued challenges), and single-use challenge consumption (`record_otp_verification_result`)
   - Integration with the 15-minute brute-force lockout policy & IP sliding-window rate limits (`check_ip_rate_limit`)
   - Non-enumerating generic dispatch/verification errors and `refresh_token` stripping from `auth-otp-verify` JSON responses
4. `auth-login-guard` enforces server-verified password authentication (`action: "login"` scoped by IP + email + distributed per-account burst protection) and rejects direct unauthenticated `action: "record_failure"` calls (`403 DIRECT_FAILURE_REPORT_FORBIDDEN`), while `EncryptedSessionManager` binds local AES-256-GCM sessions to per-user/per-key-version AAD and excludes `learnhub_secure_auth_prefs.xml` and `learnhub_auth_security_prefs.xml` from Android cloud backup/device transfer.

## 4. Database Migrations & Backend Deployment

### Migrations
1. `supabase/migrations/20261211000001_phase2_auth_security.sql`
   - `profiles` RLS with non-recursive `SECURITY DEFINER` `current_user_role()` & `is_admin()` (`SET search_path = ''`), pre-existing permissive policy cleanup, `BEFORE INSERT` & `BEFORE UPDATE` role escalation triggers, and `service_role`-only `admin_update_user_role`.
   - `encrypted_auth_tokens`, `oauth_csrf_states`, `auth_lockouts`, `email_otp_challenges`, and `auth_security_audit_logs` locked to `service_role` (or user-read-only on own tokens).
2. `supabase/migrations/20261211000002_phase2_security_hardening.sql`
   - Adds `current_token_hash` and `rotated_token_hashes` to `encrypted_auth_tokens`, plus `auth_rate_limits`.
   - Adds atomic `service_role`-only RPCs: `check_ip_rate_limit`, `consume_oauth_csrf_state`, `rotate_encrypted_auth_token`, `rekey_encrypted_auth_token`, `check_auth_lockout_status`, `check_and_record_auth_failure`, `issue_email_otp_challenge`, `record_otp_verification_result`.

### Deployment Steps (Manual Execution After Review)
```bash
# 1. Link project & push SQL migrations
supabase link --project-ref <YOUR_PROJECT_REF>
supabase db push

# 2. Configure backend-only secrets (generate 32-byte keys with: openssl rand -base64 32)
supabase secrets set --env-file supabase/.env

# 3. Deploy Phase 2 Edge Functions (note: auth-oauth-callback requires JWT verification)
supabase functions deploy auth-oauth-init --no-verify-jwt
supabase functions deploy auth-oauth-callback
supabase functions deploy auth-otp-send --no-verify-jwt
supabase functions deploy auth-otp-verify --no-verify-jwt
supabase functions deploy auth-login-guard --no-verify-jwt
supabase functions deploy auth-token-session
supabase functions deploy admin-update-role

# 4. Run Deno backend unit tests (requires Deno CLI)
deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts
```

## 5. AES-256-GCM Key Rotation Procedure

1. Generate a new 256-bit key: `openssl rand -base64 32`.
2. Add the previous key to `TOKEN_ENCRYPTION_KEYRING` (e.g., `v1:<old_base64>`), set `TOKEN_ENCRYPTION_KEY=<new_base64>`, and set `TOKEN_ENCRYPTION_KEY_VERSION=v2`.
3. Update secrets with `supabase secrets set`.
4. Authenticated clients calling `auth-token-session` with `{"action": "rotate_key"}` atomically re-encrypt active rows under `v2` via `rekey_encrypted_auth_token`.
5. Client local storage rotates its hardware/OS-backed `AndroidKeyStore` alias (`learnhub_session_aes256_v1` -> `v2`) via `EncryptedSessionManager.rotateStorageKeyAndReencrypt()`.
