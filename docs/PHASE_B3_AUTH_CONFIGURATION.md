# Phase B.3 — Staging Authentication Configuration & Synthetic Identities

## 1. Status: **PENDING STAGING PROVISIONING (MANUAL DASHBOARD ACTIONS REQUIRED)**
- Production (`kwglzrrtjukqjdwzcprn`) Auth settings were **NOT** modified.
- Because no separate staging project exists yet, no staging Auth settings or synthetic accounts have been created.

## 2. Required Staging Auth Settings (Supabase Dashboard)

1. **Email Provider & Confirmations:**
   - Enable Email/Password authentication.
   - Enable **Confirm email** (`enable_confirmations = true`, matching `supabase/config.toml`).
   - Set **OTP expiration** to `600` seconds (10 minutes) and **minimum resend interval** (`max_frequency`) to `60s`.
   - Ensure Email OTP templates display `{{ .Token }}`.
2. **Password Security & Leaked-Password Protection:**
   - Require strong passwords in staging (matching production minimum length / complexity rules).
   - Enable **Prevent the use of leaked passwords** (HaveIBeenPwned integration, if supported on the staging plan tier). Verify via `supabase db advisors --project-ref <STAGING_PROJECT_REF>`.
3. **Brute-Force Rate Limiting & Lockout:**
   - Enforced server-side by `auth-login-guard`, `auth-otp-send`, `auth-otp-verify`, and `public.check_ip_rate_limit` with defaults: `AUTH_MAX_FAILED_ATTEMPTS=5`, `AUTH_LOCKOUT_DURATION_MINUTES=15`, `AUTH_ATTEMPT_WINDOW_MINUTES=15`, `OTP_EXPIRATION_SECONDS=600`, `OTP_RESEND_COOLDOWN_SECONDS=60`, `OTP_MAX_RESENDS=5`.
4. **OAuth PKCE & Redirect URLs:**
   - Android uses `FlowType.PKCE` with deep-link redirect URI `learnhub://auth-callback` (`AndroidManifest.xml` intent filter + `SupabaseClientProvider.kt`).
   - Add `learnhub://auth-callback` under **Authentication → URL Configuration → Redirect URLs**.
   - **Note:** `app/build.gradle.kts` `staging` buildType sets `applicationIdSuffix = ".staging"` (`com.example.learnhub.staging`), keeping the same `learnhub://auth-callback` custom scheme. Avoid running the production and staging apps simultaneously during an OAuth redirect test, or disable one on the test emulator to prevent Android intent chooser ambiguity.
5. **Google OAuth *(Optional for Staging)*:**
   - Do **not** reuse production OAuth client secrets.
   - Create a separate **Google Cloud OAuth 2.0 Web Application** client for staging with Authorized Redirect URI: `https://<STAGING_PROJECT_REF>.supabase.co/auth/v1/callback`.
   - Configure its Client ID & Secret directly in **Staging Dashboard → Authentication → Providers → Google**.
6. **Custom SMTP *(Optional for Early Synthetic Testing)*:**
   - Do **not** reuse production SMTP credentials.
   - For early staging tests, Supabase built-in email works for low-volume manual verification (or confirm synthetic accounts directly in Dashboard → Authentication → Users). Before high-volume OTP testing, configure a dedicated staging SMTP sandbox (e.g., Mailtrap/Resend sandbox).

## 3. Synthetic Staging Test Accounts (Zero Real Personal Data)

Create these accounts manually in **Staging Dashboard → Authentication → Users** with unique passwords stored ONLY in your private password manager (never in Git or chat):

| Identity | Synthetic Email | `profiles.role` | `account_status` | Scoped Course/Batch Assignment |
|---|---|---|---|---|
| **Admin** | `staging-admin@example.test` | `Admin` | `ACTIVE` | Global oversight |
| **Faculty** | `staging-faculty@example.test` | `Faculty` | `ACTIVE` | Assigned `PRIMARY` on Course A (owner) |
| **Reviewer** | `staging-reviewer@example.test` | `Faculty` | `ACTIVE` | Assigned `REVIEWER` (read-only) on Course A |
| **Student A** | `staging-student-a@example.test` | `Student` | `ACTIVE` | Enrolled in Course A |
| **Student B** | `staging-student-b@example.test` | `Student` | `ACTIVE` | Unenrolled / cross-user isolation check |

### Role Assignment Integrity
- Do **not** bypass RLS or triggers permanently.
- Create auth users via Staging Dashboard / Auth Admin API, confirm their `public.profiles` rows exist with default `Student` role, then promote the initial `Admin` using the trusted SQL Editor / service role once on staging, and use `admin-update-role` + `faculty_course_assignments` for all subsequent role/scope assignments so application authorization paths are verified end-to-end.

## 4. `supabase/config.toml` Note
- Supabase CLI `3.6.0` emits a deprecation notice for `auth.email.enable_signup` (recommends migrating to `auth.email.enabled` in a dedicated config PR). Left unchanged in Phase B.3 to preserve baseline parity with Phase A/B CI.
