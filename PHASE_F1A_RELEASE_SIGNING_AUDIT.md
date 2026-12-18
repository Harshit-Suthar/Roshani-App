# Phase F1-A: Android Release Signing Audit Report

**Audit Branch:** `phase-f1a-repository-release-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Executive Summary & Configuration Analysis

This audit evaluated the Android release signing setup in [`app/build.gradle.kts`](file:///D:/Android_Studio/LearnHub/app/build.gradle.kts), `keystore.properties`, local keystore binaries, and GitHub Actions release workflows.

---

## 2. Release Signing Configuration Audit (`app/build.gradle.kts`)

### 2.1 Signing Evaluation Logic
In `app/build.gradle.kts` on `origin/main`:

```kotlin
val ksPath = resolveKeystoreProp("KEYSTORE_FILE").ifBlank { "release.keystore" }
val ksFile = rootProject.file(ksPath)
val ksStorePass = resolveKeystoreProp("KEYSTORE_PASSWORD")
val ksKeyAlias = resolveKeystoreProp("KEY_ALIAS")
val ksKeyPass = resolveKeystoreProp("KEY_PASSWORD")

val isReleaseSigningConfigured = ksFile.exists() &&
    ksStorePass.isNotBlank() &&
    ksKeyAlias.isNotBlank() &&
    ksKeyPass.isNotBlank()

android {
    signingConfigs {
        create("release") {
            if (isReleaseSigningConfigured) {
                storeFile = ksFile
                storePassword = ksStorePass
                keyAlias = ksKeyAlias
                keyPassword = ksKeyPass
            }
        }
    }
    buildTypes {
        release {
            if (isReleaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}
```

---

### 2.2 Silent Fallback & Development Keystore Risk Analysis

> [!WARNING]
> **SIGNING GOVERNANCE RISK (HIGH):**
> A `release.keystore` file exists in the repository root for local developer testing.
> Because `ksPath` defaults to `"release.keystore"` and `keystore.properties` contains default password values:
> 1. `isReleaseSigningConfigured` evaluates to `true` even in CI environments if secrets are omitted.
> 2. `gradle.taskGraph.whenReady` check passes because `isReleaseSigningConfigured` is `true`.
> 3. CI generates a release AAB signed with the **local developer testing keystore** (`release.keystore`) rather than failing or using the production key.

---

## 3. Signing Certificate Fingerprints & Production Key Governance

### 3.1 Local Testing Keystore (`release.keystore`) Fingerprints
Extracted via `keytool` from `release.keystore`:

- **Alias:** `learnhub-release`
- **Owner/Issuer:** `CN=LearnHub, OU=Engineering, O=Roshani Technologies, L=City, ST=State, C=US`
- **Algorithm:** `SHA256withRSA`, 2048-bit RSA key
- **Validity:** Dec 17, 2026 to May 04, 2054
- **SHA-1 Fingerprint:** `83:65:01:C1:5F:6D:21:02:7D:BD:FA:E2:B3:91:C1:E0:72:4A:19:26`
- **SHA-256 Fingerprint:** `13:7A:8F:51:81:18:68:A9:3A:43:75:18:53:7F:23:34:EB:D1:53:86:BB:D2:F5:AE:7D:39:B7:81:AA:D7:4D:33`

---

### 3.2 Production Keystore Setup Requirements
For Google Play Store distribution:
1. The project owner must generate `production-release.keystore` under keytool.
2. Store `production-release.keystore` in an offline encrypted vault.
3. Encode `production-release.keystore` as base64 and set `RELEASE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` in GitHub Repository Secrets.

---

## 4. Google Play App Signing & Versioning Strategy

- **Package Name Requirement:** `origin/main` uses `applicationId = "com.example.learnhub"`. Google Play Store strictly rejects `com.example.*` package names. Application ID must be migrated to `com.roshanitechnologies.learnhub`.
- **Google Play App Signing:** When enrolled in Google Play App Signing, Google manages the permanent App Signing Key, while the project owner uses the Upload Key (`production-release.keystore`) to sign AABs before upload.
- **Version Code Strategy:** `versionCode = envVersionCode` (default `1`) and `versionName = envVersionName` (default `"1.0.0"`). CI workflows must inject monotonically increasing `VERSION_CODE` environment variables for each release build.
