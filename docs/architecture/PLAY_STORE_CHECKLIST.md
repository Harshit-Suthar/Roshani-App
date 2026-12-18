# LearnHub Google Play Store Pre-Launch & Compliance Checklist

## 1. Application ID & Package Name Migration SOP

> [!IMPORTANT]
> **Play Store Domain Rejection Notice:**
> The current package name `com.example.learnhub` is strictly prohibited on Google Play Store.
> Before uploading to Google Play Console, execute the following package migration steps.

### 1.1 Package Name & Build Config
* **Target Package Name:** `com.roshanitechnologies.learnhub`
* **Gradle Update:** Set `applicationId = "com.roshanitechnologies.learnhub"` in `app/build.gradle.kts`.
* **Manifest Deep Link Scheme:** Update `android:host="auth-callback"` data filter in `AndroidManifest.xml`.

### 1.2 Google OAuth 2.0 Android Client Configuration
When migrating the `applicationId` from `com.example.learnhub` to `com.roshanitechnologies.learnhub`, a **NEW** Google OAuth 2.0 Android Client must be registered in Google Cloud Console:

1. Open [Google Cloud Console Credentials](https://console.cloud.google.com/apis/credentials).
2. Create an **OAuth 2.0 Client ID** with Application Type: **Android**.
3. **Package Name:** `com.roshanitechnologies.learnhub`
4. **Release SHA-1 Fingerprint:** `83:65:01:C1:5F:6D:21:02:7D:BD:FA:E2:B3:91:C1:E0:72:4A:19:26`
5. **Release SHA-256 Fingerprint:** `13:7A:8F:51:81:18:68:A9:3A:43:75:18:53:7F:23:34:EB:D1:53:86:BB:D2:F5:AE:7D:39:B7:81:AA:D7:4D:33`
6. **Supabase Auth Configuration:** Add the generated Client ID and Client Secret to Supabase Auth -> Providers -> Google settings.

---

## 2. Google Play Data Safety Form Declarations

| Data Category | Specific Data Type | Collected | Shared | Purpose | Security & Encryption |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Personal Info** | Email Address | Yes | No | Account Authentication & Identification | Encrypted in Transit (HTTPS / TLS 1.3) |
| **Personal Info** | User ID / Name | Yes | No | Role-Based Access Control (RBAC) | Encrypted at Rest (Android KeyStore AES-256-GCM) |
| **Files & Docs** | Assignment Submissions | Yes | No | LMS Learning & Course Assessment | Stored in Private Supabase Storage (`public = false`) |
| **App Performance**| Non-Fatal Crash Logs | Opt-in | No | Diagnostics & Reliability Improvement | Sanitized of Bearer Tokens, Passwords, & PII |

---

## 3. Privacy Policy & External Governance Requirements
- [ ] **Privacy Policy URL Required:** Provide `<PRIVACY_POLICY_URL>` (e.g. `https://roshanitechnologies.com/privacy-policy`) in Google Play Console.
- [ ] **Account Deletion Link:** Direct in-app or web link for users to request deletion of their account data.

---

## 4. Visual Assets, Adaptive Icons & Accessibility

- [x] **Adaptive Launcher Icon:** Configured with `<background>`, `<foreground>`, and `<monochrome>` layers in `ic_launcher.xml` and `ic_launcher_round.xml` for Android 13+ themed icons.
- [x] **Target SDK 37 Compliance:** `compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`.
- [x] **Touch Targets:** All primary interactive buttons, text fields, and list items maintain a minimum target size of 48dp x 48dp.
- [x] **R8 Minification & Mapping:** Release AAB built with R8 minification enabled; `mapping.txt` archived for de-obfuscating crash stack traces.
