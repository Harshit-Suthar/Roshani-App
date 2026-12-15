# Phase A — Production Configuration Audit & Manual Setup Guide

- **Project:** `Roshani App` (`kwglzrrtjukqjdwzcprn`, Northeast Asia / Tokyo)
- **Inspection Mode:** Strictly read-only (`supabase migration list --remote`, `supabase functions list --remote`, `supabase secrets list --remote`, `supabase db advisors --remote`). No settings, secrets, migrations, or functions were modified.
- **Note:** Secret **values** and **digests** are intentionally excluded from this document.

---

## 1. Cross-Check: `PHASE2_PRODUCTION_DEPLOYMENT_REPORT.md` vs. Live Production

| Item | Reported in Phase 2 Report | Verified Live (Read-Only) | Match? |
| --- | --- | --- | --- |
| Migration `20261211000001_phase2_auth_security` | Applied (`Local == Remote`) | Applied (`Local == Remote`) | Yes |
| Migration `20261211000002_phase2_security_hardening` | Applied (`Local == Remote`) | Applied (`Local == Remote`) | Yes |
| Migration `20261214000001_phase3_core_learning` | Not applied | Not applied | Yes |
| Migration `20261215000001_phase4_admin_faculty` | Not applied | Not applied | Yes |
| Phase 2 Edge Functions (7) | `ACTIVE` v1 | All 7 `ACTIVE` v1 (`admin-update-role`, `auth-login-guard`, `auth-oauth-init`, `auth-otp-send`, `auth-oauth-callback`, `auth-otp-verify`, `auth-token-session`) | Yes |
| Phase 4 Edge Functions (2) | Not deployed | Not deployed (`admin-user-management`, `admin-management`) | Yes |
| Custom Secrets (11 names) | 11 configured | All 11 present (names only verified; values/digests never printed) | Yes |
| Live table RLS enabled | All Phase 1+2 tables | All 12 `public` tables have `rowsecurity = true` | Yes |
| `profiles` row count | 2 | 2 | Yes |
| `courses`/`announcements`/`enrollments`/`lesson_progress`/`quiz_results` | 0 each | 0 each | Yes |

### Configured Custom Secret Names (11 — Values & Digests Redacted)
`ALLOWED_OAUTH_REDIRECT_URIS`, `AUTH_ATTEMPT_WINDOW_MINUTES`, `AUTH_LOCKOUT_DURATION_MINUTES`, `AUTH_MAX_FAILED_ATTEMPTS`, `CSRF_HMAC_SECRET`, `OAUTH_REDIRECT_URI`, `OTP_EXPIRATION_SECONDS`, `OTP_MAX_RESENDS`, `OTP_RESEND_COOLDOWN_SECONDS`, `TOKEN_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEY_VERSION`.

*(Plus 7 standard Supabase-managed runtime secrets.)*

---

## 2. `supabase/config.toml` Audit

- Auth redirect URL matches Android deep link: `additional_redirect_urls = ["learnhub://auth-callback"]`
- `auth.email.enable_confirmations = true`, `otp_expiry = 600`, `max_frequency = "60s"`
- Edge Function `verify_jwt` flags match security design:
  - `verify_jwt = false`: `auth-oauth-init`, `auth-otp-send`, `auth-otp-verify`, `auth-login-guard` (public/pre-auth entry points with server-side rate limiting & validation)
  - `verify_jwt = true`: `auth-oauth-callback`, `auth-token-session`, `admin-update-role`, `admin-user-management`, `admin-management`
- **Deprecation warning observed (Supabase CLI v3.6.0):** `auth.email.enable_signup` is deprecated — migrate to `auth.email.enabled` when updating `supabase/config.toml` in a dedicated config PR.

---

## 3. Manual Production Configuration Items (`PENDING`)

### 3.1 Google OAuth Provider
- **Current state:** Android client code (`GoogleOAuthManager.kt`) uses PKCE S256 + backend HMAC-SHA256 CSRF state (`auth-oauth-init` / `auth-oauth-callback`) with redirect URI `learnhub://auth-callback`. Live Supabase `/auth/v1/settings` reported `external.google: false` in the Phase 2 report; not modified in Phase A.
- **Manual steps (Google Cloud Console + Supabase Dashboard):**
  1. In Google Cloud Console -> APIs & Services -> Credentials, create an **OAuth 2.0 Web Application** client.
  2. Add Authorized Redirect URI: `https://kwglzrrtjukqjdwzcprn.supabase.co/auth/v1/callback`.
  3. In Supabase Dashboard -> Authentication -> Providers -> Google, enable Google and enter the **Client ID** and **Client Secret**.
  4. Confirm `learnhub://auth-callback` is present under Authentication -> URL Configuration -> Redirect URLs.
  5. Test end-to-end Google sign-in + PKCE callback + backend CSRF consumption on a real Android device/emulator.

### 3.2 HaveIBeenPwned Leaked Password Protection
- **Current state:** Confirmed **disabled** live via `supabase db advisors --remote` (`auth_leaked_password_protection`, level `WARN`).
- **Manual steps (Supabase Dashboard):**
  1. Open Supabase Dashboard -> Authentication -> Providers -> Email / Password Security.
  2. Enable **Prevent the use of leaked passwords** (HaveIBeenPwned check).
  3. Re-run `supabase db advisors --remote` to confirm `auth_leaked_password_protection` clears.
  *(Note: On Supabase, leaked-password protection availability depends on project plan tier; verify tier eligibility in the Dashboard.)*

### 3.3 Custom SMTP (Email OTP & Confirmation Deliverability)
- **Current state:** `EmailOtpManager.kt` enforces 10-minute expiration, 60-second resend cooldown, max 5 resends, and backend verification via `auth-otp-send` / `auth-otp-verify`. Supabase's built-in default SMTP is strictly rate-limited and intended only for testing.
- **Manual steps (before public/production rollout):**
  1. Provision a transactional email provider (e.g., Resend, Postmark, AWS SES, or SendGrid) and verify sender domain DNS records (SPF, DKIM, DMARC).
  2. In Supabase Dashboard -> Project Settings -> Auth -> SMTP Settings, enable **Custom SMTP** and configure host, port (587/465), sender address, username, and password/API key.
  3. Verify Email OTP templates display the OTP code (`{{ .Token }}`) cleanly and match the 600s expiry.
  4. Run a smoke test for signup confirmation + OTP login + rate-limit cooldown.

### 3.4 Phase 4 Edge Functions (Not Yet Deployed)
- `admin-user-management` and `admin-management` must **not** be deployed to production until:
  1. Phase 3 migration collisions (`announcements`, `lesson_progress`, legacy `courses` policy) are fixed.
  2. Phase 1→4 migration replay and RLS tests pass on a disposable PostgreSQL database.
  3. Phase 3 and Phase 4 SQL migrations are reviewed, approved, and applied in order.
