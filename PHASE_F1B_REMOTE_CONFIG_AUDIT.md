# Phase F1-B: Remote Configuration & Kill-Switch Audit Report

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Executive Summary & Component Architecture

Remote configuration in LearnHub provides dynamic feature toggling, emergency maintenance kill-switches, and client force-update enforcement without requiring app store updates:

```
Supabase Table (app_remote_config) ──> RemoteConfigManager ──> SharedPreferences Cache
                                              │
                                              ▼
                                     MainActivity Composition
                                       ├── MaintenanceModeScreen
                                       └── ForceUpdateScreen
```

---

## 2. Database Migration & Schema Specification (`20261221000001_app_remote_config.sql`)

- **Table:** `public.app_remote_config`
- **Single-Row Constraint:** `CONSTRAINT chk_single_row CHECK (id = 1)`
- **Columns:**
  - `id INT PRIMARY KEY DEFAULT 1`
  - `min_supported_version_code INT DEFAULT 1`
  - `latest_version_name TEXT DEFAULT '1.0.0'`
  - `is_maintenance_mode BOOLEAN DEFAULT false`
  - `is_storage_upload_enabled BOOLEAN DEFAULT true`
  - `is_assignments_enabled BOOLEAN DEFAULT true`
  - `force_update_message TEXT`
  - `updated_at TIMESTAMPTZ`
- **RLS Policy (`app_remote_config_public_select`):** `SELECT` granted to `anon` and `authenticated`. `UPDATE`/`INSERT`/`DELETE` restricted strictly to `service_role`.

---

## 3. Client Runtime Wiring & Fallback Resilience (`RemoteConfigManager.kt`)

1. **Startup Initialization:** `RemoteConfigManager.initialize(context)` restores cached template from `SharedPreferences` (`learnhub_remote_config_cache`).
2. **Asynchronous Fetch:** `MainActivity.kt` triggers `RemoteConfigManager.fetchRemoteConfig(client, context)` on startup.
3. **Fail-Safe Fallback:** If network connectivity fails, Supabase client is null, or network times out, `RemoteConfigManager` logs a warning and falls back safely to the locally cached template or default `RemoteConfigTemplate()` without crashing or blocking app startup.
4. **Maintenance Mode Enforcement:** When `is_maintenance_mode = true`, `MainActivity.kt` renders non-dismissible `MaintenanceModeScreen`.
5. **Force Update Enforcement:** `isForceUpdateRequired(currentVersionCode)` checks `currentVersionCode < minSupportedVersionCode`. If true, `MainActivity.kt` renders `ForceUpdateScreen`.
6. **Feature Toggles vs Server-Side Authz:** Client feature flags (`is_storage_upload_enabled`, `is_assignments_enabled`) toggle UI buttons, while backend RLS policies and Edge Functions independently enforce server-side authorization.
