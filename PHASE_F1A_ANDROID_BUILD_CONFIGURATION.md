# Phase F1-A: Android Build & Release Configuration Audit Report

**Audit Branch:** `phase-f1a-repository-release-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. SDK, Toolchain & Dependency Matrix

| Component / Dependency | Configured Version (`origin/main`) | Target / Latest Version | Risk Rating & Notes |
| :--- | :--- | :--- | :--- |
| **Compile SDK** | `compileSdk = 37` | 37 (Android 15+) | **VERIFIED COMPLETE** |
| **Target SDK** | `targetSdk = 37` | 37 (Android 15+) | **VERIFIED COMPLETE** |
| **Min SDK** | `minSdk = 26` | 26 (Android 8.0 Oreo) | **VERIFIED COMPLETE** |
| **Kotlin Plugin** | `2.2.21` | 2.2.21 | **VERIFIED COMPLETE** |
| **Android Gradle Plugin (AGP)**| `9.5.3` | 9.5.3 | **VERIFIED COMPLETE** |
| **`androidx.core:core-ktx`** | `1.10.1` | `1.20.0` | **MEDIUM** (Outdated on `main`; updated on side branch `fix/phase2-security-and-quality`) |
| **OWASP Dependency Check** | `12.1.0` | `13.1.0` | **MEDIUM** (Outdated on `main`; updated on side branch `fix/phase2-security-and-quality`) |
| **Room Database** | `2.8.5` | 2.8.5 | **VERIFIED COMPLETE** |
| **WorkManager** | `2.12.0` | 2.12.0 | **VERIFIED COMPLETE** |
| **Media3 ExoPlayer** | `1.9.0` | 1.9.0 | **VERIFIED COMPLETE** |

---

## 2. Build Variants & Application Package Identity

- **`debug`:** `applicationId = "com.example.learnhub"`, StrictMode enabled, local emulator configuration.
- **`staging`:** `applicationId = "com.example.learnhub.staging"`, `versionNameSuffix = "-staging"`, staging Supabase environment validation.
- **`release`:** `applicationId = "com.example.learnhub"`, R8 code obfuscation enabled.

> [!BLOCKER]
> **BLOCKER B-01: Prohibited Application Package Name (`com.example.learnhub`)**
> Google Play Console strictly prohibits `com.example.*` domain package names.
> `applicationId` must be migrated to `com.roshanitechnologies.learnhub` before uploading to Google Play Console.

---

## 3. R8, ProGuard & Resource Shrinking Configuration

- **R8 Obfuscation:** `isMinifyEnabled = true` in `buildTypes.release`.
- **Resource Shrinking:** `isShrinkResources = true` in `buildTypes.release`.
- **ProGuard Rules ([app/proguard-rules.pro](file:///D:/Android_Studio/LearnHub/app/proguard-rules.pro)):**
  - Keeps Room database DAOs and entities (`com.example.learnhub.data.**`).
  - Keeps Kotlin `@Serializable` DTO models (`kotlinx.serialization.**`).
  - Keeps Media3 ExoPlayer surface components (`androidx.media3.**`).
  - Keeps Ktor HTTP engine classes (`io.ktor.client.**`).

---

## 4. Manifest Security & Exported Components

- **Backup Controls:** `android:allowBackup="false"` in `AndroidManifest.xml`. Backup and data extraction rules explicitly configured in `xml/backup_rules.xml` and `xml/data_extraction_rules.xml`.
- **Cleartext Traffic:** `android:usesCleartextTraffic="false"` globally.
- **Exported Activity:** `MainActivity` is exported (`android:exported="true"`, `launchMode="singleTask"`) with intent filters for `MAIN`/`LAUNCHER` and deep link `learnhub://auth-callback`.
- **Permissions:** `INTERNET`, `POST_NOTIFICATIONS`. Minimal required permission footprint.

---

## 5. Network Security Configuration & TLS Certificate Pinning

Configured in [`app/src/main/res/xml/network_security_config.xml`](file:///D:/Android_Studio/LearnHub/app/src/main/res/xml/network_security_config.xml):
- **Domain:** `supabase.co` (`includeSubdomains="true"`)
- **Cleartext Traffic:** `cleartextTrafficPermitted="false"` for production domains. Cleartext enabled strictly for local emulator loopback IPs (`10.0.2.2`, `localhost`, `127.0.0.1`).
- **TLS Certificate Pins:**
  - Leaf Pin (`CN=supabase.co`): `eYsgD0cQvMPH6V/BBN8Yn+7WVAip8l19U5N3gJW16Ok=`
  - Intermediate CA Pin (`CN=WE1, Google Trust Services`): `H7AMYAvicN2+UcFPBz3kJXCDmGrTItZh4ujUBK8hoWg=`
  - Root CA Pin (`CN=GlobalSign ECC Root CA - R4`): `+gSmjONa2NEzJGiXHTxfDwn5zcujrfyPHe83jS2p0yk=`
- **Expiration:** `expiration="2027-12-31"`.
