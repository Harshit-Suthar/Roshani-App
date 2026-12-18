# Phase F2.3: CI Pipeline Architecture Document

## 1. Executive Summary

Phase F2.3 refines and hardens the GitHub Actions CI pipeline ([`.github/workflows/android-and-deno-ci.yml`](file:///D:/Android_Studio/LearnHub/.github/workflows/android-and-deno-ci.yml)) on top of the Phase F2.2 integration candidate (`integration/phase-f2.2-side-branch-consolidation`).

The pipeline enforces a two-tier architecture that completely separates **Pull Request / Ordinary CI Verification** (which runs with zero secrets) from **Protected Release Artifact Bundling** (which requires verified production signing credentials).

---

## 2. Pipeline Overview & Job Hierarchy

```
                               ┌─────────────────────────────────────────┐
                               │       GitHub Actions Event Trigger      │
                               │  (push / pull_request / dispatch)      │
                               └────────────────────┬────────────────────┘
                                                    │
             ┌──────────────────────────────────────┼──────────────────────────────────────┐
             │                                      │                                      │
             ▼                                      ▼                                      ▼
┌─────────────────────────┐            ┌─────────────────────────┐            ┌─────────────────────────┐
│    deno-verification    │            │  android-build-and-     │            │ android-release-bundle  │
│                         │            │       unit-tests        │            │                         │
│ - Deno type check       │            │ - Ktlint & Detekt       │            │ - IF secrets present:   │
│ - Security unit tests   │            │ - JVM unit tests        │            │   Decode release        │
│                         │            │ - Dependency security   │            │   keystore & build      │
│ (Zero secrets required) │            │   audit                 │            │   Signed AAB + Mapping  │
└─────────────────────────┘            │ - Debug & Release Lint  │            │                         │
                                       │ - Staging Config Check  │            │ - IF secrets absent:    │
                                       │ - Debug & Staging APKs  │            │   Skipped gracefully    │
                                       │                         │            │   for PRs               │
                                       │ (Synthetic non-prod env)│            └─────────────────────────┘
                                       └────────────┬────────────┘
                                                    │
                                                    ▼
                                       ┌─────────────────────────┐
                                       │   android-instrumented- │
                                       │          tests          │
                                       │ - Emulator API 34       │
                                       │ - 103 Compose UI tests  │
                                       └─────────────────────────┘
```

---

## 3. Two-Tier Job Architecture

### Tier A: Pull Request / Ordinary CI Jobs (Zero Production Secrets Required)

Ordinary CI jobs are designed to run deterministically on every pull request, fork PR, and branch push without requiring sensitive production secrets or keystores:

1. **`deno-verification`**:
   - Executes `deno check` over all Edge Functions and shared TS modules.
   - Executes 28 security and RBAC unit tests in `crypto_test.ts`, `security_functions_test.ts`, and `phase4_admin_faculty_test.ts`.
2. **`android-build-and-unit-tests`**:
   - Uses synthetic non-production environment variables:
     ```yaml
     SUPABASE_URL: https://ci-placeholder.supabase.co
     SUPABASE_PUBLISHABLE_KEY: ci-placeholder-publishable-key
     SUPABASE_STAGING_URL: https://ci-staging-placeholder.supabase.co
     SUPABASE_STAGING_PROJECT_REF: ci-staging-placeholder
     SUPABASE_STAGING_PUBLISHABLE_KEY: ci-staging-placeholder-publishable-key
     ```
   - Executes KtLint (`:app:ktlintCheck`), Detekt (`:app:detekt`), JVM unit tests (`:app:testDebugUnitTest`), OWASP dependency audit (`:app:dependencyCheckAnalyze`), Android Lint (`:app:lintDebug :app:lintRelease`), Staging configuration validation (`:app:validateStagingConfig`), and APK compilation (`:app:assembleDebug :app:assembleStaging :app:assembleDebugAndroidTest`).
3. **`android-instrumented-tests`**:
   - Spawns an Android API 34 emulator (`Pixel 6`) with hardware KVM acceleration.
   - Executes all 103 instrumented UI and integration tests via `./gradlew :app:connectedDebugAndroidTest`.

### Tier B: Protected Release Verification (`android-release-bundle`)

Release artifact bundling is strictly separated and guarded:

- **Condition**: `if: ${{ secrets.RELEASE_KEYSTORE_BASE64 != '' }}`
- **Keystore Decoding Guard**: Validates that `secrets.RELEASE_KEYSTORE_BASE64` is non-empty and decodes to a non-zero byte `release.keystore`.
- **Fail-Closed Gradle Guard**: In `app/build.gradle.kts`, `gradle.taskGraph.whenReady` checks that if a release build task (`bundleRelease` / `assembleRelease`) is invoked without valid signing properties, the build immediately aborts with an `IllegalStateException`.
- **Outcome**: Fork PRs and ordinary feature PRs skip the release job gracefully without breaking CI checks, while any actual release attempt without valid signing credentials fails closed.

---

## 4. Staging Isolation & Synthetic Environment Rules

The staging build validation task (`:app:validateStagingConfig`) enforces strict environment boundary checks during CI runs:

- **Matching Reference Rule**: `SUPABASE_STAGING_PROJECT_REF` must match the host of `SUPABASE_STAGING_URL`.
- **Production Isolation**: Rejects any build where `SUPABASE_STAGING_PROJECT_REF` equals `kwglzrrtjukqjdwzcprn` (Production project reference).
- **Secret Key Prevention**: Rejects any key starting with `sb_secret_*`.
- **Live Environment Protection**: Validation operates entirely in-memory during Gradle configuration and build evaluation without making HTTP network calls or contacting live Supabase databases.
