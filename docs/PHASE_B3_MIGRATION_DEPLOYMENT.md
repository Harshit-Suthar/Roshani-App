# Phase B.3 — Migration Inventory & Staging Deployment Results

## 1. Deployment Status: **APPLIED & VERIFIED ON STAGING (`jnkvtexlalmgmgmjnvec`)**
- Production (`kwglzrrtjukqjdwzcprn`) was **NOT** touched.
- Initial staging state verified empty (`public_table_count = 0`, 0 applied migrations).
- Final staging state verified: **all 6 migrations `Local == Remote`**, **`29/29` public tables with RLS enabled (`rowsecurity = true`)**.
- **Duplicate / conflicting versions:** None.

## 2. Deployment Incident & Safe Recovery Note
1. `phase1_fresh_baseline.sql` applied cleanly (`courses`, `profiles`).
2. `supabase db push --remote=jnkvtexlalmgmgmjnvec --yes` applied `20261211000001` and `20261211000002`, then hit a transient `effect/sql/SqlError: Connection error` inside `20261214000001_phase3_core_learning.sql` at statement 123 (`CREATE TRIGGER trg_quizzes_updated_at`).
3. Because the migration is transactional, zero partial Phase 3 tables were committed. However, the dropped connection left orphaned `idle in transaction` session PID **`11542`** holding a DDL lock on staging.
4. PID `11542` was diagnosed via `pg_stat_activity` and cleanly terminated (`pg_terminate_backend(11542)` → `true`; confirmed zero lingering transactions).
5. Remaining 4 migrations (`20261214000001` through `20261217000001`) were applied atomically one file at a time via `supabase db query --remote=jnkvtexlalmgmgmjnvec --yes --file` and recorded in `supabase_migrations.schema_migrations` only after each succeeded (`38s` total).

## 3. Complete Chronological Migration Inventory

| Order | Filename | Version | Purpose | Fresh DB? | Legacy Upgrade? | Live Staging Status |
|---|---|---|---|---|---|---|
| 0 *(fresh fixture)* | `supabase/tests/fixtures/phase1_fresh_baseline.sql` | Fixture | Provisions Phase 1 base tables (`profiles`, `courses`) + `handle_new_user` trigger on empty DB | Yes | No | **APPLIED** |
| 1 | `20261211000001_phase2_auth_security.sql` | `20261211000001` | Phase 2 RLS integrity, role checks, non-recursive `SECURITY DEFINER` helpers, security tables | Yes | Yes | **APPLIED (`Local == Remote`)** |
| 2 | `20261211000002_phase2_security_hardening.sql` | `20261211000002` | Token rotation/reuse columns, `auth_rate_limits`, atomic auth security RPCs | Yes | Yes | **APPLIED (`Local == Remote`)** |
| 3 | `20261214000001_phase3_core_learning.sql` | `20261214000001` | Phase 3 LMS schema + integrated Phase A2 remediations | Yes | Yes | **APPLIED (`Local == Remote`)** |
| 4 | `20261215000001_phase4_admin_faculty.sql` | `20261215000001` | Phase 4 Admin/Faculty schema + integrated Phase A2 remediations | Yes | Yes | **APPLIED (`Local == Remote`)** |
| 5 | `20261216000001_phase_b_sync_idempotency.sql` | `20261216000001` | `client_request_id`, partial unique indexes, `submit_quiz_attempt_idempotent` RPC | Yes | Yes | **APPLIED (`Local == Remote`)** |
| 6 | `20261217000001_phase_b2_atomic_quiz_options.sql` | `20261217000001` | Atomic transactional `public.replace_quiz_options` RPC | Yes | Yes | **APPLIED (`Local == Remote`)** |

## 4. SQL Verification Scripts Executed on Live Staging (`BEGIN; ... ROLLBACK;`)

| Script | Result on Staging `jnkvtexlalmgmgmjnvec` | Notes |
|---|---|---|
| `supabase/tests/phase3_rls_verification.sql` | **PASS (`exit 0`)** | Verified all 8 `SECURITY DEFINER` functions use `search_path=""` |
| `supabase/tests/phase4_rls_verification.sql` | **PASS (`exit 0`)** | Verified all 8 `SECURITY DEFINER` functions use `search_path=""` |
| `supabase/tests/phase_a2_upgrade_and_authz_verification.sql` | **PASS (`exit 0`)** | Authz, `REVIEWER`, ownership, trigger protections verified |
| `supabase/tests/phase_b_idempotency_verification.sql` | **PASS (`exit 0`)** | Idempotent quiz/submission behavior & least privilege verified |
| `supabase/tests/phase_b2_atomic_quiz_options_verification.sql` | **PASS (`exit 0`)** | Atomic RPC authz, validation rollback, and retry idempotency verified |
| `supabase/tests/phase_a2_legacy_preservation_verification.sql` | **N/A (Fresh DB)** | Legacy Path B fixture only; previously verified in CI run [`49493173883`](https://github.com/Harshit-Suthar/Roshani-App/actions/runs/49493173883) |

**Post-test cleanup check:** `auth.users = 0`, `public.profiles = 0`, `public.courses = 0`, `public.quizzes = 0` (zero synthetic test fixtures persisted from verification scripts).
