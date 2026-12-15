# Phase B.4 — RLS & Authorization Results

**Target:** `jnkvtexlalmgmgmjnvec` (`learnhub-staging`) — production `kwglzrrtjukqjdwzcprn` untouched.

## Live Policy & Edge Function Authorization Matrix

| Check | Actor(s) | Observed Result | Status |
|---|---|---|---|
| Anon read of `public.profiles` | Unauthenticated / anon | `HTTP 401` | PASS |
| Missing JWT on `admin-management` EF | Unauthenticated | `HTTP 401` | PASS |
| Invalid JWT on `/rest/v1/profiles` | Forged token | `HTTP 401` | PASS |
| Direct unauthenticated `record_failure` on `auth-login-guard` | Unauthenticated | `HTTP 403` (`DIRECT_FAILURE_REPORT_FORBIDDEN`) | PASS |
| `admin-management` `dashboard_metrics` | Admin / Faculty / Student | `200 / 200 / 403` | PASS |
| `admin-management` `get_settings` | Admin / Faculty / Reviewer / Student | `200 / 403 / 403 / 403` | PASS |
| `admin-update-role` self-escalation | Student A | `HTTP 403` | PASS |
| Student `pending -> completed` enrollment (`Mod-C`) | Student A | `HTTP 403 (42501)` | PASS |
| Student `active -> completed` enrollment (`B4-01` fix) | Student A | `HTTP 403` (was `HTTP 200` before `20261218000001`) | PASS |
| Faculty `active -> completed` enrollment | Faculty (`PRIMARY`) | `HTTP 200` | PASS |
| Student `completed -> active` / `completed -> cancelled` (`B4-01` fix) | Student A | `HTTP 403 / HTTP 403` | PASS |
| `REVIEWER` read vs write Course A (even with batch `FACULTY` membership) | Reviewer | Read `200 (1 row)`; mutate course `200 (0 rows)`; mutate curriculum `200 (0 rows)`; grade `403`; create announcement `403` | PASS |
| Non-assigned faculty modify Course B | Faculty | `HTTP 200 (0 rows)` | PASS |
| Faculty reassign course ownership | Faculty | `HTTP 403` | PASS |
| Student read `quiz_options.is_correct` | Student A | `HTTP 403` | PASS |
| Student read `quiz_questions.explanation` | Student A | `HTTP 403` | PASS |
| Student call `get_quiz_for_staff` | Student A | `HTTP 403` | PASS |
| Student modify `quiz_options.is_correct` | Student A | `HTTP 403` | PASS |
| Student forge assignment submission score | Student A | `HTTP 403` | PASS |
| Unenrolled student read restricted lesson resource | Student B | `HTTP 200 (0 rows)` | PASS |
| Enrolled student read restricted lesson resource | Student A | `HTTP 200 (1 row)` | PASS |

## Database Security Advisors (`jnkvtexlalmgmgmjnvec`)

After applying [`20261218000001_phase_b4_enrollment_completion_guard.sql`](file:///D:/Android_Studio/LearnHub/supabase/migrations/20261218000001_phase_b4_enrollment_completion_guard.sql) (which adds `REVOKE ALL ON FUNCTION public.enforce_enrollment_status_transition() FROM PUBLIC, anon, authenticated;`):
- **`anon_security_definer_function_executable`: `0`** (eliminated).
- `authenticated_security_definer_function_executable`: `14` warnings — all intentional client RPCs or RLS helper functions (`can_manage_course`, `current_user_role`, `enroll_in_course`, `get_quiz_for_staff`, `grade_assignment_submission`, `has_active_enrollment`, `is_admin`, `is_assigned_to_batch`, `is_assigned_to_course`, `is_faculty_or_instructor`, `is_staff`, `replace_quiz_options`, `submit_quiz_attempt`, `submit_quiz_attempt_idempotent`).
- `auth_leaked_password_protection`: `1` warning — Supabase Auth setting currently disabled on staging.

## SQL Verification Suite Results (`BEGIN; … ROLLBACK;` on Staging)

- `supabase/tests/phase_b4_enrollment_guard_verification.sql`: `EXIT=0`
- `supabase/tests/phase3_rls_verification.sql`: `EXIT=0`
- `supabase/tests/phase4_rls_verification.sql`: `EXIT=0`
- `supabase/tests/phase_a2_upgrade_and_authz_verification.sql`: `EXIT=0`
- `supabase/tests/phase_b_idempotency_verification.sql`: `EXIT=0`
- `supabase/tests/phase_b2_atomic_quiz_options_verification.sql`: `EXIT=0`

## Client Architecture Note

`LmsAuthorization.canManageCourse` on Android checks `isAdmin || course.instructorId == actorUserId` and does not inspect `faculty_course_assignments` for `CO_INSTRUCTOR`. It is fail-closed for `REVIEWER` (matching backend enforcement) and should be evaluated during Phase C if co-instructors need client-side edit affordances.
