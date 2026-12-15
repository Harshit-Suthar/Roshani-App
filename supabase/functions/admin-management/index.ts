import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  AuthContext,
  canonicalRoleGroup,
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  requireAuthenticatedUser,
  requireRole,
  VALID_ROLES,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { clampPage, clampPageSize, redactAuditMetadata } from "../_shared/redaction.ts";
import { isUuid, JsonParseError, readJsonBody } from "../_shared/security.ts";

interface AdminManagementRequest {
  action?: string;
  dateRangeDays?: number;
  courseId?: string;
  batchId?: string;
  facultyUserId?: string;
  studentUserId?: string;
  assignmentRole?: string;
  memberRole?: string;
  userId?: string;
  query?: string;
  eventType?: string;
  statusFilter?: string;
  page?: number;
  pageSize?: number;
  // Batch create/update
  name?: string;
  code?: string;
  academicTerm?: string;
  status?: string;
  maxCapacity?: number | null;
  // Course oversight
  publicationStatus?: string;
  ownerFacultyId?: string | null;
  categoryId?: string | null;
  oversightNotes?: string | null;
  // Announcements
  announcementId?: string;
  title?: string;
  message?: string;
  audienceScope?: string;
  targetRole?: string | null;
  isPublished?: boolean;
  // Alerts
  alertId?: string;
  alertType?: string;
  severity?: string;
  recipientUserId?: string | null;
  // Settings & categories
  organizationName?: string;
  academicYear?: string;
  defaultEnrollmentPolicy?: string;
  inAppAlertsEnabled?: boolean;
  emailNotificationsEnabled?: boolean;
  defaultMaxBatchSize?: number;
  maintenanceMode?: boolean;
  description?: string;
  isActive?: boolean;
  sortOrder?: number;
}

export interface AdminManagementDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

const VALID_ASSIGNMENT_ROLES = new Set(["PRIMARY", "CO_INSTRUCTOR", "REVIEWER"]);
const WRITABLE_ASSIGNMENT_ROLES = new Set(["PRIMARY", "CO_INSTRUCTOR"]);
const VALID_BATCH_STATUSES = new Set(["ACTIVE", "ARCHIVED"]);
const VALID_MEMBER_ROLES = new Set(["STUDENT", "FACULTY"]);
const VALID_PUB_STATUSES = new Set(["DRAFT", "PUBLISHED", "ARCHIVED"]);
const VALID_AUDIENCE_SCOPES = new Set(["GLOBAL", "COURSE", "BATCH", "ROLE"]);
const VALID_ENROLLMENT_POLICIES = new Set(["OPEN", "ADMIN_APPROVAL", "BATCH_ONLY"]);
const VALID_ALERT_TYPES = new Set(["SYSTEM", "SECURITY", "COURSE", "BATCH", "FACULTY", "ANNOUNCEMENT"]);
const VALID_ALERT_SEVERITIES = new Set(["INFO", "WARNING", "CRITICAL"]);

async function resolveFacultyScope(
  adminClient: SupabaseClient,
  facultyUserId: string,
): Promise<{
  courseIds: Set<string>;
  reviewerCourseIds: Set<string>;
  writableCourseIds: Set<string>;
  batchIds: Set<string>;
}> {
  const courseIds = new Set<string>();
  const reviewerCourseIds = new Set<string>();
  const writableCourseIds = new Set<string>();
  const batchIds = new Set<string>();

  const { data: ownedCourses } = await adminClient
    .from("courses")
    .select("id")
    .eq("instructor_id", facultyUserId);

  for (const row of (ownedCourses ?? []) as Array<{ id?: string }>) {
    if (row.id) {
      courseIds.add(row.id);
      writableCourseIds.add(row.id);
    }
  }

  const { data: assignments } = await adminClient
    .from("faculty_course_assignments")
    .select("course_id, assignment_role")
    .eq("faculty_user_id", facultyUserId)
    .eq("is_active", true);

  for (const row of (assignments ?? []) as Array<{ course_id?: string; assignment_role?: string }>) {
    if (!row.course_id) continue;
    courseIds.add(row.course_id);
    const roleUpper = (row.assignment_role ?? "PRIMARY").toUpperCase();
    if (roleUpper === "REVIEWER") {
      reviewerCourseIds.add(row.course_id);
    } else if (WRITABLE_ASSIGNMENT_ROLES.has(roleUpper)) {
      writableCourseIds.add(row.course_id);
    }
  }

  // Explicit active REVIEWER assignment always keeps that course read-only.
  for (const revCourseId of reviewerCourseIds) {
    writableCourseIds.delete(revCourseId);
  }

  const { data: memberships } = await adminClient
    .from("batch_memberships")
    .select("batch_id")
    .eq("user_id", facultyUserId)
    .eq("member_role", "FACULTY")
    .eq("is_active", true);

  for (const row of (memberships ?? []) as Array<{ batch_id?: string }>) {
    if (row.batch_id) batchIds.add(row.batch_id);
  }

  const { data: allBatches } = await adminClient
    .from("batches")
    .select("id, course_id");

  for (const b of (allBatches ?? []) as Array<{ id?: string; course_id?: string }>) {
    if (!b.id || !b.course_id) continue;
    if (batchIds.has(b.id)) {
      courseIds.add(b.course_id);
      // Batch membership must NEVER promote a REVIEWER-assigned course into writableCourseIds.
      if (!reviewerCourseIds.has(b.course_id)) {
        writableCourseIds.add(b.course_id);
      }
    }
    if (courseIds.has(b.course_id)) {
      batchIds.add(b.id);
    }
  }

  return { courseIds, reviewerCourseIds, writableCourseIds, batchIds };
}

function cutoffIso(dateRangeDays: number | undefined, nowMs: number): string | null {
  if (!dateRangeDays || dateRangeDays <= 0) return null;
  const clampedDays = Math.min(365, Math.max(1, Math.trunc(dateRangeDays)));
  return new Date(nowMs - clampedDays * 86_400_000).toISOString();
}

function isAfterCutoff(iso: string | null | undefined, cutoff: string | null): boolean {
  if (!cutoff) return true;
  if (!iso) return false;
  return iso >= cutoff;
}

export async function handleAdminManagement(
  req: Request,
  deps: AdminManagementDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  let authCtx: AuthContext | null = null;
  try {
    authCtx = await requireAuthenticatedUser(
      req,
      deps.adminClient ?? createAdminSupabaseClient(env),
    );
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(
      authCtx.adminClient,
      req,
      "admin_management",
      120,
      60,
      nowIso,
    );
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many management requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const body = await readJsonBody<AdminManagementRequest>(req);
    const action = body.action?.trim() ?? "";
    const callerGroup = canonicalRoleGroup(authCtx.role);

    if (callerGroup === "Student") {
      throw new HttpAuthError(403, "FORBIDDEN_ROLE", "Students cannot access management workflows.");
    }

    const isAdmin = callerGroup === "Admin";
    const scope = isAdmin ? null : await resolveFacultyScope(authCtx.adminClient, authCtx.user.id);

    // -------------------------------------------------------------------------
    // MODULE A: Admin & Faculty Dashboards
    // -------------------------------------------------------------------------
    if (action === "dashboard_metrics") {
      const cutoff = cutoffIso(body.dateRangeDays, nowMs);

      const [{ data: courses }, { data: oversight }, { data: enrollments }, { data: quizzes }, { data: batches }, { data: alerts }] =
        await Promise.all([
          authCtx.adminClient.from("courses").select("id, title, category, created_at"),
          authCtx.adminClient.from("course_oversight_metadata").select("course_id, publication_status"),
          authCtx.adminClient.from("course_enrollments").select("id, user_id, course_id, progress, enrolled_at"),
          authCtx.adminClient.from("quiz_attempts").select("id, user_id, course_id, percentage, submitted_at, started_at"),
          authCtx.adminClient.from("batches").select("id, course_id, status"),
          authCtx.adminClient.from("management_notifications").select("id, target_role, recipient_user_id, course_id, is_read"),
        ]);

      const courseRows = (courses ?? []) as Array<{ id: string; title: string; category: string }>;
      const oversightMap = new Map<string, string>();
      for (const row of (oversight ?? []) as Array<{ course_id: string; publication_status: string }>) {
        oversightMap.set(row.course_id, row.publication_status);
      }

      if (isAdmin) {
        const [{ data: profiles }, { data: auditRows }] = await Promise.all([
          authCtx.adminClient.from("profiles").select("id, role, account_status, created_at"),
          authCtx.adminClient.from("auth_security_audit_logs").select("id, created_at").order("created_at", { ascending: false }).limit(200),
        ]);

        const profileList = (profiles ?? []) as Array<{ id: string; role: string; account_status?: string | null }>;
        const filteredEnrollments = ((enrollments ?? []) as Array<{ progress: number; enrolled_at?: string }>)
          .filter((e) => isAfterCutoff(e.enrolled_at, cutoff));
        const filteredQuizzes = ((quizzes ?? []) as Array<{ percentage: number; submitted_at?: string; started_at?: string }>)
          .filter((q) => isAfterCutoff(q.submitted_at ?? q.started_at, cutoff));
        const filteredAudits = ((auditRows ?? []) as Array<{ created_at?: string }>)
          .filter((a) => isAfterCutoff(a.created_at, cutoff));

        const avgProgress = filteredEnrollments.length > 0
          ? Number(
              (
                (filteredEnrollments.reduce((s, e) => s + Number(e.progress ?? 0), 0) / filteredEnrollments.length) *
                100
              ).toFixed(1),
            )
          : 0;
        const avgQuiz = filteredQuizzes.length > 0
          ? Number(
              (filteredQuizzes.reduce((s, q) => s + Number(q.percentage ?? 0), 0) / filteredQuizzes.length).toFixed(1),
            )
          : 0;

        const batchList = (batches ?? []) as Array<{ status: string }>;
        const alertList = (alerts ?? []) as Array<{ is_read: boolean }>;

        return jsonResponse(
          {
            role: authCtx.role,
            scope: "ORGANIZATION",
            dateRangeDays: body.dateRangeDays ?? 0,
            metrics: {
              totalUsers: profileList.length,
              activeUsers: profileList.filter((p) => (p.account_status ?? "ACTIVE") === "ACTIVE").length,
              suspendedUsers: profileList.filter((p) => p.account_status === "SUSPENDED").length,
              totalFaculty: profileList.filter((p) => p.role === "Faculty" || p.role === "Instructor").length,
              totalStudents: profileList.filter((p) => p.role === "Student").length,
              totalCourses: courseRows.length,
              publishedCourses: courseRows.filter((c) => (oversightMap.get(c.id) ?? "PUBLISHED") === "PUBLISHED").length,
              archivedCourses: courseRows.filter((c) => oversightMap.get(c.id) === "ARCHIVED").length,
              totalEnrollments: filteredEnrollments.length,
              averageProgressPercent: avgProgress,
              quizAttemptsCount: filteredQuizzes.length,
              averageQuizScorePercent: avgQuiz,
              activeBatches: batchList.filter((b) => b.status === "ACTIVE").length,
              unreadAlerts: alertList.filter((a) => !a.is_read).length,
              recentAuditEvents: filteredAudits.length,
            },
          },
          200,
          {},
          req,
          env,
        );
      }

      // Faculty / Instructor strictly scoped metrics
      const assignedCourseIds = scope!.courseIds;
      const assignedBatchIds = scope!.batchIds;

      const scopedEnrollments = ((enrollments ?? []) as Array<{
        user_id: string;
        course_id: string;
        progress: number;
        enrolled_at?: string;
      }>).filter((e) => assignedCourseIds.has(e.course_id) && isAfterCutoff(e.enrolled_at, cutoff));

      const scopedQuizzes = ((quizzes ?? []) as Array<{
        course_id: string;
        percentage: number;
        submitted_at?: string;
        started_at?: string;
      }>).filter((q) => assignedCourseIds.has(q.course_id) && isAfterCutoff(q.submitted_at ?? q.started_at, cutoff));

      const scopedStudents = new Set(scopedEnrollments.map((e) => e.user_id));

      const { data: announcements } = await authCtx.adminClient
        .from("announcements")
        .select("id, course_id");
      const scopedAnnouncementsCount = ((announcements ?? []) as Array<{ course_id?: string | null }>)
        .filter((a) => a.course_id != null && assignedCourseIds.has(a.course_id)).length;

      const scopedUnreadAlerts = ((alerts ?? []) as Array<{
        is_read: boolean;
        recipient_user_id?: string | null;
        target_role?: string | null;
        course_id?: string | null;
      }>).filter((a) =>
        !a.is_read && (
          a.recipient_user_id === authCtx!.user.id ||
          ((a.target_role === "Faculty" || a.target_role === "Instructor") &&
            (a.course_id == null || assignedCourseIds.has(a.course_id)))
        )
      ).length;

      const avgProgress = scopedEnrollments.length > 0
        ? Number(
            ((scopedEnrollments.reduce((s, e) => s + Number(e.progress ?? 0), 0) / scopedEnrollments.length) * 100)
              .toFixed(1),
          )
        : 0;
      const avgQuiz = scopedQuizzes.length > 0
        ? Number((scopedQuizzes.reduce((s, q) => s + Number(q.percentage ?? 0), 0) / scopedQuizzes.length).toFixed(1))
        : 0;

      return jsonResponse(
        {
          role: authCtx.role,
          scope: "FACULTY_ASSIGNED",
          dateRangeDays: body.dateRangeDays ?? 0,
          metrics: {
            assignedCoursesCount: assignedCourseIds.size,
            assignedBatchesCount: assignedBatchIds.size,
            enrolledStudentsCount: scopedStudents.size,
            totalEnrollmentsCount: scopedEnrollments.length,
            averageCourseProgressPercent: avgProgress,
            quizAttemptsCount: scopedQuizzes.length,
            averageQuizScorePercent: avgQuiz,
            courseAnnouncementsCount: scopedAnnouncementsCount,
            unreadAlertsCount: scopedUnreadAlerts,
          },
        },
        200,
        {},
        req,
        env,
      );
    }

    // -------------------------------------------------------------------------
    // MODULE C: Faculty Management & Course Assignments
    // -------------------------------------------------------------------------
    if (action === "list_faculty") {
      const queryText = (body.query ?? "").trim().toLowerCase();
      let profileQuery = authCtx.adminClient
        .from("profiles")
        .select("id, full_name, phone, bio, role, account_status")
        .in("role", ["Faculty", "Instructor"]);

      if (!isAdmin) {
        profileQuery = profileQuery.eq("id", authCtx.user.id);
      }

      const [{ data: facultyProfiles }, { data: assignments }, { data: courses }, { data: enrollments }] =
        await Promise.all([
          profileQuery,
          authCtx.adminClient.from("faculty_course_assignments").select("id, faculty_user_id, course_id, assignment_role, is_active, assigned_at"),
          authCtx.adminClient.from("courses").select("id, title, category"),
          authCtx.adminClient.from("course_enrollments").select("course_id, user_id"),
        ]);

      const courseMap = new Map<string, { title: string; category: string }>();
      for (const c of (courses ?? []) as Array<{ id: string; title: string; category: string }>) {
        courseMap.set(c.id, { title: c.title, category: c.category });
      }

      const studentsByCourse = new Map<string, Set<string>>();
      for (const e of (enrollments ?? []) as Array<{ course_id: string; user_id: string }>) {
        if (!studentsByCourse.has(e.course_id)) studentsByCourse.set(e.course_id, new Set());
        studentsByCourse.get(e.course_id)!.add(e.user_id);
      }

      const activeAssignments = ((assignments ?? []) as Array<{
        id: string;
        faculty_user_id: string;
        course_id: string;
        assignment_role: string;
        is_active: boolean;
        assigned_at: string;
      }>).filter((a) => a.is_active);

      const items = ((facultyProfiles ?? []) as Array<{
        id: string;
        full_name: string | null;
        phone: string | null;
        bio: string | null;
        role: string;
        account_status?: string | null;
      }>).map((fp) => {
        const myAssignments = activeAssignments
          .filter((a) => a.faculty_user_id === fp.id)
          .map((a) => ({
            assignmentId: a.id,
            courseId: a.course_id,
            courseTitle: courseMap.get(a.course_id)?.title ?? a.course_id,
            category: courseMap.get(a.course_id)?.category ?? "",
            assignmentRole: a.assignment_role,
            assignedAt: a.assigned_at,
          }));
        const uniqueStudents = new Set<string>();
        for (const a of myAssignments) {
          for (const sid of studentsByCourse.get(a.courseId) ?? []) {
            uniqueStudents.add(sid);
          }
        }
        return {
          id: fp.id,
          fullName: (fp.full_name ?? "").trim(),
          phone: fp.phone ?? "",
          bio: fp.bio ?? "",
          role: fp.role,
          accountStatus: (fp.account_status ?? "ACTIVE").toUpperCase(),
          assignedCoursesCount: myAssignments.length,
          totalStudentsCount: uniqueStudents.size,
          assignedCourses: myAssignments,
        };
      }).filter((f) => {
        if (!queryText) return true;
        return `${f.fullName} ${f.role} ${f.id}`.toLowerCase().includes(queryText);
      });

      return jsonResponse({ items }, 200, {}, req, env);
    }

    if (action === "assign_faculty_course") {
      requireRole(authCtx, ["Admin"]);
      const facultyUserId = body.facultyUserId?.trim() ?? "";
      const courseId = body.courseId?.trim() ?? "";
      const assignmentRole = (body.assignmentRole?.trim() || "PRIMARY").toUpperCase();

      if (!isUuid(facultyUserId) || !isUuid(courseId)) {
        return errorResponse("INVALID_IDS", "Valid facultyUserId and courseId UUIDs are required.", 400, undefined, req, env);
      }
      if (!VALID_ASSIGNMENT_ROLES.has(assignmentRole)) {
        return errorResponse("INVALID_ASSIGNMENT_ROLE", "assignmentRole must be PRIMARY, CO_INSTRUCTOR, or REVIEWER.", 400, undefined, req, env);
      }

      const { data: facultyProfile } = await authCtx.adminClient
        .from("profiles")
        .select("id, role")
        .eq("id", facultyUserId)
        .maybeSingle();

      if (!facultyProfile) {
        return errorResponse("FACULTY_NOT_FOUND", "Target faculty user not found.", 404, undefined, req, env);
      }
      const targetRole = (facultyProfile as { role: string }).role;
      if (targetRole !== "Faculty" && targetRole !== "Instructor") {
        return errorResponse(
          "INVALID_FACULTY_ROLE",
          "Only users with Faculty or Instructor role can be assigned to courses.",
          400,
          undefined,
          req,
          env,
        );
      }

      const { data: saved, error: upsertErr } = await authCtx.adminClient
        .from("faculty_course_assignments")
        .upsert(
          {
            faculty_user_id: facultyUserId,
            course_id: courseId,
            assignment_role: assignmentRole,
            is_active: true,
            assigned_by: authCtx.user.id,
            assigned_at: nowIso,
          },
          { onConflict: "faculty_user_id,course_id" },
        )
        .select()
        .maybeSingle();

      if (upsertErr) {
        return errorResponse("ASSIGNMENT_FAILED", "Unable to assign faculty to course.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        targetUserId: facultyUserId,
        eventType: "FACULTY_COURSE_ASSIGNED",
        status: "SUCCESS",
        metadata: { course_id: courseId, assignment_role: assignmentRole },
      });

      return jsonResponse({ assigned: true, assignment: saved }, 200, {}, req, env);
    }

    if (action === "unassign_faculty_course") {
      requireRole(authCtx, ["Admin"]);
      const facultyUserId = body.facultyUserId?.trim() ?? "";
      const courseId = body.courseId?.trim() ?? "";
      if (!isUuid(facultyUserId) || !isUuid(courseId)) {
        return errorResponse("INVALID_IDS", "Valid facultyUserId and courseId UUIDs are required.", 400, undefined, req, env);
      }

      await authCtx.adminClient
        .from("faculty_course_assignments")
        .update({ is_active: false })
        .eq("faculty_user_id", facultyUserId)
        .eq("course_id", courseId);

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        targetUserId: facultyUserId,
        eventType: "FACULTY_COURSE_UNASSIGNED",
        status: "SUCCESS",
        metadata: { course_id: courseId },
      });

      return jsonResponse({ unassigned: true }, 200, {}, req, env);
    }

    // -------------------------------------------------------------------------
    // MODULE D: Student Oversight (Admin org-wide; Faculty strictly scoped)
    // -------------------------------------------------------------------------
    if (action === "list_students") {
      const requestedCourseId = body.courseId?.trim() || null;
      const requestedBatchId = body.batchId?.trim() || null;
      const queryText = (body.query ?? "").trim().toLowerCase();
      const page = clampPage(body.page);
      const pageSize = clampPageSize(body.pageSize, 20, 100);

      if (requestedCourseId && !isUuid(requestedCourseId)) {
        return errorResponse("INVALID_COURSE_ID", "courseId must be a valid UUID.", 400, undefined, req, env);
      }
      if (requestedBatchId && !isUuid(requestedBatchId)) {
        return errorResponse("INVALID_BATCH_ID", "batchId must be a valid UUID.", 400, undefined, req, env);
      }

      if (!isAdmin) {
        if (requestedCourseId && !scope!.courseIds.has(requestedCourseId)) {
          return errorResponse(
            "FORBIDDEN_COURSE_SCOPE",
            "You are not assigned to this course.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (requestedBatchId && !scope!.batchIds.has(requestedBatchId)) {
          return errorResponse(
            "FORBIDDEN_BATCH_SCOPE",
            "You are not assigned to this batch.",
            403,
            undefined,
            req,
            env,
          );
        }
      }

      const [{ data: studentProfiles }, { data: enrollments }, { data: quizzes }, { data: lessonProgress }, { data: batchMembers }] =
        await Promise.all([
          authCtx.adminClient.from("profiles").select("id, full_name, role, account_status").eq("role", "Student"),
          authCtx.adminClient.from("course_enrollments").select("user_id, course_id, progress, enrolled_at"),
          authCtx.adminClient.from("quiz_attempts").select("user_id, course_id, percentage, submitted_at, started_at"),
          authCtx.adminClient.from("lesson_progress").select("user_id, course_id, completed, completed_at"),
          authCtx.adminClient.from("batch_memberships").select("batch_id, user_id, member_role, is_active").eq("is_active", true),
        ]);

      const batchStudentIds = new Set<string>();
      if (requestedBatchId) {
        for (const bm of (batchMembers ?? []) as Array<{ batch_id: string; user_id: string; member_role: string }>) {
          if (bm.batch_id === requestedBatchId && bm.member_role === "STUDENT") {
            batchStudentIds.add(bm.user_id);
          }
        }
      }

      const enrollmentList = ((enrollments ?? []) as Array<{
        user_id: string;
        course_id: string;
        progress: number;
        enrolled_at?: string;
      }>).filter((e) => {
        if (!isAdmin && !scope!.courseIds.has(e.course_id)) return false;
        if (requestedCourseId && e.course_id !== requestedCourseId) return false;
        return true;
      });

      const quizList = ((quizzes ?? []) as Array<{
        user_id: string;
        course_id: string;
        percentage: number;
        submitted_at?: string;
        started_at?: string;
      }>).filter((q) => {
        if (!isAdmin && !scope!.courseIds.has(q.course_id)) return false;
        if (requestedCourseId && q.course_id !== requestedCourseId) return false;
        return true;
      });

      const lessonList = ((lessonProgress ?? []) as Array<{
        user_id: string;
        course_id: string;
        completed: boolean;
        completed_at?: string;
      }>).filter((lp) => {
        if (!isAdmin && !scope!.courseIds.has(lp.course_id)) return false;
        if (requestedCourseId && lp.course_id !== requestedCourseId) return false;
        return lp.completed;
      });

      const inactiveThresholdMs = nowMs - 14 * 86_400_000;
      const items = ((studentProfiles ?? []) as Array<{
        id: string;
        full_name: string | null;
        account_status?: string | null;
      }>).map((sp) => {
        const myEnrollments = enrollmentList.filter((e) => e.user_id === sp.id);
        const myQuizzes = quizList.filter((q) => q.user_id === sp.id);
        const myLessons = lessonList.filter((l) => l.user_id === sp.id);

        const avgProgress = myEnrollments.length > 0
          ? Number(((myEnrollments.reduce((s, e) => s + Number(e.progress ?? 0), 0) / myEnrollments.length) * 100).toFixed(1))
          : 0;
        const avgQuiz = myQuizzes.length > 0
          ? Number((myQuizzes.reduce((s, q) => s + Number(q.percentage ?? 0), 0) / myQuizzes.length).toFixed(1))
          : null;

        const timestamps = [
          ...myEnrollments.map((e) => e.enrolled_at),
          ...myQuizzes.map((q) => q.submitted_at ?? q.started_at),
          ...myLessons.map((l) => l.completed_at),
        ].filter((t): t is string => Boolean(t)).sort();
        const lastActivityAt = timestamps.length > 0 ? timestamps[timestamps.length - 1] : null;
        const isInactive = !lastActivityAt || Date.parse(lastActivityAt) < inactiveThresholdMs;

        return {
          userId: sp.id,
          fullName: (sp.full_name ?? "").trim(),
          accountStatus: (sp.account_status ?? "ACTIVE").toUpperCase(),
          enrolledCoursesCount: myEnrollments.length,
          averageProgressPercent: avgProgress,
          completedLessonsCount: myLessons.length,
          quizAttemptsCount: myQuizzes.length,
          averageQuizPercent: avgQuiz,
          lastActivityAt,
          isInactive,
        };
      }).filter((st) => {
        if (!isAdmin && st.enrolledCoursesCount === 0) return false;
        if (requestedCourseId && st.enrolledCoursesCount === 0) return false;
        if (requestedBatchId && !batchStudentIds.has(st.userId)) return false;
        if (queryText && !`${st.fullName} ${st.userId}`.toLowerCase().includes(queryText)) return false;
        return true;
      });

      const totalCount = items.length;
      const fromIdx = page * pageSize;
      const paged = items.slice(fromIdx, fromIdx + pageSize);

      return jsonResponse(
        {
          items: paged,
          page,
          pageSize,
          totalCount,
          hasMore: fromIdx + paged.length < totalCount,
        },
        200,
        {},
        req,
        env,
      );
    }

    // -------------------------------------------------------------------------
    // MODULE E: Course Oversight Metadata
    // -------------------------------------------------------------------------
    if (action === "set_course_oversight") {
      requireRole(authCtx, ["Admin"]);
      const courseId = body.courseId?.trim() ?? "";
      const pubStatus = (body.publicationStatus?.trim() || "PUBLISHED").toUpperCase();
      if (!isUuid(courseId)) {
        return errorResponse("INVALID_COURSE_ID", "Valid courseId UUID is required.", 400, undefined, req, env);
      }
      if (!VALID_PUB_STATUSES.has(pubStatus)) {
        return errorResponse("INVALID_STATUS", "publicationStatus must be DRAFT, PUBLISHED, or ARCHIVED.", 400, undefined, req, env);
      }

      const { data: saved, error: err } = await authCtx.adminClient
        .from("course_oversight_metadata")
        .upsert(
          {
            course_id: courseId,
            publication_status: pubStatus,
            owner_faculty_id: body.ownerFacultyId && isUuid(body.ownerFacultyId) ? body.ownerFacultyId : null,
            category_id: body.categoryId && isUuid(body.categoryId) ? body.categoryId : null,
            oversight_notes: body.oversightNotes?.trim() || null,
            published_at: pubStatus === "PUBLISHED" ? nowIso : null,
            archived_at: pubStatus === "ARCHIVED" ? nowIso : null,
            updated_by: authCtx.user.id,
          },
          { onConflict: "course_id" },
        )
        .select()
        .maybeSingle();

      if (err) {
        return errorResponse("OVERSIGHT_UPDATE_FAILED", "Failed to save course oversight.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "COURSE_OVERSIGHT_UPDATED",
        status: "SUCCESS",
        metadata: { course_id: courseId, new_status: pubStatus },
      });

      return jsonResponse({ updated: true, oversight: saved }, 200, {}, req, env);
    }

    // -------------------------------------------------------------------------
    // MODULE F: Batch & Class Management
    // -------------------------------------------------------------------------
    if (action === "list_batches") {
      const [{ data: batches }, { data: memberships }, { data: courses }] = await Promise.all([
        authCtx.adminClient.from("batches").select("*").order("created_at", { ascending: false }),
        authCtx.adminClient.from("batch_memberships").select("id, batch_id, user_id, member_role, is_active, joined_at"),
        authCtx.adminClient.from("courses").select("id, title"),
      ]);

      const courseMap = new Map<string, string>();
      for (const c of (courses ?? []) as Array<{ id: string; title: string }>) {
        courseMap.set(c.id, c.title);
      }

      const activeMembers = ((memberships ?? []) as Array<{
        id: string;
        batch_id: string;
        user_id: string;
        member_role: string;
        is_active: boolean;
      }>).filter((m) => m.is_active);

      const items = ((batches ?? []) as Array<{
        id: string;
        name: string;
        code: string;
        course_id: string;
        academic_term: string;
        status: string;
        max_capacity: number | null;
        created_at: string;
      }>)
        .filter((b) => isAdmin || scope!.batchIds.has(b.id) || scope!.courseIds.has(b.course_id))
        .map((b) => {
          const members = activeMembers.filter((m) => m.batch_id === b.id);
          return {
            id: b.id,
            name: b.name,
            code: b.code,
            courseId: b.course_id,
            courseTitle: courseMap.get(b.course_id) ?? b.course_id,
            academicTerm: b.academic_term,
            status: b.status,
            maxCapacity: b.max_capacity,
            studentCount: members.filter((m) => m.member_role === "STUDENT").length,
            facultyCount: members.filter((m) => m.member_role === "FACULTY").length,
            createdAt: b.created_at,
          };
        });

      return jsonResponse({ items }, 200, {}, req, env);
    }

    if (action === "save_batch") {
      requireRole(authCtx, ["Admin"]);
      const batchId = body.batchId?.trim() || null;
      const name = body.name?.trim() ?? "";
      const code = body.code?.trim().toUpperCase() ?? "";
      const courseId = body.courseId?.trim() ?? "";
      const academicTerm = body.academicTerm?.trim() ?? "";
      const status = (body.status?.trim() || "ACTIVE").toUpperCase();
      const maxCapacity = body.maxCapacity ?? null;

      if (name.length < 2 || code.length < 2 || !isUuid(courseId)) {
        return errorResponse("INVALID_BATCH_INPUT", "Batch name, code, and valid courseId are required.", 400, undefined, req, env);
      }
      if (!VALID_BATCH_STATUSES.has(status)) {
        return errorResponse("INVALID_BATCH_STATUS", "status must be ACTIVE or ARCHIVED.", 400, undefined, req, env);
      }
      if (maxCapacity !== null && maxCapacity <= 0) {
        return errorResponse("INVALID_CAPACITY", "maxCapacity must be greater than zero.", 400, undefined, req, env);
      }

      if (batchId) {
        if (!isUuid(batchId)) {
          return errorResponse("INVALID_BATCH_ID", "Invalid batchId UUID.", 400, undefined, req, env);
        }
        const { data: updated, error: err } = await authCtx.adminClient
          .from("batches")
          .update({ name, code, course_id: courseId, academic_term: academicTerm, status, max_capacity: maxCapacity })
          .eq("id", batchId)
          .select()
          .maybeSingle();
        if (err || !updated) {
          return errorResponse("BATCH_UPDATE_FAILED", "Failed to update batch.", 400, undefined, req, env);
        }
        return jsonResponse({ saved: true, batch: updated }, 200, {}, req, env);
      }

      const { data: inserted, error: err } = await authCtx.adminClient
        .from("batches")
        .insert({
          name,
          code,
          course_id: courseId,
          academic_term: academicTerm,
          status,
          max_capacity: maxCapacity,
          created_by: authCtx.user.id,
        })
        .select()
        .maybeSingle();
      if (err || !inserted) {
        return errorResponse("BATCH_CREATE_FAILED", "Failed to create batch (check duplicate code).", 400, undefined, req, env);
      }
      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "BATCH_CREATED",
        status: "SUCCESS",
        metadata: { batch_code: code, course_id: courseId },
      });
      return jsonResponse({ saved: true, batch: inserted }, 200, {}, req, env);
    }

    if (action === "assign_batch_member" || action === "remove_batch_member") {
      requireRole(authCtx, ["Admin"]);
      const batchId = body.batchId?.trim() ?? "";
      const userId = body.userId?.trim() ?? "";
      const memberRole = (body.memberRole?.trim() || "STUDENT").toUpperCase();
      if (!isUuid(batchId) || !isUuid(userId)) {
        return errorResponse("INVALID_IDS", "Valid batchId and userId UUIDs are required.", 400, undefined, req, env);
      }
      if (!VALID_MEMBER_ROLES.has(memberRole)) {
        return errorResponse("INVALID_MEMBER_ROLE", "memberRole must be STUDENT or FACULTY.", 400, undefined, req, env);
      }

      if (action === "remove_batch_member") {
        await authCtx.adminClient
          .from("batch_memberships")
          .update({ is_active: false })
          .eq("batch_id", batchId)
          .eq("user_id", userId);
        return jsonResponse({ removed: true }, 200, {}, req, env);
      }

      const { data: saved, error: err } = await authCtx.adminClient
        .from("batch_memberships")
        .upsert(
          {
            batch_id: batchId,
            user_id: userId,
            member_role: memberRole,
            is_active: true,
            assigned_by: authCtx.user.id,
          },
          { onConflict: "batch_id,user_id" },
        )
        .select()
        .maybeSingle();

      if (err) {
        return errorResponse("MEMBERSHIP_FAILED", "Failed to assign batch member.", 500, undefined, req, env);
      }
      return jsonResponse({ assigned: true, membership: saved }, 200, {}, req, env);
    }

    // -------------------------------------------------------------------------
    // MODULE G: Announcement Administration
    // -------------------------------------------------------------------------
    if (action === "list_announcements") {
      const [{ data: announcements }, { data: oversight }] = await Promise.all([
        authCtx.adminClient.from("announcements").select("*").order("created_at", { ascending: false }),
        authCtx.adminClient.from("announcement_oversight").select("*"),
      ]);
      const oversightMap = new Map<string, {
        audience_scope: string;
        target_role: string | null;
        batch_id: string | null;
        is_published: boolean;
      }>();
      for (const o of (oversight ?? []) as Array<{
        announcement_id: string;
        audience_scope: string;
        target_role: string | null;
        batch_id: string | null;
        is_published: boolean;
      }>) {
        oversightMap.set(o.announcement_id, o);
      }

      const items = ((announcements ?? []) as Array<{
        id: string;
        title: string;
        message: string;
        course_id: string | null;
        target_audience?: string | null;
        status?: string | null;
        created_by: string | null;
        created_at: string;
      }>)
        .filter((a) => {
          if (isAdmin) return true;
          // Faculty only see assigned-course announcements (never global or student-wide Admin drafts).
          if (!a.course_id || !scope!.courseIds.has(a.course_id)) {
            return false;
          }
          const meta = oversightMap.get(a.id);
          const audienceScope = (meta?.audience_scope ?? "COURSE").toUpperCase();
          if (audienceScope === "GLOBAL" || audienceScope === "ROLE") {
            return false;
          }
          if (meta?.batch_id && !scope!.batchIds.has(meta.batch_id)) {
            return false;
          }
          if (a.target_audience && a.target_audience !== "course") {
            return false;
          }
          const isPublishedRow =
            (meta?.is_published ?? true) && (a.status == null || a.status === "published");
          if (!isPublishedRow && a.created_by !== authCtx!.user.id) {
            return false;
          }
          return true;
        })
        .map((a) => {
          const meta = oversightMap.get(a.id);
          return {
            id: a.id,
            title: a.title,
            message: a.message,
            courseId: a.course_id,
            createdBy: a.created_by,
            createdAt: a.created_at,
            audienceScope: meta?.audience_scope ?? (a.course_id ? "COURSE" : "GLOBAL"),
            targetRole: meta?.target_role ?? null,
            batchId: meta?.batch_id ?? null,
            isPublished: (meta?.is_published ?? true) && (a.status == null || a.status === "published"),
          };
        });

      return jsonResponse({ items }, 200, {}, req, env);
    }

    if (action === "save_announcement") {
      const title = body.title?.trim() ?? "";
      const message = body.message?.trim() ?? "";
      const rawCourseId = body.courseId?.trim() ?? "";
      const courseId = rawCourseId.length > 0 ? rawCourseId : null;
      const rawBatchId = body.batchId?.trim() ?? "";
      const batchId = rawBatchId.length > 0 ? rawBatchId : null;
      const audienceScope = (body.audienceScope?.trim() || (courseId ? "COURSE" : "GLOBAL")).toUpperCase();
      const rawTargetRole = body.targetRole?.trim() ?? "";
      const targetRole = rawTargetRole.length > 0 ? rawTargetRole : null;
      const isPublished = body.isPublished ?? true;

      const hasRawAnnouncementId =
        body.announcementId !== undefined &&
        body.announcementId !== null &&
        body.announcementId.trim().length > 0;
      const announcementId = hasRawAnnouncementId ? body.announcementId!.trim() : null;

      if (hasRawAnnouncementId && !isUuid(announcementId!)) {
        return errorResponse(
          "INVALID_ANNOUNCEMENT_ID",
          "announcementId must be a valid UUID.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (title.length < 2 || title.length > 200 || message.length < 2 || message.length > 5000) {
        return errorResponse(
          "INVALID_ANNOUNCEMENT",
          "Title (2-200 chars) and message (2-5000 chars) are required.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (!VALID_AUDIENCE_SCOPES.has(audienceScope)) {
        return errorResponse("INVALID_AUDIENCE_SCOPE", "Invalid audienceScope.", 400, undefined, req, env);
      }
      if (courseId !== null && !isUuid(courseId)) {
        return errorResponse("INVALID_COURSE_ID", "courseId must be a valid UUID.", 400, undefined, req, env);
      }
      if (batchId !== null && !isUuid(batchId)) {
        return errorResponse("INVALID_BATCH_ID", "batchId must be a valid UUID.", 400, undefined, req, env);
      }
      if (targetRole !== null && !VALID_ROLES.has(targetRole)) {
        return errorResponse("INVALID_TARGET_ROLE", "targetRole must be a valid role.", 400, undefined, req, env);
      }
      if ((audienceScope === "COURSE" || audienceScope === "BATCH") && !courseId) {
        return errorResponse(
          "COURSE_ID_REQUIRED",
          "courseId is required for COURSE or BATCH announcements.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (audienceScope === "BATCH" && !batchId) {
        return errorResponse(
          "BATCH_ID_REQUIRED",
          "batchId is required for BATCH announcements.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (audienceScope === "ROLE" && !targetRole) {
        return errorResponse(
          "TARGET_ROLE_REQUIRED",
          "targetRole is required for ROLE announcements.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (typeof isPublished !== "boolean") {
        return errorResponse("INVALID_PUBLISH_FLAG", "isPublished must be a boolean.", 400, undefined, req, env);
      }

      if (!isAdmin) {
        if (audienceScope === "GLOBAL" || audienceScope === "ROLE" || !courseId) {
          return errorResponse(
            "FORBIDDEN_GLOBAL_ANNOUNCEMENT",
            "Faculty can only publish course or batch announcements within assigned courses.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (targetRole !== null) {
          return errorResponse(
            "FORBIDDEN_TARGET_ROLE",
            "Faculty cannot set role-based targets on announcements.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (!scope!.writableCourseIds.has(courseId) || (batchId && !scope!.batchIds.has(batchId))) {
          return errorResponse(
            "FORBIDDEN_COURSE_SCOPE",
            "You do not have write permission for this course or batch.",
            403,
            undefined,
            req,
            env,
          );
        }
      }

      let savedAnnouncementId = announcementId;
      const phase3TargetAudience =
        audienceScope === "COURSE" || audienceScope === "BATCH"
          ? "course"
          : audienceScope === "ROLE" && targetRole === "Student"
          ? "students"
          : audienceScope === "ROLE" && (targetRole === "Faculty" || targetRole === "Instructor")
          ? "faculty"
          : "all";
      const phase3Status = isPublished ? "published" : "draft";

      if (announcementId) {
        // Fetch authoritative existing record before any update (never trust caller courseId as ownership proof).
        const { data: existingAnnouncement, error: existingErr } = await authCtx.adminClient
          .from("announcements")
          .select("id, course_id, target_audience, status, created_by")
          .eq("id", announcementId)
          .maybeSingle();

        if (existingErr) {
          return errorResponse(
            "ANNOUNCEMENT_LOOKUP_FAILED",
            "Failed to verify existing announcement.",
            500,
            undefined,
            req,
            env,
          );
        }
        if (!existingAnnouncement) {
          return errorResponse(
            "ANNOUNCEMENT_NOT_FOUND",
            "Announcement not found.",
            404,
            undefined,
            req,
            env,
          );
        }

        const existingTyped = existingAnnouncement as {
          id: string;
          course_id: string | null;
          target_audience?: string | null;
          status?: string | null;
          created_by?: string | null;
        };

        const { data: existingOversight } = await authCtx.adminClient
          .from("announcement_oversight")
          .select("audience_scope, target_role, batch_id")
          .eq("announcement_id", announcementId)
          .maybeSingle();

        const existingOversightScope =
          ((existingOversight as { audience_scope?: string } | null)?.audience_scope ?? "").toUpperCase();

        if (!isAdmin) {
          if (
            !existingTyped.course_id ||
            existingOversightScope === "GLOBAL" ||
            existingOversightScope === "ROLE" ||
            (existingTyped.target_audience != null && existingTyped.target_audience !== "course")
          ) {
            return errorResponse(
              "FORBIDDEN_GLOBAL_ANNOUNCEMENT",
              "Faculty cannot modify global, role-targeted, or admin-only announcements.",
              403,
              undefined,
              req,
              env,
            );
          }
          if (!scope!.writableCourseIds.has(existingTyped.course_id)) {
            return errorResponse(
              "FORBIDDEN_COURSE_SCOPE",
              "Existing announcement belongs to a course outside your write scope.",
              403,
              undefined,
              req,
              env,
            );
          }
          if (existingTyped.created_by && existingTyped.created_by !== authCtx.user.id) {
            return errorResponse(
              "FORBIDDEN_ANNOUNCEMENT_OWNER",
              "Faculty cannot modify another user's announcement.",
              403,
              undefined,
              req,
              env,
            );
          }
          if (courseId !== existingTyped.course_id) {
            return errorResponse(
              "FORBIDDEN_COURSE_TRANSFER",
              "Cannot reassign an existing announcement to a different course.",
              403,
              undefined,
              req,
              env,
            );
          }
        }

        const { data: updated, error: err } = await authCtx.adminClient
          .from("announcements")
          .update({
            title,
            message,
            course_id: isAdmin ? courseId : existingTyped.course_id,
            target_audience: phase3TargetAudience,
            status: phase3Status,
            published_at: isPublished ? nowIso : null,
          })
          .eq("id", announcementId)
          .select("id")
          .maybeSingle();
        if (err || !updated) {
          return errorResponse("ANNOUNCEMENT_UPDATE_FAILED", "Announcement not found or update failed.", 404, undefined, req, env);
        }
      } else {
        const { data: inserted, error: err } = await authCtx.adminClient
          .from("announcements")
          .insert({
            title,
            message,
            course_id: courseId,
            target_audience: phase3TargetAudience,
            status: phase3Status,
            published_at: isPublished ? nowIso : null,
            created_by: authCtx.user.id,
          })
          .select("id")
          .maybeSingle();
        if (err || !inserted) {
          return errorResponse("ANNOUNCEMENT_CREATE_FAILED", "Unable to create announcement.", 500, undefined, req, env);
        }
        savedAnnouncementId = (inserted as { id: string }).id;
      }

      await authCtx.adminClient
        .from("announcement_oversight")
        .upsert(
          {
            announcement_id: savedAnnouncementId,
            audience_scope: audienceScope,
            target_role: targetRole,
            batch_id: batchId,
            is_published: isPublished,
            published_at: isPublished ? nowIso : null,
            updated_by: authCtx.user.id,
          },
          { onConflict: "announcement_id" },
        );

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "ANNOUNCEMENT_SAVED",
        status: "SUCCESS",
        metadata: { audience_scope: audienceScope, course_id: courseId ?? "global" },
      });

      return jsonResponse({ saved: true, announcementId: savedAnnouncementId }, 200, {}, req, env);
    }

    if (action === "delete_announcement") {
      const announcementId = body.announcementId?.trim() ?? "";
      if (!isUuid(announcementId)) {
        return errorResponse("INVALID_ANNOUNCEMENT_ID", "Valid announcementId UUID is required.", 400, undefined, req, env);
      }

      const { data: existing } = await authCtx.adminClient
        .from("announcements")
        .select("id, course_id, created_by")
        .eq("id", announcementId)
        .maybeSingle();

      if (!existing) {
        return errorResponse("NOT_FOUND", "Announcement not found.", 404, undefined, req, env);
      }
      const existingCourseId = (existing as { course_id?: string | null }).course_id ?? null;
      const existingCreatedBy = (existing as { created_by?: string | null }).created_by ?? null;
      if (!isAdmin) {
        if (!existingCourseId || !scope!.writableCourseIds.has(existingCourseId)) {
          return errorResponse("FORBIDDEN_COURSE_SCOPE", "Cannot delete announcement outside assigned writable courses.", 403, undefined, req, env);
        }
        if (existingCreatedBy && existingCreatedBy !== authCtx.user.id) {
          return errorResponse("FORBIDDEN_ANNOUNCEMENT_OWNER", "Faculty cannot delete another user's announcement.", 403, undefined, req, env);
        }
      }

      await authCtx.adminClient.from("announcements").delete().eq("id", announcementId);
      return jsonResponse({ deleted: true }, 200, {}, req, env);
    }

    // -------------------------------------------------------------------------
    // MODULE H: Reporting & Analytics
    // -------------------------------------------------------------------------
    if (action === "get_reports") {
      const cutoff = cutoffIso(body.dateRangeDays, nowMs);
      const filterCourseId = body.courseId?.trim() || null;
      const filterBatchId = body.batchId?.trim() || null;
      const page = clampPage(body.page);
      const pageSize = clampPageSize(body.pageSize, 20, 100);

      if (!isAdmin) {
        if (filterCourseId && !scope!.courseIds.has(filterCourseId)) {
          return errorResponse("FORBIDDEN_COURSE_SCOPE", "You are not assigned to this course.", 403, undefined, req, env);
        }
        if (filterBatchId && !scope!.batchIds.has(filterBatchId)) {
          return errorResponse("FORBIDDEN_BATCH_SCOPE", "You are not assigned to this batch.", 403, undefined, req, env);
        }
      }

      const [{ data: courses }, { data: enrollments }, { data: quizzes }, { data: lessons }, { data: batchMembers }] =
        await Promise.all([
          authCtx.adminClient.from("courses").select("id, title, category, instructor"),
          authCtx.adminClient.from("course_enrollments").select("user_id, course_id, progress, enrolled_at"),
          authCtx.adminClient.from("quiz_attempts").select("user_id, course_id, percentage, submitted_at, started_at"),
          authCtx.adminClient.from("lesson_progress").select("user_id, course_id, completed, completed_at"),
          authCtx.adminClient.from("batch_memberships").select("batch_id, user_id, member_role, is_active").eq("is_active", true),
        ]);

      const batchStudents = new Set<string>();
      if (filterBatchId) {
        for (const bm of (batchMembers ?? []) as Array<{ batch_id: string; user_id: string; member_role: string }>) {
          if (bm.batch_id === filterBatchId && bm.member_role === "STUDENT") {
            batchStudents.add(bm.user_id);
          }
        }
      }

      const courseSummaries = ((courses ?? []) as Array<{
        id: string;
        title: string;
        category: string;
        instructor: string;
      }>)
        .filter((c) => (isAdmin || scope!.courseIds.has(c.id)) && (!filterCourseId || c.id === filterCourseId))
        .map((c) => {
          const cEnrollments = ((enrollments ?? []) as Array<{
            user_id: string;
            course_id: string;
            progress: number;
            enrolled_at?: string;
          }>).filter((e) =>
            e.course_id === c.id &&
            isAfterCutoff(e.enrolled_at, cutoff) &&
            (!filterBatchId || batchStudents.has(e.user_id))
          );

          const cQuizzes = ((quizzes ?? []) as Array<{
            user_id: string;
            course_id: string;
            percentage: number;
            submitted_at?: string;
            started_at?: string;
          }>).filter((q) =>
            q.course_id === c.id &&
            isAfterCutoff(q.submitted_at ?? q.started_at, cutoff) &&
            (!filterBatchId || batchStudents.has(q.user_id))
          );

          const cLessons = ((lessons ?? []) as Array<{
            user_id: string;
            course_id: string;
            completed: boolean;
            completed_at?: string;
          }>).filter((l) =>
            l.course_id === c.id &&
            l.completed &&
            isAfterCutoff(l.completed_at, cutoff) &&
            (!filterBatchId || batchStudents.has(l.user_id))
          );

          const avgProgress = cEnrollments.length > 0
            ? Number(((cEnrollments.reduce((s, e) => s + Number(e.progress ?? 0), 0) / cEnrollments.length) * 100).toFixed(1))
            : 0;
          const avgQuiz = cQuizzes.length > 0
            ? Number((cQuizzes.reduce((s, q) => s + Number(q.percentage ?? 0), 0) / cQuizzes.length).toFixed(1))
            : null;
          const completedCount = cEnrollments.filter((e) => Number(e.progress ?? 0) >= 0.999).length;
          const completionRate = cEnrollments.length > 0
            ? Number(((completedCount / cEnrollments.length) * 100).toFixed(1))
            : 0;

          return {
            courseId: c.id,
            title: c.title,
            category: c.category,
            instructor: c.instructor,
            enrollmentsCount: cEnrollments.length,
            averageProgressPercent: avgProgress,
            completionRatePercent: completionRate,
            completedLessonsCount: cLessons.length,
            quizAttemptsCount: cQuizzes.length,
            averageQuizScorePercent: avgQuiz,
          };
        });

      const totalCount = courseSummaries.length;
      const fromIdx = page * pageSize;
      const paged = courseSummaries.slice(fromIdx, fromIdx + pageSize);

      return jsonResponse(
        {
          scope: isAdmin ? "ORGANIZATION" : "FACULTY_ASSIGNED",
          dateRangeDays: body.dateRangeDays ?? 0,
          courseReports: paged,
          page,
          pageSize,
          totalCount,
          hasMore: fromIdx + paged.length < totalCount,
          definitions: {
            averageProgressPercent: "Mean of enrollment progress values (0..1) scaled to 0-100%.",
            completionRatePercent: "Percentage of filtered enrollments with progress >= 100%.",
            averageQuizScorePercent: "Mean quiz percentage across filtered quiz attempts (null when 0 attempts).",
          },
        },
        200,
        {},
        req,
        env,
      );
    }

    // -------------------------------------------------------------------------
    // MODULE I: Activity & Security Audit Logs (Admin ONLY, Redacted)
    // -------------------------------------------------------------------------
    if (action === "list_audit_logs") {
      requireRole(authCtx, ["Admin"]);
      const cutoff = cutoffIso(body.dateRangeDays, nowMs);
      const eventType = body.eventType?.trim() || null;
      const statusFilter = body.statusFilter?.trim().toUpperCase() || null;
      const queryText = (body.query ?? "").trim().toLowerCase();
      const page = clampPage(body.page);
      const pageSize = clampPageSize(body.pageSize, 25, 100);

      let auditQuery = authCtx.adminClient
        .from("auth_security_audit_logs")
        .select("id, actor_user_id, target_user_id, event_type, status, metadata, created_at")
        .order("created_at", { ascending: false })
        .limit(500);

      if (eventType && eventType !== "ALL") {
        auditQuery = auditQuery.eq("event_type", eventType);
      }
      if (statusFilter && statusFilter !== "ALL") {
        auditQuery = auditQuery.eq("status", statusFilter);
      }

      const { data: logs, error: logsErr } = await auditQuery;
      if (logsErr) {
        return errorResponse("AUDIT_QUERY_FAILED", "Failed to load audit logs.", 500, undefined, req, env);
      }

      const sanitized = ((logs ?? []) as Array<{
        id: number | string;
        actor_user_id: string | null;
        target_user_id: string | null;
        event_type: string;
        status: string;
        metadata: Record<string, unknown>;
        created_at: string;
      }>)
        .filter((row) => isAfterCutoff(row.created_at, cutoff))
        .map((row) => ({
          id: String(row.id),
          actorUserId: row.actor_user_id,
          targetUserId: row.target_user_id,
          eventType: row.event_type,
          status: row.status,
          metadata: redactAuditMetadata(row.metadata),
          createdAt: row.created_at,
        }))
        .filter((row) => {
          if (!queryText) return true;
          const haystack = `${row.eventType} ${row.status} ${row.actorUserId ?? ""} ${row.targetUserId ?? ""} ${JSON.stringify(row.metadata)}`.toLowerCase();
          return haystack.includes(queryText);
        });

      const totalCount = sanitized.length;
      const fromIdx = page * pageSize;
      const paged = sanitized.slice(fromIdx, fromIdx + pageSize);

      return jsonResponse(
        {
          items: paged,
          page,
          pageSize,
          totalCount,
          hasMore: fromIdx + paged.length < totalCount,
        },
        200,
        {},
        req,
        env,
      );
    }

    // -------------------------------------------------------------------------
    // MODULE J: In-App Management Notifications & Alerts
    // -------------------------------------------------------------------------
    if (action === "list_alerts") {
      const { data: alerts } = await authCtx.adminClient
        .from("management_notifications")
        .select("*")
        .order("created_at", { ascending: false })
        .limit(100);

      const items = ((alerts ?? []) as Array<{
        id: string;
        title: string;
        message: string;
        alert_type: string;
        severity: string;
        target_role: string | null;
        recipient_user_id: string | null;
        course_id: string | null;
        batch_id: string | null;
        is_read: boolean;
        created_at: string;
      }>).filter((a) => {
        if (isAdmin) return true;
        return (
          a.recipient_user_id === authCtx!.user.id ||
          ((a.target_role === "Faculty" || a.target_role === "Instructor") &&
            (a.course_id == null || scope!.courseIds.has(a.course_id)))
        );
      });

      return jsonResponse({ items }, 200, {}, req, env);
    }

    if (action === "mark_alert_read") {
      const alertId = body.alertId?.trim() ?? "";
      if (!isUuid(alertId)) {
        return errorResponse("INVALID_ALERT_ID", "Valid alertId UUID is required.", 400, undefined, req, env);
      }

      const { data: existingAlert, error: fetchErr } = await authCtx.adminClient
        .from("management_notifications")
        .select("id, recipient_user_id, target_role, course_id, is_read")
        .eq("id", alertId)
        .maybeSingle();

      if (fetchErr) {
        return errorResponse("ALERT_LOOKUP_FAILED", "Unable to inspect target alert.", 500, undefined, req, env);
      }
      if (!existingAlert) {
        return errorResponse("ALERT_NOT_FOUND", "Alert not found.", 404, undefined, req, env);
      }

      const typedAlert = existingAlert as {
        id: string;
        recipient_user_id: string | null;
        target_role: string | null;
      };

      if (!isAdmin && typedAlert.recipient_user_id !== authCtx.user.id) {
        return errorResponse(
          "FORBIDDEN_ALERT_ACCESS",
          "You can only mark notifications addressed to your account as read.",
          403,
          undefined,
          req,
          env,
        );
      }

      let updateQuery = authCtx.adminClient
        .from("management_notifications")
        .update({ is_read: true, read_at: nowIso })
        .eq("id", alertId);

      if (!isAdmin) {
        updateQuery = updateQuery.eq("recipient_user_id", authCtx.user.id);
      }

      const { data: updatedAlert, error: updateErr } = await updateQuery.select("id").maybeSingle();
      if (updateErr || !updatedAlert) {
        return errorResponse("ALERT_UPDATE_FAILED", "Unable to mark notification as read.", 500, undefined, req, env);
      }
      return jsonResponse({ updated: true, alertId }, 200, {}, req, env);
    }

    if (action === "create_alert") {
      const title = body.title?.trim() ?? "";
      const message = body.message?.trim() ?? "";
      const rawCourseId = body.courseId?.trim() ?? "";
      const courseId = rawCourseId.length > 0 ? rawCourseId : null;
      const rawBatchId = body.batchId?.trim() ?? "";
      const batchId = rawBatchId.length > 0 ? rawBatchId : null;
      const rawTargetRole = body.targetRole?.trim() ?? "";
      const targetRole = rawTargetRole.length > 0 ? rawTargetRole : null;
      const rawRecipientUserId = body.recipientUserId?.trim() ?? "";
      const recipientUserId = rawRecipientUserId.length > 0 ? rawRecipientUserId : null;
      const alertType = (body.alertType?.trim() || "SYSTEM").toUpperCase();
      const severity = (body.severity?.trim() || "INFO").toUpperCase();

      if (title.length < 2 || title.length > 200 || message.length < 2 || message.length > 2000) {
        return errorResponse(
          "INVALID_ALERT",
          "Alert title (2-200 chars) and message (2-2000 chars) are required.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (!VALID_ALERT_TYPES.has(alertType)) {
        return errorResponse(
          "INVALID_ALERT_TYPE",
          "alertType must be SYSTEM, SECURITY, COURSE, BATCH, FACULTY, or ANNOUNCEMENT.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (!VALID_ALERT_SEVERITIES.has(severity)) {
        return errorResponse(
          "INVALID_ALERT_SEVERITY",
          "severity must be INFO, WARNING, or CRITICAL.",
          400,
          undefined,
          req,
          env,
        );
      }
      if (courseId !== null && !isUuid(courseId)) {
        return errorResponse("INVALID_COURSE_ID", "courseId must be a valid UUID.", 400, undefined, req, env);
      }
      if (batchId !== null && !isUuid(batchId)) {
        return errorResponse("INVALID_BATCH_ID", "batchId must be a valid UUID.", 400, undefined, req, env);
      }
      if (recipientUserId !== null && !isUuid(recipientUserId)) {
        return errorResponse("INVALID_RECIPIENT_ID", "recipientUserId must be a valid UUID.", 400, undefined, req, env);
      }
      if (targetRole !== null && !VALID_ROLES.has(targetRole)) {
        return errorResponse(
          "INVALID_TARGET_ROLE",
          "targetRole must be Student, Instructor, Faculty, or Admin.",
          400,
          undefined,
          req,
          env,
        );
      }

      if (!isAdmin) {
        if (!courseId || !scope!.writableCourseIds.has(courseId)) {
          return errorResponse(
            "FORBIDDEN_COURSE_SCOPE",
            "Faculty alerts must target a writable assigned course.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (batchId && !scope!.batchIds.has(batchId)) {
          return errorResponse(
            "FORBIDDEN_BATCH_SCOPE",
            "Faculty cannot target batches outside their assigned scope.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (targetRole === "Admin") {
          return errorResponse(
            "FORBIDDEN_TARGET_ROLE",
            "Faculty cannot create alerts targeting Admin roles.",
            403,
            undefined,
            req,
            env,
          );
        }
        if (alertType === "SECURITY") {
          return errorResponse(
            "FORBIDDEN_ALERT_TYPE",
            "Faculty cannot create SECURITY system alerts.",
            403,
            undefined,
            req,
            env,
          );
        }
      }

      if (recipientUserId !== null) {
        const { data: recipientProfile, error: recipientErr } = await authCtx.adminClient
          .from("profiles")
          .select("id, role")
          .eq("id", recipientUserId)
          .maybeSingle();
        if (recipientErr) {
          return errorResponse("RECIPIENT_LOOKUP_FAILED", "Failed to verify recipient user.", 500, undefined, req, env);
        }
        if (!recipientProfile) {
          return errorResponse("RECIPIENT_NOT_FOUND", "Target recipient user not found.", 404, undefined, req, env);
        }
        if (!isAdmin && (recipientProfile as { role: string }).role === "Admin") {
          return errorResponse(
            "FORBIDDEN_TARGET_ROLE",
            "Faculty cannot direct alerts to Admin users.",
            403,
            undefined,
            req,
            env,
          );
        }
      }

      const { data: inserted, error: err } = await authCtx.adminClient
        .from("management_notifications")
        .insert({
          title,
          message,
          alert_type: alertType,
          severity,
          target_role: targetRole,
          recipient_user_id: recipientUserId,
          course_id: courseId,
          batch_id: batchId,
          created_by: authCtx.user.id,
        })
        .select()
        .maybeSingle();

      if (err) {
        return errorResponse("ALERT_CREATE_FAILED", "Failed to create alert.", 500, undefined, req, env);
      }
      return jsonResponse({ created: true, alert: inserted }, 200, {}, req, env);
    }

    // -------------------------------------------------------------------------
    // MODULE K: Admin Settings & Course Categories
    // -------------------------------------------------------------------------
    if (action === "get_settings") {
      requireRole(authCtx, ["Admin"]);
      const [{ data: settings }, { data: categories }] = await Promise.all([
        authCtx.adminClient.from("admin_organization_settings").select("*").eq("setting_key", "default").maybeSingle(),
        authCtx.adminClient.from("course_categories").select("*").order("sort_order", { ascending: true }),
      ]);
      return jsonResponse({ settings, categories: categories ?? [] }, 200, {}, req, env);
    }

    if (action === "update_settings") {
      requireRole(authCtx, ["Admin"]);
      const orgName = body.organizationName?.trim() ?? "";
      const academicYear = body.academicYear?.trim() ?? "";
      const policy = (body.defaultEnrollmentPolicy?.trim() || "OPEN").toUpperCase();
      const maxBatchSize = body.defaultMaxBatchSize ?? 60;

      if (orgName.length < 2 || academicYear.length < 4) {
        return errorResponse("INVALID_SETTINGS", "Valid organizationName and academicYear are required.", 400, undefined, req, env);
      }
      if (!VALID_ENROLLMENT_POLICIES.has(policy)) {
        return errorResponse("INVALID_POLICY", "Invalid defaultEnrollmentPolicy.", 400, undefined, req, env);
      }
      if (maxBatchSize <= 0 || maxBatchSize > 10000) {
        return errorResponse("INVALID_BATCH_SIZE", "defaultMaxBatchSize must be between 1 and 10000.", 400, undefined, req, env);
      }

      const { data: saved, error: err } = await authCtx.adminClient
        .from("admin_organization_settings")
        .upsert(
          {
            setting_key: "default",
            organization_name: orgName,
            academic_year: academicYear,
            default_enrollment_policy: policy,
            in_app_alerts_enabled: body.inAppAlertsEnabled ?? true,
            email_notifications_enabled: body.emailNotificationsEnabled ?? true,
            default_max_batch_size: maxBatchSize,
            maintenance_mode: body.maintenanceMode ?? false,
            updated_by: authCtx.user.id,
          },
          { onConflict: "setting_key" },
        )
        .select()
        .maybeSingle();

      if (err) {
        return errorResponse("SETTINGS_SAVE_FAILED", "Unable to save settings.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "SETTINGS_UPDATED",
        status: "SUCCESS",
        metadata: { setting_key: "default" },
      });

      return jsonResponse({ updated: true, settings: saved }, 200, {}, req, env);
    }

    if (action === "save_course_category") {
      requireRole(authCtx, ["Admin"]);
      const name = body.name?.trim() ?? "";
      if (name.length < 2) {
        return errorResponse("INVALID_CATEGORY", "Category name is required.", 400, undefined, req, env);
      }

      const { data: saved, error: err } = await authCtx.adminClient
        .from("course_categories")
        .upsert(
          {
            name,
            description: body.description?.trim() ?? "",
            is_active: body.isActive ?? true,
            sort_order: body.sortOrder ?? 0,
            created_by: authCtx.user.id,
          },
          { onConflict: "name" },
        )
        .select()
        .maybeSingle();

      if (err) {
        return errorResponse("CATEGORY_SAVE_FAILED", "Failed to save course category.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "CATEGORY_SAVED",
        status: "SUCCESS",
        metadata: { category_name: name },
      });

      return jsonResponse({ saved: true, category: saved }, 200, {}, req, env);
    }

    return errorResponse("UNSUPPORTED_ACTION", "Unsupported management action.", 400, undefined, req, env);
  } catch (err) {
    if (err instanceof HttpAuthError) {
      if (err.status === 403 && authCtx) {
        try {
          await writeSecurityAuditLog(authCtx.adminClient, {
            actorUserId: authCtx.user.id,
            eventType: "UNAUTHORIZED_MANAGEMENT_ATTEMPT",
            status: "DENIED",
            metadata: { caller_role: authCtx.role },
          });
        } catch {
          // Ignore secondary audit failure
        }
      }
      return errorResponse(err.code, err.message, err.status, undefined, req, env);
    }
    if (err instanceof JsonParseError) {
      return errorResponse("INVALID_JSON", err.message, 400, undefined, req, env);
    }
    return errorResponse("ADMIN_MANAGEMENT_ERROR", "Management request failed.", 500, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleAdminManagement(req));
}
