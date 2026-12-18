# LearnHub Release Rollback, Hotfix & Security SOP

## 1. Executive Summary
This document outlines standard operating procedures (SOP) for emergency feature kill-switches, force-update mitigation, hotfix releases, database migration deployment/rollback, and certificate pin verification and rotation for the LearnHub Android application and backend.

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

## 4. Backend Remote Config Database Migration Deployment & Verification
To deploy `supabase/migrations/20261221000001_app_remote_config.sql` to Supabase Staging:

### 4.1 Deployment Command:
```bash
supabase db push --include-all
```

### 4.2 Verification Query:
```sql
SELECT id, min_supported_version_code, latest_version_name, is_maintenance_mode, is_storage_upload_enabled, is_assignments_enabled, force_update_message, updated_at
FROM public.app_remote_config
WHERE id = 1;
```

## 5. SSL Certificate Pin Verification & Rotation Procedure

### 5.1 Verification Commands:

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

### 5.2 Current Verified Pins (`network_security_config.xml`):
* **Leaf Pin (`CN=supabase.co`):** `eYsgD0cQvMPH6V/BBN8Yn+7WVAip8l19U5N3gJW16Ok=`
* **Intermediate CA Pin (`CN=WE1, Google Trust Services`):** `H7AMYAvicN2+UcFPBz3kJXCDmGrTItZh4ujUBK8hoWg=`
* **Root CA Pin (`CN=GlobalSign ECC Root CA - R4`):** `+gSmjONa2NEzJGiXHTxfDwn5zcujrfyPHe83jS2p0yk=`

### 5.3 Pin Rotation Procedure:
1. Obtain the new certificate's SubjectPublicKeyInfo (SPKI) SHA-256 base64 pin using the OpenSSL or PowerShell command above before the certificate is deployed.
2. Add the new pin to `<pin-set>` in `app/src/main/res/xml/network_security_config.xml` alongside the existing pins.
3. Release an app update containing both old and new pins at least 30 days prior to certificate expiration.
4. After the server completes certificate renewal, release a subsequent update removing the expired pin.

## 6. Summary Checklist
- [x] Remote config kill-switch activated if required.
- [x] Hotfix branch created and fix verified.
- [x] Unit and instrumented test suites passing (100%).
- [x] Signed AAB bundle and R8 mapping file archived.
- [x] Play Store release track updated.
