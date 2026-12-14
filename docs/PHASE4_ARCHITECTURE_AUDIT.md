# Roshani LMS — Phase 4 Architecture Audit

**Branch:** `feat/phase4-admin-faculty-harshil`  
**Base Commit:** `09c8573c3229adbd04fc13e6fb908bad9187f292` (`origin/integration/phase1-phase2-consolidation`)  
**Supabase Project Ref:** `kwglzrrtjukqjdwzcprn` (inspected read-only; no remote mutations applied)  
**Scope:** Existing Phase 1 + Phase 2 Android codebase, Room database (`v12`), Supabase PostgreSQL schema & RLS policies, and Deno Edge Functions prior to Phase 4 implementation.

---

## 1. Android Application Architecture Summary

### 1.1 Module & Dependencies
- Single Gradle module `:app` (`com.example.learnhub`), `minSdk = 26`, `targetSdk = 37`, `compileSdk = 37`, Kotlin `2.2.21`, Jetpack Compose Material 3 (`composeBom = 2026.02.01`), Room `2.8.5` with KSP (`room.schemaLocation = app/schemas`), Supabase Kotlin SDK `3.5.0` (`auth-kt`, `postgrest-kt`), Ktor Android `3.0.3`, Media3 `1.9.0`.
- `BuildConfig` injects only public client configuration (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`). No `service_role` key or encryption secret exists anywhere in client code.

### 1.2 Current Navigation & UI Structure (`MainActivity.kt`)
- Navigation is managed in `LearnHubApp(...)` via string route state (`login`, `otpVerification`, `register`, `dashboard`, `catalogue`, `details`, `learning`, `lessons`, `video`, `quiz`, `quizResult`, `quizHistory`, `profile`, `notifications`, `createAnnouncement`, `userManagement`, `courseManagement`, `legacyReconciliation`).
- Existing screens in `app/src/main/java/com/example/learnhub/`:
  - `DashboardScreen` (`MainActivity.kt`): shared home screen for all roles, showing courses carousel, search, quick buttons (`Notifications`, `Create Announcement`), and Admin-only buttons (`Manage Users`, `Manage Courses`, `Legacy Reconciliation`).
  - `UserManagementScreen.kt`: displays Room `users` only, allows Admin to pick a new role from a dropdown (`Student`, `Instructor`, `Faculty`, `Admin`), with no search, pagination, status filter, suspension, self-role-change block, or user detail inspection.
  - `CourseManagementScreen.kt`: Room-backed course CRUD + archive/restore UI (`CourseDao`). Currently operates locally on Room rather than syncing/persisting Admin/Faculty oversight state or calling `SupabaseCourseRepository` CRUD endpoints.
  - `AnnouncementScreen.kt` & `NotificationsScreen.kt`: local Room `AnnouncementEntity` broadcast & read/unread inbox with Android local notifications (`NotificationHelper`). Currently lacks remote Supabase persistence, audience/batch targeting, publish/unpublish lifecycle, and role enforcement on announcement creation.
  - `LegacyReconciliationScreen.kt`: Admin-only reconciliation for `v9 -> v10 -> v12` unresolved records.
  - `ProfileScreen.kt`: user self-service profile edit synced to Room and `SupabaseProfileRepository`.

### 1.3 Authentication, Security & RBAC (`auth/`)
- `AuthRoles.kt`: defines `Student`, `Instructor`, `Faculty`, `Admin`.
  - `isAdmin`, `isFacultyOrInstructor`, `isStudent`, `normalizeRole`, `canManageUsers`, `canManageCourses`, `canReconcileLegacy`, `requireRoleChangeAuthorized`.
  - **Gap:** `AuthRoles` and `LearnHubAuthRepository.updateUserRole` do not prevent an Admin from modifying their own role (`targetUser.supabaseUserId == actorSupabaseUserId`).
  - **Gap:** No scoped authorization helpers exist for Faculty/Instructor assigned courses, batches, student oversight, reporting, or audit visibility.
- `LearnHubAuthRepository` + `SupabaseEdgeSecurityService` + `EncryptedSessionManager`:
  - Password login routes through `auth-login-guard`, Google OAuth through `auth-oauth-init` + `auth-oauth-callback`, Email OTP through `auth-otp-send` + `auth-otp-verify`, token storage/rotation/revocation through `auth-token-session`, and role updates through `admin-update-role`.

### 1.4 Room Database (`v12`)
- `LearnHubDatabase` (`version = 12`, `exportSchema = true`, schemas `8.json`–`12.json`) includes 9 tables:
  `courses`, `lesson_progress`, `quiz_results`, `users`, `announcements`, `enrollments`, `legacy_course_progress`, `legacy_unresolved_enrollments`, `legacy_unresolved_lesson_progress`.
- **Gaps for Phase 4:**
  - `UserEntity` lacks `accountStatus`, `lastActiveAt`, and updated timestamp metadata for offline user/faculty caching.
  - No Room cache tables exist for faculty-course assignments, batches/cohorts, batch memberships, course categories, admin organization settings, audit log cache, or management notifications.
  - `AnnouncementEntity` lacks server UUID mapping (`remoteId`), `targetRole`, `batchId`, `isPublished`, and `createdBy` cache fields.

---

## 2. Live Supabase Database & Edge Functions Audit (`kwglzrrtjukqjdwzcprn`)

Verified read-only against the remote PostgreSQL schema:

### 2.1 Existing `public` Tables (11)
| Table | Columns | RLS & Access Summary |
|---|---|---|
| `profiles` | `id`, `full_name`, `phone`, `bio`, `role`, `created_at` | `authenticated` SELECT own or `is_admin()`; INSERT own `'Student'`; UPDATE own (non-role columns) or Admin. Role mutations blocked by trigger except `service_role` / `is_admin()`. **Note:** `email` is NOT stored in `public.profiles`; it resides in `auth.users`. |
| `courses` | `id`, `title`, `instructor`, `description`, `duration`, `category`, `created_at` | Admin ALL, authenticated SELECT. No `is_archived`, `is_published`, `owner_id`, or `category_id` column yet. |
| `announcements` | `id`, `title`, `message`, `course_id`, `created_by`, `created_at` | Admin ALL, authenticated SELECT. No `is_published`, `target_role`, or `batch_id` column yet. |
| `enrollments` | `id`, `user_id`, `course_id`, `progress`, `enrolled_at` | Admin ALL, owner SELECT/INSERT/UPDATE. Faculty cannot read student enrollments for assigned courses under current RLS. |
| `lesson_progress` | `id`, `user_id`, `course_id`, `lesson_id`, `lesson_title`, `completed`, `completed_at` | Admin ALL, owner ALL. Faculty cannot read student progress for assigned courses under current RLS. |
| `quiz_results` | `id`, `user_id`, `course_id`, `total_questions`, `correct_answers`, `incorrect_answers`, `unanswered`, `percentage`, `attempt_date` | Admin ALL, owner SELECT/INSERT/UPDATE. Faculty cannot read quiz results for assigned courses under current RLS. |
| `auth_security_audit_logs` | `id`, `actor_user_id`, `target_user_id`, `event_type`, `status`, `metadata`, `created_at` | `authenticated` SELECT when `is_admin()`. Writes restricted to `service_role`. |
| `auth_lockouts`, `auth_rate_limits`, `email_otp_challenges`, `encrypted_auth_tokens`, `oauth_csrf_states` | Security internal tables | `service_role` only. |

### 2.2 Existing Edge Functions (7)
- `auth-oauth-init` (`verify_jwt = false`)
- `auth-oauth-callback` (`verify_jwt = true`)
- `auth-otp-send` (`verify_jwt = false`)
- `auth-otp-verify` (`verify_jwt = false`)
- `auth-login-guard` (`verify_jwt = false`)
- `auth-token-session` (`verify_jwt = true`)
- `admin-update-role` (`verify_jwt = true`) — **Finding:** `admin-update-role/index.ts` and `public.admin_update_user_role` currently allow an Admin to pass `targetUserId == authCtx.user.id` (self-role modification). Phase 4 hardens this to reject self-role modification (`403 SELF_ROLE_CHANGE_FORBIDDEN`).

---

## 3. Architectural Risks & Mitigations for Phase 4

1. **Email & Auth Status Visibility Without Exposing `auth.users`:**
   - `public.profiles` does not have an `email` or `banned_until` column.
   - **Mitigation:** Privileged user listing, search, suspension/reactivation, and Faculty/Student directory reads will run through a JWT-verified Edge Function (`admin-user-management`) using `service_role` on the server, returning redacted DTOs (never password hashes, tokens, OTPs, or secrets) to authorized `Admin` or scoped `Faculty`/`Instructor` callers.
2. **Phase 3 Parallel Development Isolation:**
   - Phase 3 (`feat/phase3-core-learning-harshit`) owns core learning flows (`Course`, `Lesson`, `Quiz`, `Assignment`, `Enrollment`, `Announcement`).
   - **Mitigation:** Phase 4 does NOT duplicate Phase 3 entities or replace `CourseDao`, `EnrollmentDao`, `LessonProgressDao`, `QuizResultDao`, or `AnnouncementDao`. Instead, Phase 4 defines clean repository interfaces in `com.example.learnhub.phase3contract` and implements adapters over the existing Room + Supabase Phase 1/2 layer.
3. **Existing Automated Test Compatibility:**
   - `RoleAccessControlTest` explicitly asserts specific UI labels on `DashboardScreen` (e.g., `"My Dashboard"`, `"Create Announcement"`, `"Manage Users"`, `"Manage Courses"`, `"Legacy Reconciliation"`).
   - **Mitigation:** Preserve all existing `DashboardScreen` signatures and assertions while adding clear role-separated entry points (`"Admin Console"` for Admin, `"Faculty Workspace"` for Faculty/Instructor) and maintaining `UserManagementScreen` / `CourseManagementScreen` route compatibility.
4. **Offline Caching Integrity:**
   - **Mitigation:** Introduce additive Room v13 cache tables (`faculty_course_assignments_cache`, `batches_cache`, `batch_memberships_cache`, `course_categories_cache`, `admin_settings_cache`, `audit_logs_cache`, `management_alerts_cache`) plus `users` status/timestamp metadata (`MIGRATION_12_13`). Network errors never overwrite valid cached records, and privileged mutations (role changes, suspension, assignments, batch edits, settings) fail closed when offline rather than faking success.
