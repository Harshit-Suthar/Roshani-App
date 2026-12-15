# Phase B.3 → Phase B.4 Handoff

## 1. Current Readiness Summary

| Prerequisite for Phase B.4 Live Android-to-Supabase Testing | Status | Evidence / Notes |
|---|---|---|
| Phase B.2 sync defect remediation & full instrumented tests (`72/72`) | **READY** | Complete at `c03b1c2` / merged into `main` at `0a60d73` |
| Dual-path SQL migrations verified on ephemeral PostgreSQL | **READY** | CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) (Path A & Path B **success**) |
| Dedicated Supabase staging project provisioned | **READY** | `learnhub-staging` (`jnkvtexlalmgmgmjnvec`, West EU / Ireland), distinct from prod `kwglzrrtjukqjdwzcprn` |
| Migrations `20261211000001`–`20261217000001` applied to staging | **READY** | All 6 `Local == Remote`; `29/29` public tables with `rowsecurity = true` |
| Live staging RLS & Authz SQL verification re-run | **READY** | All 5 applicable scripts passed (`exit 0`) inside `BEGIN; ... ROLLBACK;`; `db advisors` `0` `ERROR`s |
| All 9 Edge Functions & 11 custom staging secrets deployed | **READY** | All 9 `ACTIVE` v1 on `jnkvtexlalmgmgmjnvec`; anon `401` / Admin `200` verified live |
| Staging Auth settings & 5 synthetic role accounts created | **READY** | `learnhub://auth-callback`, `otp_expiry = 600`; 5 active accounts (`Admin`, `Faculty`, `Reviewer`, `Student A`, `Student B`) |
| Android `staging` buildType + fail-closed guards + APK built | **READY** | `app/build/outputs/apk/staging/app-staging.apk` (`21,000,393` bytes), `com.example.learnhub.staging`, verified `BuildConfig` |
| Staging `.env.staging` & `supabase/.env.staging` git-ignored | **READY** | Tracked templates only; real env files ignored by `.gitignore` |

## 2. Optional Non-Blocking Manual Follow-Ups (Before Specific Tests)

These items do **not** block Phase B.4 email/password, CRUD, offline queue, conflict, or cross-account isolation tests, and can be completed by the project owner in the Staging Dashboard as needed:

1. **Google OAuth Provider:** Currently `external.google = false` on staging. Configure a dedicated staging Google OAuth 2.0 Web Client (`https://jnkvtexlalmgmgmjnvec.supabase.co/auth/v1/callback`) only when testing Google OAuth on staging.
2. **Leaked-Password Protection (HIBP):** Enable in Staging Dashboard → Authentication → Providers → Email / Password Security (plan-tier dependent).
3. **Custom Staging SMTP Sandbox:** Optional for high-volume email OTP deliverability tests.
4. **Align `auth.email.otp_length`:** Remote default is `8` vs `6` schema default; align before live OTP tests.
5. **CLI v4 notice:** Replace deprecated `auth.email.enable_signup` in `supabase/config.toml` with `auth.email.enabled` when convenient.
6. **DB Advisor `WARN` hardening:** Review `1` `anon_security_definer_function_executable` (`enforce_enrollment_status_transition`), `15` `authenticated_security_definer_function_executable`, and `24` `multiple_permissive_policies` warnings (`0` `ERROR`s).

## 3. Exact Phase B.4 Execution Steps

1. **Reset synthetic test account passwords privately:** In Staging Dashboard (`https://supabase.com/dashboard/project/jnkvtexlalmgmgmjnvec/auth/users`), set/reset passwords for the 5 synthetic accounts created in Phase B.3 (never commit or log passwords):
   - `staging-admin@example.test` (`Admin`)
   - `staging-faculty@example.test` (`Faculty`)
   - `staging-reviewer@example.test` (`Faculty` — assign as `REVIEWER` in step 2)
   - `staging-student-a@example.test` (`Student`)
   - `staging-student-b@example.test` (`Student`)
2. **Seed course-level fixtures on staging** (courses, lessons, quizzes, enrollments, and `faculty_course_assignments` with `PRIMARY` and `REVIEWER` roles) strictly against `--remote=jnkvtexlalmgmgmjnvec`.
3. **Install the staging APK side-by-side:** Install `app/build/outputs/apk/staging/app-staging.apk` and confirm package `com.example.learnhub.staging` (`BuildConfig.APP_ENV == "staging"`, `BuildConfig.SUPABASE_PROJECT_REF == "jnkvtexlalmgmgmjnvec"`).
4. **Execute Phase B.4 live integration test matrix:**
   - Live CRUD across courses, modules/lessons, quizzes/options (`replace_quiz_options`), announcements, and enrollments.
   - Offline mutation queueing, app restart durability, reconnect drain, and idempotent retry checks.
   - Conflict handling and error surfacing.
   - Cross-account isolation (`Student A` vs `Student B`), `REVIEWER` read-only enforcement, `Faculty` scoping, and `Admin`-only operations.
5. **Cleanup:** Keep staging tidy after test runs and **never** target production (`kwglzrrtjukqjdwzcprn`).

## 4. Safety Reminder
- Local `supabase/.temp/project-ref` still points to **production** (`kwglzrrtjukqjdwzcprn`). Always pass **`--remote=jnkvtexlalmgmgmjnvec`** on every Supabase CLI command; never use `--linked`.
