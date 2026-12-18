# Phase F1-A: Release Compatibility & Play Store Readiness Report

**Audit Branch:** `phase-f1a-repository-release-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Executive Summary & Readiness Verdict

LearnHub demonstrates high technical readiness with robust offline-first architecture, Room v16 schema integrity, Deno Edge Function security, and complete RLS policy enforcement.

However, **LearnHub CANNOT produce a trustworthy production release in its current state on `origin/main`** due to outstanding blockers spanning package identity, unmerged security fixes, release signing governance, and external cloud provider configurations.

---

## 2. Release Compatibility Evaluation Matrix

| Vector / Dimension | Requirement Status | Evaluation Summary |
| :--- | :---: | :--- |
| **Android API Compatibility** | **VERIFIED PASS** | `minSdk = 26` (Android 8.0 Oreo), `targetSdk = 37` (Android 15+). Exceeds Google Play Target SDK requirement (API 34+ required). |
| **Device Compatibility** | **VERIFIED PASS** | Compatible with ARM64-v8a, x86_64, phones, tablets, foldables, and landscape form factors. |
| **Package Identity** | **BLOCKER** | `origin/main` uses `applicationId = "com.example.learnhub"`. Google Play strictly rejects `com.example.*` domain package names. |
| **Code Base Parity** | **BLOCKER** | `origin/main` lacks the security fixes, CI permission scoping, dependency updates, and documentation restored in unmerged side branches. |
| **Signing Identity** | **HIGH RISK** | Production keystore `production-release.keystore` and GitHub repository secrets must be created by the repo owner. `origin/main` falls back to testing keystore `release.keystore`. |
| **Data Safety & Privacy** | **VERIFIED PASS** | Data collection limited to authentication email, user ID, assignment attachments, and opt-in sanitized logs. Data is encrypted in transit (HTTPS / TLS 1.3) and at rest (AndroidKeyStore AES-256-GCM). |
| **Reproducibility** | **VERIFIED PASS** | Deterministic Gradle builds using locked dependency versions in `gradle/libs.versions.toml`. |

---

## 3. External Prerequisites & Manual Actions Matrix

The following external items cannot be verified directly from the code repository and require action by the repository owner:

1. **Google Cloud Console OAuth Setup:**
   - Create Google OAuth 2.0 Android Client ID for package `com.roshanitechnologies.learnhub`.
   - Add production SHA-1 (`83:65:01:...`) and SHA-256 (`13:7A:8F:...`) certificate fingerprints.
   - Configure Web Client ID & Client Secret in Supabase Auth -> Providers -> Google settings.

2. **Supabase Custom SMTP Configuration:**
   - Configure custom SMTP server (Resend / SendGrid / Postmark) in Supabase Dashboard -> Authentication -> Email Settings (`noreply@roshanitechnologies.com`) to bypass the 3 emails/hour default testing limit.

3. **Supabase Leaked Password Protection:**
   - Enable HaveIBeenPwned breach database checking in Supabase Auth -> Security Settings.

4. **Production Keystore Generation & Secrets Setup:**
   - Generate permanent `production-release.keystore` using `keytool`.
   - Set `RELEASE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` in GitHub Repository Secrets.

5. **Google Play Console Account Setup:**
   - Create developer account, register package `com.roshanitechnologies.learnhub`, complete Data Safety form, and provide Privacy Policy URL (`https://roshanitechnologies.com/privacy-policy`).
