# Role & Permission Technical Matrix

## 1. Overview of Application Roles

LearnHub enforces role-based access control (RBAC) across three distinct layers:
1. **Database RLS & Grants:** PostgreSQL Row Level Security policies and column-level GRANT permissions.
2. **Edge Functions Layer:** TypeScript Deno authorization helpers (`requireRole(authCtx, [...])`) verifying caller JWTs against `public.profiles.role`.
3. **Android Application Layer:** UI navigation guards and ViewModels restricting feature tabs based on user role.

---

## 2. Granular Role Rights Matrix

| Resource / Capability | Student | Faculty / Instructor | Admin | Service Role |
| :--- | :---: | :---: | :---: | :---: |
| **Browse Published Courses** | Read | Read | Read | Full Access |
| **Enroll in Course** | Self-Enroll | Self-Enroll | Manage | Full Access |
| **View Course Lessons & Materials** | Active Enrolled Only | Assigned Course | All Courses | Full Access |
| **Submit Assignments** | Own Submissions | Read Assigned | Read All | Full Access |
| **Grade Assignments** | Denied | Assigned Course | Full Access | Full Access |
| **Take Quizzes & View Score** | Active Enrolled | Assigned Course | Full Access | Full Access |
| **View Quiz Answer Keys (`is_correct`)** | Denied | Assigned Course (RPC) | Full Access | Full Access |
| **Create / Edit / Delete Courses** | Denied | Own Courses Only | Full Access | Full Access |
| **Manage Batches & Categories** | Denied | Assigned Batches | Full Access | Full Access |
| **Update User Profile (name/phone)** | Own Profile Only | Own Profile Only | All Profiles | Full Access |
| **Change User Role (`admin_update_user_role`)** | Denied | Denied | Admin Only | Full Access |
| **Alter Account Status (`SUSPENDED`/`ACTIVE`)** | Denied | Denied | Admin Only | Full Access |
| **Access Security Audit Logs** | Denied | Denied | Admin Only | Full Access |
| **Private Storage (`course-resources`)** | Active Enrolled (Read) | Assigned (Upload) | Full Access | Full Access |
| **Private Storage (`assignment-submissions`)** | Own Submissions | Assigned (Read) | Full Access | Full Access |

---

## 3. Account Status Enforcement (`account_status`)

- **`ACTIVE`:** Normal operational status. User can authenticate and perform authorized role actions.
- **`SUSPENDED`:** Banned account status.
  - `public.profiles.account_status = 'SUSPENDED'`
  - Supabase Auth account banned (`ban_duration = '876000h'`).
  - Edge Functions check `account_status` directly from `public.profiles` on every request and fail closed with HTTP 403 `ACCOUNT_SUSPENDED`.
