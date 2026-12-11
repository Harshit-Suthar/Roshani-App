import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  CryptoSecurityError,
  encryptTokenAes256Gcm,
  parseKeyringFromEnv,
  timingSafeEqual,
  verifySignedCsrfState,
} from "../_shared/crypto.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  requireAuthenticatedUser,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import {
  hashSha256Hex,
  JsonParseError,
  readJsonBody,
  validateStrictRedirectUri,
} from "../_shared/security.ts";

interface OAuthCallbackRequest {
  state?: string;
  clientNonce?: string;
  redirectUri?: string;
  provider?: string;
  refreshToken?: string;
  expiresInSeconds?: number;
  [key: string]: unknown;
}

export interface OAuthCallbackDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
  verifyRefreshTokenOwner?: (
    refreshToken: string,
    expectedUserId: string,
    env: Record<string, string | undefined>,
  ) => Promise<boolean>;
}

const FORBIDDEN_CLIENT_IDENTITY_FIELDS = [
  "userId",
  "user_id",
  "accountId",
  "account_id",
  "email",
  "providerRefreshToken",
  "provider_refresh_token",
];

const textEncoder = new TextEncoder();

async function defaultVerifyRefreshTokenOwner(
  refreshToken: string,
  expectedUserId: string,
  env: Record<string, string | undefined>,
): Promise<boolean> {
  const supabaseUrl = env.SUPABASE_URL?.trim().replace(/\/+$/, "");
  const apiKey = env.SUPABASE_ANON_KEY?.trim() || env.SUPABASE_SERVICE_ROLE_KEY?.trim();
  if (!supabaseUrl || !apiKey) {
    return false;
  }

  try {
    const resp = await fetch(`${supabaseUrl}/auth/v1/token?grant_type=refresh_token`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "apikey": apiKey,
      },
      body: JSON.stringify({ refresh_token: refreshToken }),
    });
    if (!resp.ok) {
      return false;
    }
    const payload = (await resp.json()) as { user?: { id?: string } };
    return payload.user?.id === expectedUserId;
  } catch {
    return false;
  }
}

export async function handleOAuthCallback(
  req: Request,
  deps: OAuthCallbackDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  let adminClient: SupabaseClient | null = null;
  let actorUserId: string | null = null;

  try {
    // 1. Authenticate caller via verifiable Supabase JWT FIRST.
    const authCtx = await requireAuthenticatedUser(
      req,
      deps.adminClient ?? createAdminSupabaseClient(env),
    );
    adminClient = authCtx.adminClient;
    actorUserId = authCtx.user.id;

    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    const rate = await enforceIpRateLimit(adminClient, req, "oauth_callback", 20, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many OAuth callback requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const body = await readJsonBody<OAuthCallbackRequest>(req);

    // 2. Reject any unverified client-supplied user/account/provider-token identifiers.
    const spoofedKeys = FORBIDDEN_CLIENT_IDENTITY_FIELDS.filter(
      (key) => key in body && body[key] !== undefined && body[key] !== null,
    );
    if (spoofedKeys.length > 0) {
      await writeSecurityAuditLog(adminClient, {
        actorUserId,
        eventType: "OAUTH_SPOOFED_IDENTITY_REJECTED",
        status: "DENIED",
        metadata: { rejected_fields: spoofedKeys },
      });
      return errorResponse(
        "FORBIDDEN_CLIENT_IDENTITY_FIELDS",
        "Client-supplied identity or provider token fields are not permitted.",
        403,
        undefined,
        req,
        env,
      );
    }

    const stateToken = typeof body.state === "string" ? body.state.trim() : "";
    const clientNonce = typeof body.clientNonce === "string" ? body.clientNonce.trim() : "";
    const provider = (typeof body.provider === "string" ? body.provider : "google")
      .trim()
      .toLowerCase();

    if (provider !== "google") {
      return errorResponse("UNSUPPORTED_PROVIDER", "Only Google OAuth is supported.", 400, undefined, req, env);
    }

    const rawRedirectUri = typeof body.redirectUri === "string"
      ? body.redirectUri
      : (env.OAUTH_REDIRECT_URI ?? "learnhub://auth-callback");
    const redirectUri = validateStrictRedirectUri(rawRedirectUri, env);
    if (!redirectUri) {
      return errorResponse("INVALID_REDIRECT_URI", "Disallowed OAuth redirect URI.", 400, undefined, req, env);
    }

    if (clientNonce.length < 16 || clientNonce.length > 256) {
      await writeSecurityAuditLog(adminClient, {
        actorUserId,
        eventType: "OAUTH_CSRF_MISSING_NONCE",
        status: "DENIED",
      });
      return errorResponse(
        "CSRF_NONCE_REQUIRED",
        "Valid clientNonce is required for OAuth callback verification.",
        403,
        undefined,
        req,
        env,
      );
    }

    const csrfSecret = env.CSRF_HMAC_SECRET?.trim();
    if (!csrfSecret) {
      return errorResponse(
        "SERVER_MISCONFIGURED",
        "Authentication service is temporarily unavailable.",
        500,
        undefined,
        req,
        env,
      );
    }

    // 3. Verify HMAC signature, expiration, provider, and redirect URI.
    const payload = await verifySignedCsrfState({
      stateToken,
      secret: csrfSecret,
      expectedProvider: provider,
      expectedRedirectUri: redirectUri,
      nowMs,
    });

    // 4. Strictly bind nonce to initiating OAuth transaction.
    const expectedNonceBytes = textEncoder.encode(payload.clientNonce);
    const providedNonceBytes = textEncoder.encode(clientNonce);
    if (!timingSafeEqual(expectedNonceBytes, providedNonceBytes)) {
      await writeSecurityAuditLog(adminClient, {
        actorUserId,
        eventType: "OAUTH_CSRF_NONCE_MISMATCH",
        status: "DENIED",
        metadata: { state_id: payload.stateId },
      });
      return errorResponse("CSRF_NONCE_MISMATCH", "OAuth nonce verification failed.", 403, undefined, req, env);
    }

    // 5. Atomically consume single-use state bound to nonce, provider, and redirectUri.
    const { data: consumed, error: consumeError } = await adminClient.rpc(
      "consume_oauth_csrf_state",
      {
        p_state_id: payload.stateId,
        p_client_nonce: clientNonce,
        p_provider: provider,
        p_redirect_uri: redirectUri,
        p_now: nowIso,
      },
    );

    if (consumeError) {
      return errorResponse(
        "OAUTH_STATE_CONSUME_FAILED",
        "Unable to finalize OAuth state verification.",
        500,
        undefined,
        req,
        env,
      );
    }

    if (!consumed) {
      await writeSecurityAuditLog(adminClient, {
        actorUserId,
        eventType: "OAUTH_CSRF_REPLAY_OR_EXPIRED",
        status: "DENIED",
        metadata: { state_id: payload.stateId },
      });
      return errorResponse(
        "CSRF_STATE_INVALID_OR_REPLAYED",
        "CSRF state is invalid, expired, or already used.",
        403,
        undefined,
        req,
        env,
      );
    }

    // 6. If a refreshToken is optionally supplied, verify ownership with Supabase Auth before storing.
    let encryptedTokenRecordId: string | null = null;
    if (typeof body.refreshToken === "string" && body.refreshToken.trim().length > 0) {
      const refreshToken = body.refreshToken.trim();
      const verifier = deps.verifyRefreshTokenOwner ?? defaultVerifyRefreshTokenOwner;
      const verifiedOwner = await verifier(refreshToken, actorUserId, env);
      if (!verifiedOwner) {
        await writeSecurityAuditLog(adminClient, {
          actorUserId,
          eventType: "OAUTH_FORGED_REFRESH_TOKEN",
          status: "DENIED",
          metadata: { state_id: payload.stateId },
        });
        return errorResponse(
          "INVALID_REFRESH_TOKEN",
          "Refresh token could not be verified for the authenticated session.",
          401,
          undefined,
          req,
          env,
        );
      }

      const keyring = parseKeyringFromEnv(env);
      const activeKey = keyring.keys.get(keyring.activeVersion)!;
      const envelope = await encryptTokenAes256Gcm({
        plaintext: refreshToken,
        userId: actorUserId,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "oauth_refresh",
      });
      const currentTokenHash = await hashSha256Hex(refreshToken);

      const ttlSeconds = Math.min(Math.max(60, Number(body.expiresInSeconds ?? 30 * 24 * 3600)), 90 * 24 * 3600);
      const expiresAt = new Date(nowMs + ttlSeconds * 1000).toISOString();

      const { data: tokenRow, error: tokenErr } = await adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: actorUserId,
          token_family_id: crypto.randomUUID(),
          provider,
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          current_token_hash: currentTokenHash,
          expires_at: expiresAt,
        })
        .select("id")
        .single();

      if (tokenErr || !tokenRow) {
        return errorResponse("TOKEN_ENCRYPT_STORE_FAILED", "Failed to store session token.", 500, undefined, req, env);
      }
      encryptedTokenRecordId = tokenRow.id;
    }

    await writeSecurityAuditLog(adminClient, {
      actorUserId,
      eventType: "OAUTH_CSRF_VALIDATED",
      status: "SUCCESS",
      metadata: {
        state_id: payload.stateId,
        provider,
        encrypted_token_stored: Boolean(encryptedTokenRecordId),
      },
    });

    return jsonResponse(
      {
        verified: true,
        stateId: payload.stateId,
        provider,
        userId: actorUserId,
        encryptedTokenRecordId,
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
    if (err instanceof CryptoSecurityError) {
      if (adminClient) {
        await writeSecurityAuditLog(adminClient, {
          actorUserId,
          eventType: "OAUTH_CSRF_VALIDATION_FAILED",
          status: "DENIED",
          metadata: { code: err.code },
        });
      }
      return errorResponse(err.code, err.message, 403, undefined, req, env);
    }
    return errorResponse("OAUTH_CALLBACK_ERROR", "OAuth callback validation failed.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleOAuthCallback(req));
}
