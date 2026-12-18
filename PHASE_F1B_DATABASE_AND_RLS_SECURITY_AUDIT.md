# Phase F1-B: Database Schema & Row Level Security (RLS) Audit Report

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Executive Summary & Migration Inventory

All database schema structures are managed via 10 version-controlled SQL migrations in `supabase/migrations/`:

| Migration File | Primary Security / Schema Focus | RLS Status | Search Path Status |
| :--- | :--- | :---: | :---: |
| `20261211000001_phase2_auth_security.sql` | Base `profiles`, `auth_security_audit_logs`, `auth_lockouts`, `oauth_csrf_states`, `email_otp_challenges`, `encrypted_auth_tokens`. | Enabled (100%) | `SET search_path = ''` |
| `20261211000002_phase2_security_hardening.sql` | `auth_rate_limits`, IP rate limiting RPCs, token rotation/rekey RPCs, lockout RPCs, OTP RPCs. | Enabled (100%) | `SET search_path = ''` |
| `20261214000001_phase3_core_learning.sql` | `courses`, `course_enrollments`, `course_sections`, `lessons`, `quizzes`, `quiz_questions`, `quiz_options`, `assignments`, `assignment_submissions`. | Enabled (100%) | `SET search_path = ''` |
| `20261215000001_phase4_admin_faculty.sql` | `course_categories`, `faculty_course_assignments`, `batches`, `batch_memberships`, `admin_organization_settings`, `is_assigned_to_course()`. | Enabled (100%) | `SET search_path = ''` |
| `20261216000001_phase_b_sync_idempotency.sql` | Idempotent quiz submission RPC (`submit_quiz_attempt_idempotent`), `client_request_id` unique index on `assignment_submissions`. | Enabled (100%) | `SET search_path = ''` |
| `20261217000001_phase_b2_atomic_quiz_options.sql` | Atomic option replacement RPC (`replace_quiz_options`) preserving answer-key confidentiality. | Enabled (100%) | `SET search_path = ''` |
| `20261218000001_phase_b4_enrollment_completion_guard.sql` | Enrollment status transition guard trigger (`enforce_enrollment_status_transition`). | Enabled (100%) | `SET search_path = ''` |
| `20261219000001_phase_c_course_catalogue.sql` | Course catalogue status enum alignment, catalog view permissions. | Enabled (100%) | `SET search_path = ''` |
| `20261220000001_phase_c_storage_backend.sql` | Private Storage buckets (`course-resources`, `assignment-submissions`), storage object RLS policies, storage integrity triggers. | Enabled (100%) | `SET search_path = ''` |
| `20261221000001_app_remote_config.sql` | Dynamic remote config table (`app_remote_config`), single-row constraint (`CHECK (id = 1)`). | Enabled (100%) | `SET search_path = ''` |

---

## 2. Row Level Security & Column-Level Privilege Verification

1. **Table Coverage:** 100% of public tables have Row Level Security explicitly enabled (`ALTER TABLE ... ENABLE ROW LEVEL SECURITY;`).
2. **Anon Privileges:** Role `anon` has zero table grants on sensitive core tables (`profiles`, `assignments`, `quiz_questions`, `encrypted_auth_tokens`).
3. **Column-Level Grants & Answer Key Confidentiality:**
   - Table `quiz_options`: `GRANT SELECT (id, question_id, course_id, option_text, sort_order)` to `authenticated`. Column `is_correct` is **Omitted** from `authenticated` SELECT grants to prevent client answer key exposure.
   - Table `quiz_questions`: Column `explanation` is **Omitted** from `authenticated` SELECT grants until after quiz submission.
   - Table `assignment_submissions`: Column `score` and `feedback` are **Omitted** from `authenticated` INSERT/UPDATE grants (grade updates restricted to `service_role` and RPC).
4. **Student vs Faculty vs Reviewer Permission Isolation:**
   - Students can read/write only their own submissions and progress. Trigger `enforce_enrollment_status_transition` prevents self-approving pending enrollments.
   - Faculty access is isolated to assigned courses (`faculty_course_assignments`, `courses.instructor_id`, `batches`). REVIEWER assignment has read-only access.
   - Administrators manage system-wide settings, user roles (`admin_update_user_role`), and account status (`SUSPENDED`/`ACTIVE`).

---

## 3. Storage Security & Signed URL Audit

- **Private Storage Buckets:** Buckets `course-resources` and `assignment-submissions` configured with `public = false`.
- **Storage RLS Policies:** Object access validated via SECURITY DEFINER helper functions (`can_select_course_resource_object`, `can_insert_assignment_submission_object`, etc.).
- **Signed URLs:** Storage signed URLs and access tokens are generated ephemerally via `StorageFileGateway` and are **NEVER** stored in persistent database tables.

---

## 4. `SECURITY DEFINER` Search Path Audit

Inspection of all database functions confirms **100% compliance** with PostgreSQL security hardening standards:
- All `SECURITY DEFINER` functions specify `SET search_path = ''` or `SET search_path = public, pg_temp` to prevent search-path hijacking vulnerabilities.
