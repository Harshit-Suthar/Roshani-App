# Phase B.3 — Staging Project Discovery & Provisioning

## 1. Verified Staging Project Identity

Confirmed independently via `supabase projects list` (Supabase CLI `3.6.0`):

| Property | Production *(DO NOT TOUCH)* | Staging *(Verified Active)* |
|---|---|---|
| **Project Name** | `Roshani App` | **`learnhub-staging`** |
| **Project Reference** | `kwglzrrtjukqjdwzcprn` | **`jnkvtexlalmgmgmjnvec`** |
| **Project URL** | `https://kwglzrrtjukqjdwzcprn.supabase.co` | **`https://jnkvtexlalmgmgmjnvec.supabase.co`** |
| **Organization ID** | `fnpschleomjzxdgqrops` | `fnpschleomjzxdgqrops` |
| **Region** | Northeast Asia (Tokyo) | West EU (Ireland) |
| **Created (UTC)** | `2026-12-10 03:54:37` | `2026-12-15 07:27:08` |
| **Separate from Production?** | N/A | **YES — Verified distinct ref, URL, region, DB, secrets, and users** |

## 2. CLI Targeting Safety Note (Supabase CLI v3.6.0)
- Local `supabase/.temp/project-ref` still points to production (`kwglzrrtjukqjdwzcprn`) and was intentionally **not** relied upon.
- In Supabase CLI `3.6.0`, remote targeting uses **`--remote=jnkvtexlalmgmgmjnvec`** (replaced legacy `--project-ref`). Every single remote command executed in Phase B.3 explicitly passed `--remote=jnkvtexlalmgmgmjnvec` and printed:
  `Target: project jnkvtexlalmgmgmjnvec (not the linked project)`

## 3. Local Staging Environment Files (Git-Ignored)
- Root `.env.staging` — **CREATED** (verified ignored by `.gitignore`; contains `APP_ENV=staging`, `SUPABASE_PROJECT_REF=jnkvtexlalmgmgmjnvec`, `SUPABASE_URL=https://jnkvtexlalmgmgmjnvec.supabase.co`, and the **public publishable key only**).
- `supabase/.env.staging` — **CREATED** (verified ignored by `.gitignore`; contains freshly generated staging-only cryptographic keys and policy defaults; uploaded to staging via `supabase secrets set --remote=jnkvtexlalmgmgmjnvec --yes --env-file supabase/.env.staging`).
- Neither file is tracked in Git. No secret values or digests are printed or committed.

## 4. Environment Tooling Status
- Supabase CLI: `3.6.0` (authenticated)
- Deno: `2.9.9`
- Docker / `psql`: not installed locally (server-side `--use-api` used for Edge Function bundling and `supabase db query --remote=jnkvtexlalmgmgmjnvec` used for atomic SQL execution)
