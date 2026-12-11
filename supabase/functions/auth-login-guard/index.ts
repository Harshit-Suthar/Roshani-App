import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import { createAdminSupabaseClient, writeSecurityAuditLog } from "../_shared/authz.ts";
import {
  buildLockoutSubjectKey,
  computeNextFailureState,
  evaluateLockout,
  isValidEmail,
  loadBruteForcePolicy,
  normalizeEmail,
} from "../_shared/security.ts";

interface LoginGuardRequest {
  email?: string;
  action?: "check" | "record_failure" | "record_success";
  actionType?: "password_login" | "otp_verify";
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  try {
    const body = (await req.json()) as LoginGuardRequest;
    const email = normalizeEmail(body.email ?? "");
    const action = body.action ?? "check";
    const actionType = body.actionType ?? "password_login";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400);
    }

    const adminClient = createAdminSupabaseClient();
    const nowMs = Date.now();
    const policy = loadBruteForcePolicy();
    const subjectKey = buildLockoutSubjectKey(actionType, email);

    const { data: existing } = await adminClient
      .from("auth_lockouts")
      .select("*")
      .eq("subject_key", subjectKey)
      .maybeSingle();

    if (action === "record_success") {
      await adminClient.from("auth_lockouts").delete().eq("subject_key", subjectKey);
      return jsonResponse({
        isLocked: false,
        failedAttempts: 0,
        remainingAttempts: policy.maxFailedAttempts,
        remainingLockoutSeconds: 0,
      });
    }

    if (action === "record_failure") {
      const next = computeNextFailureState(existing, subjectKey, actionType, nowMs, policy);
      await adminClient.from("auth_lockouts").upsert({
        subject_key: next.subject_key,
        action_type: next.action_type,
        failed_attempts: next.failed_attempts,
        first_failed_at: next.first_failed_at,
        last_failed_at: next.last_failed_at,
        locked_until: next.locked_until,
        lockout_count: next.lockout_count,
        updated_at: new Date(nowMs).toISOString(),
      });

      await writeSecurityAuditLog(adminClient, {
        eventType: next.evaluation.isLocked ? "LOGIN_LOCKOUT_TRIGGERED" : "LOGIN_FAILED_ATTEMPT",
        status: next.evaluation.isLocked ? "LOCKED" : "FAILED",
        metadata: {
          email,
          action_type: actionType,
          failed_attempts: next.failed_attempts,
          locked_until: next.locked_until,
        },
      });

      return jsonResponse(
        {
          isLocked: next.evaluation.isLocked,
          failedAttempts: next.evaluation.failedAttempts,
          remainingAttempts: next.evaluation.remainingAttempts,
          remainingLockoutSeconds: Math.ceil(next.evaluation.remainingLockoutMs / 1000),
          lockedUntil: next.evaluation.lockedUntilIso,
        },
        next.evaluation.isLocked ? 429 : 200,
      );
    }

    // action === "check"
    const evalResult = evaluateLockout(existing, nowMs, policy);
    return jsonResponse(
      {
        isLocked: evalResult.isLocked,
        failedAttempts: evalResult.failedAttempts,
        remainingAttempts: evalResult.remainingAttempts,
        remainingLockoutSeconds: Math.ceil(evalResult.remainingLockoutMs / 1000),
        lockedUntil: evalResult.lockedUntilIso,
      },
      evalResult.isLocked ? 429 : 200,
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : "Login guard failure.";
    return errorResponse("LOGIN_GUARD_ERROR", message, 400);
  }
});
