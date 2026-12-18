# Phase F1-B: Authentication Configuration Audit Report

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Authentication Feature Status Matrix

| Auth Feature | Implemented in Code? | Configured in Staging? | Configured in Production? | Dashboard Action Required |
| :--- | :---: | :---: | :---: | :--- |
| **Email/Password Auth** | **YES** | **YES** | **YES** | Standard Supabase Auth provider enabled. |
| **Email OTP Auth** | **YES** | **YES** | **YES** | OTP challenge Edge Functions (`auth-otp-send`, `auth-otp-verify`) deployed. |
| **Custom SMTP Server** | **YES** | **Pending** | **Pending** | **REQUIRED:** Configure custom SMTP (Resend/SendGrid) in Dashboard to bypass 3 emails/hour test limit. |
| **OTP Expiration (10m) & Cooldown (60s)** | **YES** | **YES** | **YES** | Enforced server-side via `loadOtpPolicy()` and SQL RPCs. |
| **Google OAuth 2.0 PKCE** | **YES** | **Pending** | **Pending** | **REQUIRED:** Register Google OAuth Android Client ID (`com.roshanitechnologies.learnhub` with SHA fingerprints) and set Web Client ID/Secret in Supabase. |
| **OAuth CSRF & State Token** | **YES** | **YES** | **YES** | HMAC-SHA256 CSRF state token and single-use atomic consumption (`consume_oauth_csrf_state`). |
| **Redirect URI Allow-List** | **YES** | **YES** | **YES** | Strict scheme/host validation (`learnhub://auth-callback`). |
| **Leaked Password Protection** | N/A (Dashboard) | **Pending** | **Pending** | **REQUIRED:** Enable HaveIBeenPwned breach checking in Supabase Auth -> Security Settings. |
| **Brute-Force Lockout (15m)** | **YES** | **YES** | **YES** | Enforced via `check_auth_lockout_status` RPC (5 failed attempts -> 15 min lockout). |
| **Hardware Token Encryption** | **YES** | N/A (Client) | N/A (Client) | AndroidKeyStore AES-256-GCM token cipher (`AndroidKeyStoreTokenCipher`). |
| **Session Token Rotation & Rekey** | **YES** | **YES** | **YES** | Enforced via `auth-token-session` Edge Function and `rotate_encrypted_auth_token` RPC. |
| **Logout & Account Switching** | **YES** | **YES** | **YES** | Revokes session (`auth.signOut()`), purges local token cache, and invalidates session. |

---

## 2. Comprehensive Security Mechanism Specifications

1. **OAuth PKCE & State Validation:**
   - `auth-oauth-init` requires PKCE S256 `codeChallenge` matching `/^[A-Za-z0-9_-]{43,128}$/`.
   - Generates signed HMAC-SHA256 state token embedding `clientNonce`, `provider`, `redirectUri`, and expiration timestamp.
   - `auth-oauth-callback` verifies state signature, checks `clientNonce` using constant-time comparison (`timingSafeEqual`), and atomically consumes the state via `consume_oauth_csrf_state` RPC to prevent replay attacks.

2. **Server-Side Token Encryption & Key Rotation:**
   - Refresh tokens stored in `encrypted_auth_tokens` table are encrypted using AES-256-GCM with AAD binding to `user_id`.
   - Supports zero-downtime key rotation via `TOKEN_ENCRYPTION_KEYRING` environment variable and `rekey_encrypted_auth_token` RPC.

3. **Android Client Keystore Storage:**
   - `SecureTokenStorage.kt` wraps token persistence using `AndroidKeyStoreTokenCipher`.
   - Keys are generated inside hardware-backed Android KeyStore (`android.security.keystore.KeyGenParameterSpec`) and never leave secure hardware.
