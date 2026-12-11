import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import { createAdminSupabaseClient, writeSecurityAuditLog } from "../_shared/authz.ts";
import {
  buildLockoutSubjectKey,
  evaluateLockout,
  isValidEmail,
  loadBruteForcePolicy,
  loadOtpPolicy,
  normalizeEmail,
} from "../_shared/security.ts";

interface OtpSendRequest {
  email?: string;
  purpose?: "login" | "signup" | "email_change" | "recovery";
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  try {
    const body = (await req.json()) as OtpSendRequest;
    const email = normalizeEmail(body.email ?? "");
    const purpose = body.purpose ?? "login";

    if (!isValidEmail(email)) {
      return errorResponse("INVALID_EMAIL", "A valid email address is required.", 400);
    }

    const adminClient = createAdminSupabaseClient();
    const nowMs = Date.now();
    const bfPolicy = loadBruteForcePolicy();
    const otpPolicy = loadOtpPolicy();

    // Check brute-force lockout for OTP verification before issuing another OTP.
    const subjectKey = buildLockoutSubjectKey("otp_verify", email);
    const { data: lockoutRow } = await adminClient
      .from("auth_lockouts")
      .select("*")
      .eq("subject_key", subjectKey)
      .maybeSingle();

    const lockoutEval = evaluateLockout(lockoutRow, nowMs, bfPolicy);
    if (lockoutEval.isLocked) {
      return errorResponse(
        "ACCOUNT_LOCKED",
        "Too many failed verification attempts. Try again after the 15-minute lockout expires.",
        429,
        {
          remainingLockoutSeconds: Math.ceil(lockoutEval.remainingLockoutMs / 1000),
          lockedUntil: lockoutEval.lockedUntilIso,
        },
      );
    }

    // Enforce OTP resend cooldown & maximum resend count on latest active challenge.
    const { data: latestChallenge } = await adminClient
      .from("email_otp_challenges")
      .select("*")
      .eq("email", email)
      .eq("purpose", purpose)
      .is("verified_at", null)
      .order("created_at", { ascending: false })
      .limit(1)
      .maybeSingle();

    if (latestChallenge) {
      const resendAvailableMs = Date.parse(latestChallenge.resend_available_at);
      if (resendAvailableMs > nowMs) {
        const waitSeconds = Math.ceil((resendAvailableMs - nowMs) / 1000);
        return errorResponse(
          "OTP_RESEND_COOLDOWN",
          `Please wait ${waitSeconds}s before requesting another OTP.`,
          429,
          { retryAfterSeconds: waitSeconds },
        );
      }

      const challengeExpired = Date.parse(latestChallenge.expires_at) <= nowMs;
      if (!challengeExpired && latestChallenge.resend_count >= otpPolicy.maxResends) {
        return errorResponse(
          "OTP_MAX_RESENDS_EXCEEDED",
          "Maximum OTP resend attempts reached for this window. Please wait until expiration.",
          429,
          { expiresAt: latestChallenge.expires_at },
        );
      }
    }

    // Trigger Supabase Auth OTP email via anon/public endpoint or admin generateLink/signInWithOtp.
    const { error: otpError } = await adminClient.auth.signInWithOtp({
      email,
      options: {
        shouldCreateUser: purpose === "signup",
      },
    });

    if (otpError) {
      return errorResponse("OTP_DISPATCH_FAILED", otpError.message, 400);
    }

    const expiresAtIso = new Date(nowMs + otpPolicy.expirationSeconds * 1000).toISOString();
    const resendAvailableIso = new Date(
      nowMs + otpPolicy.resendCooldownSeconds * 1000,
    ).toISOString();

    const nextResendCount = latestChallenge && Date.parse(latestChallenge.expires_at) > nowMs
      ? latestChallenge.resend_count + 1
      : 0;

    const { data: createdChallenge, error: persistErr } = await adminClient
      .from("email_otp_challenges")
      .insert({
        email,
        purpose,
        resend_count: nextResendCount,
        last_sent_at: new Date(nowMs).toISOString(),
        resend_available_at: resendAvailableIso,
        expires_at: expiresAtIso,
      })
      .select("id, expires_at, resend_available_at, resend_count")
      .single();

    if (persistErr) {
      return errorResponse("OTP_PERSIST_FAILED", persistErr.message, 500);
    }

    await writeSecurityAuditLog(adminClient, {
      eventType: "OTP_SENT",
      status: "SUCCESS",
      metadata: { email, purpose, resend_count: nextResendCount },
    });

    return jsonResponse({
      challengeId: createdChallenge.id,
      expiresAt: createdChallenge.expires_at,
      resendAvailableAt: createdChallenge.resend_available_at,
      cooldownSeconds: otpPolicy.resendCooldownSeconds,
      remainingResends: Math.max(0, otpPolicy.maxResends - nextResendCount),
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to send OTP.";
    return errorResponse("OTP_SEND_ERROR", message, 400);
  }
});
