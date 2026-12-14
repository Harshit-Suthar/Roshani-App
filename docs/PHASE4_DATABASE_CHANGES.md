# Roshani LMS — Phase 4 Database Changes & Migration Guide

**Migration File:** [`supabase/migrations/20261215000001_phase4_admin_faculty.sql`](file:///C:/Users/harsh/Desktop/Roshani-App/supabase/migrations/20261215000001_phase4_admin_faculty.sql)  
**Room Migration:** `LearnHubDatabase` `v13 → v14` (`MIGRATION_13_14`, after Phase 3 `v12 → v13`) + schema export [`app/schemas/com.example.learnhub.data.LearnHubDatabase/14.json`](file:///C:/Users/harsh/Desktop/Roshani-App/app/schemas/com.example.learnhub.data.LearnHubDatabase/14.json)  
**Production Deployment Status:** Prepared and verified locally. **NOT applied** to remote production project `kwglzrrtjukqjdwzcprn` (awaits explicit review/approval).

---

## 1. PostgreSQL Migration (`20261215000001_phase4_admin_faculty.sql`)

### 1.1 Hardening of Existing Tables & Functions
1. **`public.profiles`:**
   - Adds `account_status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (account_status IN ('ACTIVE', 'SUSPENDED'))`, `status_reason TEXT NULL`, `status_updated_at TIMESTAMPTZ NULL`, `status_updated_by UUID NULL`.
   - Column-level least privilege preserved: `authenticated` only holds `INSERT/UPDATE` grants on `(full_name, phone, bio)`.
   - `prevent_unauthorized_role_change()` trigger blocks non-admin/non-`service_role` edits to both `role` and `account_status`, blocks self-role/self-status modification, and logs `ROLE_CHANGED` and `ACCOUNT_STATUS_CHANGED` to `auth_security_audit_logs`.
   - `admin_update_user_role(target_user_id, new_role, actor_user_id)` rejects `target_user_id = actor_user_id` (`ERRCODE = '42501'`).
2. **Helper Functions (`SECURITY DEFINER`, `SET search_path = ''`):**
   - `public.is_admin()` (checks `role = 'Admin'` AND `account_status = 'ACTIVE'`)
   - `public.is_faculty_or_instructor()` (checks `role IN ('Faculty', 'Instructor')` AND `account_status = 'ACTIVE'`)
   - `public.is_assigned_to_course(p_course_id UUID)`
   - `public.is_assigned_to_batch(p_batch_id UUID)`
   - `public.set_row_updated_at()` trigger helper

### 1.2 New Additive Tables
| Table | Primary Key | Key Foreign Keys & Constraints | RLS Summary |
|---|---|---|---|
| `public.course_categories` | `id UUID` | `name UNIQUE`, `created_by → auth.users(id)` | Authenticated SELECT active; Admin ALL |
| `public.faculty_course_assignments` | `id UUID` | `faculty_user_id → profiles(id) CASCADE`, `course_id → courses(id) CASCADE`, `UNIQUE(faculty_user_id, course_id)`, `assignment_role IN ('PRIMARY','CO_INSTRUCTOR','REVIEWER')` | Admin ALL; Faculty SELECT own |
| `public.batches` | `id UUID` | `code UNIQUE`, `course_id → courses(id) RESTRICT`, `status IN ('ACTIVE','ARCHIVED')`, `max_capacity > 0` | Admin ALL; Faculty SELECT assigned; Student SELECT enrolled |
| `public.batch_memberships` | `id UUID` | `batch_id → batches(id) CASCADE`, `user_id → profiles(id) CASCADE`, `member_role IN ('STUDENT','FACULTY')`, `UNIQUE(batch_id, user_id)` | Admin ALL; Faculty SELECT assigned batch; Student SELECT own |
| `public.course_oversight_metadata` | `course_id UUID` | `course_id → courses(id) CASCADE`, `owner_faculty_id → profiles(id) SET NULL`, `category_id → course_categories(id) SET NULL`, `publication_status IN ('DRAFT','PUBLISHED','ARCHIVED')` | Admin ALL; Faculty SELECT assigned; Student SELECT `PUBLISHED` |
| `public.announcement_oversight` | `announcement_id UUID` | `announcement_id → announcements(id) CASCADE`, `batch_id → batches(id) SET NULL`, `audience_scope IN ('GLOBAL','COURSE','BATCH','ROLE')` | Admin ALL; Faculty SELECT assigned; Student SELECT published |
| `public.management_notifications` | `id UUID` | `recipient_user_id → profiles(id) CASCADE`, `course_id → courses(id) CASCADE`, `batch_id → batches(id) CASCADE` | Admin ALL; Faculty SELECT/UPDATE-read scoped; Student SELECT/UPDATE-read own |
| `public.admin_organization_settings` | `setting_key TEXT` | Seeded `'default'` row, `default_enrollment_policy IN ('OPEN','ADMIN_APPROVAL','BATCH_ONLY')`, `default_max_batch_size > 0` | Authenticated SELECT non-sensitive fields; direct writes revoked from `authenticated` (Admin mutations via `admin-management` Edge Function `service_role`) |

### 1.3 Scoped Faculty RLS on Existing Phase 3 Tables
- `public.courses`: `courses_faculty_assigned_select`
- `public.course_enrollments`: `course_enrollments_faculty_scoped_select` (`is_faculty_or_instructor() AND is_assigned_to_course(course_id)`)
- `public.lesson_progress`: `lesson_progress_faculty_scoped_select`
- `public.quiz_attempts`: `quiz_attempts_faculty_scoped_select`
- `public.assignments`: `assignments_faculty_scoped_select`
- `public.assignment_submissions`: `assignment_submissions_faculty_scoped_select`
- `public.announcements`: `announcements_faculty_scoped_insert/update/delete` strictly limited to non-null `course_id` where `is_assigned_to_course(course_id)` is true and `target_audience = 'course'` on writes.
- `public.auth_security_audit_logs`: indexes on `(created_at DESC)`, `(event_type, status, created_at DESC)`, `(actor_user_id, created_at DESC)`.

### 1.4 Rollback Notes (PostgreSQL)
All Phase 4 schema objects are additive and non-destructive to existing Phase 1–3 data. To roll back if required before data adoption:
1. Drop scoped RLS policies on `courses`, `course_enrollments`, `lesson_progress`, `quiz_attempts`, `assignments`, `assignment_submissions`, and `announcements`.
2. Drop Phase 4 tables in reverse FK dependency order: `admin_organization_settings`, `management_notifications`, `announcement_oversight`, `course_oversight_metadata`, `batch_memberships`, `batches`, `faculty_course_assignments`, `course_categories`.
3. Drop helper functions (`is_assigned_to_batch`, `is_assigned_to_course`, `is_faculty_or_instructor`, `set_row_updated_at`).
4. Optionally retain `profiles.account_status` (safe default `'ACTIVE'`) or drop `status_updated_by`, `status_updated_at`, `status_reason`, `account_status`.

---

## 2. Room Database Migration (`v13 → v14`)

`LearnHubDatabase` increments `version` from `13` (Phase 3) to `14` (Phase 4) via `MIGRATION_13_14`:
- **`users` table:** Adds `accountStatus TEXT NOT NULL DEFAULT 'ACTIVE'` and `lastUpdatedAt INTEGER NOT NULL DEFAULT 0`.
- **New offline-first cache tables:**
  - `faculty_course_assignments_cache`
  - `batches_cache`
  - `batch_memberships_cache`
  - `course_categories_cache`
  - `admin_settings_cache`
  - `audit_logs_cache`
  - `management_alerts_cache`
- Verified by `Migration13To14Test` (both `v13 → v14` and full `v12 → v13 → v14` chain) preserving all pre-existing rows and foreign-key invariants (`PRAGMA foreign_key_check`).
