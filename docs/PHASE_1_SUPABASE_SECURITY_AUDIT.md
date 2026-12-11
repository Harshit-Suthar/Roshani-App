# Phase 1 – Supabase Integration & Security Audit (`harshit`)

## 1. Client & Secret Configuration
- **Client Initialization**: `SupabaseClientProvider` configures a single lazy `SupabaseClient` with `Auth` and `Postgrest` using `BuildConfig.SUPABASE_URL` and `BuildConfig.SUPABASE_PUBLISHABLE_KEY`.
- **Secret Hygiene**: `.env` is ignored by `.gitignore` (`.env`, `.env.*`, `!.env.example`) and holds only `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` (client-safe with RLS). No `service_role` keys, PostgreSQL passwords, or hardcoded admin credentials exist in source code or APK configuration.

## 2. Authentication & Role Verification
- **Sign Up**: `MainActivity` sends trimmed `name` in Supabase Auth metadata and creates a local `UserEntity` only if `signUpResult?.id` / `currentUserOrNull()?.id` is non-blank, defaulting role via `normalizeUserRole(...)` to `"Student"`.
- **Sign In**: Uses `signInWith(Email)`, fetches `currentUserOrNull()?.id`, queries `profiles` by authenticated `id`, and upserts Room via `UserDao.upsertUserBySupabaseId` (UUID-only, never email matching).
- **Failure Isolation**: Failed profile retrieval triggers `signOut()` so half-authenticated sessions are not retained; background Toast notifications dispatch on `Dispatchers.Main`.
- **Role Normalization**: `normalizeUserRole` normalizes `"Admin"`, `"Faculty"`, `"Instructor"`, and `"Student"`, and fails closed to `"Student"` for blank or unrecognized values.

## 3. Pagination & Sync Behavior (`SupabaseCourseRepository`)
- `getCoursesPage`: Queries `created_at ASC NULLS LAST`, `id ASC` with inclusive `range(from, from + pageSize)` (`pageSize + 1` lookahead) for `hasMore` and `nextPage`.
- `getAllCourses`: Deduplicates overlapping IDs across pages and terminates cleanly on empty pages, `!hasMore`, or pages yielding zero new IDs.
- `syncCoursesToRoom`: Runs inside `withContext(Dispatchers.IO)`, upserts page-by-page without erasing cached Room rows on `Exception`, rethrows `CancellationException`, and returns `CourseSyncResult(isComplete = false, ...)` on partial failure.

## 4. RLS & Database Privilege Audit Status

> **LIVE VERIFICATION STATUS: INCOMPLETE / BLOCKED**
> No SQL migration files (`*.sql`) exist in this repository, and direct PostgreSQL / Supabase SQL Editor / `service_role` catalog access is intentionally unavailable from the Android client environment. Only client-side publishable-key behavior and code expectations could be inspected.

| Table | Known Scope | Expected Access Model | Live Catalog (`pg_class` / `pg_policies` / `role_table_grants`) Status |
|---|---|---|---|
| `public.profiles` | Remote (Supabase) | Users can `SELECT`/`UPDATE` only their own row (`auth.uid() = id`); users must not self-escalate `role`; Admin operations server-authorized. | **UNVERIFIED LIVE** (Confirmed client filters `eq("id", currentUser.id)` and throws if `UPDATE` returns 0 rows due to RLS.) |
| `public.courses` | Remote (Supabase) | Authenticated/catalog `SELECT` per published policy; `INSERT`/`UPDATE`/`DELETE` restricted to Admin/authorized staff; `anon` has no write grants. Verified missing `is_archived`/`archived_at` columns in schema. | **UNVERIFIED LIVE** (`SupabaseCourseRepository` handles `42501`/401/403 `PostgrestRestException` and 0-row `UPDATE`/`DELETE` as `PermissionDenied`.) |
| `enrollments` | Local Room only | Not yet provisioned/queried in Supabase. | N/A locally; must enforce `auth.uid() = user_id` RLS when introduced remotely. |
| `lesson_progress` | Local Room only | Not yet provisioned/queried in Supabase. | N/A locally; must enforce owner-scoped RLS when introduced remotely. |
| `quiz_results` | Local Room only | Not yet provisioned/queried in Supabase. | N/A locally; must enforce owner-scoped RLS when introduced remotely. |
| `announcements` | Local Room only | Not yet provisioned/queried in Supabase. | N/A locally. |
| `legacy_course_progress`, `legacy_unresolved_*` | Local Room only | Admin-only manual reconciliation locally; never synced publicly. | N/A locally. |

## 5. Required Verification Queries (Run in Supabase SQL Editor)
Before Phase 2, run the following read-only catalog checks in Supabase SQL Editor and store verified SQL schema/RLS migrations under source control:
```sql
SELECT relname, relrowsecurity, relforcerowsecurity
FROM pg_class c
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public' AND relkind = 'r';

SELECT schemaname, tablename, policyname, permissive, roles, cmd, qual, with_check
FROM pg_policies
WHERE schemaname = 'public'
ORDER BY tablename, policyname;

SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public' AND grantee IN ('anon', 'authenticated')
ORDER BY table_name, grantee, privilege_type;
```
