# Phase 1 – Room Database Audit (`harshit`)

## 1. Database Configuration
- **Database Class**: `LearnHubDatabase` (`version = 12`, `exportSchema = true`)
- **Schema Exports**: `app/schemas/com.example.learnhub.data.LearnHubDatabase/` contains `8.json`, `9.json`, `10.json`, `11.json`, `12.json`.
- **Migrations Registered**: `MIGRATION_1_2` through `MIGRATION_11_12` (no `fallbackToDestructiveMigration`).
- **Concurrency & Threading**: Room `suspend` DAO calls, `Flow` streams, and `database.withTransaction` run on Room's background executors; no `allowMainThreadQueries()` is enabled.

## 2. Registered Entities (9) & DAOs (8)
| Entity | Table Name | Primary Key | Foreign Keys / Indexes | DAO |
|---|---|---|---|---|
| `CourseEntity` | `courses` | `id` (`String` UUID) | Index on `title` | `CourseDao` |
| `EnrollmentEntity` | `enrollments` | Composite `(userEmail, courseId)` | FK `courseId → courses.id` (`RESTRICT` / `CASCADE`), index on `courseId` | `EnrollmentDao` |
| `LessonProgressEntity` | `lesson_progress` | Composite `(userEmail, courseId, lessonId)` | FK `courseId → courses.id` (`RESTRICT` / `CASCADE`), index on `courseId` | `LessonProgressDao` |
| `QuizResultEntity` | `quiz_results` | `id` (auto-gen) | Nullable FK `courseId → courses.id` (`RESTRICT` / `CASCADE`), indexes on `courseId`, `userEmail` | `QuizResultDao` |
| `AnnouncementEntity` | `announcements` | `id` (auto-gen) | Nullable FK `courseId → courses.id` (`SET_NULL` / `CASCADE`), index on `courseId` | `AnnouncementDao` |
| `UserEntity` | `users` | `id` (auto-gen) | Unique nullable index on `supabaseUserId` | `UserDao` |
| `LegacyCourseProgressEntity` | `legacy_course_progress` | `id` (auto-gen) | Unique index on `courseId`; `claimedByUserEmail` initially `NULL`, `resolutionStatus = 'PENDING'` | `LegacyCourseProgressDao` |
| `LegacyUnresolvedEnrollmentEntity` | `legacy_unresolved_enrollments` | `id` (auto-gen) | Indexes on `resolvedCourseId`, `sourceCourseId`, `claimedBySupabaseUserId` | `LegacyUnresolvedDao` |
| `LegacyUnresolvedLessonProgressEntity` | `legacy_unresolved_lesson_progress` | `id` (auto-gen) | Indexes on `resolvedCourseId`, `sourceCourseId`, `claimedBySupabaseUserId` | `LegacyUnresolvedDao` |

## 3. Migration & Integrity Verification
- **v8 → v9 (`MIGRATION_8_9`)**: Assigns UUID v4 IDs to every existing course, moves `courses.progress` (including `0.0` and non-zero values) to `legacy_course_progress` with `claimedByUserEmail = NULL` and `resolutionStatus = 'PENDING'`, links announcements deterministically when course titles are unique, and preserves multiple courses.
- **v9 → v10 (`MIGRATION_9_10`)**: Migrates `enrollments` to `courseId`, `lesson_progress` to `(userEmail, courseId, lessonId)`, preserves ambiguous/unmatched enrollments and unassigned lesson progress in `legacy_unresolved_enrollments` / `legacy_unresolved_lesson_progress`, preserves quiz results and announcements (including historical titles), and leaves stale non-null announcement `courseId` untouched.
- **v10 → v11 (`MIGRATION_10_11`)**: Adds unique nullable `supabaseUserId` index on `users`; preserves all existing users unlinked (`supabaseUserId = NULL`) until authenticated via real Supabase UUID.
- **v11 → v12 (`MIGRATION_11_12`)**: Adds `claimedByUserEmail` and `claimedBySupabaseUserId` audit columns and indexes to legacy unresolved tables while preserving all rows and passing `PRAGMA foreign_key_check`.
- **Full Chain Verification**: `Migration8To9Test` now verifies both empty and populated `v8 → v12` end-to-end migrations plus repeated database opens.

## 4. Synchronization & Course Preservation
- `CourseDao.upsertCloudCourses` deduplicates batch inputs by trimmed course ID (`seenIds`), inserts new rows with `OnConflictStrategy.IGNORE`, updates cloud metadata with `updateCloudCourseMetadata`, and preserves `isArchived`, `archivedAt`, `LEGACY_LOCAL` courses, and `ON DELETE RESTRICT` dependents.
- **Enrollment Sync Status**: Enrollment data is currently persisted locally in Room (`EnrollmentDao`). Remote Supabase enrollment synchronization does not yet exist and is intentionally deferred until backend schema and ownership RLS policies are defined.
