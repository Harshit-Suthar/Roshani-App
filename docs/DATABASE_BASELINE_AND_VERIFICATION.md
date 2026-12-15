# Roshani LMS — Database Baseline Export & Verification

- **Project:** `Roshani App` (`kwglzrrtjukqjdwzcprn`, production, read-only inspection only)
- **Branch Audited:** `phase-a-database-baseline-verification` (base `0d309ce`, snapshot `de6bd8b`); **Remediated on:** `phase-a2-database-security-remediation` (`687f110`)
- **Export Method:** Read-only metadata inspection via `supabase db query --remote --read-only` against PostgreSQL system catalogs (`information_schema.columns`, `pg_constraint`, `pg_indexes`, `pg_policies`, `pg_trigger`, `pg_proc`, `pg_class.relacl`, `pg_attribute.attacl`). No DDL, DML, or production mutations were executed.

---

## 1. Migration Sequence in Source Control vs. Live Production

| Order | Migration File | Source Control | Live Production (`kwglzrrtjukqjdwzcprn`) |
| --- | --- | --- | --- |
| 0 | *(Phase 1 baseline provisioned manually)* | Captured in CI fixtures (`supabase/tests/fixtures/phase1_fresh_baseline.sql` & `phase1_legacy_prod_baseline.sql`) | Present live |
| 1 | `20261211000001_phase2_auth_security.sql` | Present | Applied (`Local == Remote`) |
| 2 | `20261211000002_phase2_security_hardening.sql` | Present | Applied (`Local == Remote`) |
| 3 | `20261214000001_phase3_core_learning.sql` | Present (**remediated in Phase A2**) | **Not applied** (awaiting explicit release approval; verified on ephemeral CI) |
| 4 | `20261215000001_phase4_admin_faculty.sql` | Present (**remediated in Phase A2**) | **Not applied** (awaiting explicit release approval; verified on ephemeral CI) |

Existing migration timestamps have been preserved intact. A Phase 1 migration file is intentionally **not** inserted into `supabase/migrations/` (to preserve history compatibility with live production where Phase 1 already exists), while reproducible Path A (fresh) and Path B (legacy production upgrade) replay verification is automated in `.github/workflows/database-rls-verification.yml`.

> **Phase A2 Update (`687f110`):** Both replay paths are now verified **`success`** on ephemeral GitHub Actions Supabase PostgreSQL runners (`https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49473034934`). See `docs/PHASE_A2_DATABASE_REMEDIATION.md` and `docs/PHASE_A2_RLS_VERIFICATION.md`.

---

## 2. Authoritative Read-Only Export of Pre-Existing Phase 1 Tables

Row counts at inspection time: `profiles = 2`, `courses = 0`, `announcements = 0`, `enrollments = 0`, `lesson_progress = 0`, `quiz_results = 0`. All 6 tables have `relrowsecurity = true`.

### 2.1 `public.profiles` (after Phase 2 `profiles_role_check` & column ACLs)

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | *(none)* |
| 2 | `full_name` | `text` | `NO` | `''::text` |
| 3 | `phone` | `text` | `NO` | `''::text` |
| 4 | `bio` | `text` | `NO` | `''::text` |
| 5 | `role` | `text` | `NO` | `'Student'::text` |
| 6 | `created_at` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:**
  - `profiles_pkey`: `PRIMARY KEY (id)`
  - `profiles_id_fkey`: `FOREIGN KEY (id) REFERENCES auth.users(id) ON DELETE CASCADE`
  - `profiles_role_check`: `CHECK ((role = ANY (ARRAY['Student'::text, 'Instructor'::text, 'Faculty'::text, 'Admin'::text])))`
- **Indexes:** `CREATE UNIQUE INDEX profiles_pkey ON public.profiles USING btree (id)`
- **Table ACL (`relacl`):** `{postgres=arwdDxtm/postgres,service_role=arwdDxtm/postgres,authenticated=r/postgres}` (`anon` has zero grants)
- **Column ACL (`attacl`):** `id = {authenticated=a/postgres}`, `full_name = {authenticated=aw/postgres}`, `phone = {authenticated=aw/postgres}`, `bio = {authenticated=aw/postgres}`, `role = null`, `created_at = null`
- **RLS Policies (`authenticated`):**
  - `profiles_select_own_or_admin` (`SELECT`): `((( SELECT auth.uid() AS uid) = id) OR is_admin())`
  - `profiles_insert_own_student` (`INSERT`): `WITH CHECK ((( SELECT auth.uid() AS uid) = id) AND (role = 'Student'::text))`
  - `profiles_update_own_no_role_change` (`UPDATE`): `USING ((( SELECT auth.uid() AS uid) = id) OR is_admin())`, `WITH CHECK (is_admin() OR ((( SELECT auth.uid() AS uid) = id) AND (NOT (role IS DISTINCT FROM current_user_role()))))`
- **Triggers:**
  - `trg_prevent_unauthorized_role_insert` (`BEFORE INSERT`) -> `public.prevent_unauthorized_role_change()`
  - `trg_prevent_unauthorized_role_change` (`BEFORE UPDATE`) -> `public.prevent_unauthorized_role_change()`

### 2.2 `public.courses`

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | `gen_random_uuid()` |
| 2 | `title` | `text` | `NO` | *(none)* |
| 3 | `instructor` | `text` | `NO` | *(none)* |
| 4 | `description` | `text` | `NO` | `''::text` |
| 5 | `duration` | `text` | `NO` | `''::text` |
| 6 | `category` | `text` | `NO` | `''::text` |
| 7 | `created_at` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:**
  - `courses_pkey`: `PRIMARY KEY (id)`
  - `courses_title_key`: `UNIQUE (title)`
- **Indexes:** `courses_pkey`, `courses_title_key`
- **Table ACL (`relacl`):** `{postgres=arwdDxtm/postgres,anon=xm/postgres,authenticated=arwdxm/postgres,service_role=Dxtm/postgres}`
- **RLS Policies (`authenticated`):**
  - `Admins manage courses` (`ALL`): `USING (( SELECT is_admin() AS is_admin))`, `WITH CHECK (( SELECT is_admin() AS is_admin))`
  - `Authenticated users view courses` (`SELECT`): `USING (true)`

### 2.3 `public.announcements` (CRITICAL: conflicts with Phase 3)

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | `gen_random_uuid()` |
| 2 | `title` | `text` | `NO` | *(none)* |
| 3 | `message` | `text` | `NO` | *(none)* |
| 4 | `course_id` | `uuid` | `YES` | *(none)* |
| 5 | `created_by` | `uuid` | `YES` | *(none)* |
| 6 | `created_at` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:**
  - `announcements_pkey`: `PRIMARY KEY (id)`
  - `announcements_course_id_fkey`: `FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE SET NULL`
  - `announcements_created_by_fkey`: `FOREIGN KEY (created_by) REFERENCES profiles(id) ON DELETE SET NULL`
- **Table ACL (`relacl`):** `{postgres=arwdDxtm/postgres,anon=xm/postgres,authenticated=arwdxm/postgres,service_role=Dxtm/postgres}`
- **RLS Policies (`authenticated`):**
  - `Admins manage announcements` (`ALL`): `( SELECT is_admin() AS is_admin)`
  - `Authenticated users view announcements` (`SELECT`): `true`

### 2.4 `public.enrollments` (Legacy Phase 1 table; coexists with Phase 3 `course_enrollments`)

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | `gen_random_uuid()` |
| 2 | `user_id` | `uuid` | `NO` | *(none)* |
| 3 | `course_id` | `uuid` | `NO` | *(none)* |
| 4 | `progress` | `real` (`float4`) | `NO` | `0` |
| 5 | `enrolled_at` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:**
  - `enrollments_pkey`: `PRIMARY KEY (id)`
  - `enrollments_user_id_course_id_key`: `UNIQUE (user_id, course_id)`
  - `enrollments_progress_check`: `CHECK (((progress >= (0)::double precision) AND (progress <= (1)::double precision)))`
  - `enrollments_course_id_fkey`: `FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE`
  - `enrollments_user_id_fkey`: `FOREIGN KEY (user_id) REFERENCES profiles(id) ON DELETE CASCADE`
- **Triggers:** `protect_enrollment_ownership` (`BEFORE UPDATE`) -> `public.protect_record_ownership()`
- **RLS Policies (`authenticated`):** `Admins manage enrollments` (`ALL`), `Users create own enrollments` (`INSERT`), `Users update own enrollments` (`UPDATE`), `Users view own enrollments` (`SELECT`)

### 2.5 `public.lesson_progress` (CRITICAL: conflicts with Phase 3)

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | `gen_random_uuid()` |
| 2 | `user_id` | `uuid` | `NO` | *(none)* |
| 3 | `course_id` | `uuid` | `NO` | *(none)* |
| 4 | `lesson_id` | `integer` (`int4`) | `NO` | *(none)* |
| 5 | `lesson_title` | `text` | `NO` | *(none)* |
| 6 | `completed` | `boolean` (`bool`) | `NO` | `true` |
| 7 | `completed_at` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:**
  - `lesson_progress_pkey`: `PRIMARY KEY (id)`
  - `lesson_progress_user_id_course_id_lesson_id_key`: `UNIQUE (user_id, course_id, lesson_id)`
  - `lesson_progress_course_id_fkey`: `FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE`
  - `lesson_progress_user_id_fkey`: `FOREIGN KEY (user_id) REFERENCES profiles(id) ON DELETE CASCADE`
- **Triggers:** `protect_lesson_ownership` (`BEFORE UPDATE`) -> `public.protect_record_ownership()`
- **RLS Policies (`authenticated`):** `Admins manage lesson progress` (`ALL`), `Users create own lesson progress` (`INSERT`), `Users delete own lesson progress` (`DELETE`), `Users update own lesson progress` (`UPDATE`), `Users view own lesson progress` (`SELECT`)

### 2.6 `public.quiz_results` (Legacy Phase 1 table; coexists with Phase 3 `quiz_attempts`)

| # | Column | Type (`udt_name`) | Nullable | Default |
| --- | --- | --- | --- | --- |
| 1 | `id` | `uuid` | `NO` | `gen_random_uuid()` |
| 2 | `user_id` | `uuid` | `NO` | *(none)* |
| 3 | `course_id` | `uuid` | `NO` | *(none)* |
| 4 | `total_questions` | `integer` (`int4`) | `NO` | *(none)* |
| 5 | `correct_answers` | `integer` (`int4`) | `NO` | *(none)* |
| 6 | `incorrect_answers` | `integer` (`int4`) | `NO` | *(none)* |
| 7 | `unanswered` | `integer` (`int4`) | `NO` | `0` |
| 8 | `percentage` | `real` (`float4`) | `NO` | *(none)* |
| 9 | `attempt_date` | `timestamp with time zone` (`timestamptz`) | `NO` | `now()` |

- **Constraints:** `quiz_results_pkey`, `quiz_results_course_id_fkey` (`ON DELETE CASCADE`), `quiz_results_user_id_fkey` (`ON DELETE CASCADE`)
- **Triggers:** `protect_quiz_ownership` (`BEFORE UPDATE`) -> `public.protect_record_ownership()`
- **RLS Policies (`authenticated`):** `Admins manage quiz results` (`ALL`), `Users create own quiz results` (`INSERT`), `Users view own quiz results` (`SELECT`)

---

## 3. Exported Triggers & Core Functions

### 3.1 `auth.users` Signup Trigger

```sql
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW EXECUTE FUNCTION handle_new_user();
```

### 3.2 `public.handle_new_user()` (`SECURITY DEFINER`, `proacl = null` — see Security Advisor warning)

```sql
CREATE OR REPLACE FUNCTION public.handle_new_user()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
BEGIN
    INSERT INTO public.profiles (id, full_name)
    VALUES (
        NEW.id,
        COALESCE(NEW.raw_user_meta_data ->> 'name', '')
    );

    RETURN NEW;
END;
$function$;
```

### 3.3 `public.protect_record_ownership()` (`SECURITY INVOKER`, `proacl = null`)

```sql
CREATE OR REPLACE FUNCTION public.protect_record_ownership()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
BEGIN
    IF NOT public.is_admin() AND (
        NEW.user_id IS DISTINCT FROM OLD.user_id
        OR NEW.course_id IS DISTINCT FROM OLD.course_id
    ) THEN
        RAISE EXCEPTION 'You cannot change record ownership.';
    END IF;

    RETURN NEW;
END;
$function$;
```

### 3.4 Phase 2 Hardened Functions (Live ACLs Verified)

- `public.is_admin()` — `SECURITY DEFINER`, `SET search_path TO ''`, `proacl = {postgres=X/postgres,authenticated=X/postgres,service_role=X/postgres}`
- `public.current_user_role()` — `SECURITY DEFINER`, `SET search_path TO ''`, `proacl = {postgres=X/postgres,authenticated=X/postgres,service_role=X/postgres}`
- `public.prevent_unauthorized_role_change()` — `SECURITY DEFINER`, `SET search_path TO ''`, `proacl = {postgres=X/postgres}`

---

## 4. Reference Baseline DDL Snapshot (Do Not Blindly Apply to Production)

A reproducible Phase 1 baseline migration file should **only** be added to `supabase/migrations/` after:
1. Deciding whether to reconcile `public.announcements` and `public.lesson_progress` in-place via `ALTER TABLE` / legacy table rename (see `docs/PHASE_A_MIGRATION_READINESS.md`).
2. Verifying clean empty-database replay (`Phase 1 baseline -> Phase 2 -> Phase 3 -> Phase 4 -> RLS verification scripts`) on a disposable PostgreSQL instance (local Docker Desktop or GitHub Actions CI runner).

---

## 5. Local Disposable Database Verification Checklist (Windows)

Before claiming live SQL/RLS verification passed:

1. **Install prerequisites (Windows):** Docker Desktop (`winget install Docker.DockerDesktop`) and `psql` (`winget install PostgreSQL.PostgreSQL`), **or** execute via the ephemeral PostgreSQL job in `origin/ci/github-actions-verification` (`.github/workflows/database-rls-verification.yml`).
2. **Apply in chronological order on a disposable DB only:**
   - Phase 1 baseline schema (`profiles`, `courses`, `handle_new_user()`, `on_auth_user_created`)
   - `20261211000001_phase2_auth_security.sql`
   - `20261211000002_phase2_security_hardening.sql`
   - `20261214000001_phase3_core_learning.sql`
   - `20261215000001_phase4_admin_faculty.sql`
3. **Run transactional RLS verification scripts (`BEGIN ... ROLLBACK`):**
   - `supabase/tests/phase3_rls_verification.sql`
   - `supabase/tests/phase4_rls_verification.sql`
4. **Also verify upgrade path** from the exact live Phase 1+2 state (including pre-existing `announcements`, `lesson_progress`, `enrollments`, `quiz_results`) once collision fixes are authored.
