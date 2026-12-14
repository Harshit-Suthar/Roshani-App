# Roshani LMS — Phase 3 → Phase 4 Integration Contract (Integrated State)

This document defines the contracts between Phase 3 (`feat/phase3-core-learning-harshit`, merged into `integration/phase1-phase2-consolidation` at `429a393`) and Phase 4 (`feat/phase4-admin-faculty-harshil`), now reconciled and integrated on `integration/phase1-phase2-phase3-phase4`.

## 1. Integration Resolution Summary
All overlapping artifacts from Phase 3 and Phase 4 were reconciled cleanly on `integration/phase1-phase2-phase3-phase4`:

| Overlapping Artifact | Resolution Applied |
|---|---|
| `app/schemas/com.example.learnhub.data.LearnHubDatabase/13.json` | Preserved Phase 3's `13.json` unmodified; exported Phase 4 schema as `14.json` |
| `app/src/main/java/com/example/learnhub/data/LearnHubDatabase.kt` | Preserved Phase 3 `MIGRATION_12_13` (`19` entities); upgraded DB to `version = 14` (`26` entities) with `MIGRATION_13_14` adding `users.accountStatus`, `users.lastUpdatedAt`, and the 7 Phase 4 cache tables + `Phase4CacheDao` |
| `app/src/androidTest/java/com/example/learnhub/Migration12To13Test.kt` | Preserved Phase 3's `Migration12To13Test.kt` (added `MIGRATION_13_14` to `Room.databaseBuilder` for opening at v14) and created `Migration13To14Test.kt` (covering both `13→14` and `12→13→14`) |
| `app/src/androidTest/java/com/example/learnhub/Migration8To9Test.kt` | Updated `Room.databaseBuilder` chains to include both `MIGRATION_12_13` and `MIGRATION_13_14` |
| `app/src/main/java/com/example/learnhub/MainActivity.kt` | Combined Phase 3 LMS routes + `LearningDashboardSection` with Phase 4 `AdminWorkspaceScreen` (`adminWorkspace`) and `FacultyWorkspaceScreen` (`facultyWorkspace`), logout state reset, and `collectAsStateWithLifecycle(context = Dispatchers.Main)` |
| `app/src/main/java/com/example/learnhub/auth/AuthRoles.kt` | Unioned Phase 3 (`isStaff`, `canCreateCourses`, `canCreateGlobalAnnouncements`, `canManageCourseAnnouncements`) and Phase 4 (`canAccessAdminConsole`, `canAccessFacultyWorkspace`, self-role/suspension guards) |
| `app/src/main/java/com/example/learnhub/phase3contract/RoomAndSupabasePhase3Adapters.kt` | Added `RoomPhase3AssignmentOversightAdapter(AssignmentDao)` and wired it in `Phase4ServiceLocator` (`isPhase3ModuleConnected = true`) |
| `supabase/migrations/20261215000001_phase4_admin_faculty.sql` & Edge Functions | Reconciled Phase 4 SQL policies and Edge Functions (`admin-user-management`, `admin-management`) from legacy names (`enrollments`, `quiz_results`) to Phase 3 tables (`course_enrollments`, `quiz_attempts`), aligned `is_assigned_to_course()` / `can_manage_course()` with `courses.instructor_id`, hardened `is_staff()` with `account_status = 'ACTIVE'`, and enforced `target_audience = 'course'` on Faculty announcements |

## 2. Repositories & Entry Points (`com.example.learnhub.lms` & `com.example.learnhub.phase3contract`)
- `CourseCatalogRepository`, `CurriculumRepository`, `EnrollmentRepository`, `QuizRepository`, `AssignmentRepository`, `AnnouncementRepository`, `LearningDashboardRepository`.
- `CourseOversightDataSource` → `RoomAndSupabaseCourseOversightAdapter`
- `AssignmentOversightDataSource` → `RoomPhase3AssignmentOversightAdapter` (live Room `AssignmentDao` oversight; `DeferredPhase3AssignmentOversightAdapter` retained for unit test isolation).

## 3. Authorization Contract (`AuthRoles` & `LmsAuthorization`)
- `AuthRoles.isAdmin(role)` / `AuthRoles.isFacultyOrInstructor(role)` / `AuthRoles.isStaff(role)`
- `AuthRoles.canAccessAdminConsole(role)` (`Admin` only)
- `AuthRoles.canAccessFacultyWorkspace(role)` (`Faculty` / `Instructor`; `Admin` also allowed on route)
- `LmsAuthorization.canManageCourse(...)` — `Admin` OR owning `Faculty`/`Instructor`
- `LmsAuthorization.canCreateAnnouncement(...)` — `Admin` for global/audience-wide, owning `Faculty`/`Instructor` for `course`-scoped only
- `LmsAuthorization.canViewAnnouncement(...)` — filters drafts and audience/enrollment scoping

## 4. Supabase Staff Quiz Authoring & RLS Notes
Because `quiz_options.is_correct` and `quiz_questions.explanation` are column-revoked from direct `SELECT` for ALL `authenticated` users:
- Staff quiz editing UIs syncing from Supabase MUST call `public.get_quiz_for_staff('<quiz_uuid>')`.
- Student views MUST continue using `Columns.list(...)` excluding `is_correct` and `explanation`, and grading MUST continue calling `submit_quiz_attempt(p_quiz_id, p_answers)`.
- `enforce_enrollment_status_transition()` blocks non-managers from transitioning `pending`/`rejected`/`cancelled` enrollments directly to `active` OR `completed`.
- `resources_select_accessible` requires the parent lesson to be published (`is_published = true`) for non-managers.

## 5. Offline-First Sync & Navigation Contract
- New local rows default to `syncStatus = "LOCAL_ONLY"` (or `"PENDING_UPLOAD"` when remote enrollment fails while offline).
- Cloud-synced rows are marked `"SYNCED"`.
- Navigation routes in `MainActivity.kt`:
  - Phase 3: `"curriculumManagement"`, `"enhancedLessonViewer"`, `"quizManagement"`, `"dynamicQuiz"`, `"assignments"`, `"enrollmentManagement"`, `"lmsAnnouncements"`.
  - Phase 4: `"adminWorkspace"`, `"facultyWorkspace"`.
- All Compose `collectAsStateWithLifecycle(...)` calls MUST pass `context = Dispatchers.Main`.
- Existing `DashboardScreen` labels asserted by `RoleAccessControlTest` (`"My Dashboard"`, `"Create Announcement"`, `"Manage Users"`, `"Manage Courses"`, `"Legacy Reconciliation"`) remain preserved.
