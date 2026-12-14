# Roshani LMS — Phase 3 Database Schema

- **Branch:** `feat/phase3-core-learning-harshit`
- **Base Commit:** `09c8573`
- **Supabase Migration:** `supabase/migrations/20261214000001_phase3_core_learning.sql` (NOT deployed to production `kwglzrrtjukqjdwzcprn`)
- **RLS Verification Script:** `supabase/tests/phase3_rls_verification.sql`
- **Room Schema Upgrade:** `LearnHubDatabase` `v12 → v13` (`MIGRATION_12_13`, exported `app/schemas/com.example.learnhub.data.LearnHubDatabase/13.json`)

## 1. Supabase PostgreSQL Tables

All statements are additive and idempotent. Every table enables Row Level Security (RLS), revokes `PUBLIC`/`anon` privileges, grants least-privilege `authenticated` access, and grants `service_role` full access.

### Modified Table: `public.courses`
Added columns:
- `status TEXT NOT NULL DEFAULT 'published'` (`CHECK IN ('draft','published','archived')`)
- `thumbnail_url TEXT NULL`
- `instructor_id UUID NULL REFERENCES public.profiles(id) ON DELETE SET NULL`
- `enrollment_type TEXT NOT NULL DEFAULT 'open'` (`CHECK IN ('open','approval_required','restricted')`)
- `updated_at TIMESTAMPTZ NOT NULL DEFAULT now()` (maintained by trigger)

### New Tables
| Table | Primary Key | Key Foreign Keys | Key Constraints & RLS |
|---|---|---|---|
| `course_enrollments` | `id UUID` | `user_id → profiles`, `course_id → courses (RESTRICT)` | `UNIQUE (user_id, course_id)`; trigger `enforce_enrollment_status_transition` blocks student self-approval |
| `course_sections` | `id UUID` | `course_id → courses (CASCADE)` | Published read for published courses; write via `can_manage_course()` |
| `lessons` | `id UUID` | `course_id → courses`, `section_id → course_sections` | `lesson_type IN ('video','text','document')`; `media_url` HTTPS-only; preview OR active enrollment required |
| `lesson_resources` | `id UUID` | `lesson_id → lessons`, `course_id → courses` | `resource_type IN ('pdf','document','video','link')`; `url` HTTPS-only |
| `lesson_progress` | `(user_id, lesson_id)` | `user_id → profiles`, `course_id → courses`, `lesson_id → lessons` | Owner read/write requiring active enrollment; manager read |
| `quizzes` | `id UUID` | `course_id → courses`, `lesson_id → lessons (SET NULL)` | `passing_percentage` 0–100, `max_attempts >= 1` |
| `quiz_questions` | `id UUID` | `quiz_id → quizzes`, `course_id → courses` | **Column-level grant:** `explanation` revoked from direct `SELECT` for `authenticated` |
| `quiz_options` | `id UUID` | `question_id → quiz_questions`, `course_id → courses` | **Column-level grant:** `is_correct` revoked from direct `SELECT` for `authenticated` |
| `quiz_attempts` | `id UUID` | `quiz_id → quizzes`, `course_id → courses`, `user_id → profiles` | Read-only for students; written strictly by `submit_quiz_attempt()` RPC |
| `quiz_answers` | `id UUID` | `attempt_id → quiz_attempts`, `question_id → quiz_questions` | `UNIQUE (attempt_id, question_id)`; written strictly by RPC |
| `assignments` | `id UUID` | `course_id → courses`, `lesson_id → lessons (SET NULL)` | `max_score >= 1` |
| `assignment_submissions` | `id UUID` | `assignment_id → assignments`, `course_id → courses`, `user_id → profiles` | Students may only INSERT/UPDATE non-grading columns; HTTPS-only `attachment_url` |
| `announcements` | `id UUID` | `course_id → courses (SET NULL)`, `created_by → profiles` | `target_audience IN ('all','students','faculty','course')`; scoped RLS |

## 2. Security Definer Helpers & RPCs (`SET search_path = ''`)
- `is_staff()` — returns true for `Admin`, `Faculty`, `Instructor`.
- `can_manage_course(p_course_id)` — returns true for `Admin` or owning `Faculty`/`Instructor`.
- `has_active_enrollment(p_course_id)` — returns true when caller has `active` or `completed` enrollment.
- `enroll_in_course(p_course_id)` — atomic, duplicate-safe enrollment enforcing `enrollment_type`.
- `submit_quiz_attempt(p_quiz_id, p_answers JSONB)` — server-side grading, attempt limit enforcement, window check, and answer-key protection.
- `get_quiz_for_staff(p_quiz_id)` — authorized staff authoring read RPC returning `is_correct` and `explanation` strictly when `can_manage_course(course_id)` is true (since direct column `SELECT` stays revoked from all `authenticated` clients).
- `grade_assignment_submission(p_submission_id, p_score, p_feedback, p_status)` — authorized faculty/admin grading RPC validating score bounds.

## 3. Room Local Database Schema (`v12 → v13`)
Existing tables extended additively with defaulted columns (zero breaking constructor changes):
- `courses`: `status`, `thumbnailUrl`, `instructorId`, `enrollmentType`, `updatedAt`
- `enrollments`: `userId`, `status`, `lastAccessedAt`, `lastLessonId`, `completedAt`, `syncStatus`, `updatedAt`
- `lesson_progress`: `userId`, `lessonUuid`, `lastAccessedAt`, `completedAt`, `syncStatus`
- `announcements`: `targetAudience`, `status`, `createdByUserId`, `publishedAt`, `updatedAt`, `remoteId`, `syncStatus`

New tables:
- `course_sections`, `lessons`, `lesson_resources`
- `quizzes`, `quiz_questions`, `quiz_options` (`isCorrect: Boolean? = null` for student confidentiality)
- `quiz_attempts`, `quiz_answers`
- `assignments`, `assignment_submissions`

All foreign keys and indexes are created in `LearnHubDatabase.MIGRATION_12_13`, followed by row-count assertions and `PRAGMA foreign_key_check`.
