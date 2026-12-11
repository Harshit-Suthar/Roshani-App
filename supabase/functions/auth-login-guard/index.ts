import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  requireAuthenticatedUser,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import {
  buildLockoutSubjectKey,
  hashSha256Hex,
  isValidEmail,
  JsonParseError,
  loadBruteForcePolicy,
  normalizeEmail,
  readJsonBody,
} from "../_shared/security.ts";

interface LoginGuardRequest {
  email?: string;
  action?: "check" | "record_failure" | "record_success";
  actionType?: "password_login" | "otp_verify";
}

export interface LoginGuardDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

export async function handleLoginGuard(
  req: Request,
  deps: LoginGuardDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  try {
    const body = await readJsonBody<LoginGuardRequest>(req);
    const email = normalizeEmail(body.email ?? "");
    const action = body.action ?? "check";
    const actionType = body.actionType ?? "password_login";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400, undefined, req, env);
    }
    if (!["check", "record_failure", "record_success"].includes(action)) {
      return errorResponse("INVALID_ACTION", "Unsupported login guard action.", 400, undefined, req, env);
    }
    if (!["password_login", "otp_verify"].includes(actionType)) {
      return errorResponse("INVALID_ACTION_TYPE", "Unsupported login guard actionType.", 400, undefined, req, env);
    }

    const adminClient = deps.adminClient ?? createAdminSupabaseClient(env);
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(adminClient, req, "login_guard", 30, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many authentication guard requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const policy = loadBruteForcePolicy(env);
    const subjectKey = buildLockoutSubjectKey(actionType, email);
    const windowSeconds = Math.ceil(policy.attemptWindowMs / 1000);
    const lockoutSeconds = Math.ceil(policy.lockoutDurationMs / 1000);

    if (action === "record_success") {
      // Only an authenticated session belonging to this email may clear its lockout.
      const authCtx = await requireAuthenticatedUser(req, adminClient);
      const sessionEmail = normalizeEmail(authCtx.user.email ?? "");
      if (!sessionEmail || sessionEmail !== email) {
        await writeSecurityAuditLog(adminClient, {
          actorUserId: authCtx.user.id,
          eventType: "LOGIN_LOCKOUT_CLEAR_DENIED",
          status: "DENIED",
          metadata: { action_type: actionType },
        });
        return errorResponse(
          "FORBIDDEN",
          "Authenticated session does not match the target account.",
          403,
          undefined,
          req,
          env,
        );
      }

      const { error: deleteErr } = await adminClient
        .from("auth_lockouts")
        .delete()
        .eq("subject_key", subjectKey);
      if (deleteErr) {
        return errorResponse("LOCKOUT_CLEAR_FAILED", "Unable to reset login guard state.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "LOGIN_LOCKOUT_CLEARED",
        status: "SUCCESS",
        metadata: { action_type: actionType },
      });

      return jsonResponse(
        {
          isLocked: false,
          failedAttempts: 0,
          remainingAttempts: policy.maxFailedAttempts,
          remainingLockoutSeconds: 0,
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "record_failure") {
      const { data: rpcData, error: rpcErr } = await adminClient.rpc(
        "check_and_record_auth_failure",
        {
          p_subject_key: subjectKey,
          p_action_type: actionType,
          p_max_attempts: policy.maxFailedAttempts,
          p_lockout_seconds: lockoutSeconds,
          p_window_seconds: windowSeconds,
          p_now: nowIso,
        },
      );

      if (rpcErr) {
        return errorResponse("LOGIN_GUARD_FAILED", "Unable to update authentication lockout.", 500, undefined, req, env);
      }

      const row = Array.isArray(rpcData) ? rpcData[0] : rpcData;
      const isLocked = Boolean(row?.is_locked);
      const failedAttempts = Number(row?.failed_attempts ?? 0);
      const remainingAttempts = Number(row?.remaining_attempts ?? 0);
      const remainingLockoutSeconds = Number(row?.remaining_lockout_seconds ?? 0);
      const lockedUntil = row?.locked_until ?? null;

      const emailHash = await hashSha256Hex(email);
      await writeSecurityAuditLog(adminClient, {
        eventType: isLocked ? "LOGIN_LOCKOUT_TRIGGERED" : "LOGIN_FAILED_ATTEMPT",
        status: isLocked ? "LOCKED" : "FAILED",
        metadata: {
          email_hash: emailHash,
          action_type: actionType,
          failed_attempts: failedAttempts,
          locked_until: lockedUntil,
        },
      });

      return jsonResponse(
        {
          isLocked,
          failedAttempts,
          remainingAttempts,
          remainingLockoutSeconds,
          lockedUntil,
        },
        isLocked ? 429 : 200,
        {},
        req,
        env,
      );
    }

    // action === "check"
    const { data: checkData, error: checkErr } = await adminClient.rpc(
      "check_auth_lockout_status",
      {
        p_subject_key: subjectKey,
        p_max_attempts: policy.maxFailedAttempts,
        p_window_seconds: windowSeconds,
        p_now: nowIso,
      },
    );

    if (checkErr) {
      return errorResponse("LOGIN_GUARD_FAILED", "Unable to check authentication lockout.", 500, undefined, req, env);
    }

    const row = Array.isArray(checkData) ? checkData[0] : checkData;
    const isLocked = Boolean(row?.is_locked);

    return jsonResponse(
      {
        isLocked,
        failedAttempts: Number(row?.failed_attempts ?? 0),
        remainingAttempts: Number(row?.remaining_attempts ?? policy.maxFailedAttempts),
        remainingLockoutSeconds: Number(row?.remaining_lockout_seconds ?? 0),
        lockedUntil: row?.locked_until ?? null,
      },
      isLocked ? 429 : 200,
      {},
      req,
      env,
    );
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return errorResponse(err.code, err.message, err.status, undefined, req, env);
    }
    if (err instanceof JsonParseError) {
      return errorResponse("INVALID_JSON", err.message, 400, undefined, req, env);
    }
    return errorResponse("LOGIN_GUARD_ERROR", "Login guard failure.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleLoginGuard(req));
}
