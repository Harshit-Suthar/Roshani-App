-- Disposable test/CI fixture ONLY (do NOT run against production).
-- Seeds representative legacy Phase 1 records BEFORE running Phase 3 & Phase 4
-- migrations to prove zero data loss and exact preservation of integer lesson_id.

INSERT INTO auth.users (
    id, instance_id, aud, role, email, encrypted_password,
    email_confirmed_at, created_at, updated_at, raw_app_meta_data, raw_user_meta_data
) VALUES
    ('99999999-0000-4000-8000-000000000001', '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'legacy-admin@test.local', '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{"name":"Legacy Admin"}'::jsonb),
    ('99999999-0000-4000-8000-000000000002', '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', 'legacy-student@test.local', '$2a$10$testplaceholderhash', pg_catalog.now(), pg_catalog.now(), pg_catalog.now(), '{"provider":"email","providers":["email"]}'::jsonb, '{"name":"Legacy Student"}'::jsonb)
ON CONFLICT (id) DO NOTHING;

-- Promote seeded legacy admin profile via DBA session
UPDATE public.profiles SET role = 'Admin' WHERE id = '99999999-0000-4000-8000-000000000001';

INSERT INTO public.courses (id, title, instructor, description, duration, category, created_at)
VALUES (
    '99999999-1111-4000-8000-000000000001',
    'Legacy Course One',
    'Legacy Instructor',
    'Pre-Phase 3 course record',
    '6 Weeks',
    'Engineering',
    '2026-10-01T09:00:00Z'
);

-- Seed 1 global legacy announcement + 1 course-scoped legacy announcement
INSERT INTO public.announcements (id, title, message, course_id, created_by, created_at) VALUES
    ('99999999-2222-4000-8000-000000000001', 'Legacy Global Notice', 'Welcome from Phase 1', NULL, '99999999-0000-4000-8000-000000000001', '2026-10-02T10:00:00Z'),
    ('99999999-2222-4000-8000-000000000002', 'Legacy Course Notice', 'Syllabus updated in Phase 1', '99999999-1111-4000-8000-000000000001', '99999999-0000-4000-8000-000000000001', '2026-10-03T11:30:00Z');

INSERT INTO public.enrollments (id, user_id, course_id, progress, enrolled_at) VALUES
    ('99999999-3333-4000-8000-000000000001', '99999999-0000-4000-8000-000000000002', '99999999-1111-4000-8000-000000000001', 0.5, '2026-10-04T08:00:00Z');

INSERT INTO public.lesson_progress (id, user_id, course_id, lesson_id, lesson_title, completed, completed_at) VALUES
    ('99999999-4444-4000-8000-000000000001', '99999999-0000-4000-8000-000000000002', '99999999-1111-4000-8000-000000000001', 101, 'Legacy Intro Lesson', true, '2026-10-05T12:00:00Z'),
    ('99999999-4444-4000-8000-000000000002', '99999999-0000-4000-8000-000000000002', '99999999-1111-4000-8000-000000000001', 102, 'Legacy Deep Dive', true, '2026-10-06T14:30:00Z');

INSERT INTO public.quiz_results (id, user_id, course_id, total_questions, correct_answers, incorrect_answers, unanswered, percentage, attempt_date) VALUES
    ('99999999-5555-4000-8000-000000000001', '99999999-0000-4000-8000-000000000002', '99999999-1111-4000-8000-000000000001', 10, 8, 2, 0, 80.0, '2026-10-07T16:00:00Z');
