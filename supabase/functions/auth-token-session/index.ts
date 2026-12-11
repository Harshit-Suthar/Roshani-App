import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { errorResponse, handleCorsPreflight, jsonResponse } from "../_shared/cors.ts";
import {
  createAdminSupabaseClient,
  HttpAuthError,
  requireAuthenticatedUser,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import {
  CryptoSecurityError,
  encryptTokenAes256Gcm,
  parseKeyringFromEnv,
  rotateTokenEncryptionAes256Gcm,
} from "../_shared/crypto.ts";
import { hashSha256Hex, isUuid, JsonParseError, readJsonBody } from "../_shared/security.ts";

interface TokenSessionRequest {
  action?: "store" | "rotate" | "rotate_key" | "revoke";
  tokenRecordId?: string;
  refreshToken?: string;
  previousRefreshToken?: string;
  newRefreshToken?: string;
  expectedRotationCount?: number;
  provider?: string;
  expiresInSeconds?: number;
}

export interface TokenSessionDeps {
  adminClient?: SupabaseClient;
  env?: Record<string, string | undefined>;
  nowMs?: () => number;
}

export async function handleTokenSession(
  req: Request,
  deps: TokenSessionDeps = {},
): Promise<Response> {
  const env = deps.env ?? Deno.env.toObject();
  const preflight = handleCorsPreflight(req, env);
  if (preflight) return preflight;

  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405, undefined, req, env);
  }

  try {
    const authCtx = await requireAuthenticatedUser(
      req,
      deps.adminClient ?? createAdminSupabaseClient(env),
    );
    const body = await readJsonBody<TokenSessionRequest>(req);
    const action = body.action ?? "store";
    const keyring = parseKeyringFromEnv(env);
    const activeKey = keyring.keys.get(keyring.activeVersion)!;
    const nowMs = (deps.nowMs ?? Date.now)();
    const nowIso = new Date(nowMs).toISOString();

    if (action === "store") {
      const refreshToken = body.refreshToken?.trim();
      if (!refreshToken) {
        return errorResponse("MISSING_REFRESH_TOKEN", "refreshToken is required.", 400, undefined, req, env);
      }

      const envelope = await encryptTokenAes256Gcm({
        plaintext: refreshToken,
        userId: authCtx.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });
      const currentTokenHash = await hashSha256Hex(refreshToken);

      const ttlSeconds = Math.min(Math.max(60, Number(body.expiresInSeconds ?? 30 * 24 * 3600)), 90 * 24 * 3600);
      const expiresAt = new Date(nowMs + ttlSeconds * 1000).toISOString();
      const provider = (body.provider ?? "supabase").trim().toLowerCase() || "supabase";

      const { data: inserted, error: insertErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: authCtx.user.id,
          token_family_id: crypto.randomUUID(),
          provider,
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          current_token_hash: currentTokenHash,
          expires_at: expiresAt,
        })
        .select("id, token_family_id, key_version, rotation_count, expires_at")
        .single();

      if (insertErr || !inserted) {
        return errorResponse("TOKEN_STORE_FAILED", "Failed to store encrypted token.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "TOKEN_STORED_ENCRYPTED",
        status: "SUCCESS",
        metadata: { token_record_id: inserted.id, key_version: inserted.key_version },
      });

      return jsonResponse(
        {
          tokenRecordId: inserted.id,
          tokenFamilyId: inserted.token_family_id,
          keyVersion: inserted.key_version,
          rotationCount: inserted.rotation_count,
          expiresAt: inserted.expires_at,
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "rotate") {
      const recordId = body.tokenRecordId?.trim() ?? "";
      const newRefreshToken = body.newRefreshToken?.trim() ?? "";
      const previousRefreshToken = body.previousRefreshToken?.trim() ?? "";

      if (!isUuid(recordId) || !newRefreshToken || !previousRefreshToken) {
        return errorResponse(
          "MISSING_ROTATION_PARAMS",
          "Valid tokenRecordId, previousRefreshToken, and newRefreshToken are required.",
          400,
          undefined,
          req,
          env,
        );
      }

      const [previousTokenHash, newTokenHash, rotatedEnvelope] = await Promise.all([
        hashSha256Hex(previousRefreshToken),
        hashSha256Hex(newRefreshToken),
        encryptTokenAes256Gcm({
          plaintext: newRefreshToken,
          userId: authCtx.user.id,
          keyBytes: activeKey,
          keyVersion: keyring.activeVersion,
          purpose: "supabase_refresh",
        }),
      ]);

      const expectedRotationCount = typeof body.expectedRotationCount === "number"
        ? body.expectedRotationCount
        : null;

      const { data: rpcData, error: rpcErr } = await authCtx.adminClient.rpc(
        "rotate_encrypted_auth_token",
        {
          p_record_id: recordId,
          p_user_id: authCtx.user.id,
          p_expected_rotation_count: expectedRotationCount,
          p_previous_token_hash: previousTokenHash,
          p_new_token_hash: newTokenHash,
          p_new_key_version: rotatedEnvelope.keyVersion,
          p_new_iv_b64: rotatedEnvelope.ivB64,
          p_new_ciphertext_b64: rotatedEnvelope.ciphertextB64,
          p_new_aad: rotatedEnvelope.aad,
          p_now: nowIso,
        },
      );

      if (rpcErr) {
        return errorResponse("TOKEN_ROTATE_FAILED", "Unable to rotate session token.", 500, undefined, req, env);
      }

      const row = Array.isArray(rpcData) ? rpcData[0] : rpcData;
      const outcome = row?.outcome as string | undefined;

      if (!row || outcome === "NOT_FOUND") {
        return errorResponse("TOKEN_RECORD_NOT_FOUND", "Token record not found.", 404, undefined, req, env);
      }
      if (outcome === "REVOKED") {
        return errorResponse(
          "TOKEN_REVOKED",
          "Refresh token has been revoked; token family invalidated.",
          401,
          undefined,
          req,
          env,
        );
      }
      if (outcome === "EXPIRED") {
        return errorResponse("TOKEN_EXPIRED", "Refresh token has expired.", 401, undefined, req, env);
      }
      if (outcome === "REUSE_DETECTED") {
        return errorResponse(
          "TOKEN_REUSE_DETECTED",
          "Refresh token reuse detected; token family revoked.",
          401,
          undefined,
          req,
          env,
        );
      }
      if (outcome !== "ROTATED") {
        return errorResponse("TOKEN_ROTATE_FAILED", "Token rotation failed.", 500, undefined, req, env);
      }

      return jsonResponse(
        {
          tokenRecordId: recordId,
          tokenFamilyId: row.token_family_id,
          keyVersion: rotatedEnvelope.keyVersion,
          rotationCount: row.rotation_count,
          rotatedAt: row.rotated_at ?? nowIso,
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "rotate_key") {
      const { data: rows, error: listErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .select("*")
        .eq("user_id", authCtx.user.id)
        .is("revoked_at", null)
        .neq("key_version", keyring.activeVersion);

      if (listErr) {
        return errorResponse("KEY_ROTATION_QUERY_FAILED", "Unable to list active token records.", 500, undefined, req, env);
      }

      let rotatedRows = 0;
      for (const row of rows ?? []) {
        const reencrypted = await rotateTokenEncryptionAes256Gcm({
          envelope: {
            keyVersion: row.key_version,
            ivB64: row.iv_b64,
            ciphertextB64: row.ciphertext_b64,
            aad: row.aad,
          },
          userId: authCtx.user.id,
          keys: keyring.keys,
          targetKeyVersion: keyring.activeVersion,
          purpose: "supabase_refresh",
        });

        const { data: updated, error: rekeyErr } = await authCtx.adminClient.rpc(
          "rekey_encrypted_auth_token",
          {
            p_record_id: row.id,
            p_user_id: authCtx.user.id,
            p_expected_key_version: row.key_version,
            p_expected_rotation_count: row.rotation_count ?? 0,
            p_new_key_version: reencrypted.keyVersion,
            p_new_iv_b64: reencrypted.ivB64,
            p_new_ciphertext_b64: reencrypted.ciphertextB64,
            p_new_aad: reencrypted.aad,
            p_now: nowIso,
          },
        );

        if (rekeyErr) {
          return errorResponse("KEY_ROTATION_UPDATE_FAILED", "Failed to persist rotated encryption key.", 500, undefined, req, env);
        }
        if (updated) {
          rotatedRows++;
        }
      }

      return jsonResponse(
        {
          activeKeyVersion: keyring.activeVersion,
          rotatedRecords: rotatedRows,
        },
        200,
        {},
        req,
        env,
      );
    }

    if (action === "revoke") {
      const recordId = body.tokenRecordId?.trim();
      if (recordId !== undefined && recordId !== "" && !isUuid(recordId)) {
        return errorResponse("INVALID_TOKEN_RECORD_ID", "Invalid tokenRecordId.", 400, undefined, req, env);
      }

      const query = authCtx.adminClient
        .from("encrypted_auth_tokens")
        .update({ revoked_at: nowIso })
        .eq("user_id", authCtx.user.id)
        .is("revoked_at", null);

      const { error: revokeErr } = recordId
        ? await query.eq("id", recordId)
        : await query;

      if (revokeErr) {
        return errorResponse("TOKEN_REVOKE_FAILED", "Failed to revoke session tokens.", 500, undefined, req, env);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "TOKEN_REVOKED",
        status: "SUCCESS",
        metadata: { token_record_id: recordId ?? "all_user_tokens" },
      });

      return jsonResponse({ revoked: true }, 200, {}, req, env);
    }

    return errorResponse("UNSUPPORTED_ACTION", "Unsupported token session action.", 400, undefined, req, env);
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return errorResponse(err.code, err.message, err.status, undefined, req, env);
    }
    if (err instanceof JsonParseError) {
      return errorResponse("INVALID_JSON", err.message, 400, undefined, req, env);
    }
    if (err instanceof CryptoSecurityError) {
      return errorResponse(err.code, err.message, 400, undefined, req, env);
    }
    return errorResponse("TOKEN_SESSION_ERROR", "Token session operation failed.", 500, undefined, req, env);
  }
}

if (import.meta.main) {
  Deno.serve((req: Request) => handleTokenSession(req));
}
