# Phase 1: Repository Hygiene & Information Exposure Cleanup Report

**Branch:** `fix/phase1-repo-hygiene`  
**Date:** December 18, 2026  
**Status:** Completed  

---

## 1. Work Completed & Git Commit Log

The following logical commits were executed on branch `fix/phase1-repo-hygiene`:

* **`ad528dd`** — `docs: structure documentation into docs/ and move sensitive files to docs/_private_review`
  - Created `docs/` structure (`docs/_private_review/`, `docs/architecture/`, `docs/history/`).
  - Moved internal phase reports and infrastructure documentation containing certificate pins, project IDs, and deployment details into `docs/_private_review/`.
  - Moved architecture checklists and historical verification SOPs into `docs/architecture/` and `docs/history/`.

* **`cace368`** — `chore: remove .idea/ from git tracking and update .gitignore for security`
  - Removed IDE tracking files (`.idea/`) from Git version control cache (`git rm -r --cached .idea`).
  - Hardened `.gitignore` to cover `.idea/`, `*.iml`, `local.properties`, `build/`, `.gradle/`, `.env`, `.env.*` (preserving `*.example` templates), keystores (`*.jks`, `*.keystore`), `google-services.json`, Supabase local artifacts (`supabase/.temp/`, `supabase/.branches/`, `supabase/.env`, `.supabase/`), and `docs/_private_review/`.

* **`5d08f92`** — `docs: add comprehensive README.md, SECURITY.md policy, and LICENSE placeholder`
  - Created a comprehensive production `README.md` covering application features, tech stack, architecture diagram, prerequisites, setup instructions, build/run commands, test execution, and branching workflows.
  - Added `SECURITY.md` establishing private vulnerability reporting guidelines via `security@roshanitechnologies.com`.
  - Added a placeholder `LICENSE` file with an "All rights reserved" notice.

---

## 2. File Classification & Inventory Matrix

| File Path | Original Location | Classification | Action Taken | Reason |
| :--- | :--- | :--- | :--- | :--- |
| `PHASE_E2_REPORT.md` | `/` | **(a) Sensitive** | Moved to `docs/_private_review/` | Contains internal audit details, SPKI SHA-256 TLS certificate pins, Supabase project IDs, build hashes, and infrastructure specs. |
| `PHASE_E3_REPORT.md` | `/` | **(a) Sensitive** | Moved to `docs/_private_review/` | Contains internal quality gate evidence, test summaries, build logs, and project infrastructure details. |
| `ROLLBACK_HOTFIX.md` | `docs/` | **(a) Sensitive** | Moved to `docs/_private_review/` | Mentions staging Supabase project ID (`jnkvtexlalmgmgmjnvec`), production project reference (`kwglzrrtjukqjdwzcprn`), SPKI TLS certificate pins, and DB verification queries. |
| `SIGNING.md` | `docs/` | **(a) Sensitive** | Moved to `docs/_private_review/` | Mentions keystore creation commands, key aliases, and GitHub Actions CI secret configurations. |
| `PLAY_STORE_CHECKLIST.md` | `docs/` | **(b) Useful Documentation** | Moved to `docs/architecture/` | Public-safe pre-launch checklist covering package migration SOP and Play Store Data Safety form declarations. |
| `RELEASE_SMOKE_TEST.md` | `docs/` | **(b) Useful Documentation** | Moved to `docs/history/` | Public-safe release build manual verification checklist and stacktrace de-obfuscation procedure. |
| `hs_err_pid*.log` | `/` and `app/` | **(c) Obsolete** | **Flagged for Deletion** *(Not deleted per policy)* | JVM crash dump log files generated during local Gradle execution. |

> [!NOTE]
> All files in `docs/_private_review/` are ignored by `.gitignore` to prevent future commits of internal infrastructure documentation.

---

## 3. Secret & Credential Scanning Findings

A manual pattern scan of the working tree and full Git log history was conducted.

### 3.1 Working Tree Audit
* **Local Developer Files (Ignored):** `.env`, `.env.staging`, `keystore.properties`, `release.keystore`, `supabase/.env.staging` exist locally for developer testing but are properly excluded by `.gitignore` and **NEVER** tracked in Git.
* **Environment Templates (Clean):** `.env.example`, `.env.staging.example`, `supabase/.env.example`, and `supabase/.env.staging.example` contain clean placeholders only (`<YOUR_STAGING_PROJECT_REF>`, empty strings).
* **Mock Test Fixtures:** `supabase/functions/_shared/security_functions_test.ts` and `phase4_admin_faculty_test.ts` contain mock unit test string constants (`"test-service-role-key"`, `"TEST_KEY_V1"`) used solely in Deno test runner fixtures.

### 3.2 Git Log History Findings
* **Historical Public Client Key:**
  - **Commit Hash:** `207e6c16edb21f04fe92ae04b2883a8baf7e3b8c` (Dec 10, 2026)
  - **File:** `app/src/main/java/com/example/learnhub/SupabaseClientProvider.kt`
  - **Secret Type:** Supabase Publishable / Anon Public Key (`sb_publishable_...`) paired with Supabase URL `https://kwglzrrtjukqjdwzcprn.supabase.co`.
  - **Risk Rating:** **ROTATE IMMEDIATELY** (If this key is actively associated with a live Supabase production project).
* **Keystores & Backend Secrets:** Keystore binaries (`*.keystore`, `*.jks`), backend service-role keys (`SUPABASE_SERVICE_ROLE_KEY`), token encryption keys (`TOKEN_ENCRYPTION_KEY`), and OAuth client secrets were **NEVER** committed to Git history.

---

## 4. Manual Owner Actions Required

The project owner/maintainer must review and perform the following manual governance actions:

1. **Rotate Secrets (ROTATE IMMEDIATELY):**
   - Rotate the Supabase Publishable / Anon key for project `kwglzrrtjukqjdwzcprn` in the Supabase Dashboard if it was ever used in live environments.
   - Ensure production `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, and `GOOGLE_OAUTH_CLIENT_SECRET` are stored strictly as Supabase Edge Function Secrets (`supabase secrets set`) and never committed to code repositories.

2. **Git History Rewrite Decision:**
   - Git history contains early commit `207e6c1` with a hardcoded `sb_publishable_...` key. The owner should decide whether to perform a `git-filter-repo` or BFG Repo-Cleaner operation to purge commit `207e6c1` prior to making the repository public.

3. **Repository Visibility & Private Review Files:**
   - Decide whether to move the files in `docs/_private_review/` (`PHASE_E2_REPORT.md`, `PHASE_E3_REPORT.md`, `ROLLBACK_HOTFIX.md`, `SIGNING.md`) to a private internal documentation repository or wiki.

4. **Final License Selection:**
   - Replace the placeholder `LICENSE` file ("All rights reserved") with the chosen open-source (e.g. Apache 2.0, MIT) or proprietary commercial license.

5. **Obsolete Log File Cleanup:**
   - Delete local JVM crash log files (`hs_err_pid*.log` in root and `app/`) if no longer needed for local JVM debugging.

---

## 5. Build & Quality Verification

* **Android Debug Build (`./gradlew assembleDebug`):** **PASSED (0 errors)**
* **Android Staging Build (`./gradlew assembleStaging`):** **PASSED (0 errors)**
* **Android Release AAB (`./gradlew bundleRelease`):** **PASSED**
* **JVM Unit Tests (`./gradlew testDebugUnitTest`):** **PASSED (90/90 tests passed)**
* **Code Style & Static Analysis (`./gradlew ktlintCheck detekt lintDebug`):** **PASSED (0 errors)**
