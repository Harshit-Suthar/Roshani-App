# Phase B.4 → Phase C Handoff

## Current Verified Baseline

- **Branch:** `phase-b4-live-integration` (branched from `phase-b3-staging-setup` @ `144b2559c08948ccde3a38c94df1cb943c3ad28d`)
- **Staging Backend:** `learnhub-staging` (`jnkvtexlalmgmgmjnvec`) — **7/7** migrations applied (`20261211000001`–`20261218000001`), **9/9** Edge Functions `ACTIVE`, clean of synthetic `b4000000-%` fixtures.
- **Production Backend:** `kwglzrrtjukqjdwzcprn` — **UNTOUCHED**.
- **Test Status:** Live staging `73/73`, SQL suites `6/6`, Deno `28/28`, JVM unit `64/64`, Lint `0 errors / 39 warnings`, Instrumented Android `74/74`.

## Remaining Items Before Production Rollout

1. **Email OTP Staging Verification:** Configure a staging SMTP/email sandbox provider, run `auth-otp-send` → inbox → `auth-otp-verify`, and verify resend cooldown / expiration live.
2. **Google OAuth Staging Verification:** Configure Google OAuth client ID/secret and redirect URIs in `jnkvtexlalmgmgmjnvec` (`external.google = true`) and verify full PKCE sign-in end-to-end on device.
3. **Manual Interactive UI Pass:** Walk through all 7 modules + airplane-mode offline queue toggle + two-device conflict prompt + logout/re-login as a different role directly on `emulator-5554` / physical device using `com.example.learnhub.staging`.
4. **Supabase Auth Hardening:** Enable leaked password protection (`auth_leaked_password_protection`) in Supabase Auth settings where supported by plan.
5. **CI Verification:** Confirm GitHub Actions `database-rls-verification.yml` passes both Path A (fresh replay) and Path B (legacy upgrade + idempotency replay) on `phase-b4-live-integration` including `20261218000001_phase_b4_enrollment_completion_guard.sql`.
6. **Production Release Gate (Separate Approved Task):** Never apply `20261218000001` (or earlier pending migrations) to `kwglzrrtjukqjdwzcprn` until backups, dry-run upgrade verification, and explicit release approval are complete.

## Engineering Notes for Phase C

- Consider updating `LmsAuthorization.canManageCourse` on Android if `CO_INSTRUCTOR` users need client-side edit buttons (currently conservative: `isAdmin || course.instructorId == actorUserId`).
- Keep passing `--remote=jnkvtexlalmgmgmjnvec` to `supabase` CLI commands while `supabase/.temp/project-ref` points to production (`kwglzrrtjukqjdwzcprn`), or unlink `.temp`.
- Preserve `B4-02` (`replaceLocalSubmissionWithServer`) and `B4-03` (`clearAccountScopedCachesOnSignOut`) patterns for any new offline-created entities or non-user-scoped caches added in Phase C.
