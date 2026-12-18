# Database Schema & Migration History Technical Reference

## 1. Migration Timeline & Chronological Order

All database changes are managed via version-controlled Supabase SQL migrations located in `supabase/migrations/`:

| Order | Migration File | Description |
| :--- | :--- | :--- |
| **1** | `20261211000001_phase2_auth_security.sql` | Base `profiles` table, column-level least privilege grants, `auth_security_audit_logs`, `auth_lockouts`, `oauth_csrf_states`, `email_otp_challenges`, `encrypted_auth_tokens`, RLS policies, and SECURITY DEFINER helpers (`is_admin()`, `current_user_role()`). |
| **2** | `20261211000002_phase2_security_hardening.sql` | `auth_rate_limits`, IP rate limiting RPC (`check_ip_rate_limit`), atomic CSRF consumption (`consume_oauth_csrf_state`), token rotation (`rotate_encrypted_auth_token`, `rekey_encrypted_auth_token`), brute-force lockout RPCs (`check_auth_lockout_status`, `check_and_record_auth_failure`), and OTP challenge RPCs (`issue_email_otp_challenge`, `record_otp_verification_result`). |
| **3** | `20261214000001_phase3_core_learning.sql` | LMS core schema: `courses`, `course_enrollments`, `course_sections`, `lessons`, `lesson_resources`, `lesson_progress`, `quizzes`, `quiz_questions`, `quiz_options`, `quiz_attempts`, `quiz_answers`, `assignments`, `assignment_submissions`, `announcements`, RLS policies, and server-side quiz grading RPC (`submit_quiz_attempt`). |
| **4** | `20261215000001_phase4_admin_faculty.sql` | Admin & Faculty schema: `course_categories`, `faculty_course_assignments`, `batches`, `batch_memberships`, `course_oversight_metadata`, `announcement_oversight`, `management_notifications`, `admin_organization_settings`, RLS policies, and role assignment RPC (`admin_update_user_role`). |
| **5** | `20261216000001_phase_b_sync_idempotency.sql` | Offline sync idempotency: `submit_quiz_attempt_idempotent` RPC, `client_request_id` unique index on `assignment_submissions`, and column-level grant updates. |
| **6** | `20261217000001_phase_b2_atomic_quiz_options.sql` | Atomic quiz question option management RPC (`replace_quiz_options`) preserving answer-key confidentiality. |
| **7** | `20261218000001_phase_b4_enrollment_completion_guard.sql` | Enrollment status transition guard trigger (`enforce_enrollment_status_transition`) blocking unauthorized student self-approvals. |
| **8** | `20261219000001_phase_c_course_catalogue.sql` | Course catalogue status enum alignment, catalog view permissions, and category ordering. |
| **9** | `20261220000001_phase_c_storage_backend.sql` | Private Supabase Storage buckets (`course-resources`, `assignment-submissions`), storage object RLS policies, path validators, storage integrity triggers, and `list_storage_objects_admin` RPC. |
| **10** | `20261221000001_app_remote_config.sql` | Dynamic remote configuration table (`app_remote_config`), single-row constraint (`CHECK (id = 1)`), maintenance mode, and force update settings. |

---

## 2. Core Entity Definitions

### 2.1 User Management & Security
- `public.profiles`: `id (UUID, FK auth.users.id)`, `full_name`, `phone`, `bio`, `role ('Student'|'Instructor'|'Faculty'|'Admin')`, `account_status ('ACTIVE'|'SUSPENDED')`, `status_reason`, `status_updated_at`, `status_updated_by`.
- `public.auth_security_audit_logs`: `id`, `actor_user_id`, `target_user_id`, `event_type`, `status`, `metadata (JSONB)`, `created_at`.
- `public.auth_lockouts`: `subject_key`, `failed_attempts`, `locked_until`, `first_failed_at`, `last_failed_at`.
- `public.encrypted_auth_tokens`: `id`, `user_id`, `token_family_id`, `provider`, `key_version`, `iv_b64`, `ciphertext_b64`, `aad`, `current_token_hash`, `rotation_count`, `revoked_at`, `expires_at`.

### 2.2 LMS Core Learning
- `public.courses`: `id`, `title`, `instructor`, `description`, `duration`, `category`, `status ('draft'|'published'|'archived')`, `instructor_id`, `enrollment_type ('open'|'approval_required'|'closed')`.
- `public.course_enrollments`: `id`, `user_id`, `course_id`, `status ('pending'|'active'|'completed'|'dropped')`, `enrolled_at`.
- `public.quizzes`: `id`, `course_id`, `title`, `is_published`, `max_attempts`, `passing_percentage`.
- `public.quiz_questions`: `id`, `quiz_id`, `course_id`, `question_text`, `question_type`, `explanation (HIDDEN from authenticated SELECT)`, `points`.
- `public.quiz_options`: `id`, `question_id`, `course_id`, `option_text`, `is_correct (HIDDEN from authenticated SELECT)`, `sort_order`.
- `public.assignments`: `id`, `course_id`, `title`, `is_published`, `max_score`, `due_date`.
- `public.assignment_submissions`: `id`, `assignment_id`, `course_id`, `user_id`, `submission_text`, `attachment_url`, `score`, `feedback`, `status`, `client_request_id`.

---

## 3. Row Level Security (RLS) & RPC Architecture

- **Row Level Security:** Enabled on 100% of tables in `public` schema (`ALTER TABLE ... ENABLE ROW LEVEL SECURITY;`).
- **Zero Public/Anon Table Grants:** Table-level SELECT/INSERT/UPDATE/DELETE grants are restricted to `authenticated` and `service_role`. Sensitive columns (`quiz_options.is_correct`, `quiz_questions.explanation`, `assignment_submissions.score`) are omitted from `authenticated` SELECT grants.
- **SECURITY DEFINER Functions:** All database functions set `SET search_path = ''` to prevent search-path injection vulnerabilities.
