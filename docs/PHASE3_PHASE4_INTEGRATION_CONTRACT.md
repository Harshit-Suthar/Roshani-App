# Roshani LMS — Phase 3 → Phase 4 Integration Contract

This document defines the stable contracts exposed by Phase 3 (`feat/phase3-core-learning-harshit`) for Phase 4 (Admin Analytics, Governance, Reporting, Notifications, and Production Hardening).

## 1. Repositories & Entry Points (`com.example.learnhub.lms`)
- `CourseCatalogRepository`: `observeCategories()`, `observeAllForManagement()`, `searchCourses(query, category, status, includeArchived, page, pageSize)`, `updateCourseMetadata(...)`, `setCourseStatus(...)`.
- `CurriculumRepository`: section/lesson/resource CRUD, reorder (`reorderSections`, `reorderLessons`), completion tracking (`setLessonCompletion`), resume tracking (`recordLessonAccess`), and `syncCurriculumFromCloud(courseId)`.
- `EnrollmentRepository`: `enrollUser(...)`, `cancelOwnEnrollment(...)`, `updateEnrollmentStatusAsStaff(...)`, `observeEnrollmentsForCourse(courseId, status)`.
- `QuizRepository`: `saveQuiz(...)`, `saveQuestionWithOptions(...)`, `getStudentQuizQuestions(quizId)` (strips `isCorrect` & `explanation`), `submitQuizAttempt(...)` (supports server-side RPC grading when `preferServerGrading = true` and quiz is `SYNCED`).
- `AssignmentRepository`: `saveAssignment(...)`, `submitAssignment(...)`, `gradeSubmission(...)`, `searchAssignments(...)`, `observeAllSubmissionsForAssignment(...)`.
- `AnnouncementRepository`: `createAnnouncement(...)`, `updateAnnouncement(...)`, `deleteAnnouncement(...)`, `searchAnnouncements(...)`.
- `LearningDashboardRepository`: `observeDashboardSummary(userEmail, userId, userRole)` emitting real DB-backed metrics (`enrolledCoursesCount`, `inProgressCoursesCount`, `completedCoursesCount`, `overallProgress`, `resumeLearning`, `upcomingDeadlines`, `recentAnnouncements`, `recentQuizAttempts`).

## 2. Authorization Contract (`LmsAuthorization`)
All write actions validate role + ownership using:
- `AuthRoles.isAdmin(role)` / `AuthRoles.isFacultyOrInstructor(role)` / `AuthRoles.isStaff(role)`
- `LmsAuthorization.canManageCourse(...)` — `Admin` OR owning `Faculty`/`Instructor`
- `LmsAuthorization.canCreateAnnouncement(...)` — `Admin` for global/audience-wide, owning `Faculty`/`Instructor` for `course`-scoped only
- `LmsAuthorization.canViewAnnouncement(...)` — filters drafts and audience/enrollment scoping

## 3. Supabase Staff Quiz Authoring Note
Because `quiz_options.is_correct` and `quiz_questions.explanation` are column-revoked from direct `SELECT` for ALL `authenticated` users (Postgres applies column grants by role, not RLS predicate), Phase 4 Admin/Faculty quiz editing UIs syncing from Supabase MUST call the `SECURITY DEFINER` RPC:
```sql
SELECT public.get_quiz_for_staff('<quiz_uuid>');
```
Student views MUST continue using `Columns.list(...)` excluding `is_correct` and `explanation`, and grading MUST continue calling `submit_quiz_attempt(p_quiz_id, p_answers)`.

## 4. Storage & Media Contract
Because `storage-kt` is not installed and no Supabase `[storage]` bucket is configured:
- All media, thumbnail, resource, and assignment attachment fields accept validated `https://` URLs (`HttpsUrlValidator`) plus optional metadata (`mimeType`, `attachmentName`).
- `http:`, `javascript:`, `file:`, and `content:` schemes are rejected both on Android and in PostgreSQL `CHECK` constraints.
- If Phase 4 adds binary uploads, introduce a dedicated `storage-kt` module and signed URL bucket policy without breaking existing URL columns.

## 5. Offline-First Sync Contract
- New local rows default to `syncStatus = "LOCAL_ONLY"` (or `"PENDING_UPLOAD"` when remote enrollment fails while offline).
- Cloud-synced rows are marked `"SYNCED"`.
- Sync methods never wipe local cached Room tables on partial or offline failures.
- Navigation screens exposed in `MainActivity.kt`:
  - `"curriculumManagement"`, `"enhancedLessonViewer"`, `"quizManagement"`, `"dynamicQuiz"`, `"assignments"`, `"enrollmentManagement"`, `"lmsAnnouncements"`.
