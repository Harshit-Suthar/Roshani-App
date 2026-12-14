# Roshani LMS — Phase 4 ↔ Phase 3 Dependency & Integration Contracts

**Phase 4 Owner:** Harshil (`feat/phase4-admin-faculty-harshil`)  
**Phase 3 Owner:** Harshit (`feat/phase3-core-learning-harshit`)  
**Integration Rule:** Phase 4 consumes Phase 3 domain concepts exclusively through explicit contract interfaces (`com.example.learnhub.phase3contract`) and additive PostgreSQL foreign-keyed tables. Phase 4 never duplicates Phase 3 core entities (`Course`, `Lesson`, `Enrollment`, `Quiz`, `Assignment`, `Announcement`).

---

## 1. Shared Database Boundary

### 1.1 Tables Owned by Phase 1 / Phase 3 (Read / Reference Only from Phase 4, or Additive Metadata)
| Table | Phase 3 Ownership | Phase 4 Usage |
|---|---|---|
| `public.profiles` | User identity & role (`Student`, `Instructor`, `Faculty`, `Admin`) | Phase 4 adds non-breaking `account_status` (`ACTIVE`/`SUSPENDED`), `status_reason`, `status_updated_at`, `status_updated_by` protected against non-Admin tampering. |
| `public.courses` | Core course catalog (`id`, `title`, `instructor`, `description`, `duration`, `category`, `created_at`) | Phase 4 reads courses, delegates CRUD to `SupabaseCourseRepository` / `CourseOversightDataSource`, and attaches **additive** oversight fields via `public.course_oversight_metadata` (publication state, owner faculty user ID, category tag, review notes) without altering existing Phase 1/3 `courses` columns or breaking `PostgrestCourseRemoteDataSource`. |
| `public.enrollments` | Student course enrollments & progress | Phase 4 reads enrollments for Dashboard metrics, Student Oversight, and Reporting; adds Faculty-scoped SELECT RLS (`faculty_course_assignments`) without loosening student isolation. |
| `public.lesson_progress` | Per-lesson completion tracking | Phase 4 reads completion counts & last activity timestamps for Student Oversight and Course Reports; adds Faculty-scoped SELECT RLS. |
| `public.quiz_results` | Quiz attempt scores & timestamps | Phase 4 reads quiz scores & pass/fail metrics for Student Oversight and Analytics Reports; adds Faculty-scoped SELECT RLS. |
| `public.announcements` | Course & global announcements | Phase 4 administers announcements via `AnnouncementAdministrationDataSource`, adding optional `public.announcement_oversight` (or additive nullable `target_role`, `batch_id`, `is_published`, `updated_at` if synchronized cleanly) so Phase 1/3 inserts remain 100% compatible. |

### 1.2 Tables Owned by Phase 4 (Available for Phase 3 Integration)
- `public.faculty_course_assignments` — canonical mapping between `profiles(id)` (Faculty/Instructor) and `courses(id)`, including `assignment_role`, `is_active`, `assigned_by`, `assigned_at`.
- `public.batches` — academic cohorts/classes (`id`, `name`, `code`, `course_id`, `academic_term`, `status`, `created_by`, `created_at`, `updated_at`).
- `public.batch_memberships` — student/faculty membership inside a batch (`batch_id`, `user_id`, `member_role`, `joined_at`, `is_active`).
- `public.course_categories` — admin-managed course taxonomy (`id`, `name`, `description`, `is_active`, `sort_order`).
- `public.admin_organization_settings` — key/row configuration (`organization_name`, `academic_year`, `default_enrollment_policy`, `notifications_enabled`, `max_batch_size`, `updated_by`, `updated_at`).
- `public.management_notifications` — in-app management alerts (`id`, `title`, `message`, `alert_type`, `severity`, `target_role`, `recipient_user_id`, `course_id`, `batch_id`, `is_read`, `created_by`, `created_at`).

---

## 2. Kotlin Contract Interfaces (`com.example.learnhub.phase3contract`)

All Phase 4 ViewModels and Repositories depend on the following interfaces rather than concrete Phase 3 implementations:

### 2.1 `CourseOversightDataSource`
```kotlin
interface CourseOversightDataSource {
    fun observeAllCourses(): Flow<List<CourseSummaryContract>>
    suspend fun getCourseById(courseId: String): CourseSummaryContract?
    suspend fun delegateCreateCourse(input: CourseInput): CourseOperationResult<SupabaseCourse>
    suspend fun delegateUpdateCourse(courseId: String, input: CourseInput): CourseOperationResult<SupabaseCourse>
    suspend fun delegateArchiveCourse(courseId: String): Result<Unit>
    suspend fun delegateRestoreCourse(courseId: String): Result<Unit>
}
```
- **Phase 4 Adapter:** `RoomAndSupabaseCourseOversightAdapter` delegates CRUD to `CourseDao` + `SupabaseCourseRepository` (Phase 1).
- **When Phase 3 Merges:** Phase 3 can supply lesson counts, module counts, or draft/published syllabus state by implementing or decorating `CourseOversightDataSource`.

### 2.2 `EnrollmentOversightDataSource`
```kotlin
interface EnrollmentOversightDataSource {
    fun observeEnrollmentsForCourses(courseIds: Set<String>): Flow<List<StudentEnrollmentSummaryContract>>
    fun observeAllEnrollments(): Flow<List<StudentEnrollmentSummaryContract>>
    suspend fun fetchRemoteEnrollmentsForCourses(courseIds: Set<String>): Result<List<StudentEnrollmentSummaryContract>>
}
```
- **Phase 4 Adapter:** Wraps `EnrollmentDao` + authenticated Postgrest/Edge queries on `public.enrollments`.

### 2.3 `LearningProgressDataSource`
```kotlin
interface LearningProgressDataSource {
    suspend fun fetchLessonCompletionSummaries(
        courseIds: Set<String>,
        studentEmails: Set<String>
    ): Result<List<LessonProgressSummaryContract>>

    suspend fun fetchQuizPerformanceSummaries(
        courseIds: Set<String>,
        studentEmails: Set<String>
    ): Result<List<QuizPerformanceSummaryContract>>
}
```
- **Phase 4 Adapter:** Wraps `LessonProgressDao`, `QuizResultDao`, and remote `lesson_progress` / `quiz_results` queries.

### 2.4 `AssignmentOversightDataSource` (Phase 3 Placeholder Hook)
```kotlin
interface AssignmentOversightDataSource {
    suspend fun fetchAssignmentSummaries(
        courseIds: Set<String>,
        studentUserIds: Set<String>
    ): Result<AssignmentOversightSnapshot>
}
```
- **Phase 4 Behavior:** Because `assignments` / `assignment_submissions` tables do not yet exist in the live schema (deferred to Phase 3), the default adapter returns `AssignmentOversightSnapshot(isPhase3ModuleConnected = false, items = emptyList())`. UI explicitly displays `"Assignment tracking awaits Phase 3 module integration"` rather than fabricating completion numbers.

### 2.5 `AnnouncementAdministrationDataSource`
```kotlin
interface AnnouncementAdministrationDataSource {
    fun observeLocalAnnouncements(): Flow<List<AnnouncementEntity>>
    suspend fun publishAnnouncement(request: ManagedAnnouncementInput): Result<ManagedAnnouncement>
    suspend fun updateAnnouncement(id: String, request: ManagedAnnouncementInput): Result<ManagedAnnouncement>
    suspend fun setAnnouncementPublished(id: String, published: Boolean): Result<Unit>
    suspend fun deleteAnnouncement(id: String): Result<Unit>
}
```
- **Phase 4 Adapter:** Coordinates `AnnouncementDao` with `admin-management` Edge Function / `public.announcements` + `public.announcement_oversight`.

---

## 3. Role & Scope Enforcement Contract

1. **Role Assignment vs Course Assignment Separation:**
   - Updating a user's system role (`Student` ↔ `Instructor` ↔ `Faculty` ↔ `Admin`) is exclusively an **Admin** capability via `admin-update-role`.
   - Assigning a `Faculty` or `Instructor` user to teach/manage a specific course is stored in `faculty_course_assignments` and is managed by **Admin** independently of profile role edits.
2. **Faculty Scope Contract:**
   - Any Phase 3 or Phase 4 screen showing students, progress, quizzes, announcements, batches, or reports to a `Faculty` or `Instructor` user MUST filter by `assignedCourseIds ∪ assignedBatchCourseIds` on both client ViewModels and server RLS / Edge Functions.
3. **Navigation Entry Points Exposed to Phase 3:**
   - `adminWorkspace` (Admin-only management hub)
   - `facultyWorkspace` (Faculty/Instructor scoped hub)
   - `courseManagement` (Admin course oversight, safely callable from Phase 3 admin links)
   - `notifications` / `createAnnouncement` (preserved route names)

---

## 4. Merge Conflict Prevention Notes for `MainActivity.kt` & Shared Files

- All Phase 4 screens, ViewModels, repositories, and Phase 3 contract adapters live in new packages:
  - `com.example.learnhub.phase3contract`
  - `com.example.learnhub.admin`
  - `com.example.learnhub.faculty`
- `MainActivity.kt` changes are isolated to:
  1. Instantiating `Phase4Container` (repositories + ViewModel factories).
  2. Adding non-breaking navigation entry buttons on `DashboardScreen` (`Admin Console` for `Admin`, `Faculty Workspace` for `Faculty`/`Instructor`) while preserving all existing buttons & labels.
  3. Adding `when (currentScreen)` branches `"adminWorkspace"` and `"facultyWorkspace"` (plus enhanced `"userManagement"` and `"courseManagement"` preserving route contracts).
