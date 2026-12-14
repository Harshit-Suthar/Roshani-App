# Roshani LMS – Phase 3: Initial Architecture Audit (`feat/phase3-core-learning-harshit`)

- **Base Branch:** `integration/phase1-phase2-consolidation`
- **Verified Base Commit:** `09c8573` (both local and `origin/integration/phase1-phase2-consolidation`)
- **Working Branch:** `feat/phase3-core-learning-harshit`
- **Production Supabase Project Ref (NOT modified directly):** `kwglzrrtjukqjdwzcprn`

---

## 1. Existing Architecture Inventory

### Android & Build Stack
- Single-module Android app (`:app`, `com.example.learnhub`), Kotlin `2.2.21`, Jetpack Compose Material 3 (BOM `2026.02.01`), `compileSdk = 37`, `minSdk = 26`.
- Local persistence: Room `2.8.5` (`LearnHubDatabase`, **version 12**, `exportSchema = true`, schemas `8.json`–`12.json` exported).
- Backend SDK: Supabase Kotlin BOM `3.5.0` (`auth-kt`, `postgrest-kt`), Ktor Android client `3.0.3`. **Note:** `storage-kt` is **not** installed and no Supabase Storage buckets are configured in `supabase/config.toml`.
- Media playback: Media3 ExoPlayer `1.9.0` (`media3-exoplayer`, `media3-ui`).
- Design system: Midnight-to-Ice Blue palette in `ui/theme/Color.kt` (`NavyAbyss`, `RoyalNavy`, `SteelBlue`, `MistBlue`, `IceSky`, `AppBackground`, `PureWhite`, `SurfaceTint`, `OutlineBorder`, `SuccessGreen`, `DangerRed`).

### Existing Room Entities (9) & DAOs (8) — Version 12
| Table | Entity | Key | Notes |
|---|---|---|---|
| `courses` | `CourseEntity` | `id` (UUID String) | Has `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`. |
| `enrollments` | `EnrollmentEntity` | `(userEmail, courseId)` | FK → `courses.id` (`RESTRICT`/`CASCADE`). Has `progress`, `enrolledAt`. Local-only. |
| `lesson_progress` | `LessonProgressEntity` | `(userEmail, courseId, lessonId)` | FK → `courses.id` (`RESTRICT`/`CASCADE`). Has `lessonTitle`, `completed`. Local-only. |
| `quiz_results` | `QuizResultEntity` | `id` (auto Int) | Nullable FK → `courses.id`. Stores aggregate score counts only. Local-only. |
| `announcements` | `AnnouncementEntity` | `id` (auto Int) | Nullable FK → `courses.id` (`SET_NULL`/`CASCADE`). Has `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`. Local-only. |
| `users` | `UserEntity` | `id` (auto Int) | Unique nullable index on `supabaseUserId`. Holds `role` (`Student`, `Instructor`, `Faculty`, `Admin`). |
| `legacy_course_progress` | `LegacyCourseProgressEntity` | `id` | Legacy v8→v9 reconciliation table. |
| `legacy_unresolved_enrollments` | `LegacyUnresolvedEnrollmentEntity` | `id` | Legacy v9→v12 reconciliation table. |
| `legacy_unresolved_lesson_progress` | `LegacyUnresolvedLessonProgressEntity` | `id` | Legacy v9→v12 reconciliation table. |

### Existing Supabase Schema & Migrations
- `supabase/migrations/20261211000001_phase2_auth_security.sql`: Hardened `public.profiles` RLS (non-recursive `SECURITY DEFINER` `is_admin()` & `current_user_role()` with `SET search_path = ''`), `profiles_role_check` allowing `('Student', 'Instructor', 'Faculty', 'Admin')`, `auth_security_audit_logs`, `encrypted_auth_tokens`, `oauth_csrf_states`, `auth_lockouts`, `email_otp_challenges`, and `service_role`-only `admin_update_user_role`.
- `supabase/migrations/20261211000002_phase2_security_hardening.sql`: Token rotation hashes, `auth_rate_limits`, atomic RPCs for OAuth CSRF, refresh-token rotation/reuse, brute-force lockout, and OTP challenges.
- `public.courses`: Verified via `SupabaseCourse.kt` and `SupabaseCourseRepository.kt` to have `id`, `title`, `instructor`, `description`, `duration`, `category`, `created_at` (no `is_archived`, `status`, `thumbnail_url`, `instructor_id`, or `enrollment_type` yet).
- **7 Edge Functions** deployed in Phase 2 (`auth-oauth-init`, `auth-oauth-callback`, `auth-otp-send`, `auth-otp-verify`, `auth-login-guard`, `auth-token-session`, `admin-update-role`). Must **not** be modified by Phase 3.

### Existing UI & Navigation (`MainActivity.kt`)
- String-based screen routing inside `LearnHubApp(...)`: `login`, `register`, `otpVerification`, `dashboard`, `catalogue`, `details`, `learning`, `lessons`, `video`, `quiz`, `quizResult`, `quizHistory`, `profile`, `notifications`, `createAnnouncement`, `userManagement`, `courseManagement`, `legacyReconciliation`.
- **Important test compatibility constraints:**
  - `RoleAccessControlTest` checks `DashboardScreen(userRole = "Student")` and `DashboardScreen(userRole = "Instructor")` both render `"My Dashboard"` and `"Create Announcement"`, and do **not** render `"Manage Users"` or `"Manage Courses"`.
  - `AuthSecurityInstrumentedTest` verifies `"Continue with Google"`, `"Sign in with Email OTP"`, and Faculty dashboard behavior.
  - `Migration8To9Test`–`Migration11To12Test` validate historical Room migrations strictly up to v12.

---

## 2. Module-by-Module Gap Analysis

| Module | Already Exists | Incomplete / Missing | Phase 3 Action |
|---|---|---|---|
| **A. Course Management** | `CourseEntity`, `CourseDao`, `SupabaseCourse`, `SupabaseCourseRepository` (paginated fetch, non-destructive sync, CRUD), `CourseManagementScreen` (basic add/edit/archive/restore). | No `status` (`draft`/`published`/`archived`), `thumbnail_url`, `instructor_id` UUID ownership, `enrollment_type`, `updated_at`. No Room SQL search/filter/pagination. Faculty/Instructor cannot manage assigned courses. | Add backward-compatible columns to `courses` (Room v13 + Supabase migration), add SQL search/filter/pagination, add ownership-scoped RBAC (`LmsAuthorization`), enhance `CourseManagementScreen` with status/thumbnail/enrollment type and links to curriculum/quizzes/assignments/enrollments. |
| **B. Course Content & Curriculum** | Hardcoded `androidChapters` list in `MainActivity.kt` and basic `LessonCatalogueScreen`/`VideoLessonScreen`. | Zero DB tables, DAOs, repositories, sync, or editor UI for Sections, Lessons, or Resources. | Create `course_sections`, `lessons`, `lesson_resources` (Room v13 + Supabase migration), `CurriculumRepository`, remote data source, `CurriculumManagementScreen` (CRUD + reorder + publish), and URL-based media/PDF resource support (no unsupported Storage upload invented). |
| **C. Enrollment Management** | Local `EnrollmentEntity` / `EnrollmentDao` keyed by `(userEmail, courseId)`. | No `user_id` UUID, `status` (`active`/`pending`/`cancelled`/`completed`), `last_accessed_at`, `last_lesson_id`, `completed_at`, sync state, approval-based enrollment enforcement, cancellation, oversight UI, or Supabase table/RLS. | Extend `EnrollmentEntity` (additive), create Supabase `course_enrollments` table + RLS + `enroll_in_course` RPC, add `EnrollmentRepository`, and build `EnrollmentManagementScreen` for Admin/Faculty oversight. |
| **D. Student Learning Experience** | `MyLearningScreen`, `VideoLessonScreen` (ExoPlayer), `LessonProgressEntity`/`LessonProgressDao`. | Driven by hardcoded `androidChapters`; no text/document lesson viewer; no previous/next navigation; no resume learning; no real curriculum-based progress calculation; no user UUID binding or sync. | Upgrade `LessonCatalogueScreen` & build `EnhancedLessonViewerScreen` (Video/Text/Document + resources + Prev/Next + Mark Complete + Resume), compute progress from published curriculum lessons, isolate progress by `user_id`/email, and sync safely. |
| **E. Quiz & Assessment** | Hardcoded `androidQuizQuestions`, local `QuizScreen`/`QuizResultScreen`/`QuizHistoryScreen`, local `quiz_results` aggregate table. | No `quizzes`, `quiz_questions` (MCQ/TRUE_FALSE), `quiz_options`, `quiz_attempts`, `quiz_answers`. Correct answers exist directly inside client code. No server-side scoring RPC. | Add all 5 quiz tables (Room v13 + Supabase migration). Restrict `quiz_options.is_correct` via RLS & column grants; provide `get_quiz_for_student` and `submit_quiz_attempt` RPCs so students never see answers pre-submission or tamper with scores. Add `QuizRepository`, `QuizManagementScreen`, and `DynamicQuizScreen`. |
| **F. Assignments & Submissions** | **Nothing exists** in Room, Supabase, or UI. | Entire module missing. Storage buckets not configured, so binary uploads cannot be assumed. | Add `assignments` and `assignment_submissions` (Room v13 + Supabase migration), `AssignmentRepository`, and `AssignmentsScreen` (student submit text + validated URL attachment; faculty/admin create, review, grade, feedback). |
| **G. Announcements** | Local `AnnouncementEntity`/`AnnouncementDao`, `AnnouncementScreen`, `NotificationsScreen`. | Missing `target_audience`, `status`, `created_by`, `published_at`, `updated_at`, Supabase table & RLS, scoped editing/deletion, search/filtering. | Extend `AnnouncementEntity` (additive), add Supabase `announcements` table + RLS, add `AnnouncementRepository`, and build `LmsAnnouncementsScreen` with audience/status filtering and role-scoped management (preserving `NotificationsScreen` & `DashboardScreen` labels). |
| **H. Learning Dashboard** | `DashboardScreen` shows course carousel + search + quick buttons. | Missing real aggregated stats (enrolled, in-progress, completed, overall progress), resume learning card, upcoming assignment deadlines, recent quiz results, relevant announcements. | Add `LearningDashboardRepository` + `LearningDashboardViewModel` and enrich `DashboardScreen` with real Room-backed learning insights while preserving all existing test labels. |
| **I. Search & Filtering** | In-memory title filter on `DashboardScreen` only. | Missing parameterized DB search/filter/pagination for courses, lessons, announcements, assignments, and quizzes. | Add indexed Room SQL `LIKE`/status/category/course/audience queries with `LIMIT`/`OFFSET` pagination and repository search methods. |

---

## 3. Shared File Modifications Required & Justification

1. `app/src/main/java/com/example/learnhub/data/LearnHubDatabase.kt` — Bump Room `version` `12 → 13`, register 10 new Phase 3 entities/DAOs, and add non-destructive `MIGRATION_12_13`.
2. `app/src/main/java/com/example/learnhub/data/CourseEntity.kt`, `EnrollmentEntity.kt`, `LessonProgressEntity.kt`, `AnnouncementEntity.kt` — Additive columns with default values only (100% constructor/migration backward compatibility).
3. `app/src/main/java/com/example/learnhub/data/CourseDao.kt`, `EnrollmentDao.kt`, `LessonProgressDao.kt`, `AnnouncementDao.kt`, `QuizResultDao.kt` — Add search/filter/pagination and Phase 3 helper queries without altering existing signatures.
4. `app/src/main/java/com/example/learnhub/data/SupabaseCourse.kt`, `SupabaseCourseRepository.kt` — Add optional serialized metadata fields (`status`, `thumbnail_url`, `instructor_id`, `enrollment_type`, `updated_at`) and search/filter pagination helpers while keeping legacy `CourseInput` and CRUD tests passing.
5. `app/src/main/java/com/example/learnhub/auth/AuthRoles.kt` — Add Phase 3 helper predicates (`canManageCourse`, `canReviewSubmissions`, `canManageGlobalAnnouncements`, `canManageCourseAnnouncements`) without altering existing methods.
6. `app/src/main/java/com/example/learnhub/CourseManagementScreen.kt` — Add course status/thumbnail/enrollment type fields, search/filter, and navigation buttons for Curriculum, Quizzes, Assignments, and Enrollments.
7. `app/src/main/java/com/example/learnhub/MainActivity.kt` — Wire new Phase 3 screens, repositories, ViewModels, dashboard summary metrics, and dynamic curriculum/quiz flows. No auth screens or Phase 2 flows are changed.

---

## 4. Security & RLS Requirements

1. **Zero privilege escalation**: Reuse `public.is_admin()` and `public.current_user_role()` (`SECURITY DEFINER`, `SET search_path = ''`). Never trust client-supplied `user_id` or `role`.
2. **Course ownership**: Admin manages all courses; Faculty/Instructor manages only rows where `instructor_id = auth.uid()`; Students read only `status = 'published'` (or courses they have an `active`/`completed` enrollment in).
3. **Enrollment protection**: Unique `(user_id, course_id)`. Students can self-enroll only in `published` courses with `enrollment_type = 'open'`; `approval_required` courses force `status = 'pending'` and require Faculty/Admin approval; `restricted` courses block self-enrollment.
4. **Student isolation**: `course_enrollments`, `lesson_progress`, `quiz_attempts`, `quiz_answers`, and `assignment_submissions` strictly isolate student rows to `user_id = auth.uid()`.
5. **Quiz confidentiality & integrity**: `quiz_options.is_correct` is revoked from `authenticated` `SELECT` (column-level grant) and accessible only via staff RPC/admin or inside `SECURITY DEFINER` `submit_quiz_attempt` grading logic. Students cannot insert/update `score`, `percentage`, `correct_answers`, or `is_correct`.
6. **Announcement scoping**: Global announcements writable only by Admin; course announcements writable by Admin or course instructor (`instructor_id = auth.uid()`). Students read published global announcements and announcements for their enrolled courses.
7. **Storage honesty**: Because no Supabase Storage bucket or `storage-kt` dependency exists, all attachment/thumbnail/video fields validate `https://` URLs safely and reject `javascript:`/`file:`/`content:` schemes.

---

## 5. Offline & Synchronization Strategy

- **Single source of truth for UI**: Compose screens observe Room `Flow`s via `StateFlow` / `collectAsStateWithLifecycle(context = Dispatchers.Main)`.
- **Non-destructive sync**: Remote sync failures (network offline, 401/403, missing Phase 3 migration on remote) **never** wipe cached Room rows.
- **Stable UUID primary keys** for all synced entities (`courses`, `course_sections`, `lessons`, `lesson_resources`, `quizzes`, `quiz_questions`, `quiz_options`, `quiz_attempts`, `assignments`, `assignment_submissions`, `announcements`).
- **Conflict resolution**: Server `updated_at` wins on metadata pull; local un-synced progress/enrollment mutations (`syncStatus = 'PENDING_UPLOAD'`) are preserved and retried rather than silently overwritten.
- **Pagination**: `LIMIT`/`OFFSET` in Room and `range(from, from + pageSize)` lookahead in Supabase.

---

## 6. Dependencies & Phase 4 Integration Contracts

Phase 4 (Admin/Faculty dashboard by Harshil) will consume the stable schemas, DAOs, repositories, authorization predicates, and RPCs documented in `docs/PHASE3_PHASE4_INTEGRATION_CONTRACT.md`. Key dependencies:
- Migration `20261214000001_phase3_core_learning.sql` builds strictly on top of Phase 2 migrations `20261211000001` & `20261211000002`.
- Room `v13` schema export `13.json` builds strictly on `12.json`.
- No Phase 4 screens or admin dashboards are implemented on this branch.
