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

const REVIEWER_ID = "66666666-6666-6666-6666-666666666666";
const ANN_GLOBAL_ID = "eeeeeeee-0000-4000-8000-000000000001";
const ANN_FAC_A_ID = "eeeeeeee-0000-4000-8000-000000000002";
const ANN_FAC_B_ID = "eeeeeeee-0000-4000-8000-000000000003";
const ANN_GLOBAL_DRAFT_ID = "eeeeeeee-0000-4000-8000-000000000004";
const ANN_STUDENT_ROLE_ID = "eeeeeeee-0000-4000-8000-000000000005";
const ANN_CO_INSTRUCTOR_A_DRAFT_ID = "eeeeeeee-0000-4000-8000-000000000006";
const NOTIF_ADMIN_ID = "ffffffff-0000-4000-8000-000000000001";
const NOTIF_FAC_A_ID = "ffffffff-0000-4000-8000-000000000002";
const NOTIF_FAC_B_ID = "ffffffff-0000-4000-8000-000000000003";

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

interface MockControls {
  failProfileStatusUpdate?: boolean;
  failAuthUpdateOnCount?: number;
  failListUsers?: boolean;
  authDirectoryUsers?: Array<{ id: string; email: string }>;
}

function createPhase4MockClient(controls: MockControls = {}): {
  client: SupabaseClient;
  tables: TableStore;
  banCalls: Array<{ userId: string; ban_duration: string }>;
  tokens: Record<string, { id: string; email: string; app_metadata?: Record<string, unknown>; user_metadata?: Record<string, unknown> }>;
} {
  const tokens: Record<string, { id: string; email: string; app_metadata?: Record<string, unknown>; user_metadata?: Record<string, unknown> }> = {
    "token-admin": { id: ADMIN_ID, email: "admin@roshani.edu" },
    "token-faculty-a": { id: FACULTY_A_ID, email: "facultya@roshani.edu" },
    "token-faculty-b": { id: FACULTY_B_ID, email: "facultyb@roshani.edu" },
    "token-student-1": { id: STUDENT_1_ID, email: "student1@roshani.edu" },
    "token-reviewer": { id: REVIEWER_ID, email: "reviewer@roshani.edu" },
  };

  const banCalls: Array<{ userId: string; ban_duration: string }> = [];
  let authUpdateInvocation = 0;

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
        if (table === "profiles" && controls.failProfileStatusUpdate && "account_status" in payload) {
          return { data: [], error: { message: "Simulated profile update failure" } };
        }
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
        listUsers: (params?: { page?: number; perPage?: number }) => {
          if (controls.failListUsers) {
            return Promise.resolve({ data: null, error: { message: "Simulated Auth listUsers outage" } });
          }
          const allUsers = (controls.authDirectoryUsers ?? [
            ...Object.values(tokens).map((u) => ({ id: u.id, email: u.email })),
            { id: STUDENT_2_ID, email: "student2@roshani.edu" },
          ]).map((u) => ({
            id: u.id,
            email: u.email,
            email_confirmed_at: "2026-12-01T00:00:00Z",
            last_sign_in_at: "2026-12-12T00:00:00Z",
            banned_until: null,
          }));
          const page = Math.max(1, params?.page ?? 1);
          const perPage = Math.max(1, params?.perPage ?? 200);
          const start = (page - 1) * perPage;
          return Promise.resolve({ data: { users: allUsers.slice(start, start + perPage) }, error: null });
        },
        getUserById: (id: string) => {
          const found = Object.values(tokens).find((u) => u.id === id) ??
            (id === STUDENT_2_ID ? { id: STUDENT_2_ID, email: "student2@roshani.edu" } : null) ??
            (controls.authDirectoryUsers?.find((u) => u.id === id) ?? null);
          return Promise.resolve({ data: { user: found }, error: null });
        },
        updateUserById: (userId: string, attrs: { ban_duration?: string }) => {
          authUpdateInvocation += 1;
          if (controls.failAuthUpdateOnCount && authUpdateInvocation === controls.failAuthUpdateOnCount) {
            return Promise.resolve({ data: null, error: { message: "Simulated Auth update failure" } });
          }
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

  return { client, tables, banCalls, tokens };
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

Deno.test("Requirement B: authz fails closed for suspended, missing-profile, null/invalid-status accounts and ignores JWT metadata", async () => {
  const env = createTestEnv();

  // 1. Suspended Admin rejected even if JWT app_metadata claims ACTIVE
  {
    const { client, tables, tokens } = createPhase4MockClient();
    const adminRow = tables.profiles.find((p) => p.id === ADMIN_ID)!;
    adminRow.account_status = "SUSPENDED";
    tokens["token-admin"].app_metadata = { account_status: "ACTIVE", role: "Admin" };
    tokens["token-admin"].user_metadata = { account_status: "ACTIVE" };

    const resMgmt = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(resMgmt.status, 403);
    assertEquals((await resMgmt.json()).error.code, "ACCOUNT_SUSPENDED");

    const resRole = await handleAdminUpdateRole(
      postJson("https://example.supabase.co/functions/v1/admin-update-role", { targetUserId: STUDENT_1_ID, newRole: "Faculty" }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(resRole.status, 403);
    assertEquals((await resRole.json()).error.code, "ACCOUNT_SUSPENDED");
  }

  // 2. Suspended Faculty rejected
  {
    const { client, tables } = createPhase4MockClient();
    tables.profiles.find((p) => p.id === FACULTY_A_ID)!.account_status = "SUSPENDED";
    const res = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "get_user_details",
        targetUserId: STUDENT_1_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 403);
    assertEquals((await res.json()).error.code, "ACCOUNT_SUSPENDED");
  }

  // 3. Missing profile rejected fail-closed
  {
    const { client, tables } = createPhase4MockClient();
    tables.profiles = tables.profiles.filter((p) => p.id !== FACULTY_A_ID);
    const res = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 403);
    assertEquals((await res.json()).error.code, "PROFILE_NOT_FOUND");
  }

  // 4. Null and invalid account_status rejected fail-closed
  for (const badStatus of [null, "", "DISABLED", "PENDING"]) {
    const { client, tables } = createPhase4MockClient();
    tables.profiles.find((p) => p.id === ADMIN_ID)!.account_status = badStatus;
    const res = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 403);
    assertEquals((await res.json()).error.code, "ACCOUNT_INACTIVE");
  }
});

Deno.test("Requirement C & G: save_announcement prevents IDOR/course-transfer and list_announcements isolates Faculty visibility", async () => {
  const { client, tables } = createPhase4MockClient();
  const env = createTestEnv();

  tables.announcements = [
    {
      id: ANN_GLOBAL_ID,
      title: "Global Published",
      message: "System-wide update",
      course_id: null,
      target_audience: "all",
      status: "published",
      created_by: ADMIN_ID,
      created_at: "2026-12-01T00:00:00Z",
    },
    {
      id: ANN_GLOBAL_DRAFT_ID,
      title: "Admin Secret Draft",
      message: "Internal Admin draft",
      course_id: null,
      target_audience: "all",
      status: "draft",
      created_by: ADMIN_ID,
      created_at: "2026-12-02T00:00:00Z",
    },
    {
      id: ANN_STUDENT_ROLE_ID,
      title: "Students Only",
      message: "Tuition deadline",
      course_id: null,
      target_audience: "students",
      status: "published",
      created_by: ADMIN_ID,
      created_at: "2026-12-03T00:00:00Z",
    },
    {
      id: ANN_FAC_A_ID,
      title: "Course A Published",
      message: "Week 1 notes",
      course_id: COURSE_A_ID,
      target_audience: "course",
      status: "published",
      created_by: FACULTY_A_ID,
      created_at: "2026-12-04T00:00:00Z",
    },
    {
      id: ANN_FAC_B_ID,
      title: "Course B Published",
      message: "DB lab notes",
      course_id: COURSE_B_ID,
      target_audience: "course",
      status: "published",
      created_by: FACULTY_B_ID,
      created_at: "2026-12-05T00:00:00Z",
    },
    {
      id: ANN_CO_INSTRUCTOR_A_DRAFT_ID,
      title: "Faculty B Draft on Course A",
      message: "Unpublished draft",
      course_id: COURSE_A_ID,
      target_audience: "course",
      status: "draft",
      created_by: FACULTY_B_ID,
      created_at: "2026-12-06T00:00:00Z",
    },
  ];
  tables.announcement_oversight = [
    { announcement_id: ANN_GLOBAL_ID, audience_scope: "GLOBAL", target_role: null, batch_id: null, is_published: true },
    { announcement_id: ANN_GLOBAL_DRAFT_ID, audience_scope: "GLOBAL", target_role: null, batch_id: null, is_published: false },
    { announcement_id: ANN_STUDENT_ROLE_ID, audience_scope: "ROLE", target_role: "Student", batch_id: null, is_published: true },
    { announcement_id: ANN_FAC_A_ID, audience_scope: "COURSE", target_role: null, batch_id: null, is_published: true },
    { announcement_id: ANN_FAC_B_ID, audience_scope: "COURSE", target_role: null, batch_id: null, is_published: true },
    { announcement_id: ANN_CO_INSTRUCTOR_A_DRAFT_ID, audience_scope: "COURSE", target_role: null, batch_id: null, is_published: false },
  ];

  // list_announcements: Faculty A sees ONLY Course A published own announcement (no global, no draft, no student-role, no Course B, no other-author draft)
  const facListRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_announcements" }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facListRes.status, 200);
  const facList = (await facListRes.json()).items as Array<{ id: string }>;
  assertEquals(facList.map((i) => i.id), [ANN_FAC_A_ID]);

  // list_announcements: Admin sees all 6
  const adminListRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_announcements" }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminListRes.status, 200);
  assertEquals((await adminListRes.json()).items.length, 6);

  // Invalid announcement UUID rejected -> 400
  const badUuidRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: "not-a-uuid",
      title: "Updated",
      message: "Body",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(badUuidRes.status, 400);

  // Faculty A tries to hijack global announcement by supplying own courseId -> 403
  const hijackGlobalRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: ANN_GLOBAL_ID,
      title: "Hijacked",
      message: "Hijacked global",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(hijackGlobalRes.status, 403);

  // Faculty A tries to hijack Faculty B's Course B announcement while supplying own COURSE_A_ID -> 403
  const hijackOtherCourseRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: ANN_FAC_B_ID,
      title: "Hijacked B",
      message: "Hijacked course B",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(hijackOtherCourseRes.status, 403);

  // Faculty A tries to edit another Faculty's draft on Course A -> 403
  const editOtherAuthorRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: ANN_CO_INSTRUCTOR_A_DRAFT_ID,
      title: "Hijacked Draft",
      message: "Overwrite",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(editOtherAuthorRes.status, 403);

  // Faculty A updates own Course A announcement -> 200
  const ownUpdateRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: ANN_FAC_A_ID,
      title: "Course A Updated",
      message: "Updated week 1 notes",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(ownUpdateRes.status, 200);

  // Admin updates global announcement -> 200
  const adminUpdateRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      announcementId: ANN_GLOBAL_ID,
      title: "Global Updated",
      message: "Updated system notice",
      audienceScope: "GLOBAL",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminUpdateRes.status, 200);
});

Deno.test("Requirement D & H: mark_alert_read prevents IDOR and create_alert validates enums, UUIDs, and Faculty scope", async () => {
  const { client, tables } = createPhase4MockClient();
  const env = createTestEnv();

  tables.management_notifications = [
    {
      id: NOTIF_ADMIN_ID,
      title: "Admin Security Alert",
      message: "Admin only",
      alert_type: "SECURITY",
      severity: "CRITICAL",
      target_role: "Admin",
      recipient_user_id: null,
      course_id: null,
      batch_id: null,
      is_read: false,
      created_at: "2026-12-12T00:00:00Z",
    },
    {
      id: NOTIF_FAC_A_ID,
      title: "Fac A Alert",
      message: "For Faculty A",
      alert_type: "COURSE",
      severity: "INFO",
      target_role: "Faculty",
      recipient_user_id: FACULTY_A_ID,
      course_id: COURSE_A_ID,
      batch_id: null,
      is_read: false,
      created_at: "2026-12-12T00:00:00Z",
    },
    {
      id: NOTIF_FAC_B_ID,
      title: "Fac B Alert",
      message: "For Faculty B",
      alert_type: "COURSE",
      severity: "WARNING",
      target_role: "Faculty",
      recipient_user_id: FACULTY_B_ID,
      course_id: COURSE_B_ID,
      batch_id: null,
      is_read: false,
      created_at: "2026-12-12T00:00:00Z",
    },
  ];

  // Invalid UUID -> 400
  const invalidAlertRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "mark_alert_read",
      alertId: "bad-alert-id",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(invalidAlertRes.status, 400);

  // Faculty A cannot mark Faculty B's alert or Admin alert read -> 403
  const otherFacAlertRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "mark_alert_read",
      alertId: NOTIF_FAC_B_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(otherFacAlertRes.status, 403);

  const adminAlertByFacRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "mark_alert_read",
      alertId: NOTIF_ADMIN_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(adminAlertByFacRes.status, 403);

  // Faculty A CAN mark own alert read -> 200
  const ownAlertRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "mark_alert_read",
      alertId: NOTIF_FAC_A_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(ownAlertRes.status, 200);
  assertEquals(tables.management_notifications.find((n) => n.id === NOTIF_FAC_A_ID)!.is_read, true);

  // Admin CAN mark Admin alert read -> 200
  const adminMarkRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "mark_alert_read",
      alertId: NOTIF_ADMIN_ID,
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(adminMarkRes.status, 200);

  // create_alert validation: invalid enum & UUID -> 400
  const badTypeRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Bad Alert",
      message: "Invalid enum",
      alertType: "UNKNOWN_TYPE",
      severity: "INFO",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(badTypeRes.status, 400);

  const badBatchUuidRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Bad Batch",
      message: "Invalid UUID",
      alertType: "BATCH",
      severity: "WARNING",
      batchId: "not-a-uuid",
    }, "token-admin"),
    { adminClient: client, env },
  );
  assertEquals(badBatchUuidRes.status, 400);

  // Faculty cannot target unassigned batch or Admin role -> 403
  const unassignedBatchAlert = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Cross Batch",
      message: "Unauthorized batch",
      alertType: "BATCH",
      severity: "INFO",
      courseId: COURSE_A_ID,
      batchId: BATCH_B_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(unassignedBatchAlert.status, 403);

  const targetAdminAlert = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Escalate",
      message: "Targeting Admin",
      alertType: "COURSE",
      severity: "WARNING",
      courseId: COURSE_A_ID,
      targetRole: "Admin",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(targetAdminAlert.status, 403);

  // Valid Faculty alert -> 200
  const validFacAlert = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Lab Reminder",
      message: "Submit Lab 2",
      alertType: "BATCH",
      severity: "INFO",
      courseId: COURSE_A_ID,
      batchId: BATCH_A_ID,
      targetRole: "Student",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(validFacAlert.status, 200);
});

Deno.test("Requirement I: REVIEWER assignment has read-only access and cannot mutate announcements or alerts", async () => {
  const { client, tables } = createPhase4MockClient();
  const env = createTestEnv();

  tables.profiles.push({
    id: REVIEWER_ID,
    full_name: "Reviewer User",
    phone: "",
    bio: "",
    role: "Faculty",
    account_status: "ACTIVE",
    created_at: "2026-12-01T00:00:00Z",
  });
  tables.faculty_course_assignments.push({
    id: "fca-rev",
    faculty_user_id: REVIEWER_ID,
    course_id: COURSE_A_ID,
    assignment_role: "REVIEWER",
    is_active: true,
    assigned_at: "2026-12-01T00:00:00Z",
  });

  // Reviewer CAN read dashboard metrics for assigned course A
  const dashRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(dashRes.status, 200);
  assertEquals((await dashRes.json()).metrics.assignedCoursesCount, 1);

  // Reviewer CANNOT publish announcement or create alert on Course A -> 403
  const annRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Reviewer Write",
      message: "Should fail",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(annRes.status, 403);

  const alertRes = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Reviewer Alert",
      message: "Should fail",
      alertType: "COURSE",
      severity: "INFO",
      courseId: COURSE_A_ID,
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(alertRes.status, 403);
});

Deno.test("Requirement K: user directory paginates beyond page cap and set_account_status compensates partial failures", async () => {
  const env = createTestEnv();

  // 1. Multi-page directory fetch (5 users across 3 pages with perPage=2 -> simulates >5000-user multi-page traversal)
  {
    const extraUsers = [
      { id: ADMIN_ID, email: "admin@roshani.edu" },
      { id: FACULTY_A_ID, email: "facultya@roshani.edu" },
      { id: FACULTY_B_ID, email: "facultyb@roshani.edu" },
      { id: STUDENT_1_ID, email: "student1@roshani.edu" },
      { id: STUDENT_2_ID, email: "student2@roshani.edu" },
    ];
    const { client } = createPhase4MockClient({ authDirectoryUsers: extraUsers });
    const res = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", { action: "list_users", pageSize: 20 }, "token-admin"),
      { adminClient: client, env, authListPerPage: 2 },
    );
    assertEquals(res.status, 200);
    const json = await res.json();
    const stu2 = (json.items as Array<{ id: string; email: string }>).find((i) => i.id === STUDENT_2_ID);
    assertEquals(stu2?.email, "student2@roshani.edu");
  }

  // 2. Missing profile pre-validation rejects with 404 BEFORE mutating Auth ban_duration
  {
    const { client, banCalls } = createPhase4MockClient();
    const res = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "set_account_status",
        targetUserId: "77777777-7777-4000-8000-777777777777",
        accountStatus: "SUSPENDED",
        reason: "Missing profile check",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 404);
    assertEquals(banCalls.length, 0);
  }

  // 3. Profile DB update failure triggers Auth ban rollback compensation
  {
    const { client, banCalls, tables } = createPhase4MockClient({ failProfileStatusUpdate: true });
    const res = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "set_account_status",
        targetUserId: STUDENT_1_ID,
        accountStatus: "SUSPENDED",
        reason: "Simulated DB failure",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 500);
    assertEquals((await res.json()).error.code, "PROFILE_STATUS_UPDATE_FAILED");
    assertEquals(banCalls.length, 2);
    assertEquals(banCalls[0].ban_duration, "876000h");
    assertEquals(banCalls[1].ban_duration, "none");
    assertEquals(
      tables.auth_security_audit_logs.some((l) => l.event_type === "USER_STATUS_UPDATE_ROLLED_BACK"),
      true,
    );
  }

  // 4. Compensation rollback failure surfaces STATUS_SYNC_INCONSISTENT + audit alert
  {
    const { client, tables } = createPhase4MockClient({
      failProfileStatusUpdate: true,
      failAuthUpdateOnCount: 2,
    });
    const res = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "set_account_status",
        targetUserId: STUDENT_1_ID,
        accountStatus: "SUSPENDED",
        reason: "Simulated double failure",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(res.status, 500);
    assertEquals((await res.json()).error.code, "STATUS_SYNC_INCONSISTENT");
    assertEquals(
      tables.auth_security_audit_logs.some((l) => l.event_type === "USER_STATUS_SYNC_INCONSISTENT"),
      true,
    );
  }
});

Deno.test("Additional security regression coverage: delete_announcement, course-transfer block, list_alerts isolation, alert checks, reactivation rollback, and directory error", async () => {
  const env = createTestEnv();

  // 1. delete_announcement IDOR, REVIEWER read-only, cross-owner, and owner delete
  {
    const { client, tables } = createPhase4MockClient();
    const COURSE_C_ID = "cccccccc-0000-4000-8000-000000000099";
    tables.courses.push({
      id: COURSE_C_ID,
      title: "Course C",
      instructor: "Faculty A",
      instructor_id: FACULTY_A_ID,
      category: "Mobile",
      created_at: "2026-12-01T00:00:00Z",
    });
    tables.profiles.push({
      id: REVIEWER_ID,
      full_name: "Reviewer User",
      phone: "",
      bio: "",
      role: "Faculty",
      account_status: "ACTIVE",
      created_at: "2026-12-01T00:00:00Z",
    });
    tables.faculty_course_assignments.push({
      id: "fca-rev",
      faculty_user_id: REVIEWER_ID,
      course_id: COURSE_A_ID,
      assignment_role: "REVIEWER",
      is_active: true,
      assigned_at: "2026-12-01T00:00:00Z",
    });
    tables.announcements = [
      { id: ANN_GLOBAL_ID, title: "Global", message: "Msg", course_id: null, created_by: ADMIN_ID, created_at: "2026-12-01T00:00:00Z" },
      { id: ANN_FAC_A_ID, title: "Own A", message: "Msg", course_id: COURSE_A_ID, created_by: FACULTY_A_ID, created_at: "2026-12-01T00:00:00Z" },
      { id: ANN_FAC_B_ID, title: "Other B", message: "Msg", course_id: COURSE_B_ID, created_by: FACULTY_B_ID, created_at: "2026-12-01T00:00:00Z" },
      { id: ANN_CO_INSTRUCTOR_A_DRAFT_ID, title: "Other Author A", message: "Msg", course_id: COURSE_A_ID, created_by: FACULTY_B_ID, created_at: "2026-12-01T00:00:00Z" },
    ];

    // Faculty A cannot transfer own Course A announcement to another writable Course C
    const transferRes = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "save_announcement",
        announcementId: ANN_FAC_A_ID,
        title: "Transferred",
        message: "Attempt move",
        courseId: COURSE_C_ID,
        audienceScope: "COURSE",
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(transferRes.status, 403);
    assertEquals((await transferRes.json()).error.code, "FORBIDDEN_COURSE_TRANSFER");

    // Faculty A cannot delete global, Course B, or another author's Course A announcement
    const delGlobal = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "delete_announcement",
        announcementId: ANN_GLOBAL_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(delGlobal.status, 403);

    const delOtherCourse = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "delete_announcement",
        announcementId: ANN_FAC_B_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(delOtherCourse.status, 403);

    const delOtherAuthor = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "delete_announcement",
        announcementId: ANN_CO_INSTRUCTOR_A_DRAFT_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(delOtherAuthor.status, 403);
    assertEquals((await delOtherAuthor.json()).error.code, "FORBIDDEN_ANNOUNCEMENT_OWNER");

    // REVIEWER cannot delete Course A announcement
    const delReviewer = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "delete_announcement",
        announcementId: ANN_FAC_A_ID,
      }, "token-reviewer"),
      { adminClient: client, env },
    );
    assertEquals(delReviewer.status, 403);

    // Faculty A CAN delete own Course A announcement
    const delOwn = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "delete_announcement",
        announcementId: ANN_FAC_A_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(delOwn.status, 200);
    assertEquals(tables.announcements.some((a) => a.id === ANN_FAC_A_ID), false);
  }

  // 2. list_alerts isolation and create_alert SECURITY / Admin recipient denials
  {
    const { client, tables } = createPhase4MockClient();
    const NOTIF_FAC_A_ROLE_ID = "ffffffff-0000-4000-8000-000000000004";
    const NOTIF_FAC_B_ROLE_ID = "ffffffff-0000-4000-8000-000000000005";
    tables.management_notifications = [
      { id: NOTIF_ADMIN_ID, title: "Admin", message: "Admin", alert_type: "SECURITY", severity: "CRITICAL", target_role: "Admin", recipient_user_id: null, course_id: null, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
      { id: NOTIF_FAC_A_ID, title: "Fac A Direct", message: "Direct", alert_type: "COURSE", severity: "INFO", target_role: "Faculty", recipient_user_id: FACULTY_A_ID, course_id: COURSE_A_ID, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
      { id: NOTIF_FAC_A_ROLE_ID, title: "Fac A Role Course", message: "Role A", alert_type: "COURSE", severity: "INFO", target_role: "Faculty", recipient_user_id: null, course_id: COURSE_A_ID, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
      { id: NOTIF_FAC_B_ID, title: "Fac B Direct", message: "Direct B", alert_type: "COURSE", severity: "INFO", target_role: "Faculty", recipient_user_id: FACULTY_B_ID, course_id: COURSE_B_ID, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
      { id: NOTIF_FAC_B_ROLE_ID, title: "Fac B Role Course", message: "Role B", alert_type: "COURSE", severity: "INFO", target_role: "Faculty", recipient_user_id: null, course_id: COURSE_B_ID, batch_id: null, is_read: false, created_at: "2026-12-12T00:00:00Z" },
    ];

    const facAlertsRes = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_alerts" }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(facAlertsRes.status, 200);
    const facAlertIds = ((await facAlertsRes.json()).items as Array<{ id: string }>).map((i) => i.id).sort();
    assertEquals(facAlertIds, [NOTIF_FAC_A_ID, NOTIF_FAC_A_ROLE_ID].sort());

    const secAlertRes = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "create_alert",
        title: "Security",
        message: "Should fail",
        alertType: "SECURITY",
        severity: "CRITICAL",
        courseId: COURSE_A_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(secAlertRes.status, 403);
    assertEquals((await secAlertRes.json()).error.code, "FORBIDDEN_ALERT_TYPE");

    const adminRecipientRes = await handleAdminManagement(
      postJson("https://example.supabase.co/functions/v1/admin-management", {
        action: "create_alert",
        title: "Ping Admin",
        message: "Should fail",
        alertType: "COURSE",
        severity: "INFO",
        courseId: COURSE_A_ID,
        recipientUserId: ADMIN_ID,
      }, "token-faculty-a"),
      { adminClient: client, env },
    );
    assertEquals(adminRecipientRes.status, 403);
    assertEquals((await adminRecipientRes.json()).error.code, "FORBIDDEN_TARGET_ROLE");
  }

  // 3. set_account_status reactivation clears reason + rolls back to 876000h on DB failure
  {
    const { client, banCalls, tables } = createPhase4MockClient({ failProfileStatusUpdate: true });
    const stu = tables.profiles.find((p) => p.id === STUDENT_1_ID)!;
    stu.account_status = "SUSPENDED";
    stu.status_reason = "Old suspension";

    const failReactivateRes = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "set_account_status",
        targetUserId: STUDENT_1_ID,
        accountStatus: "ACTIVE",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(failReactivateRes.status, 500);
    assertEquals(banCalls.length, 2);
    assertEquals(banCalls[0].ban_duration, "none");
    assertEquals(banCalls[1].ban_duration, "876000h");
  }
  {
    const { client, banCalls, tables } = createPhase4MockClient();
    const stu = tables.profiles.find((p) => p.id === STUDENT_1_ID)!;
    stu.account_status = "SUSPENDED";
    stu.status_reason = "Old suspension";

    const okReactivateRes = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "set_account_status",
        targetUserId: STUDENT_1_ID,
        accountStatus: "ACTIVE",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(okReactivateRes.status, 200);
    assertEquals(banCalls[0].ban_duration, "none");
    const updatedStu = tables.profiles.find((p) => p.id === STUDENT_1_ID)!;
    assertEquals(updatedStu.account_status, "ACTIVE");
    assertEquals(updatedStu.status_reason, null);
  }

  // 4. fetchAuthUserDirectory fails closed with 502 on upstream listUsers outage
  {
    const { client } = createPhase4MockClient({ failListUsers: true });
    const dirErrRes = await handleAdminUserManagement(
      postJson("https://example.supabase.co/functions/v1/admin-user-management", {
        action: "list_users",
      }, "token-admin"),
      { adminClient: client, env },
    );
    assertEquals(dirErrRes.status, 502);
    assertEquals((await dirErrRes.json()).error.code, "AUTH_DIRECTORY_UNAVAILABLE");
  }
});

Deno.test("Phase A2: resolveFacultyScope prevents REVIEWER batch escalation and enforces active PRIMARY/CO_INSTRUCTOR/inactive/cross-scope rules", async () => {
  const env = createTestEnv();
  const CO_INSTRUCTOR_ID = "77777777-7777-4000-8000-000000000001";
  const INACTIVE_FAC_ID = "77777777-7777-4000-8000-000000000002";

  const { client, tables } = createPhase4MockClient();
  // Add mock tokens for co-instructor and inactive faculty via helper profiles
  // Use REVIEWER_ID for reviewer tests (already mapped to token-reviewer)
  tables.profiles.push(
    { id: REVIEWER_ID, full_name: "Reviewer Batch Fac", phone: "", bio: "", role: "Faculty", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
    { id: CO_INSTRUCTOR_ID, full_name: "Co Instructor", phone: "", bio: "", role: "Faculty", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
    { id: INACTIVE_FAC_ID, full_name: "Inactive Fac", phone: "", bio: "", role: "Faculty", account_status: "ACTIVE", created_at: "2026-12-01T00:00:00Z" },
  );

  // 1 & 2. REVIEWER assigned directly to COURSE_A_ID AND ALSO present in BATCH_A_ID (course A) as FACULTY
  tables.faculty_course_assignments.push(
    {
      id: "fca-rev-a",
      faculty_user_id: REVIEWER_ID,
      course_id: COURSE_A_ID,
      assignment_role: "REVIEWER",
      is_active: true,
      assigned_at: "2026-12-01T00:00:00Z",
    },
    // Inactive assignment on COURSE_B_ID must NOT grant access
    {
      id: "fca-rev-b-inactive",
      faculty_user_id: REVIEWER_ID,
      course_id: COURSE_B_ID,
      assignment_role: "PRIMARY",
      is_active: false,
      assigned_at: "2026-12-01T00:00:00Z",
    },
    // Active CO_INSTRUCTOR assignment on COURSE_A_ID (re-use Faculty B's token for co-instructor verification on Course A)
    {
      id: "fca-co-b-on-a",
      faculty_user_id: FACULTY_B_ID,
      course_id: COURSE_A_ID,
      assignment_role: "CO_INSTRUCTOR",
      is_active: true,
      assigned_at: "2026-12-01T00:00:00Z",
    },
  );
  tables.batch_memberships.push({
    id: "bm-rev-batch-a",
    batch_id: BATCH_A_ID,
    user_id: REVIEWER_ID,
    member_role: "FACULTY",
    is_active: true,
    joined_at: "2026-12-01T00:00:00Z",
  });
  tables.announcements = [
    {
      id: ANN_FAC_A_ID,
      title: "Course A Published",
      message: "Visible to reviewer",
      course_id: COURSE_A_ID,
      target_audience: "course",
      status: "published",
      created_by: FACULTY_A_ID,
      created_at: "2026-12-05T00:00:00Z",
    },
    {
      id: ANN_FAC_B_ID,
      title: "Course B Published",
      message: "Forbidden for reviewer",
      course_id: COURSE_B_ID,
      target_audience: "course",
      status: "published",
      created_by: FACULTY_B_ID,
      created_at: "2026-12-05T00:00:00Z",
    },
  ];

  // 3. REVIEWER + batch membership MUST still be denied announcement write (save_announcement)
  const revWriteAnn = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Escalation Attempt",
      message: "Must be rejected even with batch membership",
      courseId: COURSE_A_ID,
      batchId: BATCH_A_ID,
      audienceScope: "BATCH",
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revWriteAnn.status, 403);
  assertEquals((await revWriteAnn.json()).error.code, "FORBIDDEN_COURSE_SCOPE");

  // 3b. REVIEWER + batch membership MUST still be denied alert creation on COURSE_A_ID
  const revWriteAlert = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "create_alert",
      title: "Alert Escalation",
      message: "Must fail",
      alertType: "COURSE",
      severity: "INFO",
      courseId: COURSE_A_ID,
      batchId: BATCH_A_ID,
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revWriteAlert.status, 403);

  // 4. REVIEWER CAN read permitted Course A data (dashboard_metrics, list_announcements, list_students)
  const revDash = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "dashboard_metrics" }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revDash.status, 200);
  // Only COURSE_A_ID (inactive PRIMARY on COURSE_B_ID MUST NOT be counted!)
  assertEquals((await revDash.json()).metrics.assignedCoursesCount, 1);

  const revAnns = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", { action: "list_announcements" }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revAnns.status, 200);
  const revAnnIds = ((await revAnns.json()).items as Array<{ id: string }>).map((i) => i.id);
  assertEquals(revAnnIds, [ANN_FAC_A_ID]);

  // 5. Active PRIMARY faculty (Faculty A) CAN write to Course A
  const primaryWrite = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Primary Post",
      message: "Allowed for primary",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(primaryWrite.status, 200);

  // 6. Active CO_INSTRUCTOR (Faculty B assigned as CO_INSTRUCTOR on Course A) CAN write to Course A
  const coInstWrite = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Co-Instructor Post",
      message: "Allowed for active co-instructor",
      courseId: COURSE_A_ID,
      audienceScope: "COURSE",
    }, "token-faculty-b"),
    { adminClient: client, env },
  );
  assertEquals(coInstWrite.status, 200);

  // 7 & 8. Inactive assignment on Course B MUST NOT grant REVIEWER read or write access (cross-scope denied)
  const revCrossScopeStudents = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "list_students",
      courseId: COURSE_B_ID,
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revCrossScopeStudents.status, 403);

  const revCrossScopeWrite = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "save_announcement",
      title: "Inactive Primary Write",
      message: "Must fail",
      courseId: COURSE_B_ID,
      audienceScope: "COURSE",
    }, "token-reviewer"),
    { adminClient: client, env },
  );
  assertEquals(revCrossScopeWrite.status, 403);

  // 8b. Primary Faculty A CANNOT access Course B (cross-scope denied)
  const facACrossScope = await handleAdminManagement(
    postJson("https://example.supabase.co/functions/v1/admin-management", {
      action: "list_students",
      courseId: COURSE_B_ID,
    }, "token-faculty-a"),
    { adminClient: client, env },
  );
  assertEquals(facACrossScope.status, 403);
});
