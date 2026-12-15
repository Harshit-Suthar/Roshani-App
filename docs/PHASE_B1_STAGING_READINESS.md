# Phase B.1 — Staging Readiness & Environment Audit

## 1. Environment Identification (Read-Only Inspection)

| Source | Status | Finding |
|---|---|---|
| Active branch | `phase-b-staging-validation` | Branched from `phase-b-cloud-sync` at `d5f15cf7eadbc060449d481d61024d3bc004ad1a` |
| `supabase projects list` (CLI `3.6.0`) | **Single project only** | Only `Roshani App` (`kwglzrrtjukqjdwzcprn`, Northeast Asia / Tokyo) exists in the linked account (`fnpschleomjzxdgqrops`). |
| `supabase/.temp/project-ref` | Points to **production** | `kwglzrrtjukqjdwzcprn` |
| Root `.env` | Points to **production** | `SUPABASE_URL` host is `kwglzrrtjukqjdwzcprn.supabase.co`; `SUPABASE_PUBLISHABLE_KEY` is set (value redacted, length 46). |
| `supabase/.env` | **Missing** | Backend Edge Function secret file does not exist locally. |
| Staging env vars (`SUPABASE_STAGING_URL`, `SUPABASE_STAGING_PROJECT_REF`, `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, `SUPABASE_ANON_KEY`) | **All UNSET** | No staging project reference or credentials are configured in the process environment. |
| `supabase/config.toml` | Local template | `project_id = "roshani-learnhub"`, `learnhub://auth-callback`, OTP expiry `600s`, max frequency `60s`. |

> **Safety Gate Triggered:** No non-production staging Supabase project is available. Per Phase B.1 safety rules, **production (`kwglzrrtjukqjdwzcprn`) MUST NOT be modified or used as a substitute.** All remote deployments, live staging migrations, and live Android-to-Supabase tests are **BLOCKED / NOT EXECUTED** until a dedicated non-production staging project is provisioned.

## 2. Migration Prerequisites (Ordered Chain)

Apply strictly in order on a **non-production** staging database after confirming its project ref is **not** `kwglzrrtjukqjdwzcprn`:

1. `supabase/migrations/20261211000001_phase2_auth_security.sql`
2. `supabase/migrations/20261211000002_phase2_security_hardening.sql`
3. `supabase/migrations/20261214000001_phase3_core_learning.sql` *(includes Phase A2 remediations integrated directly into this file)*
4. `supabase/migrations/20261215000001_phase4_admin_faculty.sql` *(includes Phase A2 remediations integrated directly into this file)*
5. `supabase/migrations/20261216000001_phase_b_sync_idempotency.sql`

> Note: Phase A2 remediation fixes were applied directly inside `20261214000001_phase3_core_learning.sql` and `20261215000001_phase4_admin_faculty.sql`; there is no separate Phase A2 SQL migration file. For a fresh staging project, apply `supabase/tests/fixtures/phase1_fresh_baseline.sql` first only if the staging DB does not already contain Phase 1 tables (`public.profiles`, `public.courses`, `public.announcements`).

## 3. Required Auth Configuration (Staging Dashboard)

- Enable Email provider with email confirmation (`enable_confirmations = true`), `otp_expiry = 600`, `max_frequency = "60s"`.
- Add redirect URL: `learnhub://auth-callback`.
- Enable leaked-password protection (flagged in Phase A advisor audit).
- If testing Google OAuth on staging: configure a dedicated staging Google OAuth Web Client and add `https://<STAGING_PROJECT_REF>.supabase.co/auth/v1/callback` to Authorized Redirect URIs.

## 4. Required Edge Functions (All 9 in `supabase/config.toml`)

| Function | `verify_jwt` |
|---|---|
| `auth-oauth-init` | `false` |
| `auth-oauth-callback` | `true` |
| `auth-otp-send` | `false` |
| `auth-otp-verify` | `false` |
| `auth-login-guard` | `false` |
| `auth-token-session` | `true` |
| `admin-update-role` | `true` |
| `admin-user-management` | `true` |
| `admin-management` | `true` |

## 5. Required Secrets (Names Only — Never Commit Values)

**Android root `.env` (public client config only, pointing to STAGING):**
- `SUPABASE_URL`
- `SUPABASE_PUBLISHABLE_KEY`

**Supabase Edge Function secrets (`supabase/.env`, set via `supabase secrets set --env-file supabase/.env --project-ref <STAGING_PROJECT_REF>`):**
- `SUPABASE_URL`
- `SUPABASE_ANON_KEY`
- `SUPABASE_SERVICE_ROLE_KEY`
- `TOKEN_ENCRYPTION_KEY`
- `TOKEN_ENCRYPTION_KEY_VERSION`
- `TOKEN_ENCRYPTION_KEYRING` *(optional, for key rotation)*
- `CSRF_HMAC_SECRET`
- `GOOGLE_OAUTH_CLIENT_ID`
- `GOOGLE_OAUTH_CLIENT_SECRET`
- `OAUTH_REDIRECT_URI`
- `ALLOWED_OAUTH_REDIRECT_URIS`
- `ALLOWED_CORS_ORIGINS`
- `AUTH_MAX_FAILED_ATTEMPTS`
- `AUTH_LOCKOUT_DURATION_MINUTES`
- `AUTH_ATTEMPT_WINDOW_MINUTES`
- `OTP_EXPIRATION_SECONDS`
- `OTP_RESEND_COOLDOWN_SECONDS`
- `OTP_MAX_RESENDS`

## 6. Required Staging Test Accounts & Roles

Create isolated synthetic accounts (no real student data):
- **Admin:** `staging-admin@example.test` (`profiles.role = 'Admin'`, `account_status = 'ACTIVE'`)
- **Faculty:** `staging-faculty@example.test` (`profiles.role = 'Faculty'`, `account_status = 'ACTIVE'`, assigned `PRIMARY` to test course A)
- **Reviewer:** `staging-reviewer@example.test` (`profiles.role = 'Faculty'`, assigned `REVIEWER` read-only on test course A)
- **Student A:** `staging-student-a@example.test` (`profiles.role = 'Student'`, `account_status = 'ACTIVE'`)
- **Student B:** `staging-student-b@example.test` (`profiles.role = 'Student'`, `account_status = 'ACTIVE'`)

## 7. Required Test Data on Staging

- 1 published open-enrollment course (Course A) + 1 approval-required course (Course B) owned by Faculty.
- 1 published section, 2 published lessons, and 1 lesson resource in Course A.
- 1 published quiz (`max_attempts = 1`) with 1 multiple-choice question and 2 options (1 correct).
- 1 published assignment (`max_score = 100`) in Course A.
- 1 global published announcement + 1 course-scoped draft announcement.

## 8. Known Blockers

1. **No non-production staging Supabase project exists** in the linked Supabase org (`fnpschleomjzxdgqrops`).
2. **Local root `.env` and `supabase/.temp/project-ref` both point to production (`kwglzrrtjukqjdwzcprn`).** Running live tests without switching to a staging project would violate production safety.
3. **No staging `supabase/.env` secrets file exists.**

## 9. Manual Staging Setup Steps Required Before Re-Running Live Verification

1. Create a new Supabase project (e.g., `roshani-lms-staging`) in the Supabase Dashboard (different ref from `kwglzrrtjukqjdwzcprn`).
2. Link CLI explicitly to staging: `supabase link --project-ref <STAGING_PROJECT_REF>`.
3. Take an initial backup or note it is disposable.
4. Inspect existing schema (`public.profiles`, `public.courses`, `public.announcements`, `supabase_migrations.schema_migrations`) to confirm fresh vs legacy path.
5. Apply the 5 ordered migrations in Section 2, then run verification scripts (`phase3_rls_verification.sql`, `phase4_rls_verification.sql`, `phase_a2_upgrade_and_authz_verification.sql`, `phase_b_idempotency_verification.sql`).
6. Populate `supabase/.env` from `supabase/.env.example`, run `supabase secrets set`, and deploy all 9 Edge Functions to `<STAGING_PROJECT_REF>`.
7. Configure Auth settings (Section 3) and create the 5 synthetic test accounts (Section 6).
8. Temporarily point a local (uncommitted) Android `.env` to `<STAGING_PROJECT_REF>` and execute all live CRUD, offline sync, conflict, and account isolation scenarios.
