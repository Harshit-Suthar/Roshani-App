# Phase F1-C: Release Signing & Credential Hygiene Report

**Audit Branch:** `phase-f1c-audit-consolidation`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  

---

## 1. Executive Summary & Keystore Tracking Audit

A comprehensive audit of repository security, keystore files, git-ignore rules, and credential hygiene was conducted.

### 1.1 Keystore Tracking & Exposure Verification
- `release.keystore` is **NOT tracked by Git** on `origin/main` (`git ls-files release.keystore` returned empty).
- `release.keystore` exists solely as an untracked local file on disk, properly excluded from version control by `.gitignore` rules (`*.keystore`, `*.jks`).
- `keystore.properties` is untracked and excluded by `.gitignore`. No tracked files in the repository contain plaintext signing passwords.

---

## 2. Testing Keystore vs Production Signing Identity

> [!IMPORTANT]
> **KEYSTORE IDENTITY SEPARATION:**
> 1. `release.keystore` (JKS, alias `learnhub-release`) is strictly a **local developer testing and CI validation key**.
> 2. `production-release.keystore` is the permanent **production upload key** that must be generated and managed by the repository owner for Google Play Store releases.

---

## 3. Signing Certificate Fingerprints

Extracted via `keytool` from the local release keystore:

- **Key Alias:** `learnhub-release`
- **Subject / Owner:** `CN=LearnHub, OU=Engineering, O=Roshani Technologies, L=City, ST=State, C=US`
- **Signature Algorithm:** `SHA256withRSA`, 2048-bit RSA key
- **Validity:** Dec 17, 2026 to May 04, 2054
- **SHA-1 Fingerprint:** `83:65:01:C1:5F:6D:21:02:7D:BD:FA:E2:B3:91:C1:E0:72:4A:19:26`
- **SHA-256 Fingerprint:** `13:7A:8F:51:81:18:68:A9:3A:43:75:18:53:7F:23:34:EB:D1:53:86:BB:D2:F5:AE:7D:39:B7:81:AA:D7:4D:33`

---

## 4. Mitigation of CI Signing Fallback Risk

To prevent CI from silently signing release AABs with the developer testing key when production secrets are missing:

- **Build Logic Update (Workstream F2.3):**
  Update `app/build.gradle.kts` so that `isReleaseSigningConfigured` evaluates to `true` during CI builds **ONLY** when the `RELEASE_KEYSTORE_BASE64` environment secret is explicitly present.
- **GitHub Secrets Configuration:**
  The repository owner must set `RELEASE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in **GitHub Repository Settings -> Secrets and variables -> Actions**.
