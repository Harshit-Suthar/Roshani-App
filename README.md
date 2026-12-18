# Roshani Technologies - LearnHub Android Application

LearnHub is a production-ready, offline-first Android learning management system (LMS) app built with Jetpack Compose, Room Database, WorkManager, and Supabase Backend.

## 🚀 Key Features

* **Authentication & RBAC:** Secure email/OTP sign-in, Google OAuth PKCE authentication, and role-based access control (Admin, Faculty, Student, Reviewer).
* **Course Catalogue & Curriculum:** Browse courses, view structured course sections, stream video lessons (Media3 ExoPlayer), and complete practice assignments.
* **Offline-First Synchronization:** Room v16 local database persistence with WorkManager background synchronization queue and conflict-resolution engine.
* **Private Storage & File Management:** Secure uploading and downloading of course resources and student assignment attachments via private Supabase Storage buckets.
* **Security & Release Hardening:**
  - Hardware-backed Android KeyStore AES-256-GCM session encryption.
  - Certificate pinning for `*.supabase.co` endpoints (`network_security_config.xml`).
  - R8 minification, resource shrinking, and ProGuard obfuscation rules.
  - Strict release signing governance (`keystore.properties`).
  - Privacy-first opt-in analytics and sanitized structured logging.

## 🛠️ Architecture & Tech Stack

* **Language:** Kotlin 2.2+
* **UI Toolkit:** Jetpack Compose (Material 3)
* **Architecture:** Unidirectional Data Flow (UDF), MVVM, Repository Pattern
* **Local Database:** Room 2.8.5 (Schema v16)
* **Background Processing:** WorkManager 2.12.0
* **Media Playback:** AndroidX Media3 ExoPlayer 1.9.0
* **Backend:** Supabase (PostgREST, Auth, Private Storage, Edge Functions)

## 📋 Build Variants

* **Debug (`:app:assembleDebug`):** Development build with StrictMode, LeakCanary 2.14, and local emulator fallback configuration.
* **Staging (`:app:assembleStaging`):** Validated against Supabase Staging environment (`jnkvtexlalmgmgmjnvec`).
* **Release (`:app:bundleRelease`):** Production release AAB with R8 obfuscation and strict signing verification.

## 🧪 Testing & Verification

```bash
# Run JVM Unit Tests (89 tests passing)
./gradlew :app:testDebugUnitTest

# Run Android Lint
./gradlew :app:lintDebug :app:lintRelease

# Run Dependency Audit
./gradlew :app:auditDependencies

# Build Release Android App Bundle (AAB)
./gradlew :app:bundleRelease
```

## 📖 Operational Documentation

* [Signing & Keystore Governance](docs/SIGNING.md)
* [Rollback, Hotfix & Kill-Switch SOP](docs/ROLLBACK_HOTFIX.md)
* [Play Store Pre-Launch Checklist](docs/PLAY_STORE_CHECKLIST.md)

## 📄 License
Copyright © 2026 Roshani Technologies. All rights reserved.
