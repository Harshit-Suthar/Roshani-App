# Roshani LMS – Phase 2: Authentication & Security Documentation

Branch: `harshil`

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
| `SUPABASE_ANON_KEY` | — | Supabase anon key |
| `SUPABASE_SERVICE_ROLE_KEY` | — | Privileged service role key (Edge Functions only) |
| `TOKEN_ENCRYPTION_KEY` | — | 32-byte (256-bit) base64 AES-256-GCM master key |
| `TOKEN_ENCRYPTION_KEY_VERSION` | `v1` | Active key version for encryption & rotation |
| `TOKEN_ENCRYPTION_KEYRING` | optional | Comma-separated `version:base64Key` map for multi-version decryption during key rotation |
| `CSRF_HMAC_SECRET` | — | >= 32-byte random secret for HMAC-SHA256 OAuth CSRF `state` signing |
| `GOOGLE_OAUTH_CLIENT_ID` | — | Google Cloud OAuth 2.0 Web Client ID |
| `GOOGLE_OAUTH_CLIENT_SECRET` | — | Google Cloud OAuth 2.0 Client Secret (backend only) |
| `OAUTH_REDIRECT_URI` | `learnhub://auth-callback` | Android PKCE deep-link redirect URI |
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

## 3. Email OTP Configuration

1. In **Supabase Dashboard -> Authentication -> Email Templates**, ensure the **Magic Link / Email OTP** and **Confirm Signup** templates include `{{ .Token }}` (6-digit numeric OTP code).
2. Set OTP expiry to `600` seconds (10 minutes) in Supabase Auth settings (reflected in `supabase/config.toml`).
3. Client (`EmailOtpManager`) and backend (`auth-otp-send`, `auth-otp-verify`) enforce:
   - 60-second resend cooldown
   - Maximum 5 resends per challenge window
   - 10-minute OTP expiration check
   - Integration with the 15-minute brute-force lockout policy

## 4. Backend Dependencies & Deployment

### Dependencies
- PostgreSQL extension: `pgcrypto`
- Deno Runtime (Supabase Edge Functions) with WebCrypto (`crypto.subtle` for `AES-GCM` & `HMAC-SHA256`) and `@supabase/supabase-js@2.49.4`

### Deployment Steps
```bash
# 1. Link project & push SQL migrations (hardened RLS, triggers, security tables)
supabase link --project-ref <YOUR_PROJECT_REF>
supabase db push

# 2. Configure backend-only secrets
supabase secrets set --env-file supabase/.env

# 3. Deploy Phase 2 Edge Functions
supabase functions deploy auth-oauth-init --no-verify-jwt
supabase functions deploy auth-oauth-callback --no-verify-jwt
supabase functions deploy auth-otp-send --no-verify-jwt
supabase functions deploy auth-otp-verify --no-verify-jwt
supabase functions deploy auth-login-guard --no-verify-jwt
supabase functions deploy auth-token-session
supabase functions deploy admin-update-role

# 4. Run Deno backend unit tests (requires Deno CLI)
deno test --allow-env supabase/functions/_shared/crypto_test.ts
```

## 5. AES-256-GCM Key Rotation Procedure

1. Generate a new 256-bit key: `openssl rand -base64 32`.
2. Add the previous key to `TOKEN_ENCRYPTION_KEYRING` (e.g., `v1:<old_base64>`), set `TOKEN_ENCRYPTION_KEY=<new_base64>`, and set `TOKEN_ENCRYPTION_KEY_VERSION=v2`.
3. Update secrets with `supabase secrets set`.
4. Authenticated clients calling `auth-token-session` with `{"action": "rotate_key"}` re-encrypt active rows under `v2`.
5. Client local storage rotates its hardware/OS-backed `AndroidKeyStore` alias (`learnhub_session_aes256_v1` -> `v2`) via `EncryptedSessionManager.rotateStorageKeyAndReencrypt()`.
