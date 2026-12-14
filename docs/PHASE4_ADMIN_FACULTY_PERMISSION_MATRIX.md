# Roshani LMS — Phase 4 Admin & Faculty Permission Matrix

**Enforcement Layers:**  
Every permission in this matrix is enforced across four layers (defense-in-depth):
1. **UI & Navigation Guard** (`DashboardScreen`, `LearnHubApp`, dedicated Admin/Faculty screens)
2. **ViewModel & Repository Guard** (`AuthRoles`, `AdminManagementRepository`, `FacultyWorkspaceRepository`)
3. **Supabase Edge Functions** (`verify_jwt = true`, `requireAuthenticatedUser`, `requireRole`, ownership/assignment scope checks, `writeSecurityAuditLog`)
4. **PostgreSQL RLS & Triggers** (`is_admin()`, `is_faculty_or_instructor()`, `is_assigned_to_course(uuid)`, `is_assigned_to_batch(uuid)`, column-level grants)

---

## 1. Role Definitions

| Role | Description |
|---|---|
| **Admin** | Organization-wide administrator. Manages users, roles (except own role), faculty assignments, all courses, batches, global/targeted announcements, analytics, security/management audit logs, alerts, and system settings. |
| **Faculty** | Academic teaching staff. Manages and oversees **only** their own profile, assigned courses, assigned batches/classes, students enrolled in their assigned courses/batches, course/batch-scoped announcements, and scoped teaching analytics. |
| **Instructor** | Preserved legacy/course-delivery teaching role from Phase 1/2 (`AuthRoles.INSTRUCTOR`). Treated alongside `Faculty` for **scoped** course/student/announcement teaching access within assigned courses/batches ONLY — never granted Admin privileges, user management, org settings, or unassigned course access. |
| **Student** | Learner role. Can view published catalog, own enrollments, own lesson progress, own quiz attempts, own profile, and published announcements/alerts targeted to students or their enrolled courses/batches. Denied all Admin and Faculty management operations. |

---

## 2. Detailed Capability Matrix

Legend: **Full** = organization-wide access · **Scoped** = restricted strictly to courses/batches assigned to the caller via `faculty_course_assignments` or `batch_memberships` · **Self** = caller's own record only · **Deny** = blocked at UI, Repository, Edge Function (`403`), and RLS.

| Module | Action / Capability | Admin | Faculty | Instructor | Student |
|---|---|---|---|---|---|
| **A. Dashboards** | View Admin Dashboard (org-wide KPIs & filters) | Full | Deny | Deny | Deny |
| | View Faculty Dashboard (teaching workload & alerts) | Full (can inspect) | Scoped | Scoped | Deny |
| **B. User Management** | List & search all users + email/status metadata | Full | Deny | Deny | Deny |
| | View user details (profile, enrollments, status) | Full | Scoped (students in own scope) | Scoped (students in own scope) | Self |
| | Edit another user's profile (`full_name`, `phone`, `bio`) | Full | Deny | Deny | Deny (Self only) |
| | Change another user's role (`admin-update-role`) | Full | Deny | Deny | Deny |
| | Change **own** role (self-promotion / self-demotion) | **Deny (Blocked)** | Deny | Deny | Deny |
| | Suspend / reactivate user account | Full (except self) | Deny | Deny | Deny |
| **C. Faculty Management** | List & search all Faculty/Instructors + workloads | Full | Self | Self | Deny |
| | Assign / unassign Faculty/Instructor to courses | Full | Deny | Deny | Deny |
| | View assigned courses & student counts | Full | Scoped (own) | Scoped (own) | Deny |
| **D. Student Oversight** | List students & enrollment summaries | Full | Scoped | Scoped | Deny (Self only) |
| | View student lesson progress & quiz scores | Full | Scoped | Scoped | Self |
| | View students in **unassigned** courses/batches | Full | **Deny** | **Deny** | Deny |
| **E. Course Admin & Oversight** | Create / edit / archive / restore any course | Full | Deny (CRUD is Admin) | Deny | Deny |
| | View course publication status & oversight metrics | Full | Scoped (assigned) | Scoped (assigned) | Published only |
| | Update course oversight status (`DRAFT`/`PUBLISHED`/`ARCHIVED`) | Full | Deny | Deny | Deny |
| **F. Batch & Class Management** | Create / edit / archive batches & cohorts | Full | Deny | Deny | Deny |
| | Assign/remove students & faculty in batches | Full | Deny | Deny | Deny |
| | View batches, rosters & batch progress | Full | Scoped (assigned) | Scoped (assigned) | Own batches only |
| **G. Announcement Admin** | Create/publish/unpublish/delete **Global** announcements | Full | Deny | Deny | Deny |
| | Create/edit/publish/delete **Course/Batch** announcements | Full | Scoped (assigned) | Scoped (assigned) | Deny |
| | View published announcements | Full | Scoped + Global | Scoped + Global | Published in scope |
| **H. Reporting & Analytics** | Organization-wide reports (date/course/batch filters) | Full | Deny | Deny | Deny |
| | Course/batch reports for assigned teaching scope | Full | Scoped | Scoped | Deny |
| **I. Activity & Audit Logs** | View `auth_security_audit_logs` & management audit trail | Full (redacted) | Deny | Deny | Deny |
| | View raw tokens, passwords, OTPs, HMAC/AES secrets | **Never (Redacted)** | **Never** | **Never** | **Never** |
| **J. Management Alerts** | View Admin system & management alerts | Full | Deny | Deny | Deny |
| | View Faculty teaching/course alerts | Full | Scoped | Scoped | Deny |
| | Create targeted management alerts | Full | Scoped (course/batch) | Scoped (course/batch) | Deny |
| | Claim FCM push notifications work without backend | **Prohibited** | **Prohibited** | **Prohibited** | **Prohibited** |
| **K. Admin Settings** | View & update organization/academic settings | Full | Deny | Deny | Deny |
| | Manage course categories & default policies | Full | Deny | Deny | Deny |

---

## 3. Critical Security Invariants

1. **Self-Role-Change Prohibition:** Even an `Admin` cannot change their own `role` via `UserManagementScreen`, `LearnHubAuthRepository.updateUserRole`, `admin-update-role`, or `admin_update_user_role` RPC. Attempting to do so returns HTTP `403 SELF_ROLE_CHANGE_FORBIDDEN` and records an audit event.
2. **Self-Suspension Prohibition:** An `Admin` cannot suspend or ban their own account (`403 SELF_SUSPENSION_FORBIDDEN`), preventing accidental lockout of the sole active administrator.
3. **Cross-Faculty Isolation:** A Faculty user (`Faculty A`) assigned to `Course 1` cannot view, filter, query, or mutate students, batches, announcements, or analytics belonging to `Course 2` (assigned to `Faculty B`).
4. **Role vs Assignment Decoupling:** Changing a user's profile role to `Faculty` does not implicitly grant access to all courses; explicit entries in `faculty_course_assignments` or `batch_memberships` (`member_role = 'FACULTY'`) are required for scoped teaching access.
5. **Sensitive Data Redaction:** Audit log projections explicitly whitelist safe metadata keys and redact/strip `password`, `token`, `refresh_token`, `access_token`, `otp`, `secret`, `iv`, `ciphertext`, `hmac`, and `aad` before returning responses to the client.
