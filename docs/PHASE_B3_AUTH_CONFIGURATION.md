# Phase B.3 — Staging Auth Configuration & Synthetic Identities

## 1. Auth Configuration Applied (`supabase config push --remote=jnkvtexlalmgmgmjnvec --yes`)

Previewed via `supabase config diff --remote=jnkvtexlalmgmgmjnvec` and applied cleanly (`CONFIG_PUSH_EXIT=0`):
- `auth.additional_redirect_urls`: `[]` → **`["learnhub://auth-callback"]`**
- `auth.email.otp_expiry`: `3600` → **`600`** seconds (10 minutes)
- 8 undeclared remote-only properties left at Supabase defaults (including `auth.email.otp_length = 8`).

**Live `/auth/v1/settings` verification on `jnkvtexlalmgmgmjnvec`:**
- `external.email`: **`True`**
- `mailer_autoconfirm`: **`False`** (email confirmation enforced)
- `external.google`: **`False`** *(optional manual Dashboard setup below)*

## 2. Five Synthetic Staging Role Accounts (Verified Live)

Created via Staging Auth Admin API with email confirmation enabled and unique CSPRNG passwords (never printed, never committed). `public.profiles` rows were auto-created by `handle_new_user`; `staging-admin@example.test` was bootstrapped once, and `Faculty` roles were promoted through the **live deployed `admin-update-role` Edge Function**:

| Identity | Synthetic Email | Staging User UUID | `profiles.role` | `account_status` |
|---|---|---|---|---|
| **Admin** | `staging-admin@example.test` | `63e398d9-b8ca-4883-8a04-d2218d148eb3` | `Admin` | `ACTIVE` |
| **Faculty** | `staging-faculty@example.test` | `a9d2a075-57be-4b50-89ab-5df8ebaefc84` | `Faculty` | `ACTIVE` |
| **Reviewer** | `staging-reviewer@example.test` | `3dba3b15-3769-4e6c-8a5e-1259aea5b3af` | `Faculty` | `ACTIVE` |
| **Student A** | `staging-student-a@example.test` | `a75434a7-6f1e-4148-97cd-7157eb94ac85` | `Student` | `ACTIVE` |
| **Student B** | `staging-student-b@example.test` | `519a7b0c-f1c0-4872-b0d6-81fe2031195e` | `Student` | `ACTIVE` |

> **Note:** To sign in manually as any synthetic test account during Phase B.4, set/reset its test password in **Staging Dashboard → Authentication → Users** (store privately in your password manager — never commit). Course ownership and `REVIEWER` assignment records will be seeded during Phase B.4 live tests.

## 3. Optional Manual Dashboard Follow-Ups (Non-Blocking for Email/Password Phase B.4)
1. **Google OAuth Provider:** Currently `external.google = false` on staging. To test Google OAuth on staging, create a dedicated staging Google Cloud OAuth 2.0 Web Client with redirect URI `https://jnkvtexlalmgmgmjnvec.supabase.co/auth/v1/callback` and configure it in Staging Dashboard → Authentication → Providers → Google (never reuse production OAuth secrets).
2. **Leaked-Password Protection (HIBP):** Enable **Prevent the use of leaked passwords** in Staging Dashboard → Authentication → Providers → Email / Password Security (subject to Supabase plan tier).
3. **Custom Staging SMTP Sandbox:** Optional for high-volume OTP deliverability testing (never reuse production SMTP credentials).
4. **OTP Length Check:** Remote staging default `auth.email.otp_length` is `8` while `config.toml` omits it (schema default `6`). Align explicitly before running live email OTP tests.
5. **`config.toml` Deprecation Notice:** Supabase CLI `3.6.0` notes `auth.email.enable_signup` will be removed in v4 in favor of `auth.email.enabled`.
