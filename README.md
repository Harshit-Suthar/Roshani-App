# Roshani Technologies - LearnHub Android Application

LearnHub is a production-ready, offline-first Android learning management system (LMS) app built with Jetpack Compose, Room Database, WorkManager, and a Supabase backend.

---

## 📱 What the App Does

LearnHub allows students, faculty, and administrators to interact with course materials, announcements, assignments, quizzes, and user profiles.

* **Authentication & RBAC:** Email/OTP authentication, Google OAuth PKCE, and role-based access control (Admin, Faculty, Student, Reviewer).
* **Course Catalogue & Curriculum:** Course browsing, structured sections, video lesson streaming (Media3 ExoPlayer), and quiz management.
* **Offline-First Sync Engine:** Local Room v16 database persistence with WorkManager background sync queue and conflict resolution.
* **Private Storage & Submissions:** Course resource downloads and assignment submission uploads via private Supabase Storage buckets.
* **Security & Governance:** Hardware-backed Android KeyStore AES-256-GCM session encryption, TLS certificate pinning for `*.supabase.co`, R8 code obfuscation, and privacy-first sanitized logging.

---

## 🏗️ Architecture Overview

The system consists of three main architecture layers:

```
┌─────────────────────────────────────────────────────────────┐
│                Android Application (Kotlin)                 │
│  Jetpack Compose UI  │  ViewModels & UDF  │  Room DB (v16)   │
└──────────────────────────────┬──────────────────────────────┘
                               │ HTTPS / REST / Realtime / Storage
┌──────────────────────────────▼──────────────────────────────┐
│                      Supabase Backend                       │
│  PostgreSQL (RLS Policies)  │  Auth & GoTrue  │  Storage    │
└──────────────────────────────┬──────────────────────────────┘
                               │ Secure API Triggers
┌──────────────────────────────▼──────────────────────────────┐
│                Supabase Edge Functions (Deno)               │
│  auth-login-guard  │  admin-management  │  auth-otp-*       │
└─────────────────────────────────────────────────────────────┘
```

1. **Android Client Layer:** Built with Kotlin, Jetpack Compose, Coroutines/Flow, Room Database, WorkManager, and Ktor/Supabase-kt SDKs.
2. **Supabase Backend Layer:** PostgreSQL database with Row Level Security (RLS), custom functions/triggers, and private Storage buckets.
3. **Edge Functions Layer:** Deno TypeScript serverless functions handling privileged operations (admin management, OTP generation, login guards, OAuth PKCE exchange) while enforcing least-privilege security boundaries.

---

## ⚙️ Prerequisites

* **JDK:** Java 17+ (Java 21 or Java 25 recommended matching Gradle daemon toolchain)
* **Android SDK:** `compileSdk = 37`, `minSdk = 26`, `targetSdk = 37`
* **Android Studio:** Android Studio Ladybug (2024.2) or newer
* **Supabase CLI:** (Optional for local backend development) `v1.x` or newer
* **Deno:** (Optional for Edge Function unit tests) `v2.x`

---

## 🚀 Setup Steps

1. **Clone the Repository:**
   ```bash
   git clone https://github.com/Harshit-Suthar/Roshani-App.git
   cd Roshani-App
   ```

2. **Configure Environment Variables:**
   - Copy the Android `.env` template:
     ```bash
     cp .env.example .env
     ```
     Edit `.env` and fill in `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY`.

   - (Optional) Copy the Staging environment template:
     ```bash
     cp .env.staging.example .env.staging
     ```

   - Copy the Backend Supabase Edge Functions `.env` template:
     ```bash
     cp supabase/.env.example supabase/.env
     ```

3. **Configure Local Keystore (For Signed Debug/Release Builds):**
   - Create `keystore.properties` in the project root:
     ```properties
     KEYSTORE_FILE=release.keystore
     KEYSTORE_PASSWORD=your_keystore_password
     KEY_ALIAS=learnhub-release
     KEY_PASSWORD=your_key_password
     ```

---

## 🛠️ How to Build and Run

```bash
# Build Android Debug APK
./gradlew :app:assembleDebug

# Build Android Staging APK
./gradlew :app:assembleStaging

# Build Production Signed Release AAB
./gradlew :app:bundleRelease

# Install Debug APK on connected device/emulator
./gradlew :app:installDebug
```

---

## 🧪 How to Run Tests & Quality Checks

```bash
# Run JVM Unit Tests
./gradlew :app:testDebugUnitTest

# Run Android Lint
./gradlew :app:lintDebug :app:lintRelease

# Run KtLint Code Style Check
./gradlew :app:ktlintCheck

# Run Detekt Static Analysis
./gradlew :app:detekt

# Run All Verification Tasks
./gradlew ktlintCheck detekt lintDebug testDebugUnitTest
```

---

## 🌿 Branching & Pull Request Workflow

* **Branch Naming Conventions:**
  - `feat/feature-name` - New feature development
  - `fix/bug-fix-name` - Bug fixes and hygiene
  - `ci/workflow-name` - CI/CD pipeline modifications
  - `docs/doc-name` - Documentation updates

* **Contribution Guidelines:**
  1. Never commit directly to `main`. Always branch off `main`.
  2. Keep commits small, logical, and well-described.
  3. Ensure all local tests and code quality checks pass before pushing.
  4. Submit a Pull Request (PR) to `main` for code review.

---

## 📄 License

Copyright © 2026 Roshani Technologies. All rights reserved.
