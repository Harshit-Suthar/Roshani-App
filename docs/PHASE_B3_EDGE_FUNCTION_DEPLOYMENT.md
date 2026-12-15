# Phase B.3 — Edge Function Inventory & Staging Deployment Plan

## 1. Deployment Status: **PENDING STAGING PROVISIONING (NOT EXECUTED)**
- **Total Edge Functions discovered in repository:** **`9`** (7 Phase 2 + 2 Phase 4).
- **Deployed to staging in Phase B.3:** `0` (blocked by missing non-production staging project).
- **Production (`kwglzrrtjukqjdwzcprn`):** Strictly untouched (7 Phase 2 functions remain as previously deployed; 2 Phase 4 functions remain undeployed in prod).
- **Static verification (freshly re-run in Phase B.3):** `deno check` **`9/9` passed**, `deno test --allow-env supabase/functions` **`28 passed | 0 failed`**.

## 2. Complete Current Edge Function Inventory

| # | Function Name | `verify_jwt` | Uses `service_role`? | Auth / Role Enforcement | Required Environment Secrets (Names Only) | Core DB Dependencies | Staging Status |
|---|---|---|---|---|---|---|---|
| 1 | `auth-oauth-init` | `false` | Yes *(shared helper)* | Public pre-auth entry; PKCE `codeChallenge` + allowlisted `redirectUri` + IP rate limit | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `CSRF_HMAC_SECRET`, `OAUTH_REDIRECT_URI`, `ALLOWED_OAUTH_REDIRECT_URIS`, `ALLOWED_CORS_ORIGINS` | `oauth_csrf_states`, `check_ip_rate_limit` | PENDING |
| 2 | `auth-oauth-callback` | `true` | Yes | Requires authenticated JWT + HMAC CSRF state consumption + nonce check | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `CSRF_HMAC_SECRET`, `TOKEN_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEY_VERSION`, `OAUTH_REDIRECT_URI`, `ALLOWED_OAUTH_REDIRECT_URIS`, `ALLOWED_CORS_ORIGINS` | `encrypted_auth_tokens`, `oauth_csrf_states`, `auth_security_audit_logs` | PENDING |
| 3 | `auth-otp-send` | `false` | Yes | Public pre-auth entry; email validation, resend cooldown, max resends, IP rate limit | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `OTP_EXPIRATION_SECONDS`, `OTP_RESEND_COOLDOWN_SECONDS`, `OTP_MAX_RESENDS`, `AUTH_MAX_FAILED_ATTEMPTS`, `AUTH_LOCKOUT_DURATION_MINUTES`, `AUTH_ATTEMPT_WINDOW_MINUTES`, `ALLOWED_CORS_ORIGINS` | `email_otp_challenges`, `check_ip_rate_limit`, `auth_security_audit_logs` | PENDING |
| 4 | `auth-otp-verify` | `false` | Yes | Public pre-auth entry; active challenge + brute-force lockout + encrypted token storage | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEY_VERSION`, `AUTH_MAX_FAILED_ATTEMPTS`, `AUTH_LOCKOUT_DURATION_MINUTES`, `AUTH_ATTEMPT_WINDOW_MINUTES`, `ALLOWED_CORS_ORIGINS` | `email_otp_challenges`, `encrypted_auth_tokens`, `auth_lockouts`, `auth_security_audit_logs` | PENDING |
| 5 | `auth-login-guard` | `false` | Yes | Pre-auth login guard; verifies credentials via anon key + IP/email 15m lockout | `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, `AUTH_MAX_FAILED_ATTEMPTS`, `AUTH_LOCKOUT_DURATION_MINUTES`, `AUTH_ATTEMPT_WINDOW_MINUTES`, `ALLOWED_CORS_ORIGINS` | `auth_lockouts`, `encrypted_auth_tokens`, `check_ip_rate_limit`, `auth_security_audit_logs` | PENDING |
| 6 | `auth-token-session` | `true` | Yes | Authenticated JWT + `ACTIVE` `account_status`; token store/rotate/rotate_key/revoke + reuse detection | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEY_VERSION`, `TOKEN_ENCRYPTION_KEYRING` *(optional)*, `ALLOWED_CORS_ORIGINS` | `encrypted_auth_tokens`, `profiles`, `check_ip_rate_limit`, `auth_security_audit_logs` | PENDING |
| 7 | `admin-update-role` | `true` | Yes | Authenticated JWT + `requireRole(["Admin"])`; blocks self-role modification + IP rate limit | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `ALLOWED_CORS_ORIGINS` | `profiles`, `check_ip_rate_limit`, `auth_security_audit_logs` | PENDING |
| 8 | `admin-user-management` | `true` | Yes | Authenticated JWT + `Admin` (or `Faculty`/`Instructor` scoped to assigned course students for `get_user_details`); blocks self-suspension | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `ALLOWED_CORS_ORIGINS` | `profiles`, `courses`, `faculty_course_assignments`, `batches`, `batch_memberships`, `course_enrollments`, `quiz_attempts`, `lesson_progress`, `auth_security_audit_logs` | PENDING |
| 9 | `admin-management` | `true` | Yes | Authenticated JWT + `Admin` / scoped `Faculty`/`Instructor` (`REVIEWER` read-only); manages courses, batches, oversight, announcements, alerts, org settings, categories | `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `ALLOWED_CORS_ORIGINS` | `courses`, `course_oversight_metadata`, `announcements`, `announcement_oversight`, `batches`, `batch_memberships`, `faculty_course_assignments`, `course_enrollments`, `quiz_attempts`, `lesson_progress`, `management_notifications`, `admin_organization_settings`, `course_categories`, `profiles`, `auth_security_audit_logs` | PENDING |

*(Note: `GOOGLE_OAUTH_CLIENT_ID` and `GOOGLE_OAUTH_CLIENT_SECRET` are configured in the Supabase Auth Dashboard for Google OAuth if enabled on staging; none of the 9 Edge Functions read those two variables directly in code.)*

## 3. Required Staging Secrets (Names Only — Never Values)

Generate **fresh staging-only cryptographic secrets** (`TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`) in git-ignored `supabase/.env.staging` (from `supabase/.env.staging.example`):

- `SUPABASE_URL` *(auto-injected on hosted Supabase runtime; set explicitly for CLI)*
- `SUPABASE_ANON_KEY`
- `SUPABASE_SERVICE_ROLE_KEY`
- `TOKEN_ENCRYPTION_KEY` *(32-byte base64)*
- `TOKEN_ENCRYPTION_KEY_VERSION` (`v1`)
- `TOKEN_ENCRYPTION_KEYRING` *(optional for rotation)*
- `CSRF_HMAC_SECRET` *(32+ byte random secret)*
- `OAUTH_REDIRECT_URI` (`learnhub://auth-callback`)
- `ALLOWED_OAUTH_REDIRECT_URIS` (`learnhub://auth-callback`)
- `ALLOWED_CORS_ORIGINS`
- `AUTH_MAX_FAILED_ATTEMPTS` (`5`)
- `AUTH_LOCKOUT_DURATION_MINUTES` (`15`)
- `AUTH_ATTEMPT_WINDOW_MINUTES` (`15`)
- `OTP_EXPIRATION_SECONDS` (`600`)
- `OTP_RESEND_COOLDOWN_SECONDS` (`60`)
- `OTP_MAX_RESENDS` (`5`)

## 4. Safe Staging Deployment Commands (After Verification)

Always verify `<STAGING_PROJECT_REF>` != `kwglzrrtjukqjdwzcprn` first:

```powershell
# 1. Upload staging secrets (never prints values)
supabase secrets set --env-file supabase/.env.staging --project-ref <STAGING_PROJECT_REF>

# 2. Deploy all 9 functions explicitly to staging
$fns = @(
  "auth-oauth-init", "auth-oauth-callback", "auth-otp-send", "auth-otp-verify",
  "auth-login-guard", "auth-token-session", "admin-update-role",
  "admin-user-management", "admin-management"
)
foreach ($fn in $fns) {
  supabase functions deploy $fn --project-ref <STAGING_PROJECT_REF>
}

# 3. Read-only verification of deployed function status and versions
supabase functions list --project-ref <STAGING_PROJECT_REF>
```
