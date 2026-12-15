# Phase A2 — Dual-Path Database & RLS Verification Report

- **Branch:** `phase-a2-database-security-remediation` (`687f110`)
- **Production Project:** `kwglzrrtjukqjdwzcprn` — **NOT targeted / NOT modified**
- **Verification Engine:** Ephemeral GitHub Actions `ubuntu-latest` Supabase PostgreSQL runners (`.github/workflows/database-rls-verification.yml`) + local Deno & Android test suites

---

## 1. Final Passing GitHub Actions CI Run

- **Run URL:** [`https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934)
- **Commit SHA:** `687f110`
- **Overall Conclusion:** **`completed / success`**

### Job 1 — `Path A - Fresh Baseline Replay & RLS (Ephemeral Runner)` (`success`)
| Step | Outcome |
| --- | --- |
| Start ephemeral Supabase stack (without auto-running migrations) | `success` |
| Replay Path A (`phase1_fresh_baseline.sql` → Phase 2 `000001` → Phase 2 `000002` → Phase 3 `000001` → Phase 4 `000001`) | `success` |
| Verify Path A - Phase 3 RLS (`supabase/tests/phase3_rls_verification.sql`) | `success` |
| Verify Path A - Phase 4 RLS (`supabase/tests/phase4_rls_verification.sql`) | `success` |
| Verify Path A - Phase A2 Authz, Policy & Trigger (`supabase/tests/phase_a2_upgrade_and_authz_verification.sql`) | `success` |

### Job 2 — `Path B - Legacy Phase 1+2 Upgrade Replay & RLS (Ephemeral Runner)` (`success`)
| Step | Outcome |
| --- | --- |
| Start ephemeral Supabase stack (without auto-running migrations) | `success` |
| Replay Path B (`phase1_legacy_prod_baseline.sql` → Phase 2 `000001` → Phase 2 `000002` → `phase1_legacy_seed.sql` → Phase 3 → Phase 4 → **Re-run Phase 3 → Re-run Phase 4 idempotency check**) | `success` |
| Verify Path B - Legacy Data Preservation (`supabase/tests/phase_a2_legacy_preservation_verification.sql`) | `success` |
| Verify Path B - Phase 3 RLS (`supabase/tests/phase3_rls_verification.sql`) | `success` |
| Verify Path B - Phase 4 RLS (`supabase/tests/phase4_rls_verification.sql`) | `success` |
| Verify Path B - Phase A2 Authz, Policy & Trigger (`supabase/tests/phase_a2_upgrade_and_authz_verification.sql`) | `success` |

### Prior CI Diagnostic History (Resolved)
1. **Run `49470720779` (`36ace83`):** Both Path A and Path B Step 6 migration replays (including Phase 3+4 idempotency re-run) succeeded; combined Step 7 exited `3` (`psql` error).
2. **Run `49472157627` (`7502ced`):** Split each SQL test script into its own step with `::error::` annotation reporting. Legacy Preservation, Phase 4 RLS, and Phase A2 Authz/Policy/Trigger ALL passed on both paths; **only** `phase3_rls_verification.sql:256` failed because the test attempted to `INSERT` an explicit `id` column into `public.assignment_submissions`, which is intentionally disallowed by column-level least-privilege `GRANT INSERT (assignment_id, course_id, user_id, submission_text, attachment_url, attachment_name, status)`.
3. **Fix (`687f110`):** Updated the test script to omit `id` and use `RETURNING id INTO v_sub_1` (preserving the strict production privilege). Re-run `49473034934` passed every single step on both Path A and Path B.

---

## 2. Verification Script Coverage Summary

- **`phase_a2_legacy_preservation_verification.sql` (Path B only):**
  - Verifies 2 seeded legacy `announcements` preserved with original IDs/timestamps; global row backfilled to `target_audience='all'`, course row backfilled to `target_audience='course'`, `status='published'`, `published_at = created_at`.
  - Verifies `public.lesson_progress_legacy_v1.lesson_id` remains `int4` with both seeded rows (`101`, `102`) intact and canonical UUID `public.lesson_progress` starts with `0` guessed rows.
  - Verifies all 5 legacy policies removed from `lesson_progress_legacy_v1`, `anon` has no `SELECT`, `authenticated` has no `INSERT`/`UPDATE`/`DELETE`, Student sees `0` rows, Admin sees `2` rows.
  - Verifies legacy `enrollments` and `quiz_results` rows remain intact.
- **`phase3_rls_verification.sql` (Path A & Path B):**
  - Confirms RLS enabled on all 14 Phase 3 tables, zero `anon` grants, revoked `quiz_options.is_correct` and `quiz_questions.explanation`, no client grading writes, `SET search_path = ''` on all `SECURITY DEFINER` RPCs.
  - Confirms `approval_required` enrollment stays `pending`, students cannot self-approve to `active`/`completed`, cannot read answer keys or call `get_quiz_for_staff`, cannot grade submissions, and cannot view other students' submissions/quiz attempts.
  - Confirms non-owning faculty denied `get_quiz_for_staff` and `grade_assignment_submission`, while owning faculty can approve, read quiz keys, and grade.
- **`phase4_rls_verification.sql` (Path A & Path B):**
  - Confirms RLS on all 8 Phase 4 tables, zero `anon` grants, zero `authenticated` writes on `auth_security_audit_logs` and `admin_organization_settings`, sensitive org settings columns hidden.
  - Confirms `SUSPENDED` faculty blocked from creating courses; active faculty cannot post global/non-course announcements or see other faculty assignments.
  - Confirms `REVIEWER` (even when also added to `batch_memberships` as `FACULTY`) stays read-only across courses, `get_quiz_for_staff`, `grade_assignment_submission`, and announcements.
  - Confirms `CO_INSTRUCTOR` cannot reassign `courses.instructor_id`.
  - Confirms batch scoping (`batches_select_scoped`) and student audit log isolation.
- **`phase_a2_upgrade_and_authz_verification.sql` (Path A & Path B):**
  - Confirms zero obsolete legacy policies remain on `announcements`, `courses`, or `lesson_progress` in `pg_policies`.
  - Confirms canonical `public.lesson_progress.lesson_id` is `uuid`.
  - Confirms `public.handle_new_user()` has non-null `proacl`, `anon`/`authenticated` have no `EXECUTE`, direct calls raise `insufficient_privilege`, and `auth.users` signup trigger still creates default `'Student'` profile.
  - Confirms Student sees published course/announcements, never draft courses/draft announcements/faculty-only announcements; unenrolled Student cannot see course announcement or write `lesson_progress`.
  - Confirms `CO_INSTRUCTOR` can update non-owner course fields (`description`) while `instructor_id` reassignment is blocked with `insufficient_privilege`, and Admin can reassign `instructor_id`.

---

## 3. Edge Function & Android Regression Results

### Deno Edge Functions (`36ace83`; unchanged in `687f110`)
- `deno test --allow-env supabase/functions/_shared/crypto_test.ts supabase/functions/_shared/security_functions_test.ts supabase/functions/_shared/phase4_admin_faculty_test.ts`:
  - **`28 passed | 0 failed`** (`crypto_test.ts`: 4, `security_functions_test.ts`: 11, `phase4_admin_faculty_test.ts`: 13)
- `deno check`: **`0` errors** across all 5 `_shared/*.ts` and all 9 Edge Function `index.ts` files.

### Android Application (`phase-a2-database-security-remediation`, local workstation & emulator)
- **Unit tests** (`:app:testDebugUnitTest --rerun-tasks`): **`48 passed | 0 failed | 0 errors | 0 skipped`** across 8 classes:
  - `AuthSecurityTest`: 12, `ExampleUnitTest`: 1, `Phase3CoreLearningTest`: 8, `Phase4RbacAndSecurityTest`: 5, `Phase4WorkspaceViewModelsTest`: 2, `RoleAndAuthMappingTest`: 4, `SupabaseCourseCrudTest`: 10, `SupabaseCourseTest`: 6
- **Lint** (`:app:lintDebug`): `BUILD SUCCESSFUL`, **`0` errors**, `39` warnings across `10` rules (`app/build/reports/lint-results-debug.sarif`)
- **Debug build** (`:app:assembleDebug`): `BUILD SUCCESSFUL`
- **Connected instrumented tests** (`:app:connectedDebugAndroidTest` on `Medium_Phone(AVD) - 17`): **`58 passed | 0 failed | 0 errors | 0 skipped`** across 13 classes:
  - `AuthSecurityInstrumentedTest`: 3, `CourseDeletionCleanupTest`: 1, `ExampleInstrumentedTest`: 1, `LearningDashboardTest`: 4, `Migration10To11Test`: 4, `Migration11To12Test`: 10, `Migration12To13Test`: 1, `Migration13To14Test`: 2, `Migration8To9Test`: 4, `Migration9To10Test`: 3, `MigrationRuntimeFixesTest`: 6, `Phase4RoleAndDashboardUiTest`: 5, `RoleAccessControlTest`: 14
