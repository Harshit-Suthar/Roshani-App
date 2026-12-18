# Phase F1-B: Operational Readiness & Incident Response Audit Report

**Audit Branch:** `phase-f1b-backend-operations-audit`  
**Base Commit (`origin/main`):** `1e7df6d5d840aa336d0c88a4ccf8f42a9e75aaf8`  
**Date:** December 18, 2026  
**Audit Mode:** Read-Only Analysis & Documentation  

---

## 1. Operational Infrastructure Matrix

| Operational Component | Status | Required Action / Readiness SOP |
| :--- | :---: | :--- |
| **SMTP Email Delivery** | **Pending Dashboard** | Configure Custom SMTP (Resend/SendGrid) in Supabase Dashboard -> Auth -> Email Settings to bypass 3 emails/hour testing limit. |
| **Google OAuth Provider** | **Pending Dashboard** | Register Google Cloud Console OAuth 2.0 Android Client ID with production SHA fingerprints and set Web Client ID/Secret in Supabase. |
| **Leaked Password Protection** | **Pending Dashboard** | Enable HaveIBeenPwned breach checking in Supabase Dashboard -> Auth -> Security Settings. |
| **Database Backups & PITR** | **Verified SOP** | Supabase daily physical backups and Point-In-Time Recovery (PITR) enabled in Supabase Dashboard -> Database -> Backups. |
| **Remote Kill-Switch SOP** | **Verified SOP** | Set `is_maintenance_mode = true` in `public.app_remote_config` to trigger non-dismissible `MaintenanceModeScreen` on clients. |
| **Force Update SOP** | **Verified SOP** | Update `min_supported_version_code` in `public.app_remote_config` to trigger `ForceUpdateScreen` on outdated clients. |
| **Hotfix Patch Release SOP** | **Verified SOP** | Branch `fix/v1.0.1-hotfix`, increment `VERSION_CODE`, build signed release AAB, and upload to Play Console. |
| **TLS Certificate Pin Rotation** | **Verified SOP** | Multi-tier pin set in `network_security_config.xml` (Leaf, Intermediate CA, Root CA) with expiration safety net `2027-12-31`. |

---

## 2. Mandatory Pre-Launch Operational Dashboard Tasks

1. **Custom SMTP Server Setup:**
   - Provider: Resend (`smtp.resend.com`) or SendGrid (`smtp.sendgrid.net`).
   - Host, Port (587 TLS / 465 SSL), Sender Email (`noreply@roshanitechnologies.com`), Sender Name (`Roshani Technologies`), User & Password.

2. **Google OAuth 2.0 Android & Web Client Credentials:**
   - Create Android Client ID in Google Cloud Console Credentials for package `com.roshanitechnologies.learnhub`.
   - Add SHA-1 (`83:65:01:C1:5F:6D:21:02:7D:BD:FA:E2:B3:91:C1:E0:72:4A:19:26`) and SHA-256 (`13:7A:8F:51:81:18:68:A9:3A:43:75:18:53:7F:23:34:EB:D1:53:86:BB:D2:F5:AE:7D:39:B7:81:AA:D7:4D:33`) fingerprints.
   - Set Web Client ID and Secret in Supabase Dashboard -> Auth -> Providers -> Google settings.

3. **Supabase Security Hardening Settings:**
   - Enable "Prevent use of leaked passwords" in Supabase Dashboard -> Auth -> Security Settings.
