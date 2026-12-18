# LearnHub Release Build Manual Smoke Test Checklist

> [!NOTE]
> **VERIFICATION STATUS: UNVERIFIED (Manual Hardware / Interactive Emulator Test Required)**
> While automated unit and instrumented tests pass 100% on debug builds and `:app:assembleRelease` compiles with R8 minification, interactive runtime smoke testing on a signed release APK (`app-release.apk`) must be manually executed using this checklist prior to Google Play Store submission.

## 1. Test Environment Setup
- **Target APK:** `app/build.gradle.kts` -> `release` variant (`app-release.apk` / `app-release.aab`)
- **Minification:** R8 Code Obfuscation & Resource Shrinking ENABLED
- **Signing:** Verified via `apksigner verify -v app/build/outputs/apk/release/app-release.apk`

---

## 2. Core User Flow Smoke Test Matrix

| Flow # | Verification Flow | Key Operations & Expectations | Status |
| :--- | :--- | :--- | :--- |
| **1. Authentication** | User Login & Registration | Input email/password, submit. Verify reflection/serialization does not crash `SupabaseAuthBackendGateway` or `EncryptedSessionManager`. | **UNVERIFIED** |
| **2. Course Catalogue** | Course List Rendering | Open Catalogue tab. Verify Room v16 database deserialization and Compose UI rendering without R8 field stripping crashes. | **UNVERIFIED** |
| **3. Curriculum Navigation** | Section & Lesson Detail | Open course curriculum, navigate to video/text lesson. Verify `Media3 ExoPlayer` initializes without missing native symbol crashes. | **UNVERIFIED** |
| **4. Assignment Submission** | PDF Attachment Upload | Select PDF file, stage attachment, click Submit. Verify `FileTransferManager` and `WorkManager` background upload worker execute cleanly. | **UNVERIFIED** |
| **5. Remote Config & Flags** | Maintenance & Force Update | Trigger maintenance mode flag. Verify `MaintenanceModeScreen` renders without class obfuscation layout failures. | **UNVERIFIED** |
| **6. Privacy & Analytics** | Opt-In Consent Toggle | Open Profile screen, toggle "Share Anonymous Usage Analytics". Verify preference saves and `AnalyticsManager` updates state. | **UNVERIFIED** |

---

## 3. Post-Smoke Test Execution SOP
If any flow crashes during manual release testing:
1. Obtain logcat stack trace via `adb logcat -b crash` or `adb logcat | grep -i learnhub`.
2. De-obfuscate stack trace using R8 mapping file:
   ```bash
   retrace app/build/outputs/mapping/release/mapping.txt crash_stacktrace.txt
   ```
3. Add missing class or member keep rule to `app/proguard-rules.pro`.
