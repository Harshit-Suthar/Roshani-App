import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import { createSignedCsrfState } from "../_shared/crypto.ts";
import {
  createAdminSupabaseClient,
  enforceIpRateLimit,
  HttpAuthError,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import { JsonParseError, readJsonBody, validateStrictRedirectUri } from "../_shared/security.ts";

interface OAuthInitRequest {
  provider?: string;
  redirectUri?: string;
  clientNonce?: string;
  codeChallenge?: string;
}

export interface OAuthInitDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

const PKCE_CHALLENGE_REGEX = /^[A-Za-z0-9_-]{43,128}$/;

export async function handleOAuthInit(
  req: Request,
  deps: OAuthInitDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  try {
    const body = await readJsonBody<OAuthInitRequest>(req);
    const provider = (body.provider ?? "google").trim().toLowerCase();
    if (provider !== "google") {
      return errorResponse("UNSUPPORTED_PROVIDER", "Only Google OAuth is supported.", 400, undefined, req, env);
    }

    const rawRedirectUri = body.redirectUri ?? env.OAUTH_REDIRECT_URI ?? "learnhub://auth-callback";
    const redirectUri = validateStrictRedirectUri(rawRedirectUri, env);
    if (!redirectUri) {
      return errorResponse("INVALID_REDIRECT_URI", "Disallowed OAuth redirect URI.", 400, undefined, req, env);
    }

    const clientNonce = body.clientNonce?.trim() ?? "";
    if (clientNonce.length < 16 || clientNonce.length > 256) {
      return errorResponse(
        "INVALID_CLIENT_NONCE",
        "A high-entropy clientNonce (16-256 chars) is required.",
        400,
        undefined,
        req,
        env,
      );
    }

    const codeChallenge = body.codeChallenge?.trim() ?? "";
    if (!codeChallenge) {
      return errorResponse(
        "PKCE_CHALLENGE_REQUIRED",
        "A valid PKCE S256 codeChallenge is required.",
        400,
        undefined,
        req,
        env,
      );
    }
    if (!PKCE_CHALLENGE_REGEX.test(codeChallenge)) {
      return errorResponse("INVALID_CODE_CHALLENGE", "Malformed PKCE code challenge.", 400, undefined, req, env);
    }

    const csrfSecret = env.CSRF_HMAC_SECRET?.trim();
    const supabaseUrl = env.SUPABASE_URL?.trim();
    if (!csrfSecret || !supabaseUrl) {
      return errorResponse(
        "SERVER_MISCONFIGURED",
        "Authentication service is temporarily unavailable.",
        500,
        undefined,
        req,
        env,
      );
    }

    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();
    const adminClient = deps.adminClient ?? createAdminSupabaseClient(env);

    const rate = await enforceIpRateLimit(adminClient, req, "oauth_init", 20, 60, nowIso);
    if (!rate.allowed) {
      return errorResponse(
        "RATE_LIMITED",
        "Too many OAuth initialization requests. Please wait before retrying.",
        429,
        { retryAfterSeconds: rate.retryAfterSeconds },
        req,
        env,
      );
    }

    const ttlMs = 10 * 60 * 1000;
    const { stateToken, payload, signatureB64Url } = await createSignedCsrfState({
      secret: csrfSecret,
      provider,
      redirectUri,
      clientNonce,
      nowMs,
      ttlMs,
    });

    const { error: insertError } = await adminClient.from("oauth_csrf_states").insert({
      state_id: payload.stateId,
      state_hmac: signatureB64Url,
      provider,
      redirect_uri: redirectUri,
      pkce_code_challenge: codeChallenge,
      client_nonce: clientNonce,
      expires_at: new Date(payload.expiresAtMs).toISOString(),
    });

    if (insertError) {
      return errorResponse("STATE_PERSIST_FAILED", "Unable to initialize OAuth session.", 500, undefined, req, env);
    }

    const authUrl = new URL(`${supabaseUrl.replace(/\/+$/, "")}/auth/v1/authorize`);
    authUrl.searchParams.set("provider", "google");
    authUrl.searchParams.set("redirect_to", `${redirectUri}?csrf_state=${encodeURIComponent(stateToken)}`);
    authUrl.searchParams.set("code_challenge", codeChallenge);
    authUrl.searchParams.set("code_challenge_method", "s256");

    await writeSecurityAuditLog(adminClient, {
      eventType: "OAUTH_CSRF_ISSUED",
      status: "SUCCESS",
      metadata: { state_id: payload.stateId, provider },
    });

    return jsonResponse(
      {
        state: stateToken,
        expiresAtMs: payload.expiresAtMs,
        authorizationUrl: authUrl.toString(),
      },
      200,
      {},
      req,
      env,
    );
  } catch (err) {
    if (err instanceof JsonParseError) {
      return errorResponse("INVALID_JSON", err.message, 400, undefined, req, env);
    }
    if (err instanceof HttpAuthError) {
      return errorResponse(err.code, err.message, err.status, undefined, req, env);
    }
    return errorResponse("OAUTH_INIT_ERROR", "Failed to initialize OAuth state.", 400, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleOAuthInit(req));
}
