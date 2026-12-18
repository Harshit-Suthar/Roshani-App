# Phase F1-B: Supabase Environment Separation Audit Report

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Environment Inventory & Project Identifiers

| Environment | Supabase Project Ref | Project Name | Scope & Isolation Rules |
| :--- | :--- | :--- | :--- |
| **Production** | `kwglzrrtjukqjdwzcprn` | `LearnHub Production` | Immutable production release environment. Zero direct manual SQL writes or client service-role key access permitted. |
| **Staging** | `jnkvtexlalmgmgmjnvec` | `learnhub-staging` | Pre-release staging integration environment. Used for DB migration testing and Edge Function validation. |

---

## 2. Android Client Environment Separation & Fail-Closed Guard

### 2.1 Build Variant & Environment Separation (`app/build.gradle.kts`)
- `productionProjectRef = "kwglzrrtjukqjdwzcprn"` hardcoded as authoritative production constant.
- `staging` buildType sets `applicationIdSuffix = ".staging"`, `versionNameSuffix = "-staging"`, `APP_ENV = "staging"`, and validates `stagingDotEnvValues["SUPABASE_PROJECT_REF"]`.
- Task `validateStagingConfig` in `app/build.gradle.kts`:
  - **Forbidden Keys Check:** Fails build if backend secrets (`SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, `GOOGLE_OAUTH_CLIENT_SECRET`) are present in `.env.staging`.
  - **Production Crossover Guard:** Refuses staging build if staging config targets production project ref (`kwglzrrtjukqjdwzcprn`).
  - **Secret Key Embedding Block:** Refuses embedding secret keys (`sb_secret_*`) into the Android APK.

### 2.2 Client Runtime Fail-Closed Protection (`SupabaseEnvironment.kt`)
At application startup, `SupabaseEnvironment.validateEnvironment(context)` evaluates `APP_ENV` and `PRODUCTION_PROJECT_REF`. If a staging APK attempts to connect to production project `kwglzrrtjukqjdwzcprn`, `SupabaseEnvironment` throws an `IllegalStateException` and terminates execution immediately, preventing silent data pollution.

---

## 3. Service Role Key Client Exposure Audit

- **Client Code Inspection:** Grep search across all Kotlin sources in `app/src/main` confirms `SUPABASE_SERVICE_ROLE_KEY` is **NEVER** imported, referenced, or compiled into client BuildConfig or APKs.
- **Client Key Footprint:** Android clients receive ONLY public publishable/anon keys (`SUPABASE_PUBLISHABLE_KEY`) and rely 100% on PostgreSQL Row Level Security (RLS) and Deno Edge Functions for data protection.

---

## 4. Environment Templates & Supabase CLI Configuration

- **`.env.example` & `.env.staging.example`:** Explicit security warnings prohibiting service-role keys and backend secrets in root Android `.env` files.
- **`supabase/.env.example`:** Defines backend-only secrets (`SUPABASE_SERVICE_ROLE_KEY`, `TOKEN_ENCRYPTION_KEY`, `CSRF_HMAC_SECRET`, `GOOGLE_OAUTH_CLIENT_SECRET`) managed exclusively via `supabase secrets set`.
- **Supabase CLI Configuration:** CLI operations (`supabase db push`, `supabase functions deploy`) require explicit project linking (`supabase link --project-ref <ref>`).
