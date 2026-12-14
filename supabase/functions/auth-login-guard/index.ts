import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  requireAuthenticatedUser,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { encryptTokenAes256Gcm, parseKeyringFromEnv } from "../_shared/crypto.ts";
import {
  buildLockoutSubjectKey,
  extractClientIp,
  hashSha256Hex,
  isValidEmail,
  JsonParseError,
  loadBruteForcePolicy,
  normalizeEmail,
  readJsonBody,
} from "../_shared/security.ts";

interface LoginGuardRequest {
  email?: string;
  password?: string;
  action?: "login" | "check" | "record_failure" | "record_success";
  actionType?: "password_login" | "otp_verify";
}

export interface PasswordGrantResult {
  ok: boolean;
  status: number;
  errorCode?: string;
  errorMessage?: string;
  session?: {
    access_token: string;
    refresh_token: string;
    expires_in: number;
    expires_at?: number;
    token_type: string;
    user: { id: string; email?: string; aud?: string };
  };
}

export interface LoginGuardDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
  verifyPasswordGrant?: (
    email: string,
    password: string,
    env: Record<string, string | undefined>,
  ) => Promise<PasswordGrantResult>;
}

async function defaultVerifyPasswordGrant(
  email: string,
  password: string,
  env: Record<string, string | undefined>,
): Promise<PasswordGrantResult> {
  const supabaseUrl = env.SUPABASE_URL?.trim().replace(/\/+$/, "");
  const anonKey = env.SUPABASE_ANON_KEY?.trim();
  if (!supabaseUrl || !anonKey) {
    return {
      ok: false,
      status: 500,
      errorCode: "SERVER_MISCONFIGURED",
      errorMessage: "Authentication service is temporarily unavailable.",
    };
  }

  try {
    const resp = await fetch(`${supabaseUrl}/auth/v1/token?grant_type=password`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "apikey": anonKey,
      },
      body: JSON.stringify({ email, password }),
    });
    const raw = await resp.json().catch(() => ({})) as Record<string, unknown>;
    if (!resp.ok) {
      const code = String(raw.error_code ?? raw.error ?? "invalid_credentials");
      const message = String(raw.msg ?? raw.error_description ?? raw.error ?? "Invalid email or password.");
      return {
        ok: false,
        status: resp.status,
        errorCode: code,
        errorMessage: message,
      };
    }

    const session = raw as PasswordGrantResult["session"];
    if (!session?.access_token || !session?.user?.id) {
      return {
        ok: false,
        status: 502,
        errorCode: "AUTH_UPSTREAM_INVALID",
        errorMessage: "Authentication provider returned an incomplete session.",
      };
    }
    return { ok: true, status: 200, session };
  } catch {
    return {
      ok: false,
      status: 503,
      errorCode: "AUTH_UPSTREAM_UNAVAILABLE",
      errorMessage: "Authentication provider temporarily unavailable.",
    };
  }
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
    const action = body.action ?? "login";
    const actionType = body.actionType ?? "password_login";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400, undefined, req, env);
    }
    if (!["login", "check", "record_failure", "record_success"].includes(action)) {
      return errorResponse("INVALID_ACTION", "Unsupported login guard action.", 400, undefined, req, env);
    }
    if (!["password_login", "otp_verify"].includes(actionType)) {
      return errorResponse("INVALID_ACTION_TYPE", "Unsupported login guard actionType.", 400, undefined, req, env);
    }

    // Unauthenticated callers must never be permitted to report failures directly
    // and lock out arbitrary victim accounts.
    if (action === "record_failure") {
      return errorResponse(
        "DIRECT_FAILURE_REPORT_FORBIDDEN",
        "Direct failure reporting is not permitted; use action 'login' for server-verified authentication.",
        403,
        undefined,
        req,
        env,
      );
    }

    const adminClient = deps.adminClient ?? createAdminSupabaseClient(env);
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(adminClient, req, "login_guard", 20, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many authentication requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const policy = loadBruteForcePolicy(env);
    const emailHash = await hashSha256Hex(email);
    const clientIpHash = (await hashSha256Hex(extractClientIp(req))).slice(0, 16);
    const subjectKey = buildLockoutSubjectKey(actionType, `${email}:${clientIpHash}`);
    const windowSeconds = Math.ceil(policy.attemptWindowMs / 1000);
    const lockoutSeconds = Math.ceil(policy.lockoutDurationMs / 1000);

    if (action === "record_success" || action === "check") {
      // Only an authenticated session belonging to this email may inspect or clear its lockout.
      const authCtx = await requireAuthenticatedUser(req, adminClient);
      const sessionEmail = normalizeEmail(authCtx.user.email ?? "");
      if (!sessionEmail || sessionEmail !== email) {
        await writeSecurityAuditLog(adminClient, {
          actorUserId: authCtx.user.id,
          eventType: action === "check" ? "LOGIN_LOCKOUT_CHECK_DENIED" : "LOGIN_LOCKOUT_CLEAR_DENIED",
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

      if (action === "record_success") {
        const { error: deleteErr } = await adminClient
          .from("auth_lockouts")
          .delete()
          .in("subject_key", [subjectKey, buildLockoutSubjectKey(actionType, email)]);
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

      // Authenticated self-check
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
    }

    // action === "login": server-verified credential authentication + brute-force enforcement
    const password = typeof body.password === "string" ? body.password : "";
    if (!password) {
      return errorResponse("MISSING_PASSWORD", "Password is required.", 400, undefined, req, env);
    }

    // 1. Check IP+account lockout status first.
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

    const preRow = Array.isArray(checkData) ? checkData[0] : checkData;
    if (preRow?.is_locked) {
      return jsonResponse(
        {
          isLocked: true,
          authenticated: false,
          failedAttempts: Number(preRow.failed_attempts ?? policy.maxFailedAttempts),
          remainingAttempts: 0,
          remainingLockoutSeconds: Number(preRow.remaining_lockout_seconds ?? lockoutSeconds),
          lockedUntil: preRow.locked_until ?? null,
        },
        429,
        {},
        req,
        env,
      );
    }

    // 2. Verify credentials directly with Supabase Auth before mutating lockout counters.
    const verifyFn = deps.verifyPasswordGrant ?? defaultVerifyPasswordGrant;
    const authResult = await verifyFn(email, password, env);

    if (!authResult.ok || !authResult.session) {
      // Only credential failures (400/401) increment brute-force lockout counters; upstream 5xx should not lock users out.
      if (authResult.status >= 500) {
        return errorResponse(
          authResult.errorCode ?? "AUTH_UPSTREAM_UNAVAILABLE",
          authResult.errorMessage ?? "Authentication provider temporarily unavailable.",
          authResult.status,
          undefined,
          req,
          env,
        );
      }

      // Distributed credential-stuffing burst protection (per-account higher ceiling across IPs).
      const { data: acctRateData } = await adminClient.rpc("check_ip_rate_limit", {
        p_rate_key: `pw_acct_fail:${emailHash.slice(0, 32)}`,
        p_max_requests: policy.maxFailedAttempts * 5,
        p_window_seconds: lockoutSeconds,
        p_now: nowIso,
      });
      const acctRateRow = Array.isArray(acctRateData) ? acctRateData[0] : acctRateData;
      if (acctRateRow && acctRateRow.allowed === false) {
        await writeSecurityAuditLog(adminClient, {
          eventType: "LOGIN_DISTRIBUTED_THROTTLE",
          status: "LOCKED",
          metadata: { email_hash: emailHash, action_type: "password_login" },
        });
        return errorResponse(
          "ACCOUNT_THROTTLED",
          "Too many failed authentication attempts for this account. Please try again later.",
          429,
          { retryAfterSeconds: Number(acctRateRow.retry_after_seconds ?? lockoutSeconds) },
          req,
          env,
        );
      }

      const { data: rpcData, error: rpcErr } = await adminClient.rpc(
        "check_and_record_auth_failure",
        {
          p_subject_key: subjectKey,
          p_action_type: "password_login",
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

      await writeSecurityAuditLog(adminClient, {
        eventType: isLocked ? "LOGIN_LOCKOUT_TRIGGERED" : "LOGIN_FAILED_ATTEMPT",
        status: isLocked ? "LOCKED" : "FAILED",
        metadata: {
          email_hash: emailHash,
          action_type: "password_login",
          failed_attempts: failedAttempts,
          locked_until: lockedUntil,
        },
      });

      return jsonResponse(
        {
          isLocked,
          authenticated: false,
          failedAttempts,
          remainingAttempts,
          remainingLockoutSeconds,
          lockedUntil,
          error: {
            code: isLocked ? "ACCOUNT_LOCKED" : (authResult.errorCode ?? "INVALID_CREDENTIALS"),
            message: isLocked
              ? "Too many failed attempts. Account locked for 15 minutes."
              : (authResult.errorMessage ?? "Invalid email or password."),
          },
        },
        isLocked ? 429 : 401,
        {},
        req,
        env,
      );
    }

    // 3. Credentials valid -> clear IP+email lockout counter & store encrypted refresh token.
    await adminClient.from("auth_lockouts").delete().eq("subject_key", subjectKey);

    let tokenRecordId: string | null = null;
    let keyVersion: string | null = null;
    let rotationCount: number | null = null;
    if (authResult.session.refresh_token) {
      const keyring = parseKeyringFromEnv(env);
      const activeKey = keyring.keys.get(keyring.activeVersion)!;
      const envelope = await encryptTokenAes256Gcm({
        plaintext: authResult.session.refresh_token,
        userId: authResult.session.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });
      const currentTokenHash = await hashSha256Hex(authResult.session.refresh_token);
      const { data: tokenRow, error: tokenErr } = await adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: authResult.session.user.id,
          token_family_id: crypto.randomUUID(),
          provider: "email",
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          current_token_hash: currentTokenHash,
          expires_at: new Date(nowMs + 30 * 24 * 3600 * 1000).toISOString(),
        })
        .select("id, key_version, rotation_count")
        .single();

      if (tokenErr || !tokenRow) {
        return errorResponse("TOKEN_STORE_FAILED", "Failed to secure authenticated session.", 500, undefined, req, env);
      }
      tokenRecordId = tokenRow.id;
      keyVersion = tokenRow.key_version;
      rotationCount = tokenRow.rotation_count ?? 0;
    }

    await writeSecurityAuditLog(adminClient, {
      actorUserId: authResult.session.user.id,
      eventType: "LOGIN_GUARD_AUTHENTICATED",
      status: "SUCCESS",
      metadata: { email_hash: emailHash, action_type: "password_login" },
    });

    return jsonResponse(
      {
        isLocked: false,
        authenticated: true,
        failedAttempts: 0,
        remainingAttempts: policy.maxFailedAttempts,
        remainingLockoutSeconds: 0,
        userId: authResult.session.user.id,
        tokenRecordId,
        keyVersion,
        rotationCount,
        session: authResult.session,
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
    return errorResponse("LOGIN_GUARD_ERROR", "Login guard failure.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleLoginGuard(req));
}
