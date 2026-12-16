# Phase B.4 — Authentication Tests

**Target:** `jnkvtexlalmgmgmjnvec` (`learnhub-staging`). No passwords, JWTs, refresh tokens, or API keys are recorded in this document.

## Live Results Matrix

| Test Case | Endpoint / Mechanism | Expected | Observed | Status |
|---|---|---|---|---|
| Admin login | `POST /functions/v1/auth-login-guard` | `200`, `authenticated=true`, token record created | `HTTP 200`, `role=Admin`, `status=ACTIVE` | PASS |
| Faculty login | `POST /functions/v1/auth-login-guard` | `200`, `role=Faculty` | `HTTP 200`, `role=Faculty`, `status=ACTIVE` | PASS |
| Reviewer login | `POST /functions/v1/auth-login-guard` | `200`, `role=Faculty` | `HTTP 200`, `role=Faculty`, `status=ACTIVE` | PASS |
| Student A login | `POST /functions/v1/auth-login-guard` | `200`, `role=Student` | `HTTP 200`, `role=Student`, `status=ACTIVE` | PASS |
| Student B login | `POST /functions/v1/auth-login-guard` | `200`, `role=Student` | `HTTP 200`, `role=Student`, `status=ACTIVE` | PASS |
| Invalid password denied | `auth-login-guard` | `401 invalid_credentials` | `HTTP 401`, `code=invalid_credentials` | PASS |
| Authenticated lockout reset | `auth-login-guard` (`record_success`) | `200` | `HTTP 200` | PASS |
| Unknown email denied | `auth-login-guard` | `401 invalid_credentials` (no enumeration) | `HTTP 401`, `code=invalid_credentials` | PASS |
| Direct unauthenticated `record_failure` | `auth-login-guard` | `403` | `HTTP 403`, `code=DIRECT_FAILURE_REPORT_FORBIDDEN` | PASS |
| Refresh token grant | Supabase Auth `/auth/v1/token?grant_type=refresh_token` | `200`, new access token issued | `HTTP 200`, `newAccessToken=True` | PASS |
| Encrypted token rotation | `POST /functions/v1/auth-token-session` | `200`, `rotationCount=1`, `keyVersion=v1` | `HTTP 200`, `rotationCount=1`, `keyVersion=v1` | PASS |
| Invalid JWT rejected | `GET /rest/v1/profiles?select=id,role` | `401` | `HTTP 401` | PASS |
| Missing JWT rejected on EF | `POST /functions/v1/admin-management` | `401` | `HTTP 401` | PASS |
| Incorrect OTP rejected | `POST /functions/v1/auth-otp-verify` | `400` | `HTTP 400`, `code=OTP_CHALLENGE_NOT_FOUND` | PASS |
| Sign-out & token revocation | 5/5 synthetic sessions | Revoked cleanly | `5/5 sessions logged out` | PASS |
| Email OTP delivery & valid OTP verify | `auth-otp-send` → inbox → `auth-otp-verify` | Email received + verified | No staging SMTP/inbox configured | **BLOCKED** |
| Google OAuth PKCE sign-in | `oauth-init` → Google → `oauth-callback` | Valid session | `external.google = false` on staging | **BLOCKED** |

## Related Automated Coverage

- `deno test --allow-env supabase/functions`: `28/28` passed (covers AES-256-GCM encryption, HMAC CSRF state, brute-force 15m lockout, OTP abuse limits, token rotation race/reuse, and `ACTIVE` profile enforcement).
- `AuthSecurityInstrumentedTest`: `3/3` passed on `emulator-5554`.
- `supabase db advisors`: `auth_leaked_password_protection` warning noted (enable in Supabase Dashboard when upgrading/hardening Auth policy).
