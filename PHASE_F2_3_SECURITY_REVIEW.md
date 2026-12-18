# Phase F2.3: Security & Permission Review Document

## 1. Overview & Security Objectives

This document provides a security audit of the GitHub Actions CI pipeline ([`.github/workflows/android-and-deno-ci.yml`](file:///D:/Android_Studio/LearnHub/.github/workflows/android-and-deno-ci.yml)), Gradle build configuration ([`app/build.gradle.kts`](file:///D:/Android_Studio/LearnHub/app/build.gradle.kts)), and environment isolation rules in `fix/phase-f2.3-ci-verification`.

---

## 2. GitHub Actions Workflow Security Audit

### A. Least-Privilege Job Permissions
- **Global & Job-Level Declaration**: Every job in `android-and-deno-ci.yml` explicitly sets:
  ```yaml
  permissions:
    contents: read
  ```
- **Impact**: The default `GITHUB_TOKEN` issued to workflow runners is restricted to read-only repository access. Runners cannot push code, modify repository settings, or alter pull request comments without explicit scope overrides.

### B. Secret Isolation & Fork Pull Request Safety
- **Fork Safety**: GitHub Actions automatically restricts repository secrets from being exposed to pull requests originating from forks (`pull_request` events from external forks receive empty secret contexts).
- **Graceful Skipping**: The `android-release-bundle` job uses `if: ${{ secrets.RELEASE_KEYSTORE_BASE64 != '' }}`. When a fork PR or standard PR runs without secrets, the job is cleanly skipped rather than causing a pipeline failure or leaking secret evaluation errors.
- **Ordinary CI Isolation**: The verification jobs (`deno-verification`, `android-build-and-unit-tests`, `android-instrumented-tests`) use synthetic placeholder strings (`ci-placeholder.supabase.co`, `ci-staging-placeholder.supabase.co`) and do not access production secrets.

### C. Concurrency & Runner Cancellation
- **Configuration**:
  ```yaml
  concurrency:
    group: android-deno-${{ github.workflow }}-${{ github.ref }}
    cancel-in-progress: true
  ```
- **Security Impact**: Rapid consecutive pushes automatically cancel superseded build jobs, preventing resource exhaustion and race conditions in artifact output directories.

---

## 3. Release Signing Security & Fail-Closed Guards

### A. Gradle Task-Graph Guard (`app/build.gradle.kts`)
- **Implementation**:
  ```kotlin
  gradle.taskGraph.whenReady {
      val hasReleaseBuildTask = hasTask(":app:assembleRelease") ||
          hasTask(":app:bundleRelease") ||
          hasTask("assembleRelease") ||
          hasTask("bundleRelease")
      if (hasReleaseBuildTask && !isReleaseSigningConfigured) {
          throw IllegalStateException(
              "RELEASE BUILD ERROR: Signing properties or keystore file are missing. " +
                  "Release builds require valid signing credentials and will not fall back to debug signing."
          )
      }
  }
  ```
- **Security Guarantee**: Release builds cannot fall back to debug keys. Attempting to assemble a release AAB/APK without valid keystore properties throws an `IllegalStateException` during task execution planning.

### B. Credential Exposure Prevention
- **Git Ignore**: Keystore files (`*.keystore`, `*.jks`), key properties (`keystore.properties`, `release.properties`), local environment files (`.env`, `.env.staging`), and Google Services files (`google-services.json`) are ignored in `.gitignore`.
- **Log Masking**: GitHub Secrets are automatically masked in build logs. No raw signing passwords or base64 keys are echoed during execution.

---

## 4. Staging Isolation & Environment Safety

### A. Safety Guard (`validateStagingConfig`)
- **Checks**:
  1. Rejects production project reference `kwglzrrtjukqjdwzcprn`.
  2. Rejects backend service-role secret keys (`sb_secret_*`).
  3. Ensures HTTPS protocol for Supabase URLs.
  4. Requires `SUPABASE_STAGING_PROJECT_REF` to match the URL hostname.
- **Verification**: Verified locally that attempting to pass production credentials to `validateStagingConfig` triggers a `CRITICAL SAFETY BLOCK` or `SECURITY BLOCK` build failure.
