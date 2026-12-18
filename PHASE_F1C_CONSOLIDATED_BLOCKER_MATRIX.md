# Phase F1-C: Consolidated Blocker & Finding Matrix

**Audit Branch:** `phase-f1c-audit-consolidation`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  

---

## 1. Consolidated Master Finding Table

| Priority | Finding ID | F1-A / F1-B ID | Affected Component | Description & Verified Evidence | Production Impact | Required Remediation | Workstream | Dashboard Req? | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :---: | :---: |
| **P0** | **P0-01** | F1A: B-01 | `app/build.gradle.kts`, Manifest | `applicationId = "com.example.learnhub"` in `app/build.gradle.kts`. | Google Play Console rejects `com.example.*` package names. | Migrate package to `com.roshanitechnologies.learnhub`. | **F2.1** | No | Open |
| **P0** | **P0-02** | F1A: B-02 / F1B: H-01 | Git Repository / `main` | `origin/main` lacks unmerged security fixes, CI checks, and restored docs sitting on side branches. | Production builds on `main` lack security fixes and crash reporting. | Merge verified side branches into `main`. | **F2.2** | No | Open |
| **P0** | **P0-03** | F1A: H-01 | `app/build.gradle.kts` | `ksFile.exists()` evaluates `true` for local `release.keystore`, risking CI signing with test key. | Release AAB signed with developer testing key instead of failing. | Require explicit `RELEASE_KEYSTORE_BASE64` secret in CI for signing. | **F2.3** | No | Open |
| **P0** | **P0-04** | F1B: B-01 | Supabase Auth Settings | Custom SMTP server not configured in Supabase Auth settings. | Email OTP delivery fails due to 3 emails/hour default rate limit. | Configure Custom SMTP (Resend/SendGrid) in Supabase Dashboard. | **F2.4** | **YES** | Open |
| **P0** | **P0-05** | F1B: B-02 | Supabase Auth / Google Cloud | Google OAuth Android Client ID and SHA fingerprints not registered. | Google Sign-In triggers error 400/403 on client devices. | Register Android Client ID & set Web Client ID/Secret in Supabase. | **F2.4** | **YES** | Open |
| **P1** | **P1-01** | F1A: H-02 | `.github/workflows/` | `android-and-deno-ci.yml` on `main` lacks `ktlintCheck`, `detekt`, and staging build steps. | PR checks fail to catch code style or staging build regressions. | Add `ktlintCheck`, `detekt`, and `:app:assembleStaging` to CI. | **F2.3** | No | Open |
| **P1** | **P1-02** | F1B: H-02 | Supabase Auth Security | HaveIBeenPwned leaked-password protection not enabled. | Users can register with known breached passwords. | Enable "Prevent use of leaked passwords" in Supabase Dashboard. | **F2.4** | **YES** | Open |
| **P1** | **P1-03** | F1B: M-01 | `LearnHubLogger.kt` | Crash reporting on `origin/main` uses `SafeCrashReporter` fallback stub. | Fatal/non-fatal crash events not sent to cloud monitoring service. | Merge `ProductionCrashReporter` from `fix/phase-p1-crash-and-docs`. | **F2.2** | No | Open |
| **P2** | **P2-01** | F1A: M-01 | `gradle/libs.versions.toml` | Outdated `coreKtx` (1.10.1) and OWASP plugin (12.1.0) on `origin/main`. | Misses framework security patches and dependency audit fixes. | Merge dependency updates from `fix/phase2-security-and-quality`. | **F2.2** | No | Open |
| **P2** | **P2-02** | F1A: M-02 | `.github/workflows/` | Job-level `permissions: contents: read` missing on individual CI jobs on `main`. | Violates zero-trust workflow permission scoping best practices. | Merge workflow permission scoping from `fix/phase2-security-and-quality`. | **F2.3** | No | Open |
| **VERIFIED** | **V-01** | F1A: V-01 | `app/build.gradle.kts` | Target SDK 37 (Android 15+) and Min SDK 26 (Android 8.0 Oreo) compliance. | Verified compliant with Play Store Target SDK rules. | Retain existing SDK configuration. | N/A | No | Verified |
| **VERIFIED** | **V-02** | F1A: V-02 | `com.example.learnhub.data` | Room v16 local database persistence and WorkManager offline sync engine. | Ensures offline-first data safety and crash recovery. | Retain existing database & sync architecture. | N/A | No | Verified |
| **VERIFIED** | **V-03** | F1A: V-03 | `auth/SecureTokenStorage.kt` | Hardware-backed AndroidKeyStore AES-256-GCM session token encryption. | Prevents session token theft from device storage. | Retain existing token cipher implementation. | N/A | No | Verified |
| **VERIFIED** | **V-04** | F1B: V-02 | `supabase/migrations/*.sql` | 100% RLS enablement across public schema and `SET search_path = ''` on RPCs. | Guarantees database-level tenant isolation. | Retain existing SQL migration suite. | N/A | No | Verified |
| **VERIFIED** | **V-05** | F1B: V-04 | `RemoteConfigManager.kt` | Dynamic remote config, maintenance kill-switch, and force-update engine. | Enables instant operational kill-switch intervention. | Retain existing remote config architecture. | N/A | No | Verified |
| **VERIFIED** | **V-06** | F1B: V-05 | `AnalyticsManager.kt` | Privacy-first opt-in analytics consent default (false) and log sanitization. | Ensures GDPR & Play Store privacy compliance. | Retain existing analytics consent model. | N/A | No | Verified |
