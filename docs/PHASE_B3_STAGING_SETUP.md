# Phase B.3 — Staging Project Discovery & Provisioning Guide

## 1. Read-Only Discovery Results

| Check | Result |
|---|---|
| Supabase CLI version | `3.6.0` (authenticated) |
| Linked org ID | `fnpschleomjzxdgqrops` |
| Projects returned by `supabase projects list` | **1 project only:** `Roshani App` (`kwglzrrtjukqjdwzcprn`, Northeast Asia / Tokyo, created `2026-12-10 03:54:37 UTC`) |
| Local `supabase/.temp/project-ref` | Currently linked to **production** (`kwglzrrtjukqjdwzcprn`) |
| Separate staging project | **DOES NOT EXIST** |
| Local `docker` / `psql` | **NOT INSTALLED** |
| Local `deno` | `2.9.9` (`deno check` 9/9, `deno test` 28/28) |
| Local root `.env.staging` | Not created (waiting for staging project provisioning) |
| Local `supabase/.env.staging` | Not created (waiting for staging project provisioning) |

> **Critical Safety Gate Triggered:** Because the only project returned by `supabase projects list` is production (`kwglzrrtjukqjdwzcprn`), **zero remote Supabase commands** (no link change, no migration push, no Edge Function deploy, no secret upload, no Auth change, no database writes) were executed.

## 2. Manual Owner Provisioning Steps (Required Dashboard Action)

> **Security Reminder:** NEVER paste database passwords, service-role keys, SMTP credentials, encryption keys, or OAuth secrets into any chat, commit, or issue.

1. Open the [Supabase Dashboard](https://supabase.com/dashboard/projects) inside org `fnpschleomjzxdgqrops` (or a dedicated non-production org).
2. Click **New project**.
3. Set:
   - **Name:** `learnhub-staging` (clearly distinct from `Roshani App`).
   - **Region:** Match production region (`ap-northeast-1` / Northeast Asia — Tokyo) or preferred staging region.
   - **Database Password:** Generate a unique strong password and store it privately in your password manager (do **not** reuse production's password).
4. Wait until the project status is **Healthy / Active**.
5. Record ONLY the non-secret project identity:
   - **Project Reference:** `<STAGING_PROJECT_REF>` (confirm it is **NOT** `kwglzrrtjukqjdwzcprn`)
   - **Project URL:** `https://<STAGING_PROJECT_REF>.supabase.co`
6. In the Dashboard (**Project Settings → API**), copy the **public anon/publishable key** into a git-ignored local `.env.staging` (copied from `.env.staging.example`).
7. Save the **service-role key** ONLY into your git-ignored `supabase/.env.staging` (copied from `supabase/.env.staging.example`) — **never** into Android files.

## 3. Safe CLI Linking (Run Only After Staging Exists)

Always verify `<STAGING_PROJECT_REF>` != `kwglzrrtjukqjdwzcprn` before executing:

```powershell
# Confirm staging project appears as a separate row from kwglzrrtjukqjdwzcprn
supabase projects list

# Explicitly pass --project-ref on every staging command instead of relying on global link state
# Or, when switching local CLI link to staging:
supabase link --project-ref <STAGING_PROJECT_REF>
```

> **Warning:** After running `supabase link --project-ref <STAGING_PROJECT_REF>`, inspect `supabase/.temp/project-ref` to verify it equals `<STAGING_PROJECT_REF>` and **NOT** `kwglzrrtjukqjdwzcprn` before running any migration, secret, or deploy command.

## 4. What Info Is Needed to Continue Live Phase B.3 Deployment

Provide **only non-secret identifiers** once created:
- Staging project name (e.g., `learnhub-staging`).
- Staging project reference (`<STAGING_PROJECT_REF>`, confirming != `kwglzrrtjukqjdwzcprn`).
- Staging project URL (`https://<STAGING_PROJECT_REF>.supabase.co`).
- Confirmation that you placed the staging public publishable key in git-ignored `.env.staging` and backend staging secrets in git-ignored `supabase/.env.staging` (or uploaded them directly via Dashboard/CLI).
