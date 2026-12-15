# Phase B.3 — Environment Separation & Fail-Closed Guardrails

## 1. Environment Matrix

| Environment | Android Build Variant | Config File (git-ignored) | Template (tracked) | `BuildConfig.APP_ENV` | `applicationId` | Allowed Project Ref |
|---|---|---|---|---|---|---|
| **Production** *(default, unchanged)* | `debug` / `release` | `.env` | `.env.example` | `"production"` (auto-detected `"local"` if URL uses `localhost`/`10.0.2.2`/`127.0.0.1`) | `com.example.learnhub` | `kwglzrrtjukqjdwzcprn` (or local emulator URL) |
| **Local Supabase** | `debug` | `.env` (or override env vars) | `.env.example` | `"local"` | `com.example.learnhub` | Empty / local host |
| **Staging** *(new)* | `staging` | `.env.staging` (fallback: `SUPABASE_STAGING_*` env vars) | `.env.staging.example` | `"staging"` | `com.example.learnhub.staging` *(side-by-side install)* | **Any valid HTTPS `<ref>.supabase.co` EXCEPT `kwglzrrtjukqjdwzcprn`** |

> Because `staging` uses `applicationIdSuffix = ".staging"` and `versionNameSuffix = "-staging"`, the staging APK installs side-by-side with the default app with isolated Room DB, DataStore, and Android Keystore session storage — preventing cross-environment data contamination.

## 2. Fail-Closed Enforcement Layers

### Layer 1 — Build-Time Gradle Guard (`app/build.gradle.kts`)
- New lazy task `:app:validateStagingConfig` attached to `preStagingBuild` only (never impacts `debug`, `release`, `testDebugUnitTest`, `lintDebug`, or IDE sync).
- Reads `.env.staging` ONLY (never falls back to root `.env`).
- **Build fails immediately** if:
  1. Forbidden backend secret keys appear in `.env.staging`: `SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `TOKEN_ENCRYPTION_KEYRING`, `CSRF_HMAC_SECRET`, `GOOGLE_OAUTH_CLIENT_SECRET`.
  2. `SUPABASE_PROJECT_REF`, `SUPABASE_URL`, or `SUPABASE_PUBLISHABLE_KEY` is blank.
  3. `SUPABASE_PROJECT_REF` or `SUPABASE_URL` contains `kwglzrrtjukqjdwzcprn` (`CRITICAL SAFETY BLOCK`).
  4. `SUPABASE_URL` is not valid HTTPS.
  5. `SUPABASE_URL` host does not equal `<SUPABASE_PROJECT_REF>.supabase.co`.
  6. `SUPABASE_PUBLISHABLE_KEY` begins with `sb_secret_` (`SECURITY BLOCK`).

### Layer 2 — Runtime Kotlin Guard (`SupabaseEnvironment.kt`)
- Enforced at client initialization in:
  - `SupabaseClientProvider.kt`
  - `SupabaseAdminManagementGateway` (`AdminBackendClient.kt`)
  - `SupabaseEdgeSecurityService` (`BackendSecurityClient.kt`)
- Throws `IllegalStateException` (or returns `BackendCallResult.Unavailable` in HTTP gateways) if staging config is missing, non-HTTPS, mismatched host/ref, references `kwglzrrtjukqjdwzcprn`, or starts with `sb_secret_`.
- Covered by 6 unit tests in `app/src/test/java/com/example/learnhub/SupabaseEnvironmentTest.kt` (`6/6` passed).

### Layer 3 — Git Hygiene (`.gitignore`)
- `.env` and `.env.*` (including `.env.staging`, `supabase/.env`, `supabase/.env.staging`) are ignored by Git.
- Only credential-free templates are tracked: `.env.example`, `.env.staging.example`, `supabase/.env.example`, `supabase/.env.staging.example`.
- `supabase/.temp/` remains ignored by Git.

## 3. Verified Fail-Closed Behavior (Executed Locally)

| Test Case | Result |
|---|---|
| `:app:validateStagingConfig` with no `.env.staging` / env vars | `BUILD FAILED` — `Staging configuration incomplete.` (`exit 1`) |
| `:app:validateStagingConfig` with `SUPABASE_STAGING_PROJECT_REF=kwglzrrtjukqjdwzcprn` | `BUILD FAILED` — `CRITICAL SAFETY BLOCK: Staging build refused to target production project 'kwglzrrtjukqjdwzcprn'.` (`exit 1`) |
| `:app:validateStagingConfig` with `SUPABASE_STAGING_PUBLISHABLE_KEY=sb_secret_fake` | `BUILD FAILED` — `SECURITY BLOCK: Refusing to embed a secret key ('sb_secret_*') into the Android staging APK.` (`exit 1`) |

## 4. How Developers Switch Environments Safely

- **Default / Production read-only:** Keep root `.env` untouched; build `debug` / `release` (`.\gradlew.bat :app:assembleDebug`).
- **Staging:**
  1. Copy `.env.staging.example` → `.env.staging` (git-ignored) and fill in the staging ref, HTTPS URL, and publishable key.
  2. Build with `.\gradlew.bat :app:assembleStaging` (runs `:app:validateStagingConfig` automatically).
  3. Install `app/build/outputs/apk/staging/app-staging.apk` (`com.example.learnhub.staging`).
- **Verify connected environment:** Check `BuildConfig.APP_ENV == "staging"`, `BuildConfig.SUPABASE_PROJECT_REF != "kwglzrrtjukqjdwzcprn"`, and Android package name `com.example.learnhub.staging`.
- **Local Supabase (when Docker is available):** Set `SUPABASE_URL=http://10.0.2.2:54321` in local `.env`; `APP_ENV` auto-resolves to `"local"`.
- **Backend CLI warning:** `supabase/.temp/project-ref` currently points to **production** (`kwglzrrtjukqjdwzcprn`). Always pass explicit `--project-ref <STAGING_PROJECT_REF>` and never run remote commands without verifying the ref is not `kwglzrrtjukqjdwzcprn`.
