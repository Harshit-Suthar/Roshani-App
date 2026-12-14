# Roshani LMS — Database Baseline Gap & Local Verification Checklist

## 1. Migration Sequence in Source Control

The repository currently contains four SQL migrations in `supabase/migrations/`:
1. `20261211000001_phase2_auth_security.sql`
2. `20261211000002_phase2_security_hardening.sql`
3. `20261214000001_phase3_core_learning.sql`
4. `20261215000001_phase4_admin_faculty.sql`

No Phase 1 baseline SQL migration exists in git history or documentation (`docs/PHASE_1_SUPABASE_SECURITY_AUDIT.md` confirms the Phase 1 tables were provisioned directly on Supabase before SQL migrations were added to source control).

## 2. Missing Phase 1 Baseline DDL Objects

Because Phase 1 schema DDL was **not** committed to git, `20261211000001_phase2_auth_security.sql` and `20261214000001_phase3_core_learning.sql` assume the following pre-existing objects already exist in `public`:

1. **`public.profiles` baseline table**
   - Known columns observed across codebase & audit docs (`docs/PHASE4_ARCHITECTURE_AUDIT.md`, `SupabaseProfile.kt`):
     - `id` (UUID, PK referencing `auth.users(id)`)
     - `full_name` (text)
     - `phone` (text)
     - `bio` (text)
     - `role` (text)
     - `created_at` (timestamptz)
   - Missing authoritative DDL details (must be exported, not guessed):
     - Exact column types, nullability, and `DEFAULT` expressions
     - `profiles.id -> auth.users(id)` foreign key delete rule (`ON DELETE CASCADE` vs `RESTRICT`)
     - Auth signup trigger/function on `auth.users` (e.g., `handle_new_user`) if provisioned in Phase 1
     - Any initial Phase 1 constraints or indexes on `public.profiles`

2. **`public.courses` baseline table**
   - Known columns observed across codebase & audit docs (`SupabaseCourse.kt`):
     - `id` (UUID, PK)
     - `title` (text)
     - `instructor` (text)
     - `description` (text)
     - `duration` (text)
     - `category` (text)
     - `created_at` (timestamptz)
   - Missing authoritative DDL details (must be exported, not guessed):
     - Exact column types, nullability, and `DEFAULT` expressions (e.g., `gen_random_uuid()`)
     - Initial Phase 1 indexes, triggers, or constraints on `public.courses`

> **Note:** Phase 1 baseline DDL has intentionally **not** been fabricated in `supabase/migrations/`. Existing migration timestamps are preserved.

## 3. Exact Schema Dump to Request Before Fresh-DB Replay

To make `supabase db reset` / empty-Postgres replay work cleanly from scratch, obtain a **read-only** schema export of the Phase 1 baseline tables from the existing Supabase database (`pg_dump` or Supabase CLI `db dump --schema-only`) covering:

```bash
# Schema-only dump for Phase 1 baseline objects (read-only export; do not run against production without maintainer approval)
pg_dump --schema-only --no-owner --no-privileges \
  --table=public.profiles \
  --table=public.courses \
  "$READONLY_DB_URL"
```

Additionally inspect any `auth.users` signup trigger attached to `public.profiles`:

```sql
SELECT t.tgname, pg_get_triggerdef(t.oid), p.proname, pg_get_functiondef(p.oid)
FROM pg_trigger t
JOIN pg_proc p ON p.oid = t.tgfoid
JOIN pg_class c ON c.oid = t.tgrelid
JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'auth' AND c.relname = 'users' AND NOT t.tgisinternal;
```

## 4. Local Database Verification Checklist (Windows)

Before marking live SQL/RLS verification as passed, run on a **disposable local** PostgreSQL/Supabase instance:

1. **Prerequisites (Windows):**
   - Docker Desktop (`winget install Docker.DockerDesktop`)
   - Supabase CLI (`scoop install supabase` or npm/binary install)
   - PostgreSQL client (`psql`, e.g., `winget install PostgreSQL.PostgreSQL`)
2. **Apply baseline + migrations in chronological order:**
   - Phase 1 baseline DDL (`public.profiles`, `public.courses`, auth user signup trigger)
   - `20261211000001_phase2_auth_security.sql`
   - `20261211000002_phase2_security_hardening.sql`
   - `20261214000001_phase3_core_learning.sql`
   - `20261215000001_phase4_admin_faculty.sql`
3. **Run verification scripts (`BEGIN ... ROLLBACK`):**
   - `supabase/tests/phase3_rls_verification.sql`
   - `supabase/tests/phase4_rls_verification.sql`
4. **Confirm zero failures across:**
   - `auth.users` + `public.profiles` fixture seeding
   - `SUSPENDED` Faculty/Instructor blocked from inserting/updating `public.courses`
   - Student `batches_select_scoped` returns assigned active batch and hides unassigned batches
   - `REVIEWER` faculty limited to read-only oversight (denied course update, announcement writes, `get_quiz_for_staff`, `grade_assignment_submission`)
   - `admin_organization_settings` denies direct `authenticated` `INSERT/UPDATE/DELETE` and hidden column reads while allowing non-sensitive `SELECT`
