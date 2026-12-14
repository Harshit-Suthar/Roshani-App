import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  AuthContext,
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  requireAuthenticatedUser,
  requireRole,
  VALID_ROLES,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { isUuid, JsonParseError, readJsonBody } from "../_shared/security.ts";

interface UpdateRoleRequest {
  targetUserId?: string;
  newRole?: string;
}

export interface AdminUpdateRoleDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

export async function handleAdminUpdateRole(
  req: Request,
  deps: AdminUpdateRoleDeps = {},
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
    const rate = await enforceIpRateLimit(authCtx.adminClient, req, "admin_update_role", 20, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many role update requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }
    requireRole(authCtx, ["Admin"]);

    const body = await readJsonBody<UpdateRoleRequest>(req);
    const targetUserId = body.targetUserId?.trim() ?? "";
    const newRole = body.newRole?.trim() ?? "";

    if (!isUuid(targetUserId)) {
      return errorResponse("INVALID_USER_ID", "Valid targetUserId UUID is required.", 400, undefined, req, env);
    }
    if (targetUserId === authCtx.user.id) {
      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        targetUserId,
        eventType: "SELF_ROLE_CHANGE_BLOCKED",
        status: "DENIED",
        metadata: { attempted_role: newRole },
      });
      return errorResponse(
        "SELF_ROLE_CHANGE_FORBIDDEN",
        "Administrators cannot modify their own role.",
        403,
        undefined,
        req,
        env,
      );
    }
    if (!VALID_ROLES.has(newRole)) {
      return errorResponse(
        "INVALID_ROLE",
        "newRole must be one of: Student, Instructor, Faculty, Admin.",
        400,
        undefined,
        req,
        env,
      );
    }

    const { data: updatedProfile, error: updateErr } = await authCtx.adminClient.rpc(
      "admin_update_user_role",
      {
        target_user_id: targetUserId,
        new_role: newRole,
        actor_user_id: authCtx.user.id,
      },
    );

    if (updateErr) {
      const errCode = (updateErr as { code?: string }).code ?? "";
      const errMsg = updateErr.message?.toLowerCase() ?? "";
      if (errCode === "P0002" || errMsg.includes("not found")) {
        return errorResponse("PROFILE_NOT_FOUND", "Target user profile not found.", 404, undefined, req, env);
      }
      return errorResponse("ROLE_UPDATE_FAILED", "Unable to update target user role.", 400, undefined, req, env);
    }

    const profileRow = Array.isArray(updatedProfile) ? updatedProfile[0] : updatedProfile;
    if (!profileRow) {
      return errorResponse("PROFILE_NOT_FOUND", "Target user profile not found.", 404, undefined, req, env);
    }

    return jsonResponse(
      {
        updated: true,
        profile: profileRow,
      },
      200,
      {},
      req,
      env,
    );
  } catch (err) {
    if (err instanceof HttpAuthError) {
      if (err.status === 403 && authCtx) {
        try {
          await writeSecurityAuditLog(authCtx.adminClient, {
            actorUserId: authCtx.user.id,
            eventType: "UNAUTHORIZED_ROLE_UPDATE_ATTEMPT",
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
    return errorResponse("ADMIN_ROLE_UPDATE_ERROR", "Failed to update user role.", 500, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleAdminUpdateRole(req));
}
