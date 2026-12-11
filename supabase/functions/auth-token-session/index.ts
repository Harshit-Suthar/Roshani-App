import { corsHeaders, errorResponse, jsonResponse } from "../_shared/cors.ts";
import {
  HttpAuthError,
  requireAuthenticatedUser,
  writeSecurityAuditLog,
} from "../_shared/authz.ts";
import {
  CryptoSecurityError,
  decryptTokenAes256Gcm,
  encryptTokenAes256Gcm,
  parseKeyringFromEnv,
  rotateTokenEncryptionAes256Gcm,
} from "../_shared/crypto.ts";

interface TokenSessionRequest {
  action?: "store" | "rotate" | "rotate_key" | "revoke";
  tokenRecordId?: string;
  refreshToken?: string;
  newRefreshToken?: string;
  provider?: string;
  expiresInSeconds?: number;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return errorResponse("METHOD_NOT_ALLOWED", "Only POST is supported.", 405);
  }

  try {
    const authCtx = await requireAuthenticatedUser(req);
    const body = (await req.json()) as TokenSessionRequest;
    const action = body.action ?? "store";
    const keyring = parseKeyringFromEnv();
    const activeKey = keyring.keys.get(keyring.activeVersion)!;
    const nowMs = Date.now();
    const nowIso = new Date(nowMs).toISOString();

    if (action === "store") {
      const refreshToken = body.refreshToken?.trim();
      if (!refreshToken) {
        return errorResponse("MISSING_REFRESH_TOKEN", "refreshToken is required.", 400);
      }
      const envelope = await encryptTokenAes256Gcm({
        plaintext: refreshToken,
        userId: authCtx.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });

      const expiresAt = new Date(
        nowMs + (body.expiresInSeconds ?? 30 * 24 * 3600) * 1000,
      ).toISOString();

      const { data: inserted, error: insertErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .insert({
          user_id: authCtx.user.id,
          token_family_id: crypto.randomUUID(),
          provider: body.provider ?? "supabase",
          key_version: envelope.keyVersion,
          iv_b64: envelope.ivB64,
          ciphertext_b64: envelope.ciphertextB64,
          aad: envelope.aad,
          expires_at: expiresAt,
        })
        .select("id, token_family_id, key_version, rotation_count, expires_at")
        .single();

      if (insertErr) {
        return errorResponse("TOKEN_STORE_FAILED", insertErr.message, 500);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "TOKEN_STORED_ENCRYPTED",
        status: "SUCCESS",
        metadata: { token_record_id: inserted.id, key_version: inserted.key_version },
      });

      return jsonResponse({
        tokenRecordId: inserted.id,
        tokenFamilyId: inserted.token_family_id,
        keyVersion: inserted.key_version,
        rotationCount: inserted.rotation_count,
        expiresAt: inserted.expires_at,
      });
    }

    if (action === "rotate") {
      const recordId = body.tokenRecordId?.trim();
      const newRefreshToken = body.newRefreshToken?.trim();
      if (!recordId || !newRefreshToken) {
        return errorResponse(
          "MISSING_ROTATION_PARAMS",
          "tokenRecordId and newRefreshToken are required.",
          400,
        );
      }

      const { data: existing, error: fetchErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .select("*")
        .eq("id", recordId)
        .eq("user_id", authCtx.user.id)
        .maybeSingle();

      if (fetchErr || !existing) {
        return errorResponse("TOKEN_RECORD_NOT_FOUND", "Token record not found.", 404);
      }
      if (existing.revoked_at) {
        // Token reuse detection: revoke entire token family.
        await authCtx.adminClient
          .from("encrypted_auth_tokens")
          .update({ revoked_at: nowIso })
          .eq("token_family_id", existing.token_family_id);

        await writeSecurityAuditLog(authCtx.adminClient, {
          actorUserId: authCtx.user.id,
          eventType: "TOKEN_REUSE_DETECTED",
          status: "DENIED",
          metadata: { token_family_id: existing.token_family_id },
        });
        return errorResponse(
          "TOKEN_REVOKED",
          "Refresh token has been revoked; token family invalidated.",
          401,
        );
      }

      // Verify previous ciphertext integrity before rotating.
      await decryptTokenAes256Gcm({
        envelope: {
          keyVersion: existing.key_version,
          ivB64: existing.iv_b64,
          ciphertextB64: existing.ciphertext_b64,
          aad: existing.aad,
        },
        expectedUserId: authCtx.user.id,
        keys: keyring.keys,
        purpose: "supabase_refresh",
      });

      const rotatedEnvelope = await encryptTokenAes256Gcm({
        plaintext: newRefreshToken,
        userId: authCtx.user.id,
        keyBytes: activeKey,
        keyVersion: keyring.activeVersion,
        purpose: "supabase_refresh",
      });

      const nextCount = (existing.rotation_count ?? 0) + 1;
      const { error: updateErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .update({
          key_version: rotatedEnvelope.keyVersion,
          iv_b64: rotatedEnvelope.ivB64,
          ciphertext_b64: rotatedEnvelope.ciphertextB64,
          aad: rotatedEnvelope.aad,
          rotation_count: nextCount,
          rotated_at: nowIso,
        })
        .eq("id", existing.id)
        .eq("user_id", authCtx.user.id);

      if (updateErr) {
        return errorResponse("TOKEN_ROTATE_FAILED", updateErr.message, 500);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "TOKEN_ROTATED",
        status: "SUCCESS",
        metadata: { token_record_id: existing.id, rotation_count: nextCount },
      });

      return jsonResponse({
        tokenRecordId: existing.id,
        keyVersion: rotatedEnvelope.keyVersion,
        rotationCount: nextCount,
        rotatedAt: nowIso,
      });
    }

    if (action === "rotate_key") {
      const { data: rows, error: listErr } = await authCtx.adminClient
        .from("encrypted_auth_tokens")
        .select("*")
        .eq("user_id", authCtx.user.id)
        .is("revoked_at", null)
        .neq("key_version", keyring.activeVersion);

      if (listErr) {
        return errorResponse("KEY_ROTATION_QUERY_FAILED", listErr.message, 500);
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

        await authCtx.adminClient
          .from("encrypted_auth_tokens")
          .update({
            key_version: reencrypted.keyVersion,
            iv_b64: reencrypted.ivB64,
            ciphertext_b64: reencrypted.ciphertextB64,
            aad: reencrypted.aad,
            rotated_at: nowIso,
          })
          .eq("id", row.id)
          .eq("user_id", authCtx.user.id);
        rotatedRows++;
      }

      return jsonResponse({
        activeKeyVersion: keyring.activeVersion,
        rotatedRecords: rotatedRows,
      });
    }

    if (action === "revoke") {
      const query = authCtx.adminClient
        .from("encrypted_auth_tokens")
        .update({ revoked_at: nowIso })
        .eq("user_id", authCtx.user.id)
        .is("revoked_at", null);

      const { error: revokeErr } = body.tokenRecordId
        ? await query.eq("id", body.tokenRecordId.trim())
        : await query;

      if (revokeErr) {
        return errorResponse("TOKEN_REVOKE_FAILED", revokeErr.message, 500);
      }

      await writeSecurityAuditLog(authCtx.adminClient, {
        actorUserId: authCtx.user.id,
        eventType: "TOKEN_REVOKED",
        status: "SUCCESS",
        metadata: { token_record_id: body.tokenRecordId ?? "all_user_tokens" },
      });

      return jsonResponse({ revoked: true });
    }

    return errorResponse("UNSUPPORTED_ACTION", `Unsupported action '${action}'.`, 400);
  } catch (err) {
    if (err instanceof HttpAuthError) {
      return errorResponse(err.code, err.message, err.status);
    }
    if (err instanceof CryptoSecurityError) {
      return errorResponse(err.code, err.message, 400);
    }
    const message = err instanceof Error ? err.message : "Token session operation failed.";
    return errorResponse("TOKEN_SESSION_ERROR", message, 500);
  }
});
