import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import {
  CryptoSecurityError,
  encryptTokenAes256Gcm,
  parseKeyringFromEnv,
  verifySignedCsrfState,
} from "../_shared/crypto.ts";
import { createAdminSupabaseClient, writeSecurityAuditLog } from "../_shared/authz.ts";

interface OAuthCallbackRequest {
  state?: string;
  clientNonce?: string;
  redirectUri?: string;
  provider?: string;
  userId?: string;
  refreshToken?: string;
  providerRefreshToken?: string;
  expiresInSeconds?: number;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  const adminClient = createAdminSupabaseClient();

  try {
    const body = (await req.json()) as OAuthCallbackRequest;
    const stateToken = body.state?.trim() ?? "";
    const provider = (body.provider ?? "google").trim().toLowerCase();
    const redirectUri = (
      body.redirectUri ?? Deno.env.get("OAUTH_REDIRECT_URI") ?? "learnhub://auth-callback"
    ).trim();

    const csrfSecret = Deno.env.get("CSRF_HMAC_SECRET")?.trim();
    if (!csrfSecret) {
      return errorResponse("SERVER_MISCONFIGURED", "CSRF_HMAC_SECRET is missing.", 500);
    }

    const payload = await verifySignedCsrfState({
      stateToken,
      secret: csrfSecret,
      expectedProvider: provider,
      expectedRedirectUri: redirectUri,
    });

    if (body.clientNonce && body.clientNonce.trim() !== payload.clientNonce) {
      await writeSecurityAuditLog(adminClient, {
        eventType: "OAUTH_CSRF_NONCE_MISMATCH",
        status: "DENIED",
        metadata: { state_id: payload.stateId },
      });
      return errorResponse("CSRF_NONCE_MISMATCH", "Client nonce mismatch.", 403);
    }

    // Atomically mark state consumed to prevent replay attacks.
    const nowIso = new Date().toISOString();
    const { data: consumedRow, error: consumeError } = await adminClient
      .from("oauth_csrf_states")
      .update({ consumed_at: nowIso })
      .eq("state_id", payload.stateId)
      .is("consumed_at", null)
      .gt("expires_at", nowIso)
      .select("state_id")
      .maybeSingle();

    if (consumeError || !consumedRow) {
      await writeSecurityAuditLog(adminClient, {
        eventType: "OAUTH_CSRF_REPLAY_OR_EXPIRED",
        status: "DENIED",
        metadata: { state_id: payload.stateId },
      });
      return errorResponse(
        "CSRF_STATE_INVALID_OR_REPLAYED",
        "CSRF state is invalid, expired, or already used.",
        403,
      );
    }

    // If caller provides session refresh token after PKCE exchange, encrypt & store server-side.
    let encryptedTokenRecordId: string | null = null;
    if (body.userId && (body.refreshToken || body.providerRefreshToken)) {
      const keyring = parseKeyringFromEnv();
      const activeKey = keyring.keys.get(keyring.activeVersion)!;
      const tokenToProtect = body.providerRefreshToken ?? body.refreshToken!;
      const envelope = await encryptTokenAes256Gcm({
        plaintext: tokenToProtect,
        userId: body.userId.trim(),
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "oauth_refresh",
      });

      const expiresAt = new Date(
        Date.now() + (body.expiresInSeconds ?? 30 * 24 * 3600) * 1000,
      ).toISOString();

      const { data: tokenRow, error: tokenErr } = await adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: body.userId.trim(),
          token_family_id: crypto.randomUUID(),
          provider,
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          expires_at: expiresAt,
        })
        .select("id")
        .single();

      if (tokenErr) {
        return errorResponse("TOKEN_ENCRYPT_STORE_FAILED", tokenErr.message, 500);
      }
      encryptedTokenRecordId = tokenRow.id;
    }

    await writeSecurityAuditLog(adminClient, {
      actorUserId: body.userId ?? null,
      eventType: "OAUTH_CSRF_VALIDATED",
      status: "SUCCESS",
      metadata: {
        state_id: payload.stateId,
        provider,
        encrypted_token_stored: Boolean(encryptedTokenRecordId),
      },
    });

    return jsonResponse({
      verified: true,
      stateId: payload.stateId,
      provider,
      encryptedTokenRecordId,
    });
  } catch (err) {
    if (err instanceof CryptoSecurityError) {
      await writeSecurityAuditLog(adminClient, {
        eventType: "OAUTH_CSRF_VALIDATION_FAILED",
        status: "DENIED",
        metadata: { code: err.code },
      });
      return errorResponse(err.code, err.message, 403);
    }
    const message = err instanceof Error ? err.message : "OAuth callback validation failed.";
    return errorResponse("OAUTH_CALLBACK_ERROR", message, 400);
  }
});
