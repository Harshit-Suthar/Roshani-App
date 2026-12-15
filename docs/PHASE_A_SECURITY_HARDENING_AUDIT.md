# Phase A — Security Hardening Audit (`b88708a` & `0d309ce`)

- **Diff Audited:** `7deab86..0d309ce` (2 commits on `origin/fix/security-hardening-pre-release`)
  - `b88708a` — *fix(security): harden Edge Functions, RLS policies, and verification suites* (11 files, +1527 / -107)
  - `0d309ce` — *test(security): expand regression coverage for announcements, alerts, reactivation rollback, and directory errors* (1 file, +215)
- **Verification Scope:** Source code audit + Deno unit tests/type-check + read-only live Supabase advisors (`kwglzrrtjukqjdwzcprn`). Runtime SQL/RLS replay against PostgreSQL remains **BLOCKED** locally (no Docker/`psql`).

---

## 1. Confirmed Hardening Improvements in `b88708a` + `0d309ce`

| Area | File(s) | Assessment |
| --- | --- | --- |
| **Fail-closed `account_status` check** | `supabase/functions/_shared/authz.ts` | Queries authoritative `public.profiles (id, role, account_status)` (ignores JWT metadata). Rejects `SUSPENDED` (`ACCOUNT_SUSPENDED`), null/invalid status (`ACCOUNT_INACTIVE`), missing profile (`PROFILE_NOT_FOUND`), and lookup errors (`PROFILE_LOOKUP_FAILED`). |
| **`REVIEWER` read-only isolation** | `supabase/functions/admin-management/index.ts`, `20261215000001_phase4_admin_faculty.sql` | Introduces `writableCourseIds` restricting write actions (`save_announcement`, `delete_announcement`) to `PRIMARY` / `CO_INSTRUCTOR` assignments (and owned courses). Database `can_manage_course()` excludes `REVIEWER`. |
| **Announcement IDOR & transfer guards** | `supabase/functions/admin-management/index.ts` | `save_announcement` fetches existing row server-side before update; blocks faculty from editing global/role announcements, other users' announcements, or transferring `course_id`. Validates UUIDs, target roles, scope combinations, and `isPublished` boolean. |
| **Alert ownership & validation** | `supabase/functions/admin-management/index.ts` | `mark_alert_read` validates alert ownership (`recipient_user_id = auth.uid()` for non-admins); `create_alert` validates title/message lengths and UUIDs. |
| **Auth directory pagination & rollback** | `supabase/functions/admin-user-management/index.ts` | Raises pagination limit (`25 -> 2000`), surfaces `502` on directory errors, blocks faculty from inspecting non-Student accounts, and adds Auth ban compensation/rollback on profile update failure. |
| **RLS active-status enforcement** | `20261215000001_phase4_admin_faculty.sql` | `is_admin()`, `is_faculty_or_instructor()`, and `is_staff()` all enforce `COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`, `SECURITY DEFINER`, `SET search_path = ''`, and revoke `PUBLIC`/`anon` execute privileges. |
| **Self-role & self-status guard** | `20261215000001_phase4_admin_faculty.sql` | `prevent_unauthorized_role_change()` blocks self-role and self-status modification (outside direct DBA sessions) and rejects non-`ACTIVE` `account_status` on INSERT; `admin_update_user_role` explicitly checks `target_user_id = actor_user_id`. |
| **Least-privilege org settings** | `20261215000001_phase4_admin_faculty.sql` | Revokes direct `authenticated` write grants on `admin_organization_settings`; grants column-level `SELECT` only on non-sensitive columns (`setting_key`, `organization_name`, `academic_year`, `default_enrollment_policy`, `maintenance_mode`, `updated_at`). |
| **RLS test fixture fixes** | `supabase/tests/phase3_rls_verification.sql`, `phase4_rls_verification.sql` | Seeds matching `auth.users` rows before `profiles`, removes nonexistent `profiles.email` references, and asserts suspended-faculty denial, `REVIEWER` read-only enforcement, batch scoping, and org settings least privilege. |
| **Audit metadata redaction** | `supabase/functions/_shared/redaction.ts` | Uses an explicit allow-list (`SAFE_AUDIT_METADATA_KEYS`) plus sensitive-key regexes (`password`, `token`, `secret`, `otp`, `ciphertext`, `iv`, `aad`, `hmac`, `private_key`, `service_role`, `authorization`, `cookie`) and caps string length at 200 chars / page size at 100. |

---

## 2. Residual Findings & Defense-in-Depth Recommendations

| Severity | Finding | Location | Recommendation |
| --- | --- | --- | --- |
| **HIGH** (Upgrade Blocker) | Legacy permissive RLS policy `"Authenticated users view announcements"` (`USING (true)`) and `"Authenticated users view courses"` (`USING (true)`) are **not** dropped by Phase 3 or Phase 4 migrations, which would expose draft/targeted announcements and unpublished courses under PostgreSQL OR semantics. | Live prod + `20261214000001_phase3_core_learning.sql` | Explicitly `DROP POLICY IF EXISTS` all legacy Phase 1 policies on `announcements`, `lesson_progress`, and `courses` in the Phase 3 upgrade migration. |
| **MEDIUM** (Live Advisor) | `public.handle_new_user()` (`SECURITY DEFINER`) has `proacl = null` (default `PUBLIC` execute), triggering `anon_security_definer_function_executable` and `authenticated_security_definer_function_executable` warnings. | Live `kwglzrrtjukqjdwzcprn` | Add `REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;` in a reviewed hardening migration (trigger execution as `auth.users` owner is unaffected). |
| **MEDIUM** (Live Advisor) | `auth_leaked_password_protection` is disabled on production Supabase Auth. | Supabase Dashboard (`kwglzrrtjukqjdwzcprn`) | Enable HaveIBeenPwned leaked-password protection in Dashboard -> Authentication -> Providers -> Email / Password Security. |
| **LOW** (Edge Case) | In `resolveFacultyScope()`, any active `batch_memberships` row with `member_role = 'FACULTY'` adds `b.course_id` to **`writableCourseIds`** unconditionally — even if that user holds an explicit `REVIEWER` row in `faculty_course_assignments` for that course. | `supabase/functions/admin-management/index.ts` (lines 135–143) | Track `reviewerCourseIds` and exclude them from `writableCourseIds` (or document that faculty batch membership intentionally grants write access). |
| **LOW** (Edge Case) | In `20261215000001_phase4_admin_faculty.sql`, `courses_update_owner_or_admin` changed `WITH CHECK` from owner-only to `public.can_manage_course(id)`, allowing an assigned `CO_INSTRUCTOR` to update a course row (including potentially modifying `instructor_id` unless guarded by a column privilege or trigger). | `20261215000001_phase4_admin_faculty.sql` (lines 886–892) | Add a trigger check preventing non-Admin callers from changing `courses.instructor_id` during UPDATE. |
| **LOW** (Live Advisor) | `public.current_user_role()` and `public.is_admin()` trigger `authenticated_security_definer_function_executable` (expected because RLS policies call them as `authenticated`; both enforce `SET search_path = ''` and `auth.uid()` scoping). | Live `kwglzrrtjukqjdwzcprn` | Document as accepted/intentional; optionally keep them in a private non-exposed schema in a future refactor. |
| **INFO** (Live Advisor) | 11 `multiple_permissive_policies` performance warnings on `announcements` (1), `courses` (1), `enrollments` (3), `lesson_progress` (4), `quiz_results` (2) caused by legacy `"Admins manage ..."` `FOR ALL` policies overlapping user-scoped policies. | Live `kwglzrrtjukqjdwzcprn` | Consolidate when reconciling Phase 1→3 policies. |

---

## 3. Edge Function Verification Results (`0d309ce`)

- `deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts supabase/functions/_shared/phase4_admin_faculty_test.ts`:
  - **`27 passed | 0 failed`** (`crypto_test.ts`: 4, `security_functions_test.ts`: 11, `phase4_admin_faculty_test.ts`: 12)
- `deno check`: **`0` errors** across all `_shared/*.ts` and all 9 Edge Function `index.ts` entry points.
