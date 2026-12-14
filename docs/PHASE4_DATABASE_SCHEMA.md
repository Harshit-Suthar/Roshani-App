# Roshani LMS — Phase 4 Database Schema (`v14` Room & Reconciled Supabase SQL)

- **Branch:** `integration/phase1-phase2-phase3-phase4`
- **Room Version:** `14` (`26` entities)
- **Migration Chain:** `MIGRATION_1_2` → ... → `MIGRATION_12_13` (Phase 3) → `MIGRATION_13_14` (Phase 4)
- **Exported Schema:** [`app/schemas/com.example.learnhub.data.LearnHubDatabase/14.json`](file:///C:/Users/harsh/Desktop/Roshani-App/app/schemas/com.example.learnhub.data.LearnHubDatabase/14.json)
- **Supabase Migration:** [`supabase/migrations/20261215000001_phase4_admin_faculty.sql`](file:///C:/Users/harsh/Desktop/Roshani-App/supabase/migrations/20261215000001_phase4_admin_faculty.sql)

## 1. Room `v13 → v14` (`MIGRATION_13_14`)

Phase 3 owns `v13` (`13.json`, `MIGRATION_12_13`). Phase 4 extends the schema to `v14` via `MIGRATION_13_14` with zero destructive fallbacks:

### 1.1 `users` Extensions
- `accountStatus TEXT NOT NULL DEFAULT 'ACTIVE'`
- `lastUpdatedAt INTEGER NOT NULL DEFAULT 0`

### 1.2 Phase 4 Offline Cache Tables (`Phase4CacheEntities.kt`)
1. `faculty_course_assignments_cache` (indexed on `facultyUserId`, `courseId`)
2. `batches_cache` (indexed on `courseId`, unique `code`)
3. `batch_memberships_cache` (indexed on `batchId`, `userId`)
4. `course_categories_cache` (unique `name`)
5. `admin_settings_cache` (`settingKey = 'default'`)
6. `audit_logs_cache` (indexed on `createdAt`, `eventType`)
7. `management_alerts_cache` (indexed on `isRead`, `createdAt`)

## 2. Reconciled Supabase PostgreSQL (`20261215000001_phase4_admin_faculty.sql`)

- **Hardened Helpers:**
  - `public.is_admin()` — `role = 'Admin'` AND `COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`
  - `public.is_staff()` — `role IN ('Admin', 'Faculty', 'Instructor')` AND `COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`
  - `public.is_faculty_or_instructor()` — `role IN ('Faculty', 'Instructor')` AND `COALESCE(account_status, 'ACTIVE') = 'ACTIVE'`
  - `public.is_assigned_to_course(p_course_id)` — checks active `faculty_course_assignments` OR Phase 3 `courses.instructor_id = auth.uid()`
  - `public.can_manage_course(p_course_id)` — `public.is_admin() OR public.is_assigned_to_course(p_course_id)`
- **Phase 4 Additive Tables:** `course_categories`, `faculty_course_assignments`, `batches`, `batch_memberships`, `course_oversight_metadata`, `announcement_oversight`, `management_notifications`, `admin_organization_settings`.
- **Reconciled Scoped Faculty RLS on Phase 3 Tables:**
  - `public.courses` (`courses_faculty_assigned_select`)
  - `public.course_enrollments` (`course_enrollments_faculty_scoped_select`)
  - `public.lesson_progress` (`lesson_progress_faculty_scoped_select`)
  - `public.quiz_attempts` (`quiz_attempts_faculty_scoped_select`)
  - `public.assignments` (`assignments_faculty_scoped_select`)
  - `public.assignment_submissions` (`assignment_submissions_faculty_scoped_select`)
  - `public.announcements` (`announcements_faculty_scoped_insert` / `_update` / `_delete` enforcing non-null `course_id`, `is_assigned_to_course(course_id)`, and `target_audience = 'course'`).
