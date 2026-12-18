# Phase F1-A: CI/CD & Automated Testing Audit Report

**Audit Branch:** `phase-f1a-repository-release-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Executive Summary & CI Pipeline Overview

This audit evaluated the two active GitHub Actions workflow files on `origin/main`:
1. `.github/workflows/android-and-deno-ci.yml` (Android JVM tests, lint, release bundle, emulator instrumented tests, and Deno tests).
2. `.github/workflows/database-rls-verification.yml` (Dual-path database migration & RLS verification suite).

---

## 2. Automated Test & Check Vector Matrix

| Test / Check Vector | Configured in CI on `origin/main`? | Execution Target & Runner | Verification Status / Gap Analysis |
| :--- | :---: | :--- | :--- |
| **JVM Unit Tests** | **YES** | `./gradlew :app:testDebugUnitTest` | **VERIFIED COMPLETE (90+ tests)** |
| **Instrumented UI Tests** | **YES** | `./gradlew :app:connectedDebugAndroidTest` | **VERIFIED COMPLETE** (Reactivecircus API 34 Pixel 6 emulator runner) |
| **Room Migration Tests** | **YES** | Instrumented test suite | **VERIFIED COMPLETE** (Room v8 -> v16 migrations) |
| **Deno Edge Function Tests** | **YES** | `deno test --allow-env` | **VERIFIED COMPLETE (28 tests)** |
| **SQL RLS Verification Suite** | **YES** | Ephemeral PostgreSQL via Supabase CLI | **VERIFIED COMPLETE** (Phase 3, Phase 4, Phase A2, B, B2, B4, C tests) |
| **Fresh Database Baseline (Path A)** | **YES** | `phase1_fresh_baseline.sql` + migrations | **VERIFIED COMPLETE** |
| **Legacy Upgrade Replay (Path B)** | **YES** | `phase1_legacy_prod_baseline.sql` + migrations | **VERIFIED COMPLETE** |
| **Debug Build** | **YES** | `./gradlew :app:assembleDebug` | **VERIFIED COMPLETE** |
| **Staging Build** | **NO** | `./gradlew :app:assembleStaging` | **HIGH** (Staging build validation omitted from CI workflow) |
| **Release AAB Bundle** | **YES** | `./gradlew :app:bundleRelease` | **VERIFIED COMPLETE** |
| **Android Lint** | **YES** | `./gradlew :app:lintDebug :app:lintRelease` | **VERIFIED COMPLETE** |
| **KtLint & Detekt Analysis** | **NO (`origin/main`)** | `./gradlew ktlintCheck detekt` | **HIGH** (Present on side branch `fix/phase-p2`, missing from `origin/main`) |
| **OWASP Dependency Check** | **NO (`origin/main`)** | `./gradlew dependencyCheckAnalyze` | **MEDIUM** (Missing NVD API key binding in `android-and-deno-ci.yml` on `main`) |
| **Artifact Signature Verification**| **NO** | `apksigner verify -v` | **MEDIUM** (Release AAB is built, but signature verification step is not asserted) |

---

## 3. Workflow Security & Job Scoping Analysis

- **Workflow Permissions:** `.github/workflows/android-and-deno-ci.yml` declares top-level `permissions: contents: read`. However, explicit job-level permission blocks are missing on individual jobs on `origin/main`.
- **Secret Echoing:** Inspection of all workflow steps confirms secrets (`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, `RELEASE_KEYSTORE_BASE64`) are never printed or echoed to stdout.
- **Unreliable Dependencies:**
  - `reactivecircus/android-emulator-runner@v2` uses API level 34 on GitHub-hosted Ubuntu runners. KVM acceleration rule (`99-kvm4all.rules`) is correctly configured.
  - OWASP Dependency Check requires an `NVD_API_KEY` secret in GitHub Repository Secrets to avoid NVD API rate-limiting delays.
