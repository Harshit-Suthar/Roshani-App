# Phase A2 — Final Report: Database Upgrade Collision & Authorization Remediation

- **Repository:** `https://github.com/Harshit-Suthar/Roshani-App`
- **Working Branch:** `phase-a2-database-security-remediation` (branched from `phase-a-database-baseline-verification` at `de6bd8b`)
- **Verified Code & CI Commit:** `687f110`
- **Production Project:** `Roshani App` (`kwglzrrtjukqjdwzcprn`) — **STRICTLY UNTOUCHED** (read-only baseline reference from Phase A only; zero production writes, migrations, deploys, ACL changes, policy edits, secret edits, or Auth changes)
- **Overall Status:** **`COMPLETED`** *(All database upgrade collisions, legacy policy leaks, `handle_new_user()` privileges, `REVIEWER`+batch escalation, `CO_INSTRUCTOR` ownership reassignment, dual-path ephemeral CI replay + idempotency + RLS checks, Deno checks/tests, Android unit tests, lint, debug build, and emulator Room migration/instrumented tests passed.)*

---

## Verification Layer Key
- **Source:** Inspected/modified directly in Git/codebase
- **Static:** Verified via linter, type-checker, SQL catalog inspection, or schema JSON
- **Local:** Executed on this Windows workstation or Android emulator (`Medium_Phone(AVD) - 17`)
- **CI:** Executed on ephemeral GitHub Actions `ubuntu-latest` Supabase PostgreSQL runners
- **Production (Read-Only):** Baseline metadata from Phase A only (`kwglzrrtjukqjdwzcprn`); **zero** writes executed in Phase A2

---

## 21-Item Remediation & Verification Matrix

| # | Requirement / Deliverable | Status | Layer(s) | Exact Evidence |
| --- | --- | --- | --- | --- |
| 1 | Dedicated remediation branch from `de6bd8b` | `COMPLETED` | Source | `phase-a2-database-security-remediation` created from `origin/phase-a-database-baseline-verification` (`de6bd8b`); `main` and Phase A branch untouched; zero force-pushes/history rewrites. |
| 2 | Read authoritative Phase A findings before edits | `COMPLETED` | Source | Reviewed `PHASE_A_FINAL_REPORT.md`, `docs/DATABASE_BASELINE_AND_VERIFICATION.md`, `docs/PHASE_A_MIGRATION_READINESS.md`, `docs/PHASE_A_SECURITY_HARDENING_AUDIT.md`. |
| 3 | Fix `public.announcements` upgrade migration | `COMPLETED` | Source / CI | Explicit `ALTER TABLE ... ADD COLUMN IF NOT EXISTS` + one-time backfill (`target_audience='course'` when `course_id IS NOT NULL`, `published_at`/`updated_at` aligned to `created_at`) + constraints/indexes created after columns exist (`20261214000001_phase3_core_learning.sql`). |
| 4 | Fix `public.lesson_progress` integer→UUID collision | `COMPLETED` | Source / CI | Data-preserving rename to `public.lesson_progress_legacy_v1` (never casts integers to UUID), constraints renamed (`*_legacy_v1_*`), safe abort (`ERRCODE 55000`) if both tables exist, canonical UUID `public.lesson_progress` created fresh. |
| 5 | Lock down `public.lesson_progress_legacy_v1` | `COMPLETED` | Source / CI | `REVOKE ALL` from `PUBLIC`/`anon`/`authenticated`, `GRANT SELECT` to `authenticated` + Admin-only policy `lesson_progress_legacy_v1_admin_select` + `service_role` full access. Verified in Path B CI. |
| 6 | Drop exact legacy broad permissive RLS policies | `COMPLETED` | Source / CI | Exact legacy policy drops added on `public.courses`, `public.announcements`, `public.lesson_progress`, and `public.lesson_progress_legacy_v1`. Zero obsolete policies remain in `pg_policies` on Path A & Path B. |
| 7 | Tighten `public.handle_new_user()` ACL | `COMPLETED` | Source / CI | `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;` (`20261214000001_phase3_core_learning.sql` line 56). Direct `anon`/`authenticated` calls denied (`42501`); `auth.users` signup trigger verified creating `public.profiles`. |
| 8 | Fix Defect A: `REVIEWER` + `batch_memberships` escalation (Edge Function) | `COMPLETED` | Source / Local | `resolveFacultyScope()` in `supabase/functions/admin-management/index.ts` (lines 84–161) tracks `reviewerCourseIds`, deletes them from `writableCourseIds`, and blocks batch membership promotion. |
| 9 | Fix Defect A: `REVIEWER` + `batch_memberships` escalation (PostgreSQL RLS) | `COMPLETED` | Source / CI | `public.can_manage_course(UUID)` in `20261215000001_phase4_admin_faculty.sql` (lines 472–516) excludes active `REVIEWER` rows even if user holds `FACULTY` batch membership. Added `announcements_faculty_assigned_select`. |
| 10 | Fix Defect B: `CO_INSTRUCTOR` `courses.instructor_id` reassignment | `COMPLETED` | Source / CI | Added `BEFORE UPDATE` trigger `trg_prevent_unauthorized_course_owner_change` (`prevent_unauthorized_course_owner_change()`, `SECURITY DEFINER`, `SET search_path = ''`, revoked from `PUBLIC, anon, authenticated`) blocking non-Admin / non-`service_role` owner changes (`42501`). |
| 11 | Path A Fresh Baseline Replay (Phase 1→2→3→4) | `COMPLETED` | CI | GitHub Actions Run [`49473034934`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934) (`687f110`) — **`success`**. |
| 12 | Path B Legacy Phase 1+2 Upgrade Replay + Seed Data + Phase 3/4 Idempotency Re-run | `COMPLETED` | CI | GitHub Actions Run [`49473034934`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934) (`687f110`) — **`success`** (Phase 3 & Phase 4 executed twice consecutively cleanly). |
| 13 | Legacy data preservation SQL verification (Path B) | `COMPLETED` | CI | `phase_a2_legacy_preservation_verification.sql` — **`success`** (2 announcements backfilled, 2 int4 `lesson_progress_legacy_v1` rows intact, 0 guessed UUID rows, `enrollments`/`quiz_results` intact, archive locked to Admin). |
| 14 | Phase 3 & Phase 4 RLS behavioral verification (Path A & Path B) | `COMPLETED` | CI | `phase3_rls_verification.sql` (fixed student `assignment_submissions` insert to omit `id` honoring column GRANTs in `687f110`) and `phase4_rls_verification.sql` — **`success`** on both Path A & Path B. |
| 15 | Phase A2 authz, policy & trigger verification (Path A & Path B) | `COMPLETED` | CI | `phase_a2_upgrade_and_authz_verification.sql` — **`success`** on both Path A & Path B. |
| 16 | Deno Edge Function tests & type-check | `COMPLETED` | Local / Static | **`28 passed | 0 failed`** (`crypto_test.ts`: 4, `security_functions_test.ts`: 11, `phase4_admin_faculty_test.ts`: 13); `deno check` exit `0` across all 5 `_shared/*.ts` and 9 Edge Functions. |
| 17 | Android unit tests (`testDebugUnitTest --rerun-tasks`) | `COMPLETED` | Local | **`48 passed | 0 failed | 0 errors | 0 skipped`** across 8 test classes. |
| 18 | Android lint (`lintDebug`) & debug build (`assembleDebug`) | `COMPLETED` | Local / Static | `BUILD SUCCESSFUL`, **`0` errors**, `39` warnings across `10` rules (`lint-results-debug.sarif`). |
| 19 | Android connected instrumented tests (`connectedDebugAndroidTest`) | `COMPLETED` | Local (Emulator) | **`58 passed | 0 failed | 0 errors | 0 skipped`** on `Medium_Phone(AVD) - 17`, including `Migration12To13Test` (1/1) & `Migration13To14Test` (2/2). |
| 20 | Required docs updated (3) & created (3) | `COMPLETED` | Source | Updated `docs/DATABASE_BASELINE_AND_VERIFICATION.md`, `docs/PHASE_A_MIGRATION_READINESS.md`, `docs/PHASE_A_SECURITY_HARDENING_AUDIT.md`. Created `docs/PHASE_A2_DATABASE_REMEDIATION.md`, `docs/PHASE_A2_RLS_VERIFICATION.md`, `PHASE_A2_FINAL_REPORT.md`. |
| 21 | Strict production safety & secret hygiene | `COMPLETED` | Production (Read-Only) / Source | **Production `kwglzrrtjukqjdwzcprn` was NOT modified in any way.** Zero secrets, tokens, passwords, or digests committed or logged. No new feature/CRUD/UI work started. |

---

## Remaining Manual Pre-Production Release Actions (Out of Phase A2 Scope)

These items remain external/Dashboard release gates before approving a production migration window:
1. Enable **HaveIBeenPwned leaked-password protection** in Supabase Dashboard (`Authentication -> Providers -> Email / Password Security`).
2. Configure **Google OAuth** Web Client ID/Secret in Google Cloud Console & Supabase Dashboard.
3. Configure **Custom SMTP** (with SPF/DKIM/DMARC) for transactional Auth emails.
4. Take a full production `pg_dump` backup and obtain explicit release approval before running `supabase db push` for `20261214000001_phase3_core_learning.sql`, `20261215000001_phase4_admin_faculty.sql`, and deploying `admin-user-management` / `admin-management`.
5. Confirm whether any legacy APK versions still read/write `public.enrollments` or `public.quiz_results` before scheduling retirement.
