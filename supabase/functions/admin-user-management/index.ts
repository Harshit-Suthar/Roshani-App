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
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { clampPage, clampPageSize } from "../_shared/redaction.ts";
import { isUuid, JsonParseError, readJsonBody } from "../_shared/security.ts";

interface AdminUserManagementRequest {
  action?: string;
  query?: string;
  roleFilter?: string;
  statusFilter?: string;
  page?: number;
  pageSize?: number;
  targetUserId?: string;
  fullName?: string;
  phone?: string;
  bio?: string;
  accountStatus?: string;
  reason?: string;
}

export interface AdminUserManagementDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
  authListPerPage?: number;
}

interface ProfileRow {
  id: string;
  full_name: string | null;
  phone: string | null;
  bio: string | null;
  role: string;
  account_status?: string | null;
  status_reason?: string | null;
  status_updated_at?: string | null;
  created_at?: string | null;
}

interface AuthUserSummary {
  id: string;
  email: string;
  emailConfirmedAt: string | null;
  lastSignInAt: string | null;
  bannedUntil: string | null;
}

const VALID_ACCOUNT_STATUSES = new Set(["ACTIVE", "SUSPENDED"]);
const MAX_AUTH_DIRECTORY_PAGES = 2000;

async function fetchAuthUserDirectory(
  adminClient: SupabaseClient,
  perPageRaw = 200,
): Promise<Map<string, AuthUserSummary>> {
  const map = new Map<string, AuthUserSummary>();
  const perPage = Math.max(1, Math.min(1000, Math.trunc(perPageRaw)));
  let currentPage = 1;

  while (currentPage <= MAX_AUTH_DIRECTORY_PAGES) {
    const { data, error } = await adminClient.auth.admin.listUsers({
      page: currentPage,
      perPage,
    });
    if (error) {
      throw new HttpAuthError(
        502,
        "AUTH_DIRECTORY_UNAVAILABLE",
        "Unable to load authentication user directory.",
      );
    }
    const users = data?.users ?? [];
    if (users.length === 0) {
      break;
    }
    let newlyAdded = 0;
    for (const u of users) {
      const record = u as unknown as {
        id?: string;
        email?: string;
        email_confirmed_at?: string | null;
        last_sign_in_at?: string | null;
        banned_until?: string | null;
      };
      if (record.id) {
        if (!map.has(record.id)) {
          newlyAdded += 1;
        }
        map.set(record.id, {
          id: record.id,
          email: (record.email ?? "").trim().toLowerCase(),
          emailConfirmedAt: record.email_confirmed_at ?? null,
          lastSignInAt: record.last_sign_in_at ?? null,
          bannedUntil: record.banned_until ?? null,
        });
      }
    }
    if (users.length < perPage || newlyAdded === 0) {
      break;
    }
    currentPage += 1;
  }

  if (currentPage > MAX_AUTH_DIRECTORY_PAGES) {
    throw new HttpAuthError(
      500,
      "AUTH_DIRECTORY_PAGE_LIMIT",
      "Authentication directory exceeded safe pagination limit.",
    );
  }
  return map;
}

async function getFacultyAssignedCourseIds(
  adminClient: SupabaseClient,
  facultyUserId: string,
): Promise<Set<string>> {
  const courseIds = new Set<string>();

  const { data: ownedCourses } = await adminClient
    .from("courses")
    .select("id")
    .eq("instructor_id", facultyUserId);

  for (const row of (ownedCourses ?? []) as Array<{ id?: string }>) {
    if (row.id) courseIds.add(row.id);
  }

  const { data: assignments } = await adminClient
    .from("faculty_course_assignments")
    .select("course_id")
    .eq("faculty_user_id", facultyUserId)
    .eq("is_active", true);

  for (const row of (assignments ?? []) as Array<{ course_id?: string }>) {
    if (row.course_id) courseIds.add(row.course_id);
  }

  const { data: batchMembers } = await adminClient
    .from("batch_memberships")
    .select("batch_id")
    .eq("user_id", facultyUserId)
    .eq("member_role", "FACULTY")
    .eq("is_active", true);

  const batchIds = ((batchMembers ?? []) as Array<{ batch_id?: string }>)
    .map((r) => r.batch_id)
    .filter((id): id is string => Boolean(id));

  if (batchIds.length > 0) {
    const { data: batches } = await adminClient
      .from("batches")
      .select("course_id")
      .in("id", batchIds);
    for (const row of (batches ?? []) as Array<{ course_id?: string }>) {
      if (row.course_id) courseIds.add(row.course_id);
    }
  }

  return courseIds;
}

export async function handleAdminUserManagement(
  req: Request,
  deps: AdminUserManagementDeps = {},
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
    const nowIso = new Date((deps.nowMs ?? Date.now)()).toISOString();
    const rate = await enforceIpRateLimit(
      authCtx.adminClient,
      req,
      "admin_user_management",
      60,
      60,
      nowIso,
    );
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many user management requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const body = await readJsonBody<AdminUserManagementRequest>(req);
    const action = body.action?.trim() ?? "";

    if (action === "list_users") {
      requireRole(authCtx, ["Admin"]);

      const queryText = (body.query ?? "").trim().toLowerCase();
      const roleFilter = (body.roleFilter ?? "").trim();
      const statusFilter = (body.statusFilter ?? "").trim().toUpperCase();
      const page = clampPage(body.page);
      const pageSize = clampPageSize(body.pageSize, 20, 100);

      const { data: profilesData, error: profilesErr } = await authCtx.adminClient
        .from("profiles")
        .select("id, full_name, phone, bio, role, account_status, status_reason, status_updated_at, created_at")
        .order("created_at", { ascending: false });

      if (profilesErr) {
        return errorResponse("USER_LIST_FAILED", "Failed to load user profiles.", 500, undefined, req, env);
      }

      const authUsersMap = await fetchAuthUserDirectory(
        authCtx.adminClient,
        deps.authListPerPage ?? 200,
      );
      const { data: enrollmentsData } = await authCtx.adminClient
        .from("course_enrollments")
        .select("user_id, course_id");

      const enrollmentCountMap = new Map<string, number>();
      for (const row of (enrollmentsData ?? []) as Array<{ user_id?: string }>) {
        if (row.user_id) {
          enrollmentCountMap.set(row.user_id, (enrollmentCountMap.get(row.user_id) ?? 0) + 1);
        }
      }

      const merged = ((profilesData ?? []) as ProfileRow[])
        .map((p) => {
          const authUser = authUsersMap.get(p.id);
          const status = (p.account_status ?? "ACTIVE").toUpperCase();
          return {
            id: p.id,
            fullName: (p.full_name ?? "").trim(),
            email: authUser?.email ?? "",
            phone: p.phone ?? "",
            bio: p.bio ?? "",
            role: p.role,
            accountStatus: status,
            statusReason: p.status_reason ?? null,
            statusUpdatedAt: p.status_updated_at ?? null,
            createdAt: p.created_at ?? null,
            lastSignInAt: authUser?.lastSignInAt ?? null,
            emailVerified: Boolean(authUser?.emailConfirmedAt),
            enrollmentCount: enrollmentCountMap.get(p.id) ?? 0,
          };
        })
        .filter((u) => {
          if (roleFilter && roleFilter.toLowerCase() !== "all") {
            if (u.role.toLowerCase() !== roleFilter.toLowerCase()) return false;
          }
          if (statusFilter && statusFilter !== "ALL") {
            if (u.accountStatus !== statusFilter) return false;
          }
          if (queryText) {
            const haystack = `${u.fullName} ${u.email} ${u.role} ${u.id}`.toLowerCase();
            if (!haystack.includes(queryText)) return false;
          }
          return true;
        });

      const totalCount = merged.length;
      const fromIdx = page * pageSize;
      const items = merged.slice(fromIdx, fromIdx + pageSize);

      return jsonResponse(
        {
          items,
          page,
          pageSize,
          totalCount,
          hasMore: fromIdx + items.length < totalCount,
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "get_user_details") {
      requireRole(authCtx, ["Admin", "Faculty", "Instructor"]);
      const targetUserId = body.targetUserId?.trim() ?? "";
      if (!isUuid(targetUserId)) {
        return errorResponse("INVALID_USER_ID", "Valid targetUserId UUID is required.", 400, undefined, req, env);
      }

      const callerGroup = canonicalRoleGroup(authCtx.role);
      let scopedCourseIds: Set<string> | null = null;
      if (callerGroup !== "Admin" && targetUserId !== authCtx.user.id) {
        scopedCourseIds = await getFacultyAssignedCourseIds(authCtx.adminClient, authCtx.user.id);
        if (scopedCourseIds.size === 0) {
          return errorResponse(
            "FORBIDDEN_SCOPE",
            "Faculty has no assigned courses to inspect student details.",
            403,
            undefined,
            req,
            env,
          );
        }
      }

      const { data: profile, error: profileErr } = await authCtx.adminClient
        .from("profiles")
        .select("id, full_name, phone, bio, role, account_status, status_reason, status_updated_at, created_at")
        .eq("id", targetUserId)
        .maybeSingle();

      if (profileErr || !profile) {
        return errorResponse("PROFILE_NOT_FOUND", "Target user profile not found.", 404, undefined, req, env);
      }

      const typedProfile = profile as ProfileRow;
      if (callerGroup !== "Admin" && targetUserId !== authCtx.user.id && typedProfile.role !== "Student") {
        return errorResponse(
          "FORBIDDEN_USER_SCOPE",
          "Faculty may only inspect student details within assigned courses.",
          403,
          undefined,
          req,
          env,
        );
      }

      let enrollmentQuery = authCtx.adminClient
        .from("course_enrollments")
        .select("id, user_id, course_id, progress, enrolled_at")
        .eq("user_id", targetUserId);

      if (scopedCourseIds !== null) {
        enrollmentQuery = enrollmentQuery.in("course_id", Array.from(scopedCourseIds));
      }

      const { data: enrollments } = await enrollmentQuery;
      const enrollmentList = (enrollments ?? []) as Array<{
        id: string;
        course_id: string;
        progress: number;
        enrolled_at: string;
      }>;

      if (scopedCourseIds !== null && enrollmentList.length === 0) {
        return errorResponse(
          "FORBIDDEN_STUDENT_SCOPE",
          "Target user is not enrolled in any of your assigned courses.",
          403,
          undefined,
          req,
          env,
        );
      }

      const courseIds = enrollmentList.map((e) => e.course_id);
      const courseTitleMap = new Map<string, string>();
      if (courseIds.length > 0) {
        const { data: courseRows } = await authCtx.adminClient
          .from("courses")
          .select("id, title")
          .in("id", courseIds);
        for (const c of (courseRows ?? []) as Array<{ id: string; title: string }>) {
          courseTitleMap.set(c.id, c.title);
        }
      }

      let quizQuery = authCtx.adminClient
        .from("quiz_attempts")
        .select("course_id, percentage, submitted_at, started_at")
        .eq("user_id", targetUserId);
      if (scopedCourseIds !== null) {
        quizQuery = quizQuery.in("course_id", Array.from(scopedCourseIds));
      }
      const { data: quizzes } = await quizQuery;
      const quizList = (quizzes ?? []) as Array<{
        course_id: string;
        percentage: number;
        submitted_at?: string | null;
        started_at?: string | null;
      }>;

      let lessonQuery = authCtx.adminClient
        .from("lesson_progress")
        .select("course_id, completed, completed_at")
        .eq("user_id", targetUserId)
        .eq("completed", true);
      if (scopedCourseIds !== null) {
        lessonQuery = lessonQuery.in("course_id", Array.from(scopedCourseIds));
      }
      const { data: completedLessons } = await lessonQuery;

      const { data: authUserResult } = await authCtx.adminClient.auth.admin.getUserById(targetUserId);
      const authUser = authUserResult?.user as unknown as
        | { email?: string; last_sign_in_at?: string | null; email_confirmed_at?: string | null }
        | undefined;

      const averageQuiz =
        quizList.length > 0
          ? Number((quizList.reduce((acc, q) => acc + Number(q.percentage ?? 0), 0) / quizList.length).toFixed(2))
          : null;

      return jsonResponse(
        {
          user: {
            id: typedProfile.id,
            fullName: typedProfile.full_name ?? "",
            email: authUser?.email ?? "",
            phone: typedProfile.phone ?? "",
            bio: typedProfile.bio ?? "",
            role: typedProfile.role,
            accountStatus: (typedProfile.account_status ?? "ACTIVE").toUpperCase(),
            statusReason: typedProfile.status_reason ?? null,
            statusUpdatedAt: typedProfile.status_updated_at ?? null,
            createdAt: typedProfile.created_at ?? null,
            lastSignInAt: authUser?.last_sign_in_at ?? null,
            emailVerified: Boolean(authUser?.email_confirmed_at),
          },
          enrollments: enrollmentList.map((e) => ({
            id: e.id,
            courseId: e.course_id,
            courseTitle: courseTitleMap.get(e.course_id) ?? e.course_id,
            progress: Number(e.progress ?? 0),
            enrolledAt: e.enrolled_at,
          })),
          metrics: {
            enrolledCoursesCount: enrollmentList.length,
            completedLessonsCount: (completedLessons ?? []).length,
            quizAttemptsCount: quizList.length,
            averageQuizPercentage: averageQuiz,
          },
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "update_user_profile") {
      requireRole(authCtx, ["Admin"]);
      const targetUserId = body.targetUserId?.trim() ?? "";
      const fullName = body.fullName?.trim() ?? "";
      const phone = body.phone?.trim() ?? "";
      const bio = body.bio?.trim() ?? "";

      if (!isUuid(targetUserId)) {
        return errorResponse("INVALID_USER_ID", "Valid targetUserId UUID is required.", 400, undefined, req, env);
      }
      if (fullName.length < 2 || fullName.length > 120) {
        return errorResponse("INVALID_NAME", "Full name must be between 2 and 120 characters.", 400, undefined, req, env);
      }
      if (phone.length > 32) {
        return errorResponse("INVALID_PHONE", "Phone number exceeds maximum length.", 400, undefined, req, env);
      }
      if (bio.length > 1000) {
        return errorResponse("INVALID_BIO", "Bio exceeds maximum length of 1000 characters.", 400, undefined, req, env);
      }

      const { data: updated, error: updateErr } = await authCtx.adminClient
        .from("profiles")
        .update({
          full_name: fullName,
          phone,
          bio,
        })
        .eq("id", targetUserId)
        .select("id, full_name, phone, bio, role, account_status")
        .maybeSingle();

      if (updateErr || !updated) {
        return errorResponse("PROFILE_UPDATE_FAILED", "Unable to update target profile.", 404, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        targetUserId,
        eventType: "ADMIN_PROFILE_UPDATED",
        status: "SUCCESS",
        metadata: {
          fields_updated: ["full_name", "phone", "bio"],
        },
      });

      return jsonResponse({ updated: true, profile: updated }, 200, {}, req, env);
    }

    if (action === "set_account_status") {
      requireRole(authCtx, ["Admin"]);
      const targetUserId = body.targetUserId?.trim() ?? "";
      const accountStatus = body.accountStatus?.trim().toUpperCase() ?? "";
      const reason = body.reason?.trim() ?? "";

      if (!isUuid(targetUserId)) {
        return errorResponse("INVALID_USER_ID", "Valid targetUserId UUID is required.", 400, undefined, req, env);
      }
      if (!VALID_ACCOUNT_STATUSES.has(accountStatus)) {
        return errorResponse("INVALID_STATUS", "accountStatus must be ACTIVE or SUSPENDED.", 400, undefined, req, env);
      }
      if (targetUserId === authCtx.user.id) {
        await writeSecurityAuditLog(authCtx.adminClient, {
          actorUserId: authCtx.user.id,
          targetUserId,
          eventType: "SELF_SUSPENSION_BLOCKED",
          status: "DENIED",
          metadata: { new_status: accountStatus },
        });
        return errorResponse(
          "SELF_SUSPENSION_FORBIDDEN",
          "Administrators cannot suspend or alter their own account status.",
          403,
          undefined,
          req,
          env,
        );
      }
      if (accountStatus === "SUSPENDED" && reason.length < 3) {
        return errorResponse(
          "REASON_REQUIRED",
          "A reason (minimum 3 characters) is required when suspending an account.",
          400,
          undefined,
          req,
          env,
        );
      }

      // 1. Pre-validate target profile and Auth account before mutating Auth state.
      const { data: existingProfile, error: existingProfileErr } = await authCtx.adminClient
        .from("profiles")
        .select("id, full_name, role, account_status")
        .eq("id", targetUserId)
        .maybeSingle();

      if (existingProfileErr) {
        return errorResponse("PROFILE_LOOKUP_FAILED", "Unable to verify target user profile.", 500, undefined, req, env);
      }
      if (!existingProfile) {
        return errorResponse("PROFILE_NOT_FOUND", "Target user profile not found.", 404, undefined, req, env);
      }

      const { data: authLookup, error: authLookupErr } = await authCtx.adminClient.auth.admin.getUserById(targetUserId);
      if (authLookupErr || !authLookup?.user) {
        return errorResponse("AUTH_USER_NOT_FOUND", "Target authentication account not found.", 404, undefined, req, env);
      }

      const previousProfileStatus =
        ((existingProfile as { account_status?: string | null }).account_status ?? "ACTIVE").toUpperCase();
      const previousBanDuration = previousProfileStatus === "SUSPENDED" ? "876000h" : "none";
      const banDuration = accountStatus === "SUSPENDED" ? "876000h" : "none";

      // 2. Apply Auth ban/unban first, then synchronize profile with compensation on failure.
      const { error: authBanErr } = await authCtx.adminClient.auth.admin.updateUserById(
        targetUserId,
        { ban_duration: banDuration } as Record<string, unknown>,
      );

      if (authBanErr) {
        await writeSecurityAuditLog(authCtx.adminClient, {
          actorUserId: authCtx.user.id,
          targetUserId,
          eventType: "USER_STATUS_UPDATE_FAILED",
          status: "FAILED",
          metadata: { new_status: accountStatus, reason: "auth_update_failed" },
        });
        return errorResponse(
          "AUTH_STATUS_UPDATE_FAILED",
          "Unable to update user authentication status.",
          500,
          undefined,
          req,
          env,
        );
      }

      const { data: updatedProfile, error: profileUpdateErr } = await authCtx.adminClient
        .from("profiles")
        .update({
          account_status: accountStatus,
          status_reason: accountStatus === "SUSPENDED" ? reason : null,
          status_updated_at: nowIso,
          status_updated_by: authCtx.user.id,
        })
        .eq("id", targetUserId)
        .select("id, full_name, role, account_status, status_reason, status_updated_at")
        .maybeSingle();

      if (profileUpdateErr || !updatedProfile) {
        // Compensate: revert Auth ban state so Auth and database profile never drift out of sync.
        const { error: rollbackErr } = await authCtx.adminClient.auth.admin.updateUserById(
          targetUserId,
          { ban_duration: previousBanDuration } as Record<string, unknown>,
        );
        await writeSecurityAuditLog(authCtx.adminClient, {
          actorUserId: authCtx.user.id,
          targetUserId,
          eventType: rollbackErr ? "USER_STATUS_SYNC_INCONSISTENT" : "USER_STATUS_UPDATE_ROLLED_BACK",
          status: "FAILED",
          metadata: {
            new_status: accountStatus,
            old_status: previousProfileStatus,
            reason: rollbackErr ? "compensation_failed" : "profile_update_failed_reverted_auth",
          },
        });
        if (rollbackErr) {
          return errorResponse(
            "STATUS_SYNC_INCONSISTENT",
            "Profile status update failed and authentication rollback also failed. Manual reconciliation is required.",
            500,
            undefined,
            req,
            env,
          );
        }
        return errorResponse(
          "PROFILE_STATUS_UPDATE_FAILED",
          "Unable to update user profile status; authentication status change was rolled back.",
          500,
          undefined,
          req,
          env,
        );
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        targetUserId,
        eventType: "USER_STATUS_UPDATED",
        status: "SUCCESS",
        metadata: {
          old_status: previousProfileStatus,
          new_status: accountStatus,
          reason: accountStatus === "SUSPENDED" ? reason : "reactivated",
        },
      });

      return jsonResponse({ updated: true, profile: updatedProfile }, 200, {}, req, env);
    }

    return errorResponse("UNSUPPORTED_ACTION", "Unsupported user management action.", 400, undefined, req, env);
  } catch (err) {
    if (err instanceof HttpAuthError) {
      if (err.status === 403 && authCtx) {
        try {
          await writeSecurityAuditLog(authCtx.adminClient, {
            actorUserId: authCtx.user.id,
            eventType: "UNAUTHORIZED_USER_MANAGEMENT_ATTEMPT",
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
    return errorResponse("ADMIN_USER_MANAGEMENT_ERROR", "User management operation failed.", 500, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleAdminUserManagement(req));
}
