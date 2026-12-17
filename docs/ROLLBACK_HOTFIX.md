# LearnHub Release Rollback & Hotfix Procedure

## 1. Executive Summary
This document outlines standard operating procedures (SOP) for emergency feature kill-switches, force-update mitigation, hotfix releases, and database/client rollbacks for the LearnHub Android application and backend.

## 2. Dynamic Remote Kill-Switch & Feature Toggles

When a critical defect affects live users on staging or production:

1. **Immediate Remote Kill-Switch:**
   - Use `RemoteConfigManager` to set `is_maintenance_mode = true` or set specific feature flags (`is_storage_upload_enabled = false` / `is_assignments_enabled = false`).
   - The Android client checks `RemoteConfigManager` on startup and dynamically displays the non-dismissible `MaintenanceModeScreen` or disables the vulnerable feature instantly without waiting for App Store approval.

2. **Force-Update Intervention:**
   - If a build contains an unrecoverable client-side bug, update `min_supported_version_code` in the remote configuration database table to the new fixed version code (e.g. `min_supported_version_code = 2`).
   - Devices running older versions will display `ForceUpdateScreen` prompting users to update before proceeding.

## 3. Client Hotfix & Patch Release Workflow

```
[Release Tag v1.0.0] ───> [Create hotfix/v1.0.1 Branch]
                                   │
                                   ▼
                           [Apply Fix & Bump VERSION_CODE]
                                   │
                                   ▼
                           [Run Test & Lint Suite]
                                   │
                                   ▼
                           [Build Signed AAB: bundleRelease]
                                   │
                                   ▼
                           [Upload to Play Console Track]
```

### Hotfix Execution Steps:
1. **Branch Creation:** `git checkout -b hotfix/v1.0.1 <release-tag-or-commit>`
2. **Apply Patch:** Implement code fix, write regression test in `app/src/test/` or `app/src/androidTest/`.
3. **Bump Versioning:** Set environment variables `VERSION_CODE=2` and `VERSION_NAME=1.0.1`.
4. **Verification:**
   - `.\gradlew.bat :app:testDebugUnitTest`
   - `.\gradlew.bat :app:lintRelease`
   - `.\gradlew.bat :app:assembleRelease`
   - `.\gradlew.bat :app:bundleRelease`
5. **Artifact Upload:** Upload `app-release.aab` and R8 `mapping.txt` to Google Play Console.

## 4. Backend Database & Migration Rollback Policy
- **Database Migrations:** All backend Supabase migrations are forward-only and idempotent.
- **Rollback Policy:** In case of backend DB error, apply a corrective migration file (`202612XX00000X_remediate_...sql`) with defensive `DROP POLICY IF EXISTS` and `CREATE OR REPLACE FUNCTION` rather than rolling back historical schema records.

## 5. Summary Checklist
- [ ] Remote config kill-switch activated if required.
- [ ] Hotfix branch created and fix verified.
- [ ] Unit and instrumented test suites passing (100%).
- [ ] Signed AAB bundle and R8 mapping file archived.
- [ ] Play Store release track updated.
