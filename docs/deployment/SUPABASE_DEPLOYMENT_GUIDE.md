# Supabase Backend Deployment Guide

## 1. Environment Overview

Supabase infrastructure is separated into two environments:
- **Staging Project:** Target for continuous integration and pre-release verification.
- **Production Project:** Production release environment (`kwglzrrtjukqjdwzcprn`).

---

## 2. Database Migration Deployment Procedure

1. **Prerequisite:** Install Supabase CLI (`supabase --version` >= 3.x) and log in:
   ```bash
   supabase login
   ```

2. **Link Target Supabase Project:**
   ```bash
   # Link to Staging
   supabase link --project-ref <YOUR_STAGING_PROJECT_REF>

   # Or Link to Production
   supabase link --project-ref kwglzrrtjukqjdwzcprn
   ```

3. **Deploy Migration Files:**
   ```bash
   supabase db push
   ```

4. **Verify Applied Migrations:**
   ```sql
   SELECT name FROM supabase_migrations.schema_migrations ORDER BY version;
   ```

---

## 3. Edge Functions Deployment Procedure

1. **Configure Environment Secrets:**
   ```bash
   supabase secrets set --env-file supabase/.env
   ```

2. **Deploy Edge Functions:**
   ```bash
   supabase functions deploy auth-login-guard
   supabase functions deploy auth-oauth-init
   supabase functions deploy auth-oauth-callback
   supabase functions deploy auth-otp-send
   supabase functions deploy auth-otp-verify
   supabase functions deploy auth-token-session
   supabase functions deploy admin-management
   supabase functions deploy admin-update-role
   supabase functions deploy admin-user-management
   ```

---

## 4. Private Storage Buckets & Policy Verification

Ensure private storage buckets exist and have RLS enabled:
```sql
SELECT id, name, public FROM storage.buckets WHERE id IN ('course-resources', 'assignment-submissions');
-- Output: public MUST be false for both buckets.
```
