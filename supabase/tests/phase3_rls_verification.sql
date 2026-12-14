-- Roshani LMS - Phase 3 RLS & Security Verification Script
-- Run manually on a STAGING database inside a rolled-back transaction after applying
-- 20261214000001_phase3_core_learning.sql.

BEGIN;

-- 1. Verify RLS is enabled on all Phase 3 tables
SELECT relname, relrowsecurity
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND relname IN (
      'courses', 'course_enrollments', 'course_sections', 'lessons',
      'lesson_resources', 'lesson_progress', 'quizzes', 'quiz_questions',
      'quiz_options', 'quiz_attempts', 'quiz_answers', 'assignments',
      'assignment_submissions', 'announcements'
  )
ORDER BY relname;

-- 2. Verify anon has zero table grants on Phase 3 tables
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'anon'
  AND table_name IN (
      'courses', 'course_enrollments', 'course_sections', 'lessons',
      'lesson_resources', 'lesson_progress', 'quizzes', 'quiz_questions',
      'quiz_options', 'quiz_attempts', 'quiz_answers', 'assignments',
      'assignment_submissions', 'announcements'
  );

-- 3. Verify authenticated CANNOT directly SELECT quiz_options.is_correct
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'quiz_options'
ORDER BY column_name;

-- 4. Verify authenticated CANNOT directly SELECT quiz_questions.explanation
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'quiz_questions'
ORDER BY column_name;

-- 5. Verify authenticated CANNOT directly INSERT/UPDATE score/feedback on assignment_submissions
SELECT table_name, column_name, privilege_type
FROM information_schema.column_privileges
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name = 'assignment_submissions'
  AND privilege_type IN ('INSERT', 'UPDATE')
ORDER BY column_name, privilege_type;

-- 6. Verify authenticated has zero INSERT/UPDATE/DELETE grants on quiz_attempts / quiz_answers
SELECT table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND grantee = 'authenticated'
  AND table_name IN ('quiz_attempts', 'quiz_answers');

ROLLBACK;
