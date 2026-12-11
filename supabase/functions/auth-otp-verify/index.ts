import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import { createAdminSupabaseClient, writeSecurityAuditLog } from "../_shared/authz.ts";
import { encryptTokenAes256Gcm, parseKeyringFromEnv } from "../_shared/crypto.ts";
import {
  buildLockoutSubjectKey,
  computeNextFailureState,
  evaluateLockout,
  isValidEmail,
  loadBruteForcePolicy,
  normalizeEmail,
} from "../_shared/security.ts";

interface OtpVerifyRequest {
  email?: string;
  token?: string;
  type?: "email" | "signup" | "magiclink" | "recovery" | "email_change";
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  try {
    const body = (await req.json()) as OtpVerifyRequest;
    const email = normalizeEmail(body.email ?? "");
    const token = (body.token ?? "").trim();
    const type = body.type ?? "email";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400);
    }
    if (!/^\d{6,8}$/.test(token)) {
      return errorResponse("INVALID_OTP_FORMAT", "OTP must be a 6 to 8 digit numeric code.", 400);
    }

    const adminClient = createAdminSupabaseClient();
    const nowMs = Date.now();
    const bfPolicy = loadBruteForcePolicy();
    const subjectKey = buildLockoutSubjectKey("otp_verify", email);

    // 1. Check 15-minute brute-force lockout.
    const { data: lockoutRow } = await adminClient
      .from("auth_lockouts")
      .select("*")
      .eq("subject_key", subjectKey)
      .maybeSingle();

    const lockoutEval = evaluateLockout(lockoutRow, nowMs, bfPolicy);
    if (lockoutEval.isLocked) {
      return errorResponse(
        "ACCOUNT_LOCKED",
        "Too many invalid OTP attempts. Locked for 15 minutes.",
        429,
        {
          remainingLockoutSeconds: Math.ceil(lockoutEval.remainingLockoutMs / 1000),
          lockedUntil: lockoutEval.lockedUntilIso,
        },
      );
    }

    // 2. Check active challenge expiration if tracked.
    const { data: latestChallenge } = await adminClient
      .from("email_otp_challenges")
      .select("*")
      .eq("email", email)
      .is("verified_at", null)
      .order("created_at", { ascending: false })
      .limit(1)
      .maybeSingle();

    if (latestChallenge && Date.parse(latestChallenge.expires_at) <= nowMs) {
      return errorResponse(
        "OTP_EXPIRED",
        "This verification code has expired. Please request a new OTP.",
        410,
      );
    }

    // 3. Verify OTP with Supabase Auth.
    const { data: verifyData, error: verifyError } = await adminClient.auth.verifyOtp({
      email,
      token,
      type,
    });

    if (verifyError || !verifyData.user) {
      const nextLockout = computeNextFailureState(
        lockoutRow,
        subjectKey,
        "otp_verify",
        nowMs,
        bfPolicy,
      );

      await adminClient.from("auth_lockouts").upsert({
        subject_key: nextLockout.subject_key,
        action_type: nextLockout.action_type,
        failed_attempts: nextLockout.failed_attempts,
        first_failed_at: nextLockout.first_failed_at,
        last_failed_at: nextLockout.last_failed_at,
        locked_until: nextLockout.locked_until,
        lockout_count: nextLockout.lockout_count,
        updated_at: new Date(nowMs).toISOString(),
      });

      if (latestChallenge) {
        await adminClient
          .from("email_otp_challenges")
          .update({ failed_attempts: latestChallenge.failed_attempts + 1 })
          .eq("id", latestChallenge.id);
      }

      const isExpired = verifyError?.message?.toLowerCase().includes("expired") ?? false;
      await writeSecurityAuditLog(adminClient, {
        eventType: isExpired ? "OTP_EXPIRED" : "OTP_INVALID",
        status: nextLockout.evaluation.isLocked ? "LOCKED" : "FAILED",
        metadata: {
          email,
          failed_attempts: nextLockout.failed_attempts,
          locked_until: nextLockout.locked_until,
        },
      });

      if (nextLockout.evaluation.isLocked) {
        return errorResponse(
          "ACCOUNT_LOCKED",
          "Maximum OTP attempts exceeded. Locked for 15 minutes.",
          429,
          {
            remainingLockoutSeconds: Math.ceil(nextLockout.evaluation.remainingLockoutMs / 1000),
            lockedUntil: nextLockout.locked_until,
          },
        );
      }

      return errorResponse(
        isExpired ? "OTP_EXPIRED" : "INVALID_OTP",
        verifyError?.message ?? "Invalid OTP code.",
        isExpired ? 410 : 401,
        { remainingAttempts: nextLockout.evaluation.remainingAttempts },
      );
    }

    // 4. Success: clear lockout & mark challenge verified.
    await adminClient.from("auth_lockouts").delete().eq("subject_key", subjectKey);
    if (latestChallenge) {
      await adminClient
        .from("email_otp_challenges")
        .update({ verified_at: new Date(nowMs).toISOString() })
        .eq("id", latestChallenge.id);
    }

    // Encrypt refresh token on backend when session is returned.
    if (verifyData.session?.refresh_token) {
      const keyring = parseKeyringFromEnv();
      const activeKey = keyring.keys.get(keyring.activeVersion)!;
      const envelope = await encryptTokenAes256Gcm({
        plaintext: verifyData.session.refresh_token,
        userId: verifyData.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });
      await adminClient.from("encrypted_auth_tokens").insert({
        user_id: verifyData.user.id,
        token_family_id: crypto.randomUUID(),
        provider: "email_otp",
        key_version: envelope.keyVersion,
        iv_b64: envelope.ivB64,
        ciphertext_b64: envelope.ciphertextB64,
        aad: envelope.aad,
        expires_at: new Date(nowMs + 30 * 24 * 3600 * 1000).toISOString(),
      });
    }

    await writeSecurityAuditLog(adminClient, {
      actorUserId: verifyData.user.id,
      eventType: "OTP_VERIFIED",
      status: "SUCCESS",
      metadata: { email },
    });

    return jsonResponse({
      verified: true,
      userId: verifyData.user.id,
      session: verifyData.session,
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to verify OTP.";
    return errorResponse("OTP_VERIFY_ERROR", message, 400);
  }
});
