# Roshani LMS — Phase 3 → Phase 4 Integration Contract

This document defines the stable contracts exposed by Phase 3 (`feat/phase3-core-learning-harshit`) for Phase 4 (`feat/phase4-admin-faculty-harshil` — Admin Analytics, Governance, Reporting, Notifications, and Production Hardening).

## 1. Phase 4 Compatibility Audit (Read-Only)
- Checked `origin/feat/phase4-admin-faculty-harshil` via `git fetch origin --prune` & read-only `git diff`:
  - Branch now has **2 commits** beyond base `09c8573`:
    - `5724870` — `feat(phase4-backend): add Admin & Faculty schema, hardened Edge Functions, and Deno tests`
    - `900fcfb` — `feat(phase4-android): implement Admin & Faculty workflows, Room v13 cache, tests, and docs`
  - **Do NOT blindly merge both branches** — there are **6 overlapping files**, led by a **Room `v12 → v13` version collision**:
    | Overlapping File | Risk | Resolution Strategy (Merge Phase 3 First, Then Rebase Phase 4) |
    |---|---|---|
    | `app/schemas/com.example.learnhub.data.LearnHubDatabase/13.json` | **HIGH** | Keep Phase 3's `13.json`; renumber Phase 4's Room schema to `14.json` |
    | `app/src/main/java/com/example/learnhub/data/LearnHubDatabase.kt` | **HIGH** | Keep Phase 3 `MIGRATION_12_13` (`version = 13`); bump Phase 4 to `version = 14` with `MIGRATION_13_14` adding Phase 4 entities/DAO |
    | `app/src/androidTest/java/com/example/learnhub/Migration12To13Test.kt` | **HIGH** | Keep Phase 3's `Migration12To13Test.kt`; rename Phase 4's test to `Migration13To14Test.kt` |
    | `app/src/androidTest/java/com/example/learnhub/Migration8To9Test.kt` | **LOW** | Both add `MIGRATION_12_13`; add `MIGRATION_13_14` after rebasing Phase 4 |
    | `app/src/main/java/com/example/learnhub/MainActivity.kt` | **MEDIUM** | Combine Phase 3 LMS routes + `LearningDashboardSection` with Phase 4 `AdminDashboardSection`/`AdminWorkspaceScreen`/`FacultyWorkspaceScreen`, keeping `RoleAccessControlTest` labels intact |
    | `app/src/main/java/com/example/learnhub/auth/AuthRoles.kt` | **LOW–MEDIUM** | Merge/union any new role helper functions cleanly |
  - **Supabase migrations are properly ordered** with zero filename collision:
    - Phase 3: `supabase/migrations/20261214000001_phase3_core_learning.sql`
    - Phase 4: `supabase/migrations/20261215000001_phase4_admin_faculty.sql`
  - **Adapter reconciliation note:** Phase 4 introduced `phase3contract/Phase3Contracts.kt` and `RoomAndSupabasePhase3Adapters.kt` prior to Phase 3 merging; during integration, wire Phase 4 directly to Phase 3's `com.example.learnhub.lms.*` repositories (and use `get_quiz_for_staff` RPC for staff quiz reads).

## 2. Repositories & Entry Points (`com.example.learnhub.lms`)
- `CourseCatalogRepository`: `observeCategories()`, `observeAllForManagement()`, `searchCourses(query, category, status, includeArchived, page, pageSize)`, `updateCourseMetadata(...)`, `setCourseStatus(...)`.
- `CurriculumRepository`: section/lesson/resource CRUD, reorder (`reorderSections`, `reorderLessons`), completion tracking (`setLessonCompletion`), resume tracking (`recordLessonAccess`), and `syncCurriculumFromCloud(courseId)`.
- `EnrollmentRepository`: `enrollUser(...)`, `cancelOwnEnrollment(...)`, `updateEnrollmentStatusAsStaff(...)`, `observeEnrollmentsForCourse(courseId, status)`.
- `QuizRepository`: `saveQuiz(...)`, `saveQuestionWithOptions(...)`, `getStudentQuizQuestions(quizId)` (strips `isCorrect` & `explanation`), `submitQuizAttempt(...)` (supports server-side RPC grading when `preferServerGrading = true` and quiz is `SYNCED`).
- `AssignmentRepository`: `saveAssignment(...)`, `submitAssignment(...)`, `gradeSubmission(...)`, `searchAssignments(...)`, `observeAllSubmissionsForAssignment(...)`.
- `AnnouncementRepository`: `createAnnouncement(...)`, `updateAnnouncement(...)`, `deleteAnnouncement(...)`, `searchAnnouncements(...)`.
- `LearningDashboardRepository`: `observeDashboardSummary(userEmail, userId, userRole)` emitting real DB-backed metrics (`enrolledCoursesCount`, `inProgressCoursesCount`, `completedCoursesCount`, `overallProgress`, `resumeLearning`, `upcomingDeadlines`, `recentAnnouncements`, `recentQuizAttempts`). Now rendered via `ui/lms/LearningDashboardSection.kt` inside `DashboardScreen` (`MainActivity.kt`).

## 3. Authorization Contract (`LmsAuthorization`)
All write actions validate role + ownership using:
- `AuthRoles.isAdmin(role)` / `AuthRoles.isFacultyOrInstructor(role)` / `AuthRoles.isStaff(role)`
- `LmsAuthorization.canManageCourse(...)` — `Admin` OR owning `Faculty`/`Instructor`
- `LmsAuthorization.canCreateAnnouncement(...)` — `Admin` for global/audience-wide, owning `Faculty`/`Instructor` for `course`-scoped only
- `LmsAuthorization.canViewAnnouncement(...)` — filters drafts and audience/enrollment scoping

## 4. Supabase Staff Quiz Authoring & RLS Notes
Because `quiz_options.is_correct` and `quiz_questions.explanation` are column-revoked from direct `SELECT` for ALL `authenticated` users (Postgres applies column grants by role, not RLS predicate):
- Phase 4 Admin/Faculty quiz editing UIs syncing from Supabase MUST call the `SECURITY DEFINER` RPC:
  ```sql
  SELECT public.get_quiz_for_staff('<quiz_uuid>');
  ```
- When inserting/updating `quiz_options` or `quiz_questions` directly via PostgREST, avoid `RETURNING *` (select only non-revoked columns or re-read via `get_quiz_for_staff`).
- Student views MUST continue using `Columns.list(...)` excluding `is_correct` and `explanation`, and grading MUST continue calling `submit_quiz_attempt(p_quiz_id, p_answers)`.
- `enforce_enrollment_status_transition()` blocks non-managers from transitioning `pending`/`rejected`/`cancelled` enrollments directly to `active` OR `completed`.
- `resources_select_accessible` requires the parent lesson to be published (`is_published = true`) for non-managers.

## 5. Storage & Media Contract
Because `storage-kt` is not installed and no Supabase `[storage]` bucket is configured:
- Direct binary file uploads are unavailable (UI dialogs explicitly inform users).
- All media, thumbnail, resource, and assignment attachment fields accept validated `https://` URLs (`HttpsUrlValidator`) plus optional metadata (`mimeType`, `attachmentName`).
- `http:`, `javascript:`, `file:`, and `content:` schemes are rejected both on Android and in PostgreSQL `CHECK` constraints.
- If Phase 4 adds binary uploads, introduce a dedicated `storage-kt` module and signed URL bucket policy without breaking existing URL columns.

## 6. Offline-First Sync & Navigation Contract
- New local rows default to `syncStatus = "LOCAL_ONLY"` (or `"PENDING_UPLOAD"` when remote enrollment fails while offline).
- Cloud-synced rows are marked `"SYNCED"`.
- Sync methods never wipe local cached Room tables on partial or offline failures.
- Navigation screens exposed in `MainActivity.kt`:
  - `"curriculumManagement"`, `"enhancedLessonViewer"`, `"quizManagement"`, `"dynamicQuiz"`, `"assignments"`, `"enrollmentManagement"`, `"lmsAnnouncements"`.
- All Compose `collectAsStateWithLifecycle(...)` calls MUST pass `context = Dispatchers.Main`.
- Existing `DashboardScreen` labels asserted by `RoleAccessControlTest` (`"My Dashboard"`, `"Create Announcement"`, and role-gated `"Manage Users"`, `"Manage Courses"`, `"Legacy Reconciliation"`) must remain preserved.
