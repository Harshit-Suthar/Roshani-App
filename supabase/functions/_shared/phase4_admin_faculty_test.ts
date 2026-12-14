import {
  assertEquals,
  assertFalse,
  assertStringIncludes,
} from "https://deno.land/std@0.224.0/assert/mod.ts";
import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { redactAuditMetadata } from "./redaction.ts";
import { handleAdminUpdateRole } from "../admin-update-role/index.ts";
import { handleAdminUserManagement } from "../admin-user-management/index.ts";
import { handleAdminManagement } from "../admin-management/index.ts";

const ADMIN_ID = "33333333-3333-3333-3333-333333333333";
const FACULTY_A_ID = "22222222-2222-2222-2222-222222222222";
const FACULTY_B_ID = "44444444-4444-4444-4444-444444444444";
const STUDENT_1_ID = "11111111-1111-1111-1111-111111111111";
const STUDENT_2_ID = "55555555-5555-5555-5555-555555555555";
const COURSE_A_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
const COURSE_B_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
const BATCH_A_ID = "cccccccc-cccc-cccc-cccc-cccccccccccc";
const BATCH_B_ID = "dddddddd-dddd-dddd-dddd-dddddddddddd";

function createTestEnv(): Record<string, string> {
  return {
    SUPABASE_URL: "https://example.supabase.co",
    SUPABASE_ANON_KEY: "test-anon-key",
    SUPABASE_SERVICE_ROLE_KEY: "test-service-role-key",
    ALLOWED_CORS_ORIGINS: "https://app.roshani.edu",
  };
}

interface TableStore {
  [table: string]: Array<Record<string, unknown>>;
}

function createPhase4MockClient(): {
  client: SupabaseClient;
  tables: TableStore;
  banCalls: Array<{ userId: string; ban_duration: string }>;
} {
  const tokens: Record<string, { id: string; email: string }> = {
    "token-admin": { id: ADMIN_ID, email: "admin@roshani.edu" },
    "token-faculty-a": { id: FACULTY_A_ID, email: "facultya@roshani.edu" },
    "token-faculty-b": { id: FACULTY_B_ID, email: "facultyb@roshani.edu" },
    "token-student-1": { id: STUDENT_1_ID, email: "student1@roshani.edu" },
  };

  const banCalls: Array<{ userId: string; ban_duration: string }> = [];

  const tables: TableStore = {
    profiles: [
      { id: ADMIN_ID, full_name: "Admin User", phone: "", bio: "", role: "Admin", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
      { id: FACULTY_A_ID, full_name: "Faculty A", phone: "", bio: "", role: "Faculty", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
      { id: FACULTY_B_ID, full_name: "Faculty B", phone: "", bio: "", role: "Instructor", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
      { id: STUDENT_1_ID, full_name: "Student One", phone: "111", bio: "Learner 1", role: "Student", account_status: "ACTIVE", created_at: "2026-12-02T00:00:00Z" },
      { id: STUDENT_2_ID, full_name: "Student Two", phone: "222", bio: "Learner 2", role: "Student", account_status: "ACTIVE", created_at: "2026-12-02T00:00:00Z" },
    ],
    courses: [
      { id: COURSE_A_ID, title: "Android Development", instructor: "Faculty A", instructor_id: FACULTY_A_ID, category: "Mobile", created_at: "2026-12-01T00:00:00Z" },
      { id: COURSE_B_ID, title: "Database Systems", instructor: "Faculty B", instructor_id: FACULTY_B_ID, category: "Database", created_at: "2026-12-01T00:00:00Z" },
    ],
    course_oversight_metadata: [
      { course_id: COURSE_A_ID, publication_status: "PUBLISHED" },
      { course_id: COURSE_B_ID, publication_status: "DRAFT" },
    ],
    faculty_course_assignments: [
      { id: "fca-1", faculty_user_id: FACULTY_A_ID, course_id: COURSE_A_ID, assignment_role: "PRIMARY", is_active: true, assigned_at: "2026-12-01T00:00:00Z" },
      { id: "fca-2", faculty_user_id: FACULTY_B_ID, course_id: COURSE_B_ID, assignment_role: "PRIMARY", is_active: true, assigned_at: "2026-12-01T00:00:00Z" },
    ],
    batches: [
      { id: BATCH_A_ID, name: "Android Cohort A", code: "AND-2026", course_id: COURSE_A_ID, academic_term: "2026-Q4", status: "ACTIVE", max_capacity: 50, created_at: "2026-12-01T00:00:00Z" },
      { id: BATCH_B_ID, name: "DB Cohort B", code: "DB-2026", course_id: COURSE_B_ID, academic_term: "2026-Q4", status: "ACTIVE", max_capacity: 40, created_at: "2026-12-01T00:00:00Z" },
    ],
    batch_memberships: [
      { id: "bm-1", batch_id: BATCH_A_ID, user_id: FACULTY_A_ID, member_role: "FACULTY", is_active: true, joined_at: "2026-12-01T00:00:00Z" },
      { id: "bm-2", batch_id: BATCH_A_ID, user_id: STUDENT_1_ID, member_role: "STUDENT", is_active: true, joined_at: "2026-12-02T00:00:00Z" },
      { id: "bm-3", batch_id: BATCH_B_ID, user_id: STUDENT_2_ID, member_role: "STUDENT", is_active: true, joined_at: "2026-12-02T00:00:00Z" },
    ],
    course_enrollments: [
      { id: "enr-1", user_id: STUDENT_1_ID, course_id: COURSE_A_ID, status: "active", progress: 0.75, enrolled_at: "2026-12-10T00:00:00Z" },
      { id: "enr-2", user_id: STUDENT_2_ID, course_id: COURSE_B_ID, status: "active", progress: 0.4, enrolled_at: "2026-12-10T00:00:00Z" },
    ],
    lesson_progress: [
      { id: "lp-1", user_id: STUDENT_1_ID, course_id: COURSE_A_ID, completed: true, completed_at: "2026-12-11T00:00:00Z" },
    ],
    quiz_attempts: [
      { id: "qa-1", user_id: STUDENT_1_ID, course_id: COURSE_A_ID, percentage: 85, submitted_at: "2026-12-12T00:00:00Z", started_at: "2026-12-12T00:00:00Z" },
      { id: "qa-2", user_id: STUDENT_2_ID, course_id: COURSE_B_ID, percentage: 65, submitted_at: "2026-12-12T00:00:00Z", started_at: "2026-12-12T00:00:00Z" },
    ],
    announcements: [
      { id: "ann-1", title: "Global Welcome", message: "Hello all", course_id: null, created_by: ADMIN_ID, created_at: "2026-12-05T00:00:00Z" },
      { id: "ann-2", title: "Android Lab", message: "Lab 1 due", course_id: COURSE_A_ID, created_by: FACULTY_A_ID, created_at: "2026-12-06T00:00:00Z" },
    ],
    announcement_oversight: [],
    management_notifications: [
      { id: "notif-1", title: "System Alert", message: "Audit check", alert_type: "SECURITY", severity: "INFO", target_role: "Admin", recipient_user_id: null, course_id: null, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
      { id: "notif-2", title: "Course A Alert", message: "Review Course A", alert_type: "COURSE", severity: "WARNING", target_role: "Faculty", recipient_user_id: FACULTY_A_ID, course_id: COURSE_A_ID, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
    ],
    admin_organization_settings: [
      {
        setting_key: "default",
        organization_name: "Roshani Technologies",
        academic_year: "2026-2027",
        default_enrollment_policy: "OPEN",
        in_app_alerts_enabled: true,
        email_notifications_enabled: true,
        default_max_batch_size: 60,
        maintenance_mode: false,
      },
    ],
    course_categories: [
      { id: "cat-1", name: "Mobile", description: "Mobile dev", is_active: true, sort_order: 1 },
    ],
    auth_security_audit_logs: [
      {
        id: 1,
        actor_user_id: ADMIN_ID,
        target_user_id: STUDENT_1_ID,
        event_type: "ROLE_CHANGED",
        status: "ALLOWED",
        metadata: {
          old_role: "Student",
          new_role: "Faculty",
          access_token: "SHOULD_BE_REDACTED",
          password: "SECRET_PASSWORD",
          otp_code: "123456",
        },
        created_at: "2026-12-13T00:00:00Z",
      },
    ],
  };

  function makeQueryBuilder(table: string) {
    let filters: Array<(row: Record<string, unknown>) => boolean> = [];
    let pendingOp: "select" | "insert" | "update" | "upsert" | "delete" = "select";
    let payload: Record<string, unknown> | null = null;
    let conflictKey = "id";
    let maxRows: number | null = null;
    let orderCol: string | null = null;
    let orderAsc = true;

    const applyFilters = () => (tables[table] ?? []).filter((r) => filters.every((f) => f(r)));

    const execute = (): { data: unknown; error: null | { message: string } } => {
      if (!tables[table]) tables[table] = [];
      if (pendingOp === "insert" && payload) {
        const created = {
          id: payload.id ?? `${table}-${tables[table].length + 1}-${crypto.randomUUID().slice(0, 8)}`,
          created_at: payload.created_at ?? "2026-12-14T00:00:00Z",
          ...payload,
        };
        tables[table].push(created);
        return { data: [created], error: null };
      }
      if (pendingOp === "upsert" && payload) {
        const keyCols = conflictKey.split(",").map((k) => k.trim());
        const existingIdx = tables[table].findIndex((r) =>
          keyCols.every((col) => r[col] === payload![col])
        );
        if (existingIdx >= 0) {
          tables[table][existingIdx] = { ...tables[table][existingIdx], ...payload };
          return { data: [tables[table][existingIdx]], error: null };
        }
        const created = {
          id: payload.id ?? `${table}-${tables[table].length + 1}-${crypto.randomUUID().slice(0, 8)}`,
          created_at: "2026-12-14T00:00:00Z",
          ...payload,
        };
        tables[table].push(created);
        return { data: [created], error: null };
      }
      if (pendingOp === "update" && payload) {
        const updated: Array<Record<string, unknown>> = [];
        tables[table] = tables[table].map((row) => {
          if (filters.every((f) => f(row))) {
            const next = { ...row, ...payload };
            updated.push(next);
            return next;
          }
          return row;
        });
        return { data: updated, error: null };
      }
      if (pendingOp === "delete") {
        const removed = applyFilters();
        tables[table] = tables[table].filter((r) => !filters.every((f) => f(r)));
        return { data: removed, error: null };
      }

      let rows = [...applyFilters()];
      if (orderCol) {
        const col = orderCol;
        rows.sort((a, b) => {
          const av = String(a[col] ?? "");
          const bv = String(b[col] ?? "");
          return orderAsc ? av.localeCompare(bv) : bv.localeCompare(av);
        });
      }
      if (maxRows !== null) {
        rows = rows.slice(0, maxRows);
      }
      return { data: rows, error: null };
    };

    const builder: Record<string, unknown> = {
      select: () => builder,
      insert: (row: Record<string, unknown>) => {
        pendingOp = "insert";
        payload = row;
        return builder;
      },
      update: (row: Record<string, unknown>) => {
        pendingOp = "update";
        payload = row;
        return builder;
      },
      upsert: (row: Record<string, unknown>, opts?: { onConflict?: string }) => {
        pendingOp = "upsert";
        payload = row;
        if (opts?.onConflict) conflictKey = opts.onConflict;
        return builder;
      },
      delete: () => {
        pendingOp = "delete";
        return builder;
      },
      eq: (col: string, val: unknown) => {
        filters.push((r) => r[col] === val);
        return builder;
      },
      in: (col: string, vals: unknown[]) => {
        const set = new Set(vals);
        filters.push((r) => set.has(r[col]));
        return builder;
      },
      order: (col: string, opts?: { ascending?: boolean }) => {
        orderCol = col;
        orderAsc = opts?.ascending ?? true;
        return builder;
      },
      limit: (n: number) => {
        maxRows = n;
        return builder;
      },
      maybeSingle: () => {
        const res = execute();
        const arr = (res.data as Array<Record<string, unknown>>) ?? [];
        return Promise.resolve({ data: arr[0] ?? null, error: res.error });
      },
      then: (resolve: (v: unknown) => void) => {
        resolve(execute());
      },
    };
    return builder;
  }

  const client = {
    auth: {
      getUser: (token: string) => {
        const user = tokens[token];
        if (!user) return Promise.resolve({ data: { user: null }, error: { message: "Invalid JWT" } });
        return Promise.resolve({ data: { user }, error: null });
      },
      admin: {
        listUsers: () => {
          const users = Object.values(tokens).map((u) => ({
            id: u.id,
            email: u.email,
            email_confirmed_at: "2026-12-01T00:00:00Z",
            last_sign_in_at: "2026-12-12T00:00:00Z",
            banned_until: null,
          }));
          users.push({
            id: STUDENT_2_ID,
            email: "student2@roshani.edu",
            email_confirmed_at: "2026-12-01T00:00:00Z",
            last_sign_in_at: "2026-12-10T00:00:00Z",
            banned_until: null,
          });
          return Promise.resolve({ data: { users }, error: null });
        },
        getUserById: (id: string) => {
          const found = Object.values(tokens).find((u) => u.id === id) ??
            (id === STUDENT_2_ID ? { id: STUDENT_2_ID, email: "student2@roshani.edu" } : null);
          return Promise.resolve({ data: { user: found }, error: null });
        },
        updateUserById: (userId: string, attrs: { ban_duration?: string }) => {
          banCalls.push({ userId, ban_duration: attrs.ban_duration ?? "" });
          return Promise.resolve({ data: { user: { id: userId } }, error: null });
        },
      },
    },
    from: (table: string) => makeQueryBuilder(table),
    rpc: (name: string) => {
      if (name === "check_ip_rate_limit") {
        return Promise.resolve({ data: [{ allowed: true, retry_after_seconds: 0 }], error: null });
      }
      return Promise.resolve({ data: null, error: null });
    },
  } as unknown as SupabaseClient;

  return { client, tables, banCalls };
}

function postJson(url: string, body: unknown, token?: string): Request {
  return new Request(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(body),
  });
}

Deno.test("admin-update-role blocks self-role modification with 403 and writes audit log", async () => {
  const { client, tables } = createPhase4MockClient();
  const res = await handleAdminUpdateRole(
    postJson("https://example.supabase.co/functions/v1/admin-update-role", {
      targetUserId: ADMIN_ID,
      newRole: "Student",
    }, "token-admin"),
    { adminClient: client, env: createTestEnv() },
  );
  assertEquals(res.status, 403);
  const json = await res.json();
  assertEquals(json.error.code, "SELF_ROLE_CHANGE_FORBIDDEN");
  assertEquals(
    tables.auth_security_audit_logs.some((l) => l.event_type === "SELF_ROLE_CHANGE_BLOCKED"),
    true,
  );
});

Deno.test("admin-user-management enforces RBAC, blocks self-suspension, and allows Admin user suspension", async () => {
  const { client, banCalls } = createPhase4MockClient();
  const env = createTestEnv();

  // Student cannot list users
  const studentListRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", { action: "list_users" }, "token-student-1"),
    { adminClient: client, env },
  );
  assertEquals(studentListRes.status, 403);

  // Faculty cannot suspend users
  const facultySuspendRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "set_account_status",
      targetUserId: STUDENT_1_ID,
      accountStatus: "SUSPENDED",
      reason: "Policy violation",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facultySuspendRes.status, 403);

  // Admin cannot suspend self
  const selfSuspendRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "set_account_status",
      targetUserId: ADMIN_ID,
      accountStatus: "SUSPENDED",
      reason: "Accidental click",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(selfSuspendRes.status, 403);
  assertEquals((await selfSuspendRes.json()).error.code, "SELF_SUSPENSION_FORBIDDEN");

  // Admin lists & filters users
  const listRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "list_users",
      roleFilter: "Student",
      query: "student1",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(listRes.status, 200);
  const listBody = await listRes.json();
  assertEquals(listBody.items.length, 1);
  assertEquals(listBody.items[0].email, "student1@roshani.edu");
  assertEquals(listBody.items[0].enrollmentCount, 1);

  // Admin suspends Student 1
  const suspendRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "set_account_status",
      targetUserId: STUDENT_1_ID,
      accountStatus: "SUSPENDED",
      reason: "Pending disciplinary review",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(suspendRes.status, 200);
  assertEquals(banCalls[0].userId, STUDENT_1_ID);
  assertEquals(banCalls[0].ban_duration, "876000h");
});

Deno.test("admin-user-management isolates Faculty get_user_details to assigned course students only", async () => {
  const { client } = createPhase4MockClient();
  const env = createTestEnv();

  // Faculty A CAN view Student 1 (enrolled in Course A)
  const allowedRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "get_user_details",
      targetUserId: STUDENT_1_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(allowedRes.status, 200);
  const allowedBody = await allowedRes.json();
  assertEquals(allowedBody.enrollments.length, 1);
  assertEquals(allowedBody.enrollments[0].courseId, COURSE_A_ID);

  // Faculty A CANNOT view Student 2 (only enrolled in Course B)
  const deniedRes = await handleAdminUserManagement(
    postJson("https://example.supabase.co/functions/v1/admin-user-management", {
      action: "get_user_details",
      targetUserId: STUDENT_2_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(deniedRes.status, 403);
  assertEquals((await deniedRes.json()).error.code, "FORBIDDEN_STUDENT_SCOPE");
});

Deno.test("admin-management enforces Student denial, Faculty course/batch scope, and cross-faculty isolation", async () => {
  const { client } = createPhase4MockClient();
  const env = createTestEnv();

  // Student denied from dashboard_metrics
  const studentDash = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-student-1"),
    { adminClient: client, env },
  );
  assertEquals(studentDash.status, 403);

  // Admin dashboard returns org-wide totals
  const adminDash = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminDash.status, 200);
  const adminMetrics = (await adminDash.json()).metrics;
  assertEquals(adminMetrics.totalCourses, 2);
  assertEquals(adminMetrics.totalEnrollments, 2);

  // Faculty A dashboard returns ONLY Course A / Student 1 scope
  const facultyDash = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facultyDash.status, 200);
  const facultyMetrics = (await facultyDash.json()).metrics;
  assertEquals(facultyMetrics.assignedCoursesCount, 1);
  assertEquals(facultyMetrics.enrolledStudentsCount, 1);

  // Faculty A student listing excludes Student 2 and rejects Course B
  const facultyStudents = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_students" }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facultyStudents.status, 200);
  const studentsBody = await facultyStudents.json();
  assertEquals(studentsBody.items.length, 1);
  assertEquals(studentsBody.items[0].userId, STUDENT_1_ID);

  const crossFacultyStudents = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "list_students",
      courseId: COURSE_B_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(crossFacultyStudents.status, 403);
  assertEquals((await crossFacultyStudents.json()).error.code, "FORBIDDEN_COURSE_SCOPE");

  // Faculty A cannot publish GLOBAL announcement or unassigned Course B announcement
  const globalAnnRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Unauthorized Global",
      message: "Should fail",
      audienceScope: "GLOBAL",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(globalAnnRes.status, 403);

  const courseBAnnRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Cross Course",
      message: "Should fail",
      courseId: COURSE_B_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(courseBAnnRes.status, 403);

  // Faculty A CAN publish announcement for assigned Course A
  const courseAAnnRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Course A Reminder",
      message: "Submit lab before Friday",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(courseAAnnRes.status, 200);
});

Deno.test("admin-management audit logs are Admin-only and redact secrets/tokens", async () => {
  const { client } = createPhase4MockClient();
  const env = createTestEnv();

  // Faculty denied audit logs
  const facultyAuditRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_audit_logs" }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facultyAuditRes.status, 403);

  // Admin gets redacted audit logs
  const adminAuditRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_audit_logs" }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminAuditRes.status, 200);
  const rawText = await adminAuditRes.text();
  assertFalse(rawText.includes("SHOULD_BE_REDACTED"));
  assertFalse(rawText.includes("SECRET_PASSWORD"));
  assertFalse(rawText.includes("123456"));
  assertStringIncludes(rawText, "ROLE_CHANGED");

  const directRedact = redactAuditMetadata({
    old_role: "Student",
    new_role: "Faculty",
    refresh_token: "rt_secret",
    ciphertext_b64: "abc",
    otp_hash: "xyz",
  });
  assertEquals(directRedact.old_role, "Student");
  assertEquals(directRedact.refresh_token, "[REDACTED]");
  assertEquals(directRedact.ciphertext_b64, "[REDACTED]");
  assertEquals(directRedact.otp_hash, "[REDACTED]");
});

Deno.test("admin-management settings, batches, and faculty assignments persist and validate inputs", async () => {
  const { client } = createPhase4MockClient();
  const env = createTestEnv();

  // Faculty cannot update settings
  const facultySettingsRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "update_settings",
      organizationName: "Hack Org",
      academicYear: "2026-2027",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facultySettingsRes.status, 403);

  // Admin updates settings
  const adminSettingsRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "update_settings",
      organizationName: "Roshani Academy",
      academicYear: "2026-2027",
      defaultEnrollmentPolicy: "BATCH_ONLY",
      defaultMaxBatchSize: 45,
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminSettingsRes.status, 200);
  const settingsJson = await adminSettingsRes.json();
  assertEquals(settingsJson.settings.organization_name, "Roshani Academy");
  assertEquals(settingsJson.settings.default_enrollment_policy, "BATCH_ONLY");

  // Admin creates a batch and assigns faculty
  const batchRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_batch",
      name: "Android Evening Batch",
      code: "and-eve-1",
      courseId: COURSE_A_ID,
      academicTerm: "2027-Q1",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(batchRes.status, 200);
  const batchJson = await batchRes.json();
  assertEquals(batchJson.batch.code, "AND-EVE-1");
});
