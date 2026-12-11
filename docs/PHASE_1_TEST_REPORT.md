# Phase 1 – Automated Test Report (`harshit`)

## 1. Environment & Isolation
- **Unit Tests**: JVM host (`:app:testDebugUnitTest`).
- **Instrumented Tests**: Android Emulator `emulator-5554` (`Medium_Phone`, API 37).
- **Data Isolation**: Every Room migration and Compose RBAC test uses `MigrationTestHelper` with dedicated test filenames, `Room.inMemoryDatabaseBuilder`, or isolated `databaseOverride` instances; the installed `com.example.learnhub` app and its production `learnhub_database` were never uninstalled or wiped.

## 2. Build & Lint Tasks
| Gradle Task | Result | Notes |
|---|---|---|
| `:app:assembleDebug` | Passed | Compiled debug APK with `.env` → `BuildConfig` fields |
| `:app:assembleDebugAndroidTest` | Passed | Compiled instrumented test APK |
| `:app:lintDebug` | Passed | Completed with 0 blocking lint errors |

## 3. Unit Test Suites (`:app:testDebugUnitTest` — 21 Passed, 0 Failed, 0 Skipped)
- `ExampleUnitTest`: Basic JVM sanity assertion.
- `SupabaseCourseTest`: Serialization defaults, blank ID rejection, pagination boundary/exact-page-multiple handling, overlapping-ID deduplication, network error propagation, deterministic `created_at ASC NULLS LAST, id ASC` ordering, and blank-ID page termination.
- `SupabaseCourseCrudTest`: Full validation, create/update/delete/fetch, duplicate title/ID checks, RLS permission error mapping, archive/restore unsupported-schema guards, deletion blockers, and local legacy-course protection.
- `RoleAndAuthMappingTest`: `normalizeEmail`, `normalizeUserRole` (including `"Faculty"`, `"Instructor"`, mixed-case, blank, and fail-closed invalid roles), `formatAuthErrorMessage`, and `calculateQuizResult`.

## 4. Instrumented Test Suites (`:app:connectedDebugAndroidTest` on `emulator-5554` — 43 Passed, 0 Failed)
- `RoleAccessControlTest` (**14 passed**): Student, Instructor, and Faculty dashboard & route blocking (`userManagement`, `courseManagement`, `legacyReconciliation`), missing profile fail-closed redirect, invalid role fail-closed redirect, Admin access to User Management, Course Management, and Legacy Reconciliation, and Logout session clearing to Login.
- `Migration8To9Test` (**4 passed**): `v8 → v9` migration preserving `0.0` and non-zero `legacy_course_progress` with unassigned user, DAO manual claim workflow, empty `v8 → v12` full-chain migration + repeated startup, and populated `v8 → v12` full-chain migration + repeated startup.
- `Migration9To10Test` (**3 passed**): `v9 → v10` unique vs duplicate vs unmatched enrollment preservation, unassigned lesson progress preservation, JSON candidate ID escaping, and stale non-null announcement `courseId` preservation.
- `Migration10To11Test` (**4 passed**): `v10 → v11` nullable unique `supabaseUserId` index, multi-NULL preservation, UUID-only profile upsert/registration, and `v8 → v11` chain.
- `Migration11To12Test` (**10 passed**): `v11 → v12` audit columns/indexes, partial cloud sync preservation, empty cloud & duplicate batch upsert FK preservation, explicit UUID reconciliation/discard, SQLite `BEFORE UPDATE` trigger mid-transaction rollback tests, progress upgrade & duplicate rejection, and Admin-only `LegacyReconciliationScreen` access/selection gating.
- `MigrationRuntimeFixesTest` (**6 passed**): Duplicate title course UUID consistency, seeding order, mixed-case email deduplication, stale announcement protection, and empty-DB catalogue state.
- `CourseDeletionCleanupTest` (**1 passed**): Transactional cleanup of course dependents.
- `ExampleInstrumentedTest` (**1 passed**): App context verification.

## 5. Limitations
- Live Supabase Auth/PostgREST integration tests were not executed against production Supabase in instrumented tests to avoid reliance on live credentials or test-user side effects; Supabase repositories are verified with `CoursePageFetcher` and `CourseRemoteDataSource` fakes.
