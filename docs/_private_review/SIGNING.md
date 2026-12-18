# LearnHub Release Signing Governance & Keystore Guide

## 1. Overview & Security Notice

> [!WARNING]
> **LOCAL TESTING KEYSTORE NOTICE:**
> The `release.keystore` file generated in the project root is strictly for **local developer testing and CI build verification**.
> **DO NOT** use `release.keystore` for production Google Play Store uploads.
> The production release keystore must be created, secured, and backed up by the project owner/release manager.

## 2. Production Keystore Creation

To generate the permanent production release keystore, run `keytool` from your JDK installation:

```bash
keytool -genkeypair -v \
  -keystore production-release.keystore \
  -alias learnhub-prod-release \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -dname "CN=LearnHub, OU=Engineering, O=Roshani Technologies, L=City, ST=State, C=US"
```

## 3. Keystore Backup & Storage

1. **Physical & Cloud Backup:** Store `production-release.keystore` in a secure password manager or offline encrypted storage (e.g. 1Password / HashiCorp Vault).
2. **Loss Warning:** If the production keystore or key credentials are lost, Google Play will reject subsequent app updates unless Google Play App Signing key reset is requested.
3. **Git Hygiene:** Both `release.keystore` and `keystore.properties` are listed in `.gitignore` and must **NEVER** be committed to Git.

## 4. Local Developer Build Setup

Create `keystore.properties` in the project root:

```properties
KEYSTORE_FILE=release.keystore
KEYSTORE_PASSWORD=your_keystore_password
KEY_ALIAS=learnhub-release
KEY_PASSWORD=your_key_password
```

## 5. GitHub Actions CI Secret Configuration

To enable signed release AAB builds in GitHub Actions workflows (`.github/workflows/android-and-deno-ci.yml`), configure the following secrets in **GitHub Repository Settings -> Secrets and variables -> Actions**:

| Secret Name | Description | Example / Format |
| :--- | :--- | :--- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded production keystore | `base64 -w 0 production-release.keystore` |
| `KEYSTORE_PASSWORD` | Passphrase for the keystore | Secret string |
| `KEY_ALIAS` | Key alias name | `learnhub-prod-release` |
| `KEY_PASSWORD` | Passphrase for the key alias | Secret string |

## 6. Signature Verification Commands

### Verify AAB Signature (Jarsigner):
```bash
jarsigner -verify -verbose -certs app/build/outputs/bundle/release/app-release.aab
```

### Verify APK Signature (Apksigner):
```bash
apksigner verify -v app/build/outputs/apk/release/app-release.apk
```
Expected output: `Verifies: true` and `Verified using v2 scheme: true`.
