# Phase F1-A: Comprehensive Finding & Blocker Matrix

**Audit Branch:** `phase-f1a-repository-release-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Finding & Blocker Matrix Summary

| Finding ID | Severity | Affected Component / File | Description & Impact | Remediation Scope |
| :--- | :--- | :--- | :--- | :---: |
| **B-01** | **BLOCKER** | `app/build.gradle.kts`, `AndroidManifest.xml` | Package name `com.example.learnhub` is strictly prohibited on Google Play Store. | Repository Change |
| **B-02** | **BLOCKER** | Git Repository / `origin/main` | `origin/main` lacks unmerged security fixes, CI permission scoping, dependency updates, and restored docs sitting on side branches. | Repository Change |
| **H-01** | **HIGH** | `app/build.gradle.kts`, `.github/workflows/` | CI release build logic passes `whenReady` check using local testing keystore `release.keystore`, risking test key signed builds. | Repository + External Secret |
| **H-02** | **HIGH** | `.github/workflows/android-and-deno-ci.yml` | CI pipeline on `origin/main` omits `ktlintCheck`, `detekt`, `dependencyCheckAnalyze`, and staging build validation. | Repository Change |
| **M-01** | **MEDIUM** | `gradle/libs.versions.toml`, `app/build.gradle.kts` | Outdated `androidx.core:core-ktx` (1.10.1) and OWASP plugin (12.1.0) on `origin/main`. | Repository Change |
| **M-02** | **MEDIUM** | Supabase Auth Dashboard / Google Cloud | External auth settings (Custom SMTP, Google OAuth Android client, HaveIBeenPwned protection) pending owner deployment. | External Access |
| **V-01** | **VERIFIED COMPLETE** | `app/build.gradle.kts` | Target SDK 37 (Android 15+) and Min SDK 26 (Android 8.0 Oreo) compliance. | Verified Complete |
| **V-02** | **VERIFIED COMPLETE** | `com.example.learnhub.data`, `sync` | Room v16 local database persistence and WorkManager offline sync engine. | Verified Complete |
| **V-03** | **VERIFIED COMPLETE** | `auth/SecureTokenStorage.kt` | Hardware-backed AndroidKeyStore AES-256-GCM token encryption. | Verified Complete |
| **V-04** | **VERIFIED COMPLETE** | `supabase/migrations/*.sql`, `functions/` | 100% RLS policy coverage on PostgreSQL schema and Deno Edge Functions security suite (28/28 tests passing). | Verified Complete |

---

## 2. Detailed Blocker & Finding Specifications

### Finding B-01: Prohibited Application Package Name
- **Severity:** **BLOCKER**
- **Affected File:** `app/build.gradle.kts` (`applicationId = "com.example.learnhub"`), `AndroidManifest.xml`.
- **Evidence:** `applicationId` set to `"com.example.learnhub"` on line 118 of `app/build.gradle.kts`.
- **Impact:** Google Play Console instantly rejects uploads containing `com.example.*` domain package names.
- **Recommended Remediation:** Migrate `applicationId` to `com.roshanitechnologies.learnhub` in `app/build.gradle.kts` and update deep link scheme host in `AndroidManifest.xml`.
- **Required Verification:** Clean Gradle assemble build and manifest merger validation.
- **Remediation Scope:** Repository Change.

---

### Finding B-02: Unmerged Security & Governance Side Branches
- **Severity:** **BLOCKER**
- **Affected File:** Git Repository (`origin/main` vs `origin/fix/*`).
- **Evidence:** `origin/main` at commit `1e7df6d` lacks commits from `origin/fix/phase1-repo-hygiene` (`6263815`), `origin/fix/phase2-security-and-quality` (`b445681`), `origin/fix/phase-p0-release-governance` (`1495449`), `origin/fix/phase-p1-crash-and-docs` (`c3b8116`), and `origin/fix/phase-p2-performance-and-compatibility` (`d606dbd`).
- **Impact:** `origin/main` branch lacks critical security fixes, CI permission scoping, dependency upgrades, production crash reporter, and restored operational documentation.
- **Recommended Remediation:** Review and merge the verified fix branches into `main`.
- **Required Verification:** Fast-forward merge or PR verification on GitHub.
- **Remediation Scope:** Repository Change.

---

### Finding H-01: Release Signing Fallback to Testing Keystore
- **Severity:** **HIGH**
- **Affected File:** `app/build.gradle.kts`, `.github/workflows/android-and-deno-ci.yml`.
- **Evidence:** `ksFile.exists()` evaluates to `true` because `release.keystore` is tracked in the repository root for testing, causing `isReleaseSigningConfigured` to evaluate to `true` in CI even if production secrets are missing.
- **Impact:** CI generates release AAB artifacts signed with the local developer testing key instead of failing or using the production key.
- **Recommended Remediation:** Require explicit `RELEASE_KEYSTORE_BASE64` secret presence for `isReleaseSigningConfigured` to evaluate to `true` during CI release builds.
- **Required Verification:** CI release bundle workflow run with and without secrets.
- **Remediation Scope:** Repository + External Secret.

---

### Finding H-02: Missing Quality Gate Steps in Main CI Workflow
- **Severity:** **HIGH**
- **Affected File:** `.github/workflows/android-and-deno-ci.yml`.
- **Evidence:** `.github/workflows/android-and-deno-ci.yml` on `origin/main` lacks `./gradlew :app:ktlintCheck`, `./gradlew :app:detekt`, and `:app:assembleStaging` execution steps.
- **Impact:** Code style violations and staging build failures are not caught by automated PR checks on `main`.
- **Recommended Remediation:** Add `ktlintCheck`, `detekt`, and `:app:assembleStaging` steps to `android-and-deno-ci.yml`.
- **Required Verification:** Successful GitHub Actions run on PR.
- **Remediation Scope:** Repository Change.

---

### Finding M-01: Outdated Core Dependencies on Main
- **Severity:** **MEDIUM**
- **Affected File:** `gradle/libs.versions.toml`, `app/build.gradle.kts`.
- **Evidence:** `androidx.core:core-ktx` is `1.10.1` (latest `1.20.0`) and OWASP plugin is `12.1.0` (latest `13.1.0`) on `origin/main`.
- **Impact:** Misses framework security patches and performance improvements.
- **Recommended Remediation:** Merge `fix/phase2-security-and-quality` branch which updates `coreKtx` to `1.20.0` and OWASP plugin to `13.1.0`.
- **Required Verification:** Gradle build and JVM test pass.
- **Remediation Scope:** Repository Change.

---

### Finding M-02: External Cloud Authentication Settings Pending Deployment
- **Severity:** **MEDIUM**
- **Affected File:** External Supabase Dashboard & Google Cloud Console.
- **Evidence:** Custom SMTP server (`noreply@roshanitechnologies.com`), Google OAuth Android client ID with production fingerprints, and HaveIBeenPwned password protection require manual configuration in cloud dashboards.
- **Impact:** OTP delivery restricted by default rate limits (3/hour); Google OAuth sign-in fails without registered SHA fingerprints.
- **Recommended Remediation:** Configure Custom SMTP, Google OAuth credentials, and HaveIBeenPwned protection in Supabase Dashboard and Google Cloud Console.
- **Required Verification:** Interactive OTP and Google OAuth login test in staging.
- **Remediation Scope:** External Access.
