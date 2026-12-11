import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import {
  HttpAuthError,
  requireAuthenticatedUser,
  requireRole,
  VALID_ROLES,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";

interface UpdateRoleRequest {
  targetUserId?: string;
  newRole?: string;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  let actorId: string | null = null;
  try {
    const authCtx = await requireAuthenticatedUser(req);
    actorId = authCtx.user.id;
    requireRole(authCtx, ["Admin"]);

    const body = (await req.json()) as UpdateRoleRequest;
    const targetUserId = body.targetUserId?.trim() ?? "";
    const newRole = body.newRole?.trim() ?? "";

    if (!targetUserId) {
      return errorResponse("INVALID_USER_ID", "targetUserId is required.", 400);
    }
    if (!VALID_ROLES.has(newRole)) {
      return errorResponse(
        "INVALID_ROLE",
        "newRole must be one of: Student, Instructor, Faculty, Admin.",
        400,
      );
    }

    const { data: updatedProfile, error: updateErr } = await authCtx.adminClient
      .from("profiles")
      .update({ role: newRole })
      .eq("id", targetUserId)
      .select("id, full_name, role")
      .maybeSingle();

    if (updateErr) {
      return errorResponse("ROLE_UPDATE_FAILED", updateErr.message, 400);
    }
    if (!updatedProfile) {
      return errorResponse("PROFILE_NOT_FOUND", "Target user profile not found.", 404);
    }

    await writeSecurityAuditLog(authCtx.adminClient, {
      actorUserId: authCtx.user.id,
      targetUserId,
      eventType: "ADMIN_ROLE_UPDATE",
      status: "ALLOWED",
      metadata: { new_role: newRole },
    });

    return jsonResponse({
      updated: true,
      profile: updatedProfile,
    });
  } catch (err) {
    if (err instanceof HttpAuthError) {
      if (err.status === 403 && actorId) {
        try {
          const authCtx = await requireAuthenticatedUser(req);
          await writeSecurityAuditLog(authCtx.adminClient, {
            actorUserId: actorId,
            eventType: "UNAUTHORIZED_ROLE_UPDATE_ATTEMPT",
            status: "DENIED",
            metadata: { caller_role: authCtx.role },
          });
        } catch {
          // Ignore secondary audit failure
        }
      }
      return errorResponse(err.code, err.message, err.status);
    }
    const message = err instanceof Error ? err.message : "Failed to update user role.";
    return errorResponse("ADMIN_ROLE_UPDATE_ERROR", message, 500);
  }
});
