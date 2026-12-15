# Roshani LMS — No-Local-Installation Cloud Verification & Phase 1 Baseline Recovery

## 1. Execution Classification (Zero Local Tool Installation)

All verification tasks run **without installing Docker, Supabase CLI, PostgreSQL, or extra tools on the Windows workstation**:

| Verification Task | Execution Environment | Production Impact | Current Status |
|---|---|---|---|
| Deno type checking (`deno check`) | GitHub Actions (`ubuntu-latest`) / IDE Deno | None | Passing |
| Deno Edge Function tests (`deno test`) | GitHub Actions (`ubuntu-latest`) / IDE Deno | None (mocked clients) | Passing (27 tests) |
| Android JVM unit tests (`:app:testDebugUnitTest`) | GitHub Actions (`ubuntu-latest`) / Android Studio Gradle | None | Passing |
| Android Lint (`:app:lintDebug`) | GitHub Actions (`ubuntu-latest`) / Android Studio Gradle | None | Verifiable |
| Android Debug & AndroidTest builds | GitHub Actions (`ubuntu-latest`) / Android Studio Gradle | None | Verifiable |
| Android instrumented tests (`:app:connectedDebugAndroidTest`) | GitHub Actions (`ubuntu-latest` + KVM emulator runner) | None | Configured |
| Phase 1 baseline schema export | **Supabase Dashboard → SQL Editor** (`kwglzrrtjukqjdwzcprn`) | Read-only catalog queries only (no DDL/DML, no user rows) | **Pending owner export** |
| Chronological DB migration replay | GitHub Actions temporary `ubuntu-latest` runner (`supabase start`) or isolated disposable DB (`DISPOSABLE_SUPABASE_DB_URL`) | None | **Blocked on Phase 1 baseline** |
| Phase 3 & Phase 4 RLS verification scripts | GitHub Actions temporary `ubuntu-latest` runner (`psql -v ON_ERROR_STOP=1`) | None (`BEGIN ... ROLLBACK`) | **Blocked on Phase 1 baseline** |

---

## 2. Phase 1 Baseline Recovery — Read-Only Supabase Dashboard SQL Queries

Earliest database files in git history begin at Phase 2 (`20261211000001_phase2_auth_security.sql`, commit `8f83244`).
No authoritative Phase 1 DDL exists in git history or documentation for `public.profiles`, `public.courses`, or any `auth.users` signup trigger.

Run the following **strictly read-only** catalog inspection queries in **Supabase Dashboard → SQL Editor** for project `kwglzrrtjukqjdwzcprn` (zero user records, zero secrets, zero DDL/DML). Share the query output for review **before** creating the Phase 1 baseline migration file.

### Query A — Columns, Types, Nullability, and Defaults (`public.profiles`, `public.courses`)

```sql
SELECT
    table_name,
    ordinal_position,
    column_name,
    data_type,
    udt_name,
    is_nullable,
    column_default
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('profiles', 'courses')
ORDER BY table_name, ordinal_position;
```

### Query B — Primary Keys, Foreign Keys, Check Constraints, Unique Constraints, and Indexes

```sql
SELECT
    tc.table_name,
    con.conname AS constraint_name,
    con.contype AS constraint_type,
    pg_catalog.pg_get_constraintdef(con.oid, true) AS constraint_definition
FROM pg_catalog.pg_constraint con
JOIN pg_catalog.pg_class rel ON rel.oid = con.conrelid
JOIN pg_catalog.pg_namespace nsp ON nsp.oid = rel.relnamespace
JOIN information_schema.tables tc
    ON tc.table_schema = nsp.nspname AND tc.table_name = rel.relname
WHERE nsp.nspname = 'public'
  AND rel.relname IN ('profiles', 'courses')
ORDER BY tc.table_name, con.contype, con.conname;

SELECT
    tablename,
    indexname,
    indexdef
FROM pg_catalog.pg_indexes
WHERE schemaname = 'public'
  AND tablename IN ('profiles', 'courses')
ORDER BY tablename, indexname;
```

### Query C — Triggers and Trigger Functions (Including `auth.users` Signup Triggers)

```sql
SELECT
    n.nspname AS table_schema,
    c.relname AS table_name,
    t.tgname AS trigger_name,
    pg_catalog.pg_get_triggerdef(t.oid, true) AS trigger_definition,
    fn_ns.nspname AS function_schema,
    p.proname AS function_name,
    pg_catalog.pg_get_functiondef(p.oid) AS function_definition
FROM pg_catalog.pg_trigger t
JOIN pg_catalog.pg_class c ON c.oid = t.tgrelid
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
JOIN pg_catalog.pg_proc p ON p.oid = t.tgfoid
JOIN pg_catalog.pg_namespace fn_ns ON fn_ns.oid = p.pronamespace
WHERE NOT t.tgisinternal
  AND (
      (n.nspname = 'public' AND c.relname IN ('profiles', 'courses'))
      OR (n.nspname = 'auth' AND c.relname = 'users')
  )
ORDER BY n.nspname, c.relname, t.tgname;
```

### Query D — Public Helper Functions & RLS Policies / Grants on `public.profiles` and `public.courses`

```sql
SELECT
    c.relname AS table_name,
    c.relrowsecurity AS rls_enabled,
    c.relforcerowsecurity AS rls_forced
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND c.relname IN ('profiles', 'courses')
ORDER BY c.relname;

SELECT
    tablename,
    policyname,
    permissive,
    roles,
    cmd,
    qual,
    with_check
FROM pg_catalog.pg_policies
WHERE schemaname = 'public'
  AND tablename IN ('profiles', 'courses')
ORDER BY tablename, policyname;

SELECT
    grantee,
    table_name,
    privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'public'
  AND table_name IN ('profiles', 'courses')
ORDER BY table_name, grantee, privilege_type;
```

---

## 3. Supabase Cloud Branching vs. GitHub-Hosted Runner Testing

### Supabase Cloud Branching Assessment (`kwglzrrtjukqjdwzcprn`)
- **Requirements:** Supabase Branching requires the project's organization to be on a **Supabase Pro (or higher) plan** with Branching enabled (additional compute billing per preview branch) and GitHub repository integration.
- **Technical prerequisite:** Even with Supabase Branching enabled, Supabase branches initialize by replaying `supabase/migrations/` from a clean database (persistent branches do not copy live production rows, and replay fails if `public.profiles` / `public.courses` baseline DDL is absent).
- **Safety rules if approved later:**
  1. Obtain explicit owner approval before enabling any paid Supabase plan or branching add-on.
  2. Never include production data in a verification branch.
  3. Keep preview branch URL/keys completely isolated from Android `.env` / production `BuildConfig`.
  4. Never merge a preview database branch into production (`kwglzrrtjukqjdwzcprn`).

### Zero-Cost GitHub-Hosted Runner Alternative (Implemented in `.github/workflows/database-rls-verification.yml`)
- Runs entirely on ephemeral GitHub-hosted `ubuntu-latest` runners (no local Windows installs, no paid Supabase add-on required).
- Installs Supabase CLI and `postgresql-client` inside the disposable runner only, starts an isolated local Supabase PostgreSQL + `auth` instance (`supabase start`), replays `supabase/migrations/*.sql` chronologically, and runs both `supabase/tests/phase3_rls_verification.sql` and `supabase/tests/phase4_rls_verification.sql` with `ON_ERROR_STOP=1`.
- **Fail-closed guard:** Intentionally **fails** until the reviewed Phase 1 baseline migration is committed, so missing schema cannot be silently skipped.
