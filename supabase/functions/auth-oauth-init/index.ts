import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import { createSignedCsrfState } from "../_shared/crypto.ts";
import { createAdminSupabaseClient, writeSecurityAuditLog } from "../_shared/authz.ts";

interface OAuthInitRequest {
  provider?: string;
  redirectUri?: string;
  clientNonce?: string;
  codeChallenge?: string;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  try {
    const body = (await req.json()) as OAuthInitRequest;
    const provider = (body.provider ?? "google").trim().toLowerCase();
    if (provider !== "google") {
      return errorResponse("UNSUPPORTED_PROVIDER", "Only Google OAuth is supported.", 400);
    }

    const redirectUri = (
      body.redirectUri ?? Deno.env.get("OAUTH_REDIRECT_URI") ?? "learnhub://auth-callback"
    ).trim();
    if (!redirectUri.startsWith("learnhub://")) {
      return errorResponse("INVALID_REDIRECT_URI", "Disallowed OAuth redirect URI.", 400);
    }

    const clientNonce = body.clientNonce?.trim() ?? "";
    if (clientNonce.length < 16) {
      return errorResponse(
        "INVALID_CLIENT_NONCE",
        "A high-entropy clientNonce (>= 16 chars) is required.",
        400,
      );
    }

    const csrfSecret = Deno.env.get("CSRF_HMAC_SECRET")?.trim();
    const supabaseUrl = Deno.env.get("SUPABASE_URL")?.trim();
    if (!csrfSecret || !supabaseUrl) {
      return errorResponse(
        "SERVER_MISCONFIGURED",
        "CSRF_HMAC_SECRET or SUPABASE_URL is missing on backend.",
        500,
      );
    }

    const nowMs = Date.now();
    const ttlMs = 10 * 60 * 1000;
    const { stateToken, payload, signatureB64Url } = await createSignedCsrfState({
      secret: csrfSecret,
      provider,
      redirectUri,
      clientNonce,
      nowMs,
      ttlMs,
    });

    const adminClient = createAdminSupabaseClient();
    const { error: insertError } = await adminClient.from("oauth_csrf_states").insert({
      state_id: payload.stateId,
      state_hmac: signatureB64Url,
      provider,
      redirect_uri: redirectUri,
      pkce_code_challenge: body.codeChallenge?.trim() ?? null,
      client_nonce: clientNonce,
      expires_at: new Date(payload.expiresAtMs).toISOString(),
    });

    if (insertError) {
      return errorResponse("STATE_PERSIST_FAILED", insertError.message, 500);
    }

    const authUrl = new URL(`${supabaseUrl}/auth/v1/authorize`);
    authUrl.searchParams.set("provider", "google");
    authUrl.searchParams.set("redirect_to", `${redirectUri}?csrf_state=${encodeURIComponent(stateToken)}`);
    if (body.codeChallenge) {
      authUrl.searchParams.set("code_challenge", body.codeChallenge.trim());
      authUrl.searchParams.set("code_challenge_method", "s256");
    }

    await writeSecurityAuditLog(adminClient, {
      eventType: "OAUTH_CSRF_ISSUED",
      status: "SUCCESS",
      metadata: { state_id: payload.stateId, provider },
    });

    return jsonResponse({
      state: stateToken,
      expiresAtMs: payload.expiresAtMs,
      authorizationUrl: authUrl.toString(),
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to initialize OAuth state.";
    return errorResponse("OAUTH_INIT_ERROR", message, 400);
  }
});
