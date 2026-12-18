# Phase F1-B: Comprehensive Finding & Blocker Matrix

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Finding & Blocker Matrix Summary

| Finding ID | Severity | Affected Component / File | Description & Production Impact | Remediation Scope |
| :--- | :--- | :--- | :--- | :---: |
| **B-01** | **BLOCKER** | Supabase Auth Dashboard -> Email Settings | Custom SMTP server is not configured. Default Supabase limit (3 emails/hour) restricts OTP email delivery in production. | Dashboard Access |
| **B-02** | **BLOCKER** | Supabase Auth Dashboard / Google Cloud Console | Google OAuth Android Client ID (`com.roshanitechnologies.learnhub` with SHA fingerprints) and Web Client ID/Secret not configured. | Dashboard Access |
| **H-01** | **HIGH** | Git Repository (`origin/main` vs `origin/fix/*`) | `origin/main` lacks unmerged `ProductionCrashReporter` and restored technical reference docs sitting on side branches. | Repository Change |
| **H-02** | **HIGH** | Supabase Auth Dashboard -> Security Settings | Leaked-password protection (HaveIBeenPwned database check) is not enabled. | Dashboard Access |
| **M-01** | **MEDIUM** | `app/src/main/java/.../LearnHubLogger.kt` | Crash reporting on `origin/main` uses `SafeCrashReporter` fallback stub and is not connected to an external cloud service. | Repository Change |
| **V-01** | **VERIFIED COMPLETE** | `app/build.gradle.kts`, `SupabaseEnvironment.kt` | Supabase environment separation & fail-closed staging/production isolation. Zero service-role key client exposure. | Verified Complete |
| **V-02** | **VERIFIED COMPLETE** | `supabase/migrations/*.sql` | 100% RLS enablement across public schema, least-privilege column grants, and `SET search_path = ''` on SECURITY DEFINER functions. | Verified Complete |
| **V-03** | **VERIFIED COMPLETE** | `auth/SecureTokenStorage.kt` | Hardware-backed AndroidKeyStore AES-256-GCM session token encryption with AAD binding. | Verified Complete |
| **V-04** | **VERIFIED COMPLETE** | `RemoteConfigManager.kt`, `20261221000001_app_remote_config.sql` | Dynamic remote configuration, maintenance kill-switch, force update engine, and fail-safe local disk caching. | Verified Complete |
| **V-05** | **VERIFIED COMPLETE** | `observability/AnalyticsManager.kt` | Privacy-first opt-in analytics consent default (false) and log parameter sanitization. | Verified Complete |

---

## 2. Detailed Blocker & Finding Specifications

### Finding B-01: Custom SMTP Not Configured in Supabase Auth
- **Severity:** **BLOCKER**
- **Affected Setting:** Supabase Dashboard -> Authentication -> Email Settings.
- **Evidence:** Supabase default email service is active, which restricts email delivery to 3 emails/hour for testing.
- **Production Impact:** End users will experience delivery failures and 429 rate limit errors during OTP signup and login.
- **Recommended Remediation:** Configure Custom SMTP server (Resend / SendGrid / Postmark) in Supabase Dashboard with sender email `noreply@roshanitechnologies.com`.
- **Required Verification:** Interactive OTP signup and login email delivery test in staging.
- **Remediation Scope:** Dashboard Access.

---

### Finding B-02: Google OAuth Credentials Pending Configuration
- **Severity:** **BLOCKER**
- **Affected Setting:** Google Cloud Console Credentials & Supabase Auth -> Providers -> Google.
- **Evidence:** Documentation in `PLAY_STORE_CHECKLIST.md` outlines registration requirements, but credentials are pending configuration in Google Cloud Console and Supabase Dashboard.
- **Production Impact:** Google Sign-In button triggers error 400/403 or fails during OAuth PKCE exchange.
- **Recommended Remediation:** Create Google OAuth 2.0 Android Client ID for package `com.roshanitechnologies.learnhub` with SHA-1 (`83:65:01:...`) and SHA-256 (`13:7A:8F:...`) fingerprints, and set Web Client ID/Secret in Supabase Dashboard.
- **Required Verification:** Interactive Google Sign-In test on Android device.
- **Remediation Scope:** Dashboard Access.

---

### Finding H-01: Unmerged Crash Reporting & Operational Docs
- **Severity:** **HIGH**
- **Affected Component:** Git Repository (`origin/main` vs `origin/fix/phase-p1-crash-and-docs`).
- **Evidence:** `origin/main` commit `1e7df6d` lacks `ProductionCrashReporter` and technical reference docs present on `origin/fix/phase-p1-crash-and-docs` (`c3b8116`).
- **Production Impact:** Main branch relies on no-op crash reporter stub and lacks operational technical references.
- **Recommended Remediation:** Merge verified side branch `fix/phase-p1-crash-and-docs` into `main`.
- **Required Verification:** `./gradlew testDebugUnitTest` and PR verification.
- **Remediation Scope:** Repository Change.

---

### Finding H-02: Leaked Password Protection Disabled
- **Severity:** **HIGH**
- **Affected Setting:** Supabase Dashboard -> Authentication -> Security Settings.
- **Evidence:** Security settings check indicates HaveIBeenPwned breach protection is pending manual enablement.
- **Production Impact:** Users can sign up with compromised passwords known to public breach databases.
- **Recommended Remediation:** Enable "Prevent use of leaked passwords" in Supabase Auth Security Settings.
- **Required Verification:** Attempt signup with known breached password (e.g. `password123`) and verify rejection.
- **Remediation Scope:** Dashboard Access.
