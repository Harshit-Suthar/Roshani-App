# Roshani LMS — Branch Ancestry & Safe Integration Plan

> **Purpose:** Documents the exact Git ancestry across all five audited branches and defines a zero-conflict, zero-duplication integration plan for creating `integration/phase1-phase2-phase3-phase4-security-final`.  
> **Constraint Status:** Proposal only — no branches were created, merged, rebased, or deleted during this audit.

---

## 1. Exact Branch References & Ancestry Chain

Verified with `git branch -a -v --no-abbrev` and `git rev-list --count`:

```text
e3b772a5043b30cd6b3e354ecad0e0feec51783a  main (origin/main)
   │
   │  (+17 commits: Phase 1–2 consolidation 09c8573, Phase 3 61e878a -> 429a393,
   │   Phase 4 900fcfb, merged into Room v14 integration at 7deab86)
   ▼
7deab86282ce0d52f28cb1cf37670bbfa6c6842b  integration/phase1-phase2-phase3-phase4
   │
   ├── b88708a  fix(security): harden Edge Functions, RLS policies, and verification suites
   └── 0d309cea90307f8748123226182546539f30941f  fix/security-hardening-pre-release
          │
          ├── 4f68522  ci: add GitHub Actions workflows for Deno, Android, emulator, and RLS verification
          └── 5f18b42b8ed31bd9c1ff91b5b382fcb6ec635676  ci/github-actions-verification
                 │
                 ├── 24602f7  feat(db): reconstruct authoritative Phase 1 baseline migration and verify chronological RLS replay
                 └── 56a6bb73bc6f4c86ddad6d242082b157218e109b  feat/phase1-database-baseline-reconstruction
```

```mermaid
flowchart TD
    MAIN["main\ne3b772a5043b30cd6b3e354ecad0e0feec51783a"] --> INT["integration/phase1-phase2-phase3-phase4\n7deab86282ce0d52f28cb1cf37670bbfa6c6842b (+17 commits)"]
    INT --> SEC["fix/security-hardening-pre-release\n0d309cea90307f8748123226182546539f30941f (+2 commits)"]
    SEC --> CI["ci/github-actions-verification\n5f18b42b8ed31bd9c1ff91b5b382fcb6ec635676 (+2 commits)"]
    CI --> P1["feat/phase1-database-baseline-reconstruction\n56a6bb73bc6f4c86ddad6d242082b157218e109b (+2 commits)"]
    P1 -. "Proposed fast-forward / branch-off (0 conflicts)" .-> CAND["integration/phase1-phase2-phase3-phase4-security-final\n(proposed isolated candidate)"]
```

---

## 2. Merge-Base & Zero-Divergence Proof

All pairwise merge-base and reachability checks confirm a **pure linear fast-forward chain**:

| Ancestor Branch (`A`) | Descendant Branch (`B`) | `git merge-base A B` | Commits in `B` not in `A` | Commits in `A` not in `B` |
|---|---|---|---|---|
| `main` (`e3b772a`) | `integration/phase1-phase2-phase3-phase4` (`7deab86`) | `e3b772a5043b30cd6b3e354ecad0e0feec51783a` | 17 | **0** |
| `integration/...` (`7deab86`) | `fix/security-hardening-pre-release` (`0d309ce`) | `7deab86282ce0d52f28cb1cf37670bbfa6c6842b` | 2 | **0** |
| `fix/security-hardening-pre-release` (`0d309ce`) | `ci/github-actions-verification` (`5f18b42`) | `0d309cea90307f8748123226182546539f30941f` | 2 | **0** |
| `ci/github-actions-verification` (`5f18b42`) | `feat/phase1-database-baseline-reconstruction` (`56a6bb7`) | `5f18b42b8ed31bd9c1ff91b5b382fcb6ec635676` | 2 | **0** |

Additionally, `git log 56a6bb7..<ref>` returns **empty** for:
- `origin/feat/phase3-core-learning-harshit` (`61e878a4e71eeb259753d4305d937d02322c31c9`)
- `origin/feat/phase4-admin-faculty-harshil` (`900fcfb9bfc1f87ce57abbfafa953d1736540423`)
- `origin/integration/phase1-phase2-consolidation` (`429a393d5160ef5a4e4e3af6b42333df3368f6db`)
- All four protected ancestor branches above.

**Consequence:**
- `feat/phase1-database-baseline-reconstruction` (`56a6bb73bc6f4c86ddad6d242082b157218e109b`) already contains **100%** of Phase 1–4 code, **100%** of security hardening (`b88708a`, `0d309ce`), **100%** of CI workflows (`4f68522`, `5f18b42`), and **100%** of reconstructed Phase 1 DB baseline + RLS test fixes (`24602f7`, `56a6bb7`).
- **Cherry-picking or merging** commits from `fix/security-hardening-pre-release`, `ci/github-actions-verification`, or `feat/phase1-database-baseline-reconstruction` on top of `56a6bb7` is **unnecessary and counter-productive** (would create duplicate empty/redundant commits).

---

## 3. Incremental File Change Summary Across the Chain

1. **`integration/phase1-phase2-phase3-phase4` (`7deab86`) vs `main` (`e3b772a`)** — Full Phase 2 Auth Security, Phase 3 Core Learning (Room v13/v14, LMS repositories, screens, SQL, tests), Phase 4 Admin & Faculty workflows (`admin-management`, `admin-user-management`, `admin-update-role`, Room v14 cache/adapters, UI, tests).
2. **`7deab86..0d309ce` (`fix/security-hardening-pre-release`)** — `11 files changed, +1742 / -107`:
   - `supabase/functions/_shared/authz.ts` (`account_status` + `PROFILE_NOT_FOUND` fail-closed)
   - `supabase/functions/admin-management/index.ts` (announcement IDOR/course-transfer, alert IDOR/recipient role check, `REVIEWER` read-only `writableCourseIds`, faculty draft/target checks)
   - `supabase/functions/admin-user-management/index.ts` (pagination loop beyond cap up to `MAX_AUTH_DIRECTORY_PAGES`, `get_user_details` course scoping, pre-validate + compensating Auth rollback in `set_account_status`)
   - `supabase/migrations/20261214000001_phase3_core_learning.sql` (`is_staff()` active-status alignment)
   - `supabase/migrations/20261215000001_phase4_admin_faculty.sql` (suspended staff RLS, `can_manage_course()` excluding `REVIEWER`, `batches_select_scoped`, `admin_organization_settings` column grant only)
   - `supabase/functions/_shared/phase4_admin_faculty_test.ts` (+823 lines), `security_functions_test.ts` (+46), `supabase/tests/phase3_rls_verification.sql`, `supabase/tests/phase4_rls_verification.sql`, `docs/DATABASE_BASELINE_AND_VERIFICATION.md`, `docs/PHASE4_DATABASE_CHANGES.md`.
3. **`0d309ce..5f18b42` (`ci/github-actions-verification`)** — `3 files changed, +396`:
   - `.github/workflows/android-and-deno-ci.yml`
   - `.github/workflows/database-rls-verification.yml`
   - `docs/CLOUD_DATABASE_RECOVERY_AND_CI.md`
4. **`5f18b42..56a6bb7` (`feat/phase1-database-baseline-reconstruction`)** — `7 files changed, +496 / -8`:
   - `supabase/migrations/20261210000001_phase1_baseline.sql`
   - `supabase/migrations/20261214000001_phase3_core_learning.sql` (`DROP POLICY IF EXISTS "Authenticated users view courses"`)
   - `supabase/tests/phase3_rls_verification.sql` & `supabase/tests/phase4_rls_verification.sql` (`ON CONFLICT DO UPDATE` for `on_auth_user_created` + `RETURNING id INTO v_sub_1` + Test 0 draft-course isolation)
   - `.github/workflows/database-rls-verification.yml` (free ephemeral `ubuntu-latest` runner hardening + `2>&1 | tee` logs + `"Authenticated users view courses"` drop assertion)
   - `docs/PHASE1_HISTORICAL_RECONSTRUCTION.md` & `docs/PHASE1_OBJECT_ORIGIN_MATRIX.md`.

---

## 4. Proposed Safe Integration Execution Plan (Stage 6 Proposal)

> **Pre-condition:** Maintainer explicitly authorizes creating `integration/phase1-phase2-phase3-phase4-security-final`.

1. **Create Candidate Branch Directly at `56a6bb7` (Zero Conflicts, Zero Rewrites):**
   ```bash
   git fetch origin
   git branch integration/phase1-phase2-phase3-phase4-security-final 56a6bb73bc6f4c86ddad6d242082b157218e109b
   git push -u origin integration/phase1-phase2-phase3-phase4-security-final
   ```
   *(If adding the five audit documents from `docs/`, add them as a single clean documentation commit on top of `integration/phase1-phase2-phase3-phase4-security-final` only, keeping all five source branches untouched.)*
2. **Preserve Existing Branches Untouched:**
   - Do **not** fast-forward, amend, rebase, or delete:
     - `main` (`e3b772a5043b30cd6b3e354ecad0e0feec51783a`)
     - `integration/phase1-phase2-phase3-phase4` (`7deab86282ce0d52f28cb1cf37670bbfa6c6842b`)
     - `fix/security-hardening-pre-release` (`0d309cea90307f8748123226182546539f30941f`)
     - `ci/github-actions-verification` (`5f18b42b8ed31bd9c1ff91b5b382fcb6ec635676`)
     - `feat/phase1-database-baseline-reconstruction` (`56a6bb73bc6f4c86ddad6d242082b157218e109b`)
3. **Post-Creation Verification on `integration/phase1-phase2-phase3-phase4-security-final`:**
   - Pushing `integration/phase1-phase2-phase3-phase4-security-final` automatically triggers both `.github/workflows/database-rls-verification.yml` and `.github/workflows/android-and-deno-ci.yml` (both match `"integration/**"`).
   - Confirm 100% green CI across:
     - `Verify Chronological Migrations & Phase 3/4 RLS (Ephemeral Runner)`
     - `Deno Type Check & Edge Function Tests`
     - `Android JVM Tests, Lint & Debug Build`
     - `Android Instrumented Tests (Emulator Runner)`
4. **Do Not Promote to `main` or Production Until:**
   - Production deployment blockers in [`PRODUCTION_DEPLOYMENT_BLOCKERS.md`](./PRODUCTION_DEPLOYMENT_BLOCKERS.md) are resolved and separately approved.
