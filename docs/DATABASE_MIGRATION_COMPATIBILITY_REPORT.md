# Roshani LMS — Database Migration Compatibility Report

> **Scope:** Chronological replay and cross-migration object compatibility analysis across all 5 SQL migrations in [`supabase/migrations/`](../supabase/migrations) and both verification suites in [`supabase/tests/`](../supabase/tests), evaluated on a clean PostgreSQL + Supabase Auth stack (`feat/phase1-database-baseline-reconstruction`, `56a6bb7`).

---

## 1. Chronological Migration Sequence

| Order | Migration File | Version ID | Primary Purpose | Replay Status (Ephemeral CI `49474282116`) |
|---|---|---|---|---|
| **1** | `20261210000001_phase1_baseline.sql` | `20261210000001` | Reconstructed Phase 1 core (`profiles`, `courses`, `handle_new_user()`, `on_auth_user_created`, initial `is_admin()`, `protect_profile_role()`) | **Applied cleanly** |
| **2** | `20261211000001_phase2_auth_security.sql` | `20261211000001` | Profile RLS/grants hardening, 4-role check, `prevent_unauthorized_role_change()`, `admin_update_user_role()`, audit & auth tables | **Applied cleanly** |
| **3** | `20261211000002_phase2_security_hardening.sql` | `20261211000002` | `encrypted_auth_tokens` rotation columns, `auth_rate_limits`, 8 atomic `service_role`-only RPCs | **Applied cleanly** |
| **4** | `20261214000001_phase3_core_learning.sql` | `20261214000001` | Extends `courses`; drops legacy course policies; creates 13 LMS tables, `is_staff()`, `can_manage_course()`, quiz/grading RPCs | **Applied cleanly** |
| **5** | `20261215000001_phase4_admin_faculty.sql` | `20261215000001` | Adds `profiles.account_status`, active-status checks, 8 Phase 4 tables, batch/faculty RLS, `REVIEWER` restriction, settings hardening | **Applied cleanly** |

---

## 2. Cross-Migration Object Evolution & Dependency Matrix

| Database Object | Introduced In | Modified / Hardened In | Verified Compatibility Notes |
|---|---|---|---|
| `public.profiles` | `20261210000001` | `20261211000001`, `20261215000001` | Constraint `profiles_role_check` cleanly drops 3-role Phase 1 check (`Student`, `Instructor`, `Admin`) and expands in `20261211000001` to include `Faculty`. Column grants (`SELECT`; `INSERT/UPDATE (id/full_name, phone, bio)`) remain least-privilege after `account_status` columns are added in `20261215000001`. |
| `public.courses` | `20261210000001` | `20261214000001`, `20261215000001` | Phase 3 adds `status`, `thumbnail_url`, `instructor_id`, `enrollment_type`, `updated_at` and drops all legacy policies **including `"Authenticated users view courses"`** (fixed in `24602f7`). Phase 4 adds `courses_faculty_assigned_select` and updates `courses_insert_staff` / `courses_update_owner_or_admin` to enforce active status and block `REVIEWER`. |
| `public.handle_new_user()` & `on_auth_user_created` | `20261210000001` | Untouched later | Tested in CI `49474282116` smoke test: `auth.users` insert automatically creates `profiles` row (`full_name` from `raw_user_meta_data->>'name'`, default `'Student'`). Known lint `0028`/`0029` warning (`proacl = NULL`) documented for post-baseline hardening. |
| `public.protect_profile_role()` → `prevent_unauthorized_role_change()` | `20261210000001` | `20261211000001`, `20261215000001` | Phase 2 drops `protect_profile_role_trigger` / `protect_profile_role()` before creating `trg_prevent_unauthorized_role_change` / `_insert`. Phase 4 adds `account_status` tampering guard and blocks self-role / self-status updates. |
| `public.is_admin()` | `20261210000001` | `20261211000001`, `20261215000001` | Phase 1 checked `role = 'Admin'`. Phase 2 revoked `PUBLIC, anon` and granted `authenticated, service_role`. Phase 4 adds `COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`, retro-enforcing suspension across all Phase 2–4 policies. |
| `public.is_staff()` & `public.is_faculty_or_instructor()` | `20261214000001` (`is_staff`), `20261215000001` | `b88708a` + `20261215000001` | Phase 4 updates `is_staff()` with `COALESCE(p.account_status, 'ACTIVE') = 'ACTIVE'` and introduces `is_faculty_or_instructor()` with the same active-status guard. |
| `public.can_manage_course(UUID)` & `is_assigned_to_course(UUID)` | `20261214000001` (`can_manage_course`), `20261215000001` | `b88708a` + `20261215000001` | Phase 4 splits read-only assignment (`is_assigned_to_course`, includes `REVIEWER`) from writable course management (`can_manage_course`: excludes `REVIEWER`, permits `PRIMARY`, `CO_INSTRUCTOR`, `courses.instructor_id`, or `batch_memberships.member_role = 'FACULTY'`). |
| `public.admin_update_user_role(...)` | `20261211000001` | `20261215000001` | `20261211000001` drops legacy 2-arg and 3-arg signatures; `20261215000001` adds explicit self-role modification rejection (`target_user_id = actor_user_id` → `42501`). `REVOKE ALL` from `PUBLIC, anon, authenticated`; `service_role` only. |
| `updated_at` trigger helpers | `20261214000001` (`phase3_set_updated_at`), `20261215000001` (`set_row_updated_at`) | Independent | Both functions exist with distinct names, both `SET search_path = ''`, attached to their respective tables. Zero collision. |
| `public.announcements` & `public.lesson_progress` | `20261214000001` | `20261215000001` (`announcements_faculty_scoped_*`, `announcement_oversight`) | **Clean Replay: PASS.** Phase 1 baseline excludes legacy pre-Phase-2 Dashboard prototype tables (`announcements`, `lesson_progress`) because they were unversioned/Room-only in Phase 1 and schema-incompatible with Phase 3. See [`PRODUCTION_DEPLOYMENT_BLOCKERS.md`](./PRODUCTION_DEPLOYMENT_BLOCKERS.md) for live production impact. |
| `public.batches` & `public.batch_memberships` | `20261215000001` | `b88708a` | `batches_select_scoped` explicitly qualifies `bm.batch_id = batches.id` (fixing earlier self-comparison bug inside `EXISTS`) so enrolled students see active assigned batches and never unassigned batches. |
| `public.admin_organization_settings` | `20261215000001` | `b88708a` | `authenticated` granted `SELECT` only on 6 non-sensitive columns (`setting_key`, `organization_name`, `academic_year`, `default_enrollment_policy`, `maintenance_mode`, `updated_at`); `in_app_alerts_enabled`, `email_notifications_enabled`, `default_max_batch_size`, `updated_by` and all writes are restricted to `service_role`. |

---

## 3. Verification Suite Alignment (`phase3_rls_verification.sql` & `phase4_rls_verification.sql`)

Both verification scripts wrap all test fixtures inside `BEGIN; ... ROLLBACK;` and execute with `psql -v ON_ERROR_STOP=1`:

1. **`supabase/tests/phase3_rls_verification.sql`** (verified in CI `49474282116`):
   - Checks RLS enabled on all 14 Phase 3 tables and zero `anon` grants.
   - Checks column-level confidentiality (`quiz_options.is_correct` & `quiz_questions.explanation` unreadable by `authenticated`; `assignment_submissions` grading columns unmodifiable by students).
   - **Test 0:** Confirms `Student` cannot `SELECT` a `draft` course (verifying `"Authenticated users view courses"` was dropped).
   - **Tests 1–9:** Verifies `enroll_in_course` (`pending` on `approval_required`), blocks self-approval/self-completion, blocks `get_quiz_for_staff` for students and non-owning faculty, executes `submit_quiz_attempt`, blocks student grading and cross-student reads, and verifies course owner grading.
   - Uses `INSERT INTO public.profiles ... ON CONFLICT (id) DO UPDATE` to stay compatible with `on_auth_user_created`, and column-granted `INSERT INTO public.assignment_submissions (...) RETURNING id INTO v_sub_1` (`56a6bb7`).
2. **`supabase/tests/phase4_rls_verification.sql`** (verified in CI `49474282116`):
   - Checks RLS enabled on all 8 Phase 4 tables, zero `anon` grants, zero `authenticated` mutations on `auth_security_audit_logs` and `admin_organization_settings`, and `SET search_path = ''` on all 8 helper/RPC functions.
   - Behavioral checks (`DO $$`): verifies `authenticated` blocked from `admin_update_user_role`, direct `UPDATE` or hidden-column `SELECT` on `admin_organization_settings`, `SUSPENDED` faculty blocked from `courses` `INSERT`, active faculty blocked from global/non-course announcements, cross-faculty assignment isolation, `REVIEWER` read-only enforcement (cannot call `get_quiz_for_staff`, `grade_assignment_submission`, insert announcements, or update `courses`), and student batch isolation (`batches_select_scoped`).

---

## 4. Compatibility Assessment Conclusion

- **Clean / Ephemeral Database Replay:** **100% COMPATIBLE** (verified via CI Run `49474282116`).
- **Destructive / Conflicting Objects Across Versioned Migrations 1–5:** **NONE**. Every migration is idempotent or safely supersedes earlier triggers/policies/functions cleanly.
- **Production Reconciliation Required Before Applying to `kwglzrrtjukqjdwzcprn`:** Yes — see [`PRODUCTION_DEPLOYMENT_BLOCKERS.md`](./PRODUCTION_DEPLOYMENT_BLOCKERS.md).
