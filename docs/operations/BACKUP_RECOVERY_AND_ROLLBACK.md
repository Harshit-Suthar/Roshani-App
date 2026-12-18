# Backup, Recovery & Emergency Rollback SOP

## 1. Executive Summary

This document outlines standard operating procedures (SOP) for database backup/recovery, emergency feature kill-switches, force-update mitigation, client hotfix patching, and TLS certificate pin rotation.

---

## 2. Dynamic Remote Kill-Switch & Force Update SOP

When a critical defect is identified in production:

1. **Immediate Remote Kill-Switch:**
   - Modify the `public.app_remote_config` table in Supabase Dashboard or update `RemoteConfigManager`.
   - Set `is_maintenance_mode = true` or disable specific features (`is_storage_upload_enabled = false` / `is_assignments_enabled = false`).
   - The Android client fetches updated remote config on startup and immediately displays the non-dismissible `MaintenanceModeScreen` or disables the feature without requiring an App Store release.

2. **Force-Update Intervention:**
   - If an unrecoverable client bug exists in older app builds, update `min_supported_version_code` in `public.app_remote_config` to the new fixed version code (e.g. `min_supported_version_code = 2`).
   - Devices running older version codes will display `ForceUpdateScreen` prompting users to update before proceeding.

---

## 3. Database Backup & Point-In-Time Recovery (PITR)

- **Automated Physical Backups:** Supabase automatically performs daily physical backups and WAL archiving.
- **Point-In-Time Recovery (PITR):** Enable PITR in **Supabase Dashboard -> Database -> Backups** to allow restoring the database state to any specific second within the retention window.
- **Manual Logical Backup (pg_dump):**
  ```bash
  supabase db dump --data-only -f backup_$(date +%Y%m%d).sql
  ```

---

## 4. Client Hotfix & Patch Release Workflow

```
[Release Tag v1.0.0] ───> [Create hotfix/v1.0.1 Branch] ───> [Apply Patch & Increment VERSION_CODE]
                                                                        │
                                                                        ▼
                                                             [Run Test & Lint Suite]
                                                                        │
                                                                        ▼
                                                             [Build Signed AAB: bundleRelease]
```

### Hotfix Execution Steps:
1. **Branch Creation:** `git checkout -b fix/v1.0.1-hotfix main`
2. **Apply Patch & Test:** Fix defect, write regression tests in `app/src/test/`.
3. **Bump Versioning:** Set environment variables `VERSION_CODE=2` and `VERSION_NAME=1.0.1`.
4. **Verification & Build:**
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintRelease :app:bundleRelease
   ```
5. **Artifact Upload:** Upload `app-release.aab` and R8 `mapping.txt` to Google Play Console.

---

## 5. SSL Certificate Pin Verification & Rotation Procedure

### Verification Commands:
#### OpenSSL (Linux / macOS):
```bash
openssl s_client -connect jnkvtexlalmgmgmjnvec.supabase.co:443 -showcerts </dev/null 2>/dev/null \
  | openssl x509 -pubkey -noout \
  | openssl pkey -pubin -outform der \
  | openssl dgst -sha256 -binary \
  | openssl base64
```

#### PowerShell (Windows):
```powershell
$url = "https://jnkvtexlalmgmgmjnvec.supabase.co"
$req = [System.Net.HttpWebRequest]::Create($url)
try { $req.GetResponse().Close() } catch {}
$cert = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2 $req.ServicePoint.Certificate
$chain = New-Object System.Security.Cryptography.X509Certificates.X509Chain
$chain.Build($cert) | Out-Null
$sha256 = [System.Security.Cryptography.SHA256]::Create()
for ($i = 0; $i -lt $chain.ChainElements.Count; $i++) {
    $c = $chain.ChainElements[$i].Certificate
    $hash = $sha256.ComputeHash($c.PublicKey.EncodedKeyValue.RawData)
    Write-Host "[$i] Subject:" $c.Subject "-> SPKI Pin:" [System.Convert]::ToBase64String($hash)
}
```

### Pin Rotation Steps:
1. Extract SPKI SHA-256 base64 pin of the new certificate before server deployment.
2. Add the new pin to `<pin-set>` in `app/src/main/res/xml/network_security_config.xml` alongside existing pins.
3. Deploy an app update with both old and new pins at least 30 days prior to certificate expiration.
4. After server certificate renewal completes, deploy a subsequent update removing the expired pin.
