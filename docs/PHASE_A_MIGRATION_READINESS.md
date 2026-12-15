# Phase A — Phase 1→4 Migration Readiness & Collision Audit

- **Branch:** `phase-a-database-baseline-verification` (`0d309ce`)
- **Production Project Inspected (Read-Only):** `kwglzrrtjukqjdwzcprn`
- **SQL Runtime Replay Status:** **BLOCKED** (local `docker`, `psql`, and `pg_dump` are unavailable in this environment; no production/staging writes permitted)

---

## 1. Chronological Migration Inventory

| # | Migration | Live Status | Static Notes |
| --- | --- | --- | --- |
| 0 | Phase 1 baseline (not in git) | Present live | Exported read-only in `docs/DATABASE_BASELINE_AND_VERIFICATION.md` |
| 1 | `20261211000001_phase2_auth_security.sql` | Applied | Synced with production |
| 2 | `20261211000002_phase2_security_hardening.sql` | Applied | Synced with production |
| 3 | `20261214000001_phase3_core_learning.sql` | Not applied | **BLOCKED for production upgrade** due to 2 schema collisions + legacy policy leaks |
| 4 | `20261215000001_phase4_admin_faculty.sql` | Not applied | Depends on Phase 3 `announcements`, `lesson_progress`, `course_enrollments`, `quiz_attempts`, `courses.instructor_id` |

---

## 2. CRITICAL Production Upgrade Blockers

Applying `20261214000001_phase3_core_learning.sql` directly onto live production `kwglzrrtjukqjdwzcprn` **will fail** inside PostgreSQL:

### Blocker 1 — `public.announcements` Schema & Policy Collision
- **Live schema:** `(id uuid, title text, message text, course_id uuid, created_by uuid, created_at timestamptz)`.
- **Missing columns expected by Phase 3:** `target_audience`, `status`, `published_at`, `updated_at`.
- **Failure point:** `20261214000001_phase3_core_learning.sql` line 1103 uses `CREATE TABLE IF NOT EXISTS public.announcements (...)`, which becomes a no-op on production. Lines 1116–1117 then execute:
  - `CREATE INDEX IF NOT EXISTS idx_announcements_course_status ON public.announcements (course_id, status, published_at DESC);` → **CRASH: `column "status" does not exist`**.
  - `CREATE INDEX IF NOT EXISTS idx_announcements_audience_status ON public.announcements (target_audience, status, published_at DESC);` → **CRASH: `column "target_audience" does not exist`**.
- **Security leak if unfixed:** Phase 3 drops only `announcements_select_targeted`, `announcements_insert_authorized`, `announcements_update_authorized`, `announcements_delete_authorized` (lines 1129–1132). Legacy live permissive policy **`"Authenticated users view announcements"` (`USING (true)`)** and **`"Admins manage announcements"`** are NOT dropped by Phase 3 or Phase 4. Under PostgreSQL OR semantics, `"Authenticated users view announcements"` would expose draft, role-targeted, and course-scoped announcements to **every authenticated user**!
- **Recommended fix (before staging/prod deploy):** Add `ALTER TABLE public.announcements ADD COLUMN IF NOT EXISTS ...` for `target_audience`, `status`, `published_at`, `updated_at` (with safe defaults/constraints), **and** explicitly `DROP POLICY IF EXISTS "Authenticated users view announcements" ON public.announcements;` and `DROP POLICY IF EXISTS "Admins manage announcements" ON public.announcements;`.

### Blocker 2 — `public.lesson_progress` Type Mismatch & Policy Collision
- **Live schema:** `(id uuid PK, user_id uuid, course_id uuid, lesson_id integer, lesson_title text, completed boolean, completed_at timestamptz)` with `UNIQUE (user_id, course_id, lesson_id)` and trigger `protect_lesson_ownership`.
- **Phase 3 schema (line 506):** `(user_id uuid, course_id uuid, lesson_id uuid FK->lessons(id), completed boolean, completed_at timestamptz, last_accessed_at timestamptz, updated_at timestamptz, PRIMARY KEY (user_id, lesson_id))`.
- **Failure point:** `CREATE TABLE IF NOT EXISTS public.lesson_progress (...)` becomes a no-op on production. Line 518 then executes `CREATE INDEX IF NOT EXISTS idx_lesson_progress_last_accessed ON public.lesson_progress (user_id, last_accessed_at DESC);` → **CRASH: `column "last_accessed_at" does not exist`**. Moreover, `lesson_id` has an incompatible data type (`integer` vs `uuid`) and cannot simply be cast to a `lessons(id)` UUID foreign key.
- **Security/policy leak if unfixed:** Phase 3 drops only `lesson_progress_select_own_or_manager` and `lesson_progress_write_own` (lines 530–531). The 5 live legacy policies (`"Admins manage lesson progress"`, `"Users create own lesson progress"`, `"Users delete own lesson progress"`, `"Users update own lesson progress"`, `"Users view own lesson progress"`) remain attached.
- **Data note:** Live row count for `public.lesson_progress` is currently `0`.
- **Recommended fix (before staging/prod deploy):** Rename legacy `public.lesson_progress` to `public.lesson_progress_legacy_v1` (preserving any rows and history safely without destructive drop) before creating the Phase 3 UUID-keyed `public.lesson_progress` table — or coordinate Android `LegacyReconciliationRepository` / legacy sync clients first so no active client writes `integer` `lesson_id` values to the new table.

---

## 3. Additional Legacy Table Overlap & Policy Cleanup

| Live Legacy Table | Row Count | Phase 3 Counterpart | Recommendation |
| --- | --- | --- | --- |
| `public.enrollments` | `0` | `public.course_enrollments` | Confirm whether any older APK versions still read/write `enrollments`; keep read-only archive or reconcile before dropping. |
| `public.quiz_results` | `0` | `public.quiz_attempts` | Same as above; coexists safely by table name. |
| `public.courses` legacy policies | `0` | Phase 3 `courses_*` policies | Drop `"Admins manage courses"` and `"Authenticated users view courses"` (`USING (true)`) during Phase 3 migration so draft/unpublished courses aren't exposed via permissive OR semantics! |

> **Important catch:** Live `public.courses` has `"Authenticated users view courses"` (`SELECT`, `USING (true)`). If Phase 3 does not drop it, unpublished/draft courses remain visible to all authenticated students even after Phase 3 adds stricter `courses_*` policies!

---

## 4. `supabase/tests/` Static Verification Review

- `supabase/tests/phase3_rls_verification.sql` and `supabase/tests/phase4_rls_verification.sql` were reviewed in the security-hardening diff (`b88708a` + `0d309ce`):
  - Both seed matching `auth.users` fixture rows before `public.profiles` (respecting `profiles_id_fkey`).
  - Neither references a nonexistent `profiles.email` column.
  - Phase 4 assertions cover `SUSPENDED` faculty write denial on `courses`, `REVIEWER` read-only enforcement, `batches_select_scoped` visibility, and `admin_organization_settings` column-level least privilege.
- **Limitation:** Because neither `docker` nor `psql` is installed locally, **runtime execution of Phase 1→4 SQL migrations and both RLS scripts has NOT been executed yet.**

---

## 5. Free Paths to Unblock Full SQL Replay Verification

1. **Option A — Use existing CI workflow on `origin/ci/github-actions-verification` (`5f18b42`):**
   - That branch already includes `.github/workflows/database-rls-verification.yml`, which spins up an ephemeral PostgreSQL instance on a GitHub-hosted runner.
   - Note: It will need the Phase 1 baseline schema (now exported in `docs/DATABASE_BASELINE_AND_VERIFICATION.md`) and tests for **both** fresh-DB replay and upgrade-path replay (with live `announcements` / `lesson_progress` / `courses` shapes).
2. **Option B — Local Windows Docker Desktop + `psql`:**
   ```powershell
   winget install Docker.DockerDesktop
   winget install PostgreSQL.PostgreSQL
   supabase start
   supabase db reset
   ```
   *(Never run `supabase db reset` against linked production!)*
