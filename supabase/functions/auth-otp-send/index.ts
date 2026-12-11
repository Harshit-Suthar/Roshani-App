import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import {
  buildLockoutSubjectKey,
  hashSha256Hex,
  isValidEmail,
  JsonParseError,
  loadBruteForcePolicy,
  loadOtpPolicy,
  normalizeEmail,
  readJsonBody,
} from "../_shared/security.ts";

interface OtpSendRequest {
  email?: string;
  purpose?: "login" | "signup" | "email_change" | "recovery";
}

export interface OtpSendDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

const ALLOWED_PURPOSES = new Set(["login", "signup", "email_change", "recovery"]);

export async function handleOtpSend(
  req: Request,
  deps: OtpSendDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  try {
    const body = await readJsonBody<OtpSendRequest>(req);
    const email = normalizeEmail(body.email ?? "");
    const purpose = body.purpose ?? "login";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400, undefined, req, env);
    }
    if (!ALLOWED_PURPOSES.has(purpose)) {
      return errorResponse("INVALID_PURPOSE", "Unsupported OTP purpose.", 400, undefined, req, env);
    }

    const adminClient = deps.adminClient ?? createAdminSupabaseClient(env);
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(adminClient, req, "otp_send", 10, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many verification code requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const bfPolicy = loadBruteForcePolicy(env);
    const otpPolicy = loadOtpPolicy(env);
    const subjectKey = buildLockoutSubjectKey("otp_verify", email);
    const windowSeconds = Math.ceil(bfPolicy.attemptWindowMs / 1000);

    // 1. Check brute-force lockout atomically before issuing OTP.
    const { data: lockData, error: lockErr } = await adminClient.rpc(
      "check_auth_lockout_status",
      {
        p_subject_key: subjectKey,
        p_max_attempts: bfPolicy.maxFailedAttempts,
        p_window_seconds: windowSeconds,
        p_now: nowIso,
      },
    );
    if (lockErr) {
      return errorResponse("OTP_SEND_ERROR", "Unable to verify security status.", 500, undefined, req, env);
    }
    const lockRow = Array.isArray(lockData) ? lockData[0] : lockData;
    if (lockRow?.is_locked) {
      return errorResponse(
        "ACCOUNT_LOCKED",
        "Too many failed verification attempts. Try again after the 15-minute lockout expires.",
        429,
        {
          remainingLockoutSeconds: Number(lockRow.remaining_lockout_seconds ?? 900),
          lockedUntil: lockRow.locked_until ?? null,
        },
        req,
        env,
      );
    }

    // 2. Atomically reserve/check cooldown and max resend count via advisory-locked RPC.
    const { data: issueData, error: issueErr } = await adminClient.rpc(
      "issue_email_otp_challenge",
      {
        p_email: email,
        p_purpose: purpose,
        p_expiration_seconds: otpPolicy.expirationSeconds,
        p_cooldown_seconds: otpPolicy.resendCooldownSeconds,
        p_max_resends: otpPolicy.maxResends,
        p_now: nowIso,
      },
    );
    if (issueErr) {
      return errorResponse("OTP_PERSIST_FAILED", "Unable to issue OTP challenge.", 500, undefined, req, env);
    }

    const challenge = Array.isArray(issueData) ? issueData[0] : issueData;
    if (!challenge) {
      return errorResponse("OTP_PERSIST_FAILED", "Unable to issue OTP challenge.", 500, undefined, req, env);
    }

    if (challenge.outcome === "COOLDOWN") {
      const waitSeconds = Number(challenge.retry_after_seconds ?? otpPolicy.resendCooldownSeconds);
      return errorResponse(
        "OTP_RESEND_COOLDOWN",
        `Please wait ${waitSeconds}s before requesting another OTP.`,
        429,
        { retryAfterSeconds: waitSeconds },
        req,
        env,
      );
    }

    if (challenge.outcome === "MAX_RESENDS") {
      return errorResponse(
        "OTP_MAX_RESENDS_EXCEEDED",
        "Maximum OTP resend attempts reached for this window. Please wait until expiration.",
        429,
        { expiresAt: challenge.expires_at },
        req,
        env,
      );
    }

    // 3. Dispatch OTP email via Supabase Auth with generic error messaging (no account enumeration).
    const { error: otpError } = await adminClient.auth.signInWithOtp({
      email,
      options: {
        shouldCreateUser: purpose === "signup",
      },
    });

    const emailHash = await hashSha256Hex(email);
    if (otpError) {
      await adminClient.from("email_otp_challenges").delete().eq("id", challenge.challenge_id);
      await writeSecurityAuditLog(adminClient, {
        eventType: "OTP_DISPATCH_FAILED",
        status: "FAILED",
        metadata: { email_hash: emailHash, purpose },
      });
      return errorResponse(
        "OTP_DISPATCH_FAILED",
        "Unable to dispatch verification code at this time.",
        400,
        undefined,
        req,
        env,
      );
    }

    const resendCount = Number(challenge.resend_count ?? 0);
    await writeSecurityAuditLog(adminClient, {
      eventType: "OTP_SENT",
      status: "SUCCESS",
      metadata: { email_hash: emailHash, purpose, resend_count: resendCount },
    });

    return jsonResponse(
      {
        challengeId: challenge.challenge_id,
        expiresAt: challenge.expires_at,
        resendAvailableAt: challenge.resend_available_at,
        cooldownSeconds: otpPolicy.resendCooldownSeconds,
        remainingResends: Math.max(0, otpPolicy.maxResends - resendCount),
      },
      200,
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
    return errorResponse("OTP_SEND_ERROR", "Failed to send OTP.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleOtpSend(req));
}
