# Phase F2: Production Remediation & Release Implementation Plan

**Audit Branch:** `phase-f1c-audit-consolidation`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  

---

## 1. Executive Summary & Workstream Overview

Phase F2 executes the remediation of all identified blockers across 5 structured, independent workstreams:

```
                  ┌─────────────────────────────────────────┐
                  │    Phase F2 Integration Branch (main)   │
                  └────────────────────┬────────────────────┘
                                       │
         ┌─────────────────────────────┼─────────────────────────────┐
         │                             │                             │
         ▼                             ▼                             ▼
┌───────────────────┐        ┌───────────────────┐        ┌───────────────────┐
│  Workstream F2.1  │        │  Workstream F2.2  │        │  Workstream F2.3  │
│   Package Name    │        │   Side-Branch     │        │    CI Scoping     │
│    Migration      │        │  Consolidation    │        │  & Signing Guard  │
└────────┬──────────┘        └─────────┬─────────┘        └─────────┬─────────┘
         │                             │                             │
         └─────────────────────────────┼─────────────────────────────┘
                                       │
                                       ▼
                             ┌───────────────────┐
                             │  Workstream F2.4  │
                             │  External Auth    │
                             │   & Dashboards    │
                             └─────────┬─────────┘
                                       │
                                       ▼
                             ┌───────────────────┐
                             │  Workstream F2.5  │
                             │   Final Release   │
                             │  Verification AAB │
                             └───────────────────┘
```

---

## 2. Workstream Technical Specifications

### 2.1 Workstream F2.1: Package Name Migration
- **Base Branch:** `main`
- **Branch Name:** `fix/f2.1-package-migration`
- **Target Files:** `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `docs/architecture/PLAY_STORE_CHECKLIST.md`.
- **Scope:** Update `applicationId` from `com.example.learnhub` to `com.roshanitechnologies.learnhub`. Update deep-link scheme host filter in `AndroidManifest.xml`.
- **Acceptance Criteria:** `applicationId` matches `com.roshanitechnologies.learnhub`; `./gradlew assembleDebug` builds cleanly.
- **Required Tests:** `./gradlew testDebugUnitTest` and manifest merger inspection.
- **External Access:** None.

---

### 2.2 Workstream F2.2: Side-Branch Consolidation & Core Security Integration
- **Base Branch:** `main`
- **Branch Name:** `fix/f2.2-side-branch-integration`
- **Target Files:** `app/src/main/java/.../LearnHubLogger.kt`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `docs/`.
- **Scope:** Merge verified changes from side branches `fix/phase1-repo-hygiene`, `fix/phase2-security-and-quality`, `fix/phase-p0`, `fix/phase-p1`, and `fix/phase-p2`. Integrate `ProductionCrashReporter`, update dependencies (`coreKtx` 1.20.0, OWASP 13.1.0), and restore 7 technical reference docs.
- **Acceptance Criteria:** `LearnHubLogger` uses `ProductionCrashReporter`; 92 JVM unit tests pass; all 7 docs present in `docs/`.
- **Required Tests:** `./gradlew testDebugUnitTest`, `./gradlew ktlintCheck detekt`, `deno test`.
- **External Access:** None.

---

### 2.3 Workstream F2.3: CI Scoping & Signing Guard Hardening
- **Base Branch:** `main` (after F2.1/F2.2 integration)
- **Branch Name:** `ci/f2.3-signing-and-quality-gates`
- **Target Files:** `.github/workflows/android-and-deno-ci.yml`, `app/build.gradle.kts`.
- **Scope:** Require explicit `RELEASE_KEYSTORE_BASE64` secret presence for `isReleaseSigningConfigured` in CI. Add `ktlintCheck`, `detekt`, and `:app:assembleStaging` steps to `android-and-deno-ci.yml`. Add job-level `permissions: contents: read`.
- **Acceptance Criteria:** CI passes all quality gates; CI release build fails gracefully if secrets are missing without using local test key.
- **Required Tests:** GitHub Actions PR workflow validation.
- **External Access:** None.

---

### 2.4 Workstream F2.4: External Auth & Cloud Dashboard Configuration
- **Base Branch:** N/A (External Dashboard Actions)
- **Scope:**
  1. Configure Custom SMTP (Resend/SendGrid) in Supabase Dashboard -> Auth -> Email Settings.
  2. Create Google OAuth Android Client ID for package `com.roshanitechnologies.learnhub` with SHA fingerprints in Google Cloud Console. Set Web Client ID/Secret in Supabase Dashboard.
  3. Enable HaveIBeenPwned breach checking in Supabase Auth -> Security Settings.
- **Acceptance Criteria:** OTP emails delivered reliably; Google Sign-In completes PKCE exchange; breached passwords rejected.
- **Required Tests:** Interactive staging verification test.
- **External Access:** **Supabase Dashboard & Google Cloud Console Access Required.**

---

### 2.5 Workstream F2.5: Final Release Candidate Build & Verification
- **Base Branch:** `main` (after F2.1-F2.4 integration)
- **Branch Name:** `fix/f2.5-final-release-candidate`
- **Target Files:** `docs/PHASE_F2_FINAL_RELEASE_REPORT.md`
- **Scope:** Build signed production release AAB (`:app:bundleRelease`), verify R8 obfuscation mapping, verify APK signature (`apksigner verify -v`), and run 9-vector release candidate performance matrix.
- **Acceptance Criteria:** `apksigner` reports `v2 scheme = true`; 92/92 JVM tests pass; 28/28 Deno tests pass.
- **Required Tests:** Full automated suite + release AAB verification.
- **External Access:** None.
