# LearnHub System Architecture & Module Technical Reference

## 1. Overview & Architectural Goals

LearnHub is an enterprise offline-first Learning Management System (LMS) Android application built with Jetpack Compose, Room Database, WorkManager, and a Supabase backend (PostgREST, Auth, Private Storage, and Edge Functions).

```
┌─────────────────────────────────────────────────────────────┐
│                 Android Application Layer                   │
│   Jetpack Compose UI   │   MVVM & Flow   │  Room v16 Cache  │
└──────────────────────────────┬──────────────────────────────┘
                               │ HTTPS / REST / Storage APIs
┌──────────────────────────────▼──────────────────────────────┐
│                  Supabase Cloud Layer                       │
│  PostgreSQL (RLS Policies)  │  Auth Engine  │ Private Storage │
└──────────────────────────────┬──────────────────────────────┘
                               │ Privileged API Triggers
┌──────────────────────────────▼──────────────────────────────┐
│              Supabase Edge Functions (Deno)                 │
│  auth-login-guard  │  admin-management  │  auth-token-session│
└─────────────────────────────────────────────────────────────┘
```

---

## 2. Android Module & Package Responsibilities

The `:app` module follows Clean Architecture principles with Unidirectional Data Flow (UDF):

| Package | Primary Responsibility |
| :--- | :--- |
| `com.example.learnhub` | Root Activity (`MainActivity`), Application class (`LearnHubApplication`), and global Compose routing. |
| `com.example.learnhub.admin` | Administrator & Faculty management workspace, dashboards, course assignments, and user management UI/ViewModels. |
| `com.example.learnhub.auth` | Hardware-backed Android KeyStore AES-256-GCM token encryption (`AndroidKeyStoreTokenCipher`), session manager, CSRF state verification, and OAuth PKCE handlers. |
| `com.example.learnhub.config` | Remote configuration manager, local disk caching (`SharedPreferences`), maintenance mode, and force update evaluation. |
| `com.example.learnhub.data` | Room v16 local database (`LearnHubDatabase`), DAOs, data entities, and repository interfaces. |
| `com.example.learnhub.files` | Private storage file transfer gateway, upload/download progress tracking, and WorkManager background file transfer workers. |
| `com.example.learnhub.lms` | Course catalogue, curriculum seeder, section/lesson detail screens, Media3 ExoPlayer video streaming, and quiz grading logic. |
| `com.example.learnhub.observability` | Structured release-safe logging (`LearnHubLogger`), `ProductionCrashReporter` with thread-safe breadcrumb buffering, and privacy-first consent tracking (`AnalyticsManager`). |
| `com.example.learnhub.sync` | Offline-first sync engine, background WorkManager sync queue, `SyncOperationDao`, and conflict-resolution engine. |
| `com.example.learnhub.ui` | Material 3 themes (`Roshani Theme`), brand components, status screens (`MaintenanceModeScreen`, `ForceUpdateScreen`), and common Compose components. |

---

## 3. Data & State Flow Architecture

```
User Action ──> Compose UI ──> ViewModel ──> Repository ──> Room DAO (Local First)
                                  │                              │
                                  ▼                              ▼
                             Sync Engine ───────────────> WorkManager Queue
                                  │                              │
                                  ▼                              ▼
                            Supabase Client ──────────> Edge Functions / DB
```

1. **Unidirectional Data Flow (UDF):** UI components consume immutable `StateFlow` states from ViewModels and trigger user actions as intent callbacks.
2. **Offline-First Persistence:** Writes execute locally against Room v16 immediately, allowing offline usability. WorkManager enqueues sync operations with client request UUID idempotency keys for backend synchronization.
3. **Hardware-Backed Session Security:** User authentication refresh tokens are encrypted using AES-256-GCM keys stored in Android KeyStore before disk persistence.

---

## 4. Security Boundaries & Infrastructure Security

- **Network Security Config:** TLS certificate pinning for `*.supabase.co` (`network_security_config.xml`). Cleartext HTTP traffic disabled.
- **R8 Obfuscation & Resource Shrinking:** Release builds enable R8 minification, resource shrinking, and ProGuard keep rules (`proguard-rules.pro`).
- **Data Safety:** `allowBackup="false"`, sensitive logging redacted in release builds, opt-in privacy consent for analytics/crash reporting.
