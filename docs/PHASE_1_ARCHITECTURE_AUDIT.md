# Phase 1 – Architecture Audit (`harshit`)

## 1. Existing Architecture Overview
- **Single-Module Android App**: `:app` (`com.example.learnhub`), Jetpack Compose Material 3 UI, Room (`version = 12`, schema export enabled), Supabase Kotlin SDK (`auth-kt`, `postgrest-kt`, Ktor Android client).
- **Entry Point & Navigation**: `MainActivity.kt` hosts `LearnHubApp(...)` using explicit string-based screen state (`login`, `register`, `dashboard`, `catalogue`, `details`, `learning`, `lessons`, `video`, `quiz`, `quizResult`, `quizHistory`, `profile`, `notifications`, `createAnnouncement`, `userManagement`, `courseManagement`, `legacyReconciliation`).
- **Persistence Layer (`app/src/main/java/com/example/learnhub/data/`)**:
  - Local database: `LearnHubDatabase` with 9 entities and 8 DAOs.
  - Cloud repositories: `SupabaseCourseRepository` (paginated catalog read, room sync, and full course CRUD via `CourseRemoteDataSource`) and `SupabaseProfileRepository`.
  - Reconciliation repository: `LegacyReconciliationRepository` for atomic UUID-only resolution of `legacy_unresolved_enrollments` and `legacy_unresolved_lesson_progress`.
- **Configuration & Secrets**:
  - `.env` (gitignored via `.gitignore`) + `.env.example` (tracked placeholders).
  - `app/build.gradle.kts` reads `.env` / environment variables into `BuildConfig.SUPABASE_URL` and `BuildConfig.SUPABASE_PUBLISHABLE_KEY`, consumed by `SupabaseClientProvider`.

## 2. Files Inspected
- Build & Manifest: `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `.gitignore`, `.env.example`.
- UI & App Entry: `MainActivity.kt`, `UiComponents.kt`, `ProfileScreen.kt`, `UserManagementScreen.kt`, `CourseManagementScreen.kt`, `LegacyReconciliationScreen.kt`, `AnnouncementScreen.kt`, `NotificationsScreen.kt`, `QuizScreen.kt`, `QuizResultScreen.kt`, `QuizHistoryScreen.kt`, `NotificationHelper.kt`, `SupabaseClientProvider.kt`, `Announcement.kt`, `User.kt`, `QuizData.kt`, `QuizQuestion.kt`, `QuizResult.kt`.
- Data & Migrations: `LearnHubDatabase.kt`, all 9 `*Entity.kt` files, all 8 `*Dao.kt` files, `SupabaseCourse.kt`, `SupabaseCourseRepository.kt`, `SupabaseProfile.kt`, `SupabaseProfileRepository.kt`, `LegacyReconciliationRepository.kt`, and `app/schemas/.../8.json` through `12.json`.
- Tests: `ExampleUnitTest.kt`, `SupabaseCourseTest.kt`, `SupabaseCourseCrudTest.kt`, `ExampleInstrumentedTest.kt`, `Migration8To9Test.kt`, `Migration9To10Test.kt`, `Migration10To11Test.kt`, `Migration11To12Test.kt`, `MigrationRuntimeFixesTest.kt`, `CourseDeletionCleanupTest.kt`, `RoleAccessControlTest.kt`.

## 3. Findings & Corrections Applied
| Category | Finding | Resolution |
|---|---|---|
| Role Normalization & Consistency | `"Instructor"` vs `"Faculty"`, mixed-case cloud roles, and unrecognized role strings were copied verbatim without normalization; `RolePillBadge` and `UserManagementScreen` only styled `"Instructor"`. | Added `normalizeUserRole(rawRole)` in `MainActivity.kt` failing closed to `"Student"` for blank/invalid values and mapping `"Admin"`, `"Faculty"`, `"Instructor"`, `"Student"`. Updated `RolePillBadge` (`UiComponents.kt`) and `UserManagementScreen.kt` to style `"Faculty"` consistently. |
| Coroutine Cancellation & Dispatchers | Several `scope.launch` `catch (e: Exception)` blocks in `MainActivity.kt` swallowed `CancellationException`; `syncCoursesToRoom` and `SupabaseProfileRepository` lacked explicit `withContext(Dispatchers.IO)` wrappers. | Added `catch (ce: CancellationException) { throw ce }` across auth, logout, profile save, and reconciliation handlers; wrapped `syncCoursesToRoom` (`SupabaseCourseRepository.kt`) and `SupabaseProfileRepository` methods in `withContext(Dispatchers.IO)`. |
| Logout State Hygiene | `onLogout` cleared `currentSupabaseUserId`, `currentUserEmail`, and selected items, but left `profileSaveSuccess`, `profileSaveError`, `reconciliationStatusMessage`, and `cloudCourseSyncMessage` populated. | Cleared all transient session status flags in `onLogout` `finally` block. |
| Blank Email Guard | `onEnroll`, `onMarkCompleted`, and `onSubmit` in `MainActivity.kt` could execute when `normalizedUserEmail` was blank. | Guarded those actions on `normalizedUserEmail.isNotBlank()`. |
| Startup Sync Observability | `LaunchedEffect(Unit)` discarded `syncCoursesToRoom` error result; `CourseCatalogueScreen` rendered error text in neutral `TextSecondary`. | Propagated incomplete startup sync message into `cloudCourseSyncMessage` and highlighted sync errors with `DangerRed`. |
| Unused Legacy Models | `com.example.learnhub.Announcement` (`Announcement.kt`) and `com.example.learnhub.User` (`User.kt`) have zero usages (superseded by Room entities). | Preserved without deletion per Phase 1 non-destructive rules; documented for future cleanup. |
| Enrollment Synchronization | `EnrollmentEntity` / `EnrollmentDao` manages local Room enrollments, while remote cloud enrollment sync does not yet exist in Supabase integration. | Documented as remaining work for a future phase once backend enrollment schema/RLS rules are established. |

## 4. Remaining Architectural Limitations
- **Monolithic `MainActivity.kt`**: Screen composables, navigation state, and session orchestration reside in `MainActivity.kt` without dedicated `ViewModel` classes; preserved as-is for Phase 1 stability.
- **Local Role Edits**: `UserManagementScreen` updates `UserDao.updateUserRole` in Room only; server-side role management requires Supabase Admin API/Edge Functions in Phase 2+.
- **Legacy Course Progress UI**: `legacy_course_progress` (`v8 → v9`) has DAO/migration coverage, whereas `LegacyReconciliationScreen` currently exposes `legacy_unresolved_enrollments` and `legacy_unresolved_lesson_progress` (`v9 → v10 → v12`).
