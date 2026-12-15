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
| Chronological DB migration replay | GitHub Actions temporary `ubuntu-latest` runner (`supabase start`) | None | **Blocked on Phase 1 baseline** |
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

### Query E — Public Schema Object Inventory (Verify Whether Any Other Phase 1 Objects Exist)

```sql
SELECT table_name, table_type
FROM information_schema.tables
WHERE table_schema = 'public'
ORDER BY table_name;

SELECT p.proname AS function_name,
       pg_catalog.pg_get_function_identity_arguments(p.oid) AS arguments
FROM pg_catalog.pg_proc p
JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
WHERE n.nspname = 'public'
ORDER BY p.proname;
```

---

## 3. Approved Verification Mode — Free GitHub-Hosted Ephemeral Runners Only

- **Owner decision:** Supabase Pro upgrades, Supabase Cloud Branching, and any paid infrastructure are **NOT approved**. All database migration and RLS verification runs **exclusively** inside free, temporary GitHub-hosted `ubuntu-latest` runners via `.github/workflows/database-rls-verification.yml`.
- **How the workflow operates:**
  1. Verifies that an authoritative Phase 1 baseline migration (`public.profiles`, `public.courses`, and any original Phase 1 dependencies reconciled against Phase 2–4 migrations) exists before `20261211000001_phase2_auth_security.sql`. Fails loudly if missing.
  2. Installs `postgresql-client` and `supabase/setup-cli@v1` inside the temporary runner only (zero local workstation installs).
  3. Runs `supabase start` inside the runner to spin up an ephemeral local PostgreSQL + `auth` instance and replay all `supabase/migrations/*.sql` chronologically.
  4. Executes `supabase/tests/phase3_rls_verification.sql` and `supabase/tests/phase4_rls_verification.sql` via `psql -v ON_ERROR_STOP=1` (`2>&1 | tee`) and asserts both behavioral verification notices pass.
  5. Tears down the ephemeral stack (`supabase stop --no-backup`).

