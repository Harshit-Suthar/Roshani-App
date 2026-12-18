# Environment Configuration Reference

## 1. Overview of Environment Files

Environment configuration is strictly separated between local developer builds, staging, and production:

| Environment File | Location | Tracked in Git? | Description |
| :--- | :--- | :---: | :--- |
| `.env.example` | Root | Yes | Template for Android `.env` with public placeholders. |
| `.env` | Root | **No (Ignored)** | Local developer public client configuration (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`). |
| `.env.staging.example` | Root | Yes | Template for Android staging `.env.staging`. |
| `.env.staging` | Root | **No (Ignored)** | Staging environment public client configuration. |
| `supabase/.env.example` | `supabase/` | Yes | Template for Supabase Edge Functions secrets. |
| `supabase/.env` | `supabase/` | **No (Ignored)** | Local Edge Functions backend secrets. |
| `keystore.properties` | Root | **No (Ignored)** | Keystore passwords and key alias credentials. |

---

## 2. Android Build Variants

Configured in `app/build.gradle.kts`:

- **`debug`:** Local development variant with StrictMode enabled, HTTP logging, and debug signing.
- **`staging`:** Staging variant with `applicationIdSuffix = ".staging"`, fail-closed staging validation, and staging Supabase backend URL.
- **`release`:** Production variant with R8 code obfuscation, resource shrinking, and strict signing credentials verification.

---

## 3. GitHub Actions CI Secrets Mapping

| Secret Name | Scope | Description |
| :--- | :--- | :--- |
| `SUPABASE_URL` | Build / CI | Public Supabase URL for CI test execution. |
| `SUPABASE_PUBLISHABLE_KEY` | Build / CI | Public Supabase publishable key for CI test execution. |
| `NVD_API_KEY` | OWASP Audit | NVD API Key for OWASP Dependency-Check vulnerability database sync. |
| `RELEASE_KEYSTORE_BASE64` | Signing | Base64-encoded production release keystore binary. |
| `KEYSTORE_PASSWORD` | Signing | Keystore passphrase. |
| `KEY_ALIAS` | Signing | Signing key alias name. |
| `KEY_PASSWORD` | Signing | Signing key passphrase. |
