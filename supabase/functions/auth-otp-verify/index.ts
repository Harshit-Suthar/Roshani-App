import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { encryptTokenAes256Gcm, parseKeyringFromEnv } from "../_shared/crypto.ts";
import {
  buildLockoutSubjectKey,
  hashSha256Hex,
  isValidEmail,
  JsonParseError,
  loadBruteForcePolicy,
  normalizeEmail,
  readJsonBody,
  sanitizeSessionForClient,
} from "../_shared/security.ts";

interface OtpVerifyRequest {
  email?: string;
  token?: string;
  type?: "email" | "signup" | "magiclink" | "recovery" | "email_change";
}

export interface OtpVerifyDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

const ALLOWED_TYPES = new Set(["email", "signup", "magiclink", "recovery", "email_change"]);

export async function handleOtpVerify(
  req: Request,
  deps: OtpVerifyDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  try {
    const body = await readJsonBody<OtpVerifyRequest>(req);
    const email = normalizeEmail(body.email ?? "");
    const token = (body.token ?? "").trim();
    const type = body.type ?? "email";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400, undefined, req, env);
    }
    if (!/^\d{6,8}$/.test(token)) {
      return errorResponse("INVALID_OTP_FORMAT", "OTP must be a 6 to 8 digit numeric code.", 400, undefined, req, env);
    }
    if (!ALLOWED_TYPES.has(type)) {
      return errorResponse("INVALID_OTP_TYPE", "Unsupported OTP verification type.", 400, undefined, req, env);
    }

    const adminClient = deps.adminClient ?? createAdminSupabaseClient(env);
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(adminClient, req, "otp_verify", 15, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many OTP verification requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const bfPolicy = loadBruteForcePolicy(env);
    const subjectKey = buildLockoutSubjectKey("otp_verify", email);
    const windowSeconds = Math.ceil(bfPolicy.attemptWindowMs / 1000);
    const lockoutSeconds = Math.ceil(bfPolicy.lockoutDurationMs / 1000);

    // 1. Check 15-minute brute-force lockout atomically.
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
      return errorResponse("OTP_VERIFY_ERROR", "Unable to verify security status.", 500, undefined, req, env);
    }

    const lockRow = Array.isArray(lockData) ? lockData[0] : lockData;
    if (lockRow?.is_locked) {
      return errorResponse(
        "ACCOUNT_LOCKED",
        "Too many invalid OTP attempts. Locked for 15 minutes.",
        429,
        {
          remainingLockoutSeconds: Number(lockRow.remaining_lockout_seconds ?? 900),
          lockedUntil: lockRow.locked_until ?? null,
        },
        req,
        env,
      );
    }

    // 2. Require an active, unexpired OTP challenge matching email & purpose.
    const expectedPurpose =
      type === "signup"
        ? "signup"
        : type === "recovery"
        ? "recovery"
        : type === "email_change"
        ? "email_change"
        : "login";

    const { data: latestChallenge, error: challengeErr } = await adminClient
      .from("email_otp_challenges")
      .select("*")
      .eq("email", email)
      .eq("purpose", expectedPurpose)
      .is("verified_at", null)
      .order("created_at", { ascending: false })
      .limit(1)
      .maybeSingle();

    if (challengeErr) {
      return errorResponse("OTP_VERIFY_ERROR", "Unable to verify OTP challenge.", 500, undefined, req, env);
    }

    if (!latestChallenge) {
      return errorResponse(
        "OTP_CHALLENGE_NOT_FOUND",
        "No active verification code found. Please request a new OTP.",
        400,
        undefined,
        req,
        env,
      );
    }

    if (Date.parse(latestChallenge.expires_at) <= nowMs) {
      return errorResponse(
        "OTP_EXPIRED",
        "This verification code has expired. Please request a new OTP.",
        410,
        undefined,
        req,
        env,
      );
    }
    if ((latestChallenge.failed_attempts ?? 0) >= bfPolicy.maxFailedAttempts) {
      return errorResponse(
        "ACCOUNT_LOCKED",
        "Maximum OTP attempts exceeded for this code. Please wait 15 minutes and request a new OTP.",
        429,
        undefined,
        req,
        env,
      );
    }

    // 3. Verify OTP with Supabase Auth.
    const { data: verifyData, error: verifyError } = await adminClient.auth.verifyOtp({
      email,
      token,
      type,
    });

    const emailHash = await hashSha256Hex(email);

    if (verifyError || !verifyData.user) {
      const { data: failData, error: failErr } = await adminClient.rpc(
        "record_otp_verification_result",
        {
          p_email: email,
          p_challenge_id: latestChallenge.id,
          p_success: false,
          p_max_attempts: bfPolicy.maxFailedAttempts,
          p_lockout_seconds: lockoutSeconds,
          p_window_seconds: windowSeconds,
          p_now: nowIso,
        },
      );
      if (failErr) {
        return errorResponse("OTP_VERIFY_ERROR", "Unable to record verification attempt.", 500, undefined, req, env);
      }

      const failRow = Array.isArray(failData) ? failData[0] : failData;
      const isLocked = Boolean(failRow?.is_locked);
      const remainingAttempts = Number(failRow?.remaining_attempts ?? 0);
      const remainingLockoutSeconds = Number(failRow?.remaining_lockout_seconds ?? 0);
      const isExpired = verifyError?.message?.toLowerCase().includes("expired") ?? false;

      await writeSecurityAuditLog(adminClient, {
        eventType: isExpired ? "OTP_EXPIRED" : "OTP_INVALID",
        status: isLocked ? "LOCKED" : "FAILED",
        metadata: {
          email_hash: emailHash,
          remaining_attempts: remainingAttempts,
        },
      });

      if (isLocked) {
        return errorResponse(
          "ACCOUNT_LOCKED",
          "Maximum OTP attempts exceeded. Locked for 15 minutes.",
          429,
          { remainingLockoutSeconds },
          req,
          env,
        );
      }

      return errorResponse(
        isExpired ? "OTP_EXPIRED" : "INVALID_OTP",
        isExpired ? "Verification code has expired." : "Invalid verification code.",
        isExpired ? 410 : 401,
        { remainingAttempts },
        req,
        env,
      );
    }

    // 4. Atomically consume challenge and clear lockout (prevents concurrent double-verify race).
    const { data: successData, error: successErr } = await adminClient.rpc(
      "record_otp_verification_result",
      {
        p_email: email,
        p_challenge_id: latestChallenge.id,
        p_success: true,
        p_max_attempts: bfPolicy.maxFailedAttempts,
        p_lockout_seconds: lockoutSeconds,
        p_window_seconds: windowSeconds,
        p_now: nowIso,
      },
    );
    if (successErr) {
      return errorResponse("OTP_VERIFY_ERROR", "Unable to finalize OTP verification.", 500, undefined, req, env);
    }
    const successRow = Array.isArray(successData) ? successData[0] : successData;
    if (successRow?.outcome === "ALREADY_USED") {
      return errorResponse(
        "OTP_ALREADY_USED",
        "Verification code has already been consumed.",
        409,
        undefined,
        req,
        env,
      );
    }

    // Encrypt refresh token server-side and verify DB persistence succeeds.
    let tokenRecordId: string | null = null;
    if (verifyData.session?.refresh_token) {
      const keyring = parseKeyringFromEnv(env);
      const activeKey = keyring.keys.get(keyring.activeVersion)!;
      const envelope = await encryptTokenAes256Gcm({
        plaintext: verifyData.session.refresh_token,
        userId: verifyData.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });
      const currentTokenHash = await hashSha256Hex(verifyData.session.refresh_token);

      const { data: tokenRow, error: tokenStoreErr } = await adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: verifyData.user.id,
          token_family_id: crypto.randomUUID(),
          provider: "email_otp",
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          current_token_hash: currentTokenHash,
          expires_at: new Date(nowMs + 30 * 24 * 3600 * 1000).toISOString(),
        })
        .select("id")
        .single();

      if (tokenStoreErr || !tokenRow) {
        return errorResponse("TOKEN_STORE_FAILED", "Failed to secure OTP session.", 500, undefined, req, env);
      }
      tokenRecordId = tokenRow.id;
    }

    await writeSecurityAuditLog(adminClient, {
      actorUserId: verifyData.user.id,
      eventType: "OTP_VERIFIED",
      status: "SUCCESS",
      metadata: { email_hash: emailHash },
    });

    return jsonResponse(
      {
        verified: true,
        userId: verifyData.user.id,
        tokenRecordId,
        session: sanitizeSessionForClient(verifyData.session as Record<string, unknown> | null | undefined),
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
    return errorResponse("OTP_VERIFY_ERROR", "Failed to verify OTP.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleOtpVerify(req));
}
