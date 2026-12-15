# Phase B.3 — Edge Function Deployment Results (Staging)

## 1. Deployment Status: **ALL 9/9 ACTIVE (v1) ON STAGING (`jnkvtexlalmgmgmjnvec`)**
- Deployed with `--remote=jnkvtexlalmgmgmjnvec --use-api --yes` (server-side bundling, zero Docker dependency).
- Production (`kwglzrrtjukqjdwzcprn`) was **NOT** touched.
- Dashboard: `https://supabase.com/dashboard/project/jnkvtexlalmgmgmjnvec/functions`

## 2. Deployed Edge Function Inventory

| # | Function Name | `verify_jwt` | Live Status | Version | Deployed At (UTC) | Uses `service_role`? |
|---|---|---|---|---|---|---|
| 1 | `auth-oauth-init` | `false` (`--no-verify-jwt`) | **ACTIVE** | `1` | `2026-12-15 08:58:53` | Yes |
| 2 | `auth-otp-send` | `false` (`--no-verify-jwt`) | **ACTIVE** | `1` | `2026-12-15 08:58:56` | Yes |
| 3 | `auth-otp-verify` | `false` (`--no-verify-jwt`) | **ACTIVE** | `1` | `2026-12-15 08:58:59` | Yes |
| 4 | `auth-login-guard` | `false` (`--no-verify-jwt`) | **ACTIVE** | `1` | `2026-12-15 08:59:03` | Yes |
| 5 | `auth-oauth-callback` | `true` | **ACTIVE** | `1` | `2026-12-15 08:59:06` | Yes |
| 6 | `auth-token-session` | `true` | **ACTIVE** | `1` | `2026-12-15 08:59:10` | Yes |
| 7 | `admin-update-role` | `true` | **ACTIVE** | `1` | `2026-12-15 08:59:12` | Yes |
| 8 | `admin-user-management` | `true` | **ACTIVE** | `1` | `2026-12-15 08:59:15` | Yes |
| 9 | `admin-management` | `true` | **ACTIVE** | `1` | `2026-12-15 08:59:19` | Yes |

## 3. Staging Secrets Verified (Names Only — Zero Values or Digests Exposed)

**11 Custom Staging Secrets Uploaded** (freshly generated `TOKEN_ENCRYPTION_KEY` 32B & `CSRF_HMAC_SECRET` 48B via CSPRNG; uploaded from git-ignored `supabase/.env.staging`):
- `ALLOWED_OAUTH_REDIRECT_URIS`
- `AUTH_ATTEMPT_WINDOW_MINUTES`
- `AUTH_LOCKOUT_DURATION_MINUTES`
- `AUTH_MAX_FAILED_ATTEMPTS`
- `CSRF_HMAC_SECRET`
- `OAUTH_REDIRECT_URI`
- `OTP_EXPIRATION_SECONDS`
- `OTP_MAX_RESENDS`
- `OTP_RESEND_COOLDOWN_SECONDS`
- `TOKEN_ENCRYPTION_KEY`
- `TOKEN_ENCRYPTION_KEY_VERSION`

**7 Supabase-Managed Runtime Secrets Present:**
- `SUPABASE_ANON_KEY`, `SUPABASE_DB_URL`, `SUPABASE_JWKS`, `SUPABASE_PUBLISHABLE_KEYS`, `SUPABASE_SECRET_KEYS`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_URL`.

## 4. Live Edge Function Smoke Verification
- `POST /functions/v1/admin-management` (anon, no JWT) → **`401`** (denied as expected).
- `POST /functions/v1/admin-user-management` (anon, no JWT) → **`401`** (denied as expected).
- `POST /functions/v1/admin-update-role` (authenticated live staging Admin JWT) → **`200 OK`** (promoted both `staging-faculty@example.test` and `staging-reviewer@example.test` to `Faculty`).

## 5. Static Checks *(previously verified on identical Edge Function source)*
- `deno check`: **`9/9` passed, `0` failed**.
- `deno test --allow-env supabase/functions`: **`28 passed | 0 failed`**.
