# Phase F2.2: Unresolved Technical & Release Governance Blockers

## 1. Overview & Operational Scope

This document details the remaining technical, operational, and governance items that must be resolved prior to cut of a production release candidate (Phase F3). None of these items block the completion of Phase F2.2 integration testing, but they represent required setup for Google Play production deployment.

---

## 2. Technical Blockers & Release Governance Analysis

### A. Crashlytics External Backend Dependency
- **Current State**: `ProductionCrashReporter` is fully implemented in Kotlin with thread-safe breadcrumb buffering, exception recording, PII/JWT sanitization, and consent toggling. It dispatches to `com.google.firebase.crashlytics.FirebaseCrashlytics` via reflection. If the SDK is absent, it falls back safely to in-memory logging.
- **Blocker Summary**: The `com.google.firebase:firebase-crashlytics` Gradle dependency, Google Services plugin, and `google-services.json` configuration file are NOT currently present in `app/build.gradle.kts` or the repository. External crash event dispatching to a live Firebase console is currently inactive.
- **Action Required for Production**:
  1. Register the application in Firebase Console.
  2. Add `google-services.json` to secure CI secrets.
  3. Add `alias(libs.plugins.google.services)` and `implementation("com.google.firebase:firebase-crashlytics-ktx")` to `app/build.gradle.kts`.
  4. Document the privacy policy implications of Firebase Crashlytics collection in user-facing disclosures.

### B. Production Release Signing Credentials
- **Current State**: Release build task guard in `app/build.gradle.kts` throws an `IllegalStateException` if `assembleRelease` or `bundleRelease` is executed without valid signing properties in `keystore.properties` or environment variables. This prevents release builds from silently using developer debug keystores.
- **Blocker Summary**: A production upload keystore (`release.keystore`) is not committed in tracked git repository (properly ignored in `.gitignore`).
- **Action Required for Production**:
  1. Provision a production upload keystore securely in GitHub Actions Secrets (`RELEASE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
  2. Verify SHA-1 and SHA-256 certificate fingerprints against Google Play Console App Signing configuration before submitting release AABs.

### C. Application Package Identity & Governance
- **Current State**: Application package identity remains `namespace = "com.example.learnhub"` and `applicationId = "com.example.learnhub"`.
- **Blocker Summary**: The `com.example.*` prefix is reserved for examples and sample projects.
- **Governance Decision & Action Required**:
  1. Creating a production Google Play Console application listing under `com.example.learnhub` or migrating to a custom domain identity (e.g. `com.roshani.learnhub`).
  2. Changing `applicationId` requires creating a new Play Console application listing, setting up OAuth client IDs, and updating Supabase redirect URIs.
  3. This decision remains a pending release-governance item requiring explicit Play Console account owner verification.

### D. Live Staging Environment Environment File
- **Current State**: `validateStagingConfig` Gradle task enforces HTTPS URLs and prohibits production project references or secret keys in staging APK builds.
- **Blocker Summary**: Local `.env.staging` is ignored in `.gitignore`.
- **Action Required**: Developers or CI runners assembling staging builds must copy `.env.staging.example` to `.env.staging` or export `SUPABASE_STAGING_URL`, `SUPABASE_STAGING_PROJECT_REF`, and `SUPABASE_STAGING_PUBLISHABLE_KEY`.

---

## 3. Summary of Governance Status

| Item | Technical Status | Production Readiness | Primary Owner |
| :--- | :--- | :--- | :--- |
| **Crashlytics Backend** | In-Memory Fallback Active | Requires SDK + `google-services.json` | Mobile Lead |
| **Release Signing** | Fail-Closed Guard Active | Requires GitHub Secret Provisioning | DevOps / Release Lead |
| **Package Identity** | Preserved (`com.example.learnhub`) | Pending Play Console Verification | Product / Governance |
| **Staging Environment** | Guard Task Active | Requires `.env.staging` export | Developer / CI |
