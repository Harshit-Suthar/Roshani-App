import {
  assertEquals,
  assertFalse,
  assertStringIncludes,
} from "https://deno.land/std@0.224.0/assert/mod.ts";
import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { createSignedCsrfState } from "./crypto.ts";
import { buildCorsHeaders, handleCorsPreflight } from "./cors.ts";
import { hashSha256Hex } from "./security.ts";
import { handleOAuthInit } from "../auth-oauth-init/index.ts";
import { handleOAuthCallback } from "../auth-oauth-callback/index.ts";
import { handleTokenSession } from "../auth-token-session/index.ts";
import { handleLoginGuard, PasswordGrantResult } from "../auth-login-guard/index.ts";
import { handleOtpSend } from "../auth-otp-send/index.ts";
import { handleOtpVerify } from "../auth-otp-verify/index.ts";
import { handleAdminUpdateRole } from "../admin-update-role/index.ts";

const TEST_KEY_V1 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
const TEST_KEY_V2 = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
const TEST_CSRF_SECRET = "test-csrf-hmac-secret-at-least-32-bytes-long-012345";
const VALID_PKCE_CHALLENGE = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";

function createTestEnv(overrides: Record<string, string> = {}): Record<string, string> {
  return {
    SUPABASE_URL: "https://example.supabase.co",
    SUPABASE_ANON_KEY: "test-anon-key",
    SUPABASE_SERVICE_ROLE_KEY: "test-service-role-key",
    TOKEN_ENCRYPTION_KEY: TEST_KEY_V1,
    TOKEN_ENCRYPTION_KEY_VERSION: "v1",
    TOKEN_ENCRYPTION_KEYRING: `v1:${TEST_KEY_V1},v2:${TEST_KEY_V2}`,
    CSRF_HMAC_SECRET: TEST_CSRF_SECRET,
    OAUTH_REDIRECT_URI: "learnhub://auth-callback",
    ALLOWED_OAUTH_REDIRECT_URIS: "learnhub://auth-callback",
    ALLOWED_CORS_ORIGINS: "https://app.roshani.edu",
    AUTH_MAX_FAILED_ATTEMPTS: "5",
    AUTH_LOCKOUT_DURATION_MINUTES: "15",
    AUTH_ATTEMPT_WINDOW_MINUTES: "15",
    OTP_EXPIRATION_SECONDS: "600",
    OTP_RESEND_COOLDOWN_SECONDS: "60",
    OTP_MAX_RESENDS: "5",
    ...overrides,
  };
}

interface MockDbState {
  usersByToken: Map<string, { id: string; email: string; role: string; account_status?: string; missingProfile?: boolean }>;
  csrfStates: Map<string, {
    state_id: string;
    client_nonce: string;
    provider: string;
    redirect_uri: string;
    pkce_code_challenge: string | null;
    expires_at: string;
    consumed_at: string | null;
  }>;
  tokens: Map<string, {
    id: string;
    user_id: string;
    token_family_id: string;
    provider: string;
    key_version: string;
    iv_b64: string;
    ciphertext_b64: string;
    aad: string;
    current_token_hash: string | null;
    rotated_token_hashes: string[];
    rotation_count: number;
    revoked_at: string | null;
    expires_at: string;
    rotated_at: string | null;
  }>;
  lockouts: Map<string, {
    subject_key: string;
    action_type: string;
    failed_attempts: number;
    first_failed_at: string | null;
    last_failed_at: string | null;
    locked_until: string | null;
    lockout_count: number;
  }>;
  otpChallenges: Map<string, {
    id: string;
    email: string;
    purpose: string;
    resend_count: number;
    failed_attempts: number;
    last_sent_at: string;
    resend_available_at: string;
    expires_at: string;
    verified_at: string | null;
    created_at: string;
  }>;
  rateLimits: Map<string, { windowStartMs: number; count: number }>;
  auditLogs: Array<Record<string, unknown>>;
  nextOtpDecision?: { outcome: string; retryAfterSeconds?: number };
  forceRekeyConflict?: boolean;
  otpVerifySucceeds?: boolean;
  otpVerifyUserId?: string;
  otpVerifyRefreshToken?: string;
}

function createInitialDbState(): MockDbState {
  const usersByToken = new Map<string, { id: string; email: string; role: string; account_status?: string; missingProfile?: boolean }>([
    ["token-student", { id: "11111111-1111-1111-1111-111111111111", email: "student@learnhub.com", role: "Student", account_status: "ACTIVE" }],
    ["token-faculty", { id: "22222222-2222-2222-2222-222222222222", email: "faculty@learnhub.com", role: "Faculty", account_status: "ACTIVE" }],
    ["token-admin", { id: "33333333-3333-3333-3333-333333333333", email: "admin@learnhub.com", role: "Admin", account_status: "ACTIVE" }],
    ["token-attacker", { id: "99999999-9999-9999-9999-999999999999", email: "attacker@learnhub.com", role: "Student", account_status: "ACTIVE" }],
    ["token-suspended", { id: "88888888-8888-8888-8888-888888888888", email: "suspended@learnhub.com", role: "Student", account_status: "SUSPENDED" }],
    ["token-missing-profile", { id: "77777777-7777-7777-7777-777777777777", email: "noprofile@learnhub.com", role: "Student", missingProfile: true }],
  ]);

  return {
    usersByToken,
    csrfStates: new Map(),
    tokens: new Map(),
    lockouts: new Map(),
    otpChallenges: new Map(),
    rateLimits: new Map(),
    auditLogs: [],
    otpVerifySucceeds: false,
    otpVerifyUserId: "11111111-1111-1111-1111-111111111111",
    otpVerifyRefreshToken: "otp-refresh-secret-token",
  };
}

function createMockAdminClient(state: MockDbState): SupabaseClient {
  const findUserById = (id: string) => {
    for (const u of state.usersByToken.values()) {
      if (u.id === id) return u;
    }
    return null;
  };

  const client = {
    auth: {
      async getUser(jwt: string) {
        const user = state.usersByToken.get(jwt);
        if (!user) {
          return { data: { user: null }, error: { message: "invalid jwt" } };
        }
        return { data: { user: { id: user.id, email: user.email } }, error: null };
      },
      async signInWithOtp({ email }: { email: string }) {
        if (email === "unknown-dispatch-fail@learnhub.com") {
          return { data: null, error: { message: "User not found in database" } };
        }
        return { data: {}, error: null };
      },
      async verifyOtp({ email }: { email: string; token: string }) {
        if (!state.otpVerifySucceeds) {
          return { data: { user: null, session: null }, error: { message: "Token has expired or is invalid" } };
        }
        return {
          data: {
            user: { id: state.otpVerifyUserId, email },
            session: {
              access_token: "otp-access-token",
              refresh_token: state.otpVerifyRefreshToken,
              token_type: "bearer",
              expires_in: 3600,
              user: { id: state.otpVerifyUserId, email },
            },
          },
          error: null,
        };
      },
    },
    from(table: string) {
      const filters: Record<string, unknown> = {};
      const inFilters: Record<string, unknown[]> = {};
      let isNullCol: string | null = null;
      let neqCol: string | null = null;
      let neqVal: unknown = null;
      let pendingInsert: Record<string, unknown> | null = null;
      let pendingUpdate: Record<string, unknown> | null = null;
      let pendingDelete = false;

      const matchesRow = (row: Record<string, unknown>) => {
        for (const [col, val] of Object.entries(filters)) {
          if (row[col] !== val) return false;
        }
        for (const [col, vals] of Object.entries(inFilters)) {
          if (!vals.includes(row[col])) return false;
        }
        if (isNullCol && row[isNullCol] !== null) return false;
        if (neqCol && row[neqCol] === neqVal) return false;
        return true;
      };

      const executeSelect = () => {
        if (table === "profiles") {
          const id = String(filters.id ?? "");
          const u = findUserById(id);
          return u && !u.missingProfile
            ? [{ id: u.id, full_name: u.email, role: u.role, account_status: u.account_status ?? "ACTIVE" }]
            : [];
        }
        if (table === "email_otp_challenges") {
          return [...state.otpChallenges.values()]
            .filter((c) => matchesRow(c as unknown as Record<string, unknown>))
            .sort((a, b) => b.created_at.localeCompare(a.created_at));
        }
        if (table === "encrypted_auth_tokens") {
          return [...state.tokens.values()].filter((t) =>
            matchesRow(t as unknown as Record<string, unknown>)
          );
        }
        return [];
      };

      const executeMutation = () => {
        if (pendingInsert) {
          if (table === "auth_security_audit_logs") {
            state.auditLogs.push(pendingInsert);
            return [pendingInsert];
          }
          if (table === "oauth_csrf_states") {
            const row = {
              state_id: String(pendingInsert.state_id),
              client_nonce: String(pendingInsert.client_nonce),
              provider: String(pendingInsert.provider),
              redirect_uri: String(pendingInsert.redirect_uri),
              pkce_code_challenge: (pendingInsert.pkce_code_challenge as string | null) ?? null,
              expires_at: String(pendingInsert.expires_at),
              consumed_at: null,
            };
            state.csrfStates.set(row.state_id, row);
            return [row];
          }
          if (table === "encrypted_auth_tokens") {
            const id = crypto.randomUUID();
            const row = {
              id,
              user_id: String(pendingInsert.user_id),
              token_family_id: String(pendingInsert.token_family_id),
              provider: String(pendingInsert.provider),
              key_version: String(pendingInsert.key_version),
              iv_b64: String(pendingInsert.iv_b64),
              ciphertext_b64: String(pendingInsert.ciphertext_b64),
              aad: String(pendingInsert.aad),
              current_token_hash: (pendingInsert.current_token_hash as string | null) ?? null,
              rotated_token_hashes: [],
              rotation_count: 0,
              revoked_at: null,
              expires_at: String(pendingInsert.expires_at),
              rotated_at: null,
            };
            state.tokens.set(id, row);
            return [row];
          }
        }
        if (pendingDelete) {
          if (table === "auth_lockouts") {
            if (filters.subject_key) {
              state.lockouts.delete(String(filters.subject_key));
            }
            if (inFilters.subject_key) {
              for (const k of inFilters.subject_key) {
                state.lockouts.delete(String(k));
              }
            }
          }
          if (table === "email_otp_challenges" && filters.id) {
            state.otpChallenges.delete(String(filters.id));
          }
          return [];
        }
        if (pendingUpdate) {
          if (table === "encrypted_auth_tokens") {
            const updated: Array<Record<string, unknown>> = [];
            for (const row of state.tokens.values()) {
              if (matchesRow(row as unknown as Record<string, unknown>)) {
                if (pendingUpdate.revoked_at) {
                  row.revoked_at = String(pendingUpdate.revoked_at);
                }
                updated.push(row as unknown as Record<string, unknown>);
              }
            }
            return updated;
          }
          return [];
        }
        return executeSelect();
      };

      const builder: Record<string, unknown> = {
        select() {
          return builder;
        },
        insert(payload: Record<string, unknown>) {
          pendingInsert = payload;
          return builder;
        },
        update(payload: Record<string, unknown>) {
          pendingUpdate = payload;
          return builder;
        },
        delete() {
          pendingDelete = true;
          return builder;
        },
        eq(col: string, val: unknown) {
          filters[col] = val;
          return builder;
        },
        in(col: string, vals: unknown[]) {
          inFilters[col] = vals;
          return builder;
        },
        is(col: string, val: unknown) {
          if (val === null) isNullCol = col;
          return builder;
        },
        neq(col: string, val: unknown) {
          neqCol = col;
          neqVal = val;
          return builder;
        },
        order() {
          return builder;
        },
        limit() {
          return builder;
        },
        async maybeSingle() {
          const rows = executeMutation();
          return { data: rows[0] ?? null, error: null };
        },
        async single() {
          const rows = executeMutation();
          return { data: rows[0] ?? null, error: rows[0] ? null : { message: "not found" } };
        },
        then(resolve: (value: { data: unknown; error: null }) => void) {
          const rows = executeMutation();
          resolve({ data: rows, error: null });
        },
      };
      return builder;
    },
    async rpc(
      fn: string,
      params: Record<string, unknown>,
    ): Promise<{ data: unknown; error: { code?: string; message: string } | null }> {
      if (fn === "check_ip_rate_limit") {
        const key = String(params.p_rate_key);
        const maxReqs = Number(params.p_max_requests);
        const windowMs = Number(params.p_window_seconds) * 1000;
        const nowMs = Date.parse(String(params.p_now));
        const existing = state.rateLimits.get(key);
        if (!existing || existing.windowStartMs + windowMs <= nowMs) {
          state.rateLimits.set(key, { windowStartMs: nowMs, count: 1 });
          return { data: [{ allowed: true, request_count: 1, retry_after_seconds: 0 }], error: null };
        }
        if (existing.count >= maxReqs) {
          return { data: [{ allowed: false, request_count: existing.count, retry_after_seconds: 30 }], error: null };
        }
        existing.count++;
        return { data: [{ allowed: true, request_count: existing.count, retry_after_seconds: 0 }], error: null };
      }

      if (fn === "consume_oauth_csrf_state") {
        const sid = String(params.p_state_id);
        const row = state.csrfStates.get(sid);
        const nowMs = Date.parse(String(params.p_now));
        if (
          !row ||
          row.consumed_at !== null ||
          row.client_nonce !== params.p_client_nonce ||
          row.provider !== params.p_provider ||
          row.redirect_uri !== params.p_redirect_uri ||
          Date.parse(row.expires_at) <= nowMs
        ) {
          return { data: false, error: null };
        }
        row.consumed_at = String(params.p_now);
        return { data: true, error: null };
      }

      if (fn === "admin_update_user_role") {
        const targetId = String(params.target_user_id);
        const newRole = String(params.new_role);
        const actorId = String(params.actor_user_id ?? "");
        const target = findUserById(targetId);
        if (!target) {
          return { data: null, error: { code: "P0002", message: "Target profile not found" } };
        }
        target.role = newRole;
        state.auditLogs.push({
          actor_user_id: actorId,
          target_user_id: targetId,
          event_type: "ADMIN_ROLE_UPDATE",
          status: "ALLOWED",
          metadata: { new_role: newRole },
        });
        return { data: [{ id: target.id, full_name: target.email, role: target.role }], error: null };
      }

      if (fn === "rotate_encrypted_auth_token") {
        const recordId = String(params.p_record_id);
        const userId = String(params.p_user_id);
        const expectedCount = params.p_expected_rotation_count as number | null;
        const prevHash = params.p_previous_token_hash as string | null;
        const newHash = params.p_new_token_hash as string;
        const nowIso = String(params.p_now);
        const row = state.tokens.get(recordId);
        if (!row || row.user_id !== userId) {
          return { data: [{ outcome: "NOT_FOUND", token_family_id: null, rotation_count: null, rotated_at: null }], error: null };
        }
        if (row.revoked_at) {
          return { data: [{ outcome: "REVOKED", token_family_id: row.token_family_id, rotation_count: row.rotation_count, rotated_at: row.rotated_at }], error: null };
        }
        const reuseDetected =
          (expectedCount !== null && row.rotation_count !== expectedCount) ||
          (row.current_token_hash !== null && prevHash !== row.current_token_hash) ||
          (prevHash !== null && row.rotated_token_hashes.includes(prevHash));
        if (reuseDetected) {
          for (const t of state.tokens.values()) {
            if (t.token_family_id === row.token_family_id) {
              t.revoked_at = nowIso;
            }
          }
          return { data: [{ outcome: "REUSE_DETECTED", token_family_id: row.token_family_id, rotation_count: row.rotation_count, rotated_at: row.rotated_at }], error: null };
        }
        if (row.current_token_hash) {
          row.rotated_token_hashes.push(row.current_token_hash);
        }
        row.current_token_hash = newHash;
        row.key_version = String(params.p_new_key_version);
        row.iv_b64 = String(params.p_new_iv_b64);
        row.ciphertext_b64 = String(params.p_new_ciphertext_b64);
        row.aad = String(params.p_new_aad);
        row.rotation_count += 1;
        row.rotated_at = nowIso;
        return { data: [{ outcome: "ROTATED", token_family_id: row.token_family_id, rotation_count: row.rotation_count, rotated_at: row.rotated_at }], error: null };
      }

      if (fn === "rekey_encrypted_auth_token") {
        if (state.forceRekeyConflict) {
          return { data: false, error: null };
        }
        const recordId = String(params.p_record_id);
        const userId = String(params.p_user_id);
        const row = state.tokens.get(recordId);
        if (
          !row ||
          row.user_id !== userId ||
          row.revoked_at !== null ||
          row.key_version !== params.p_expected_key_version ||
          row.rotation_count !== params.p_expected_rotation_count
        ) {
          return { data: false, error: null };
        }
        row.key_version = String(params.p_new_key_version);
        row.iv_b64 = String(params.p_new_iv_b64);
        row.ciphertext_b64 = String(params.p_new_ciphertext_b64);
        row.aad = String(params.p_new_aad);
        row.rotated_at = String(params.p_now);
        return { data: true, error: null };
      }

      if (fn === "check_auth_lockout_status") {
        const key = String(params.p_subject_key);
        const maxAttempts = Number(params.p_max_attempts);
        const nowMs = Date.parse(String(params.p_now));
        const row = state.lockouts.get(key);
        if (!row) {
          return { data: [{ is_locked: false, failed_attempts: 0, remaining_attempts: maxAttempts, remaining_lockout_seconds: 0, locked_until: null }], error: null };
        }
        const lockedMs = row.locked_until ? Date.parse(row.locked_until) : 0;
        if (lockedMs > nowMs) {
          return { data: [{ is_locked: true, failed_attempts: row.failed_attempts, remaining_attempts: 0, remaining_lockout_seconds: Math.ceil((lockedMs - nowMs) / 1000), locked_until: row.locked_until }], error: null };
        }
        const effective = lockedMs > 0 ? 0 : row.failed_attempts;
        return { data: [{ is_locked: false, failed_attempts: effective, remaining_attempts: Math.max(0, maxAttempts - effective), remaining_lockout_seconds: 0, locked_until: null }], error: null };
      }

      if (fn === "check_and_record_auth_failure") {
        const key = String(params.p_subject_key);
        const actionType = String(params.p_action_type);
        const maxAttempts = Number(params.p_max_attempts);
        const lockoutSec = Number(params.p_lockout_seconds);
        const nowMs = Date.parse(String(params.p_now));
        const existing = state.lockouts.get(key);
        const base = existing && (!existing.locked_until || Date.parse(existing.locked_until) > nowMs)
          ? existing.failed_attempts
          : 0;
        const nextFailures = base + 1;
        const isLocked = nextFailures >= maxAttempts;
        const lockedUntil = isLocked ? new Date(nowMs + lockoutSec * 1000).toISOString() : null;
        state.lockouts.set(key, {
          subject_key: key,
          action_type: actionType,
          failed_attempts: nextFailures,
          first_failed_at: existing?.first_failed_at ?? String(params.p_now),
          last_failed_at: String(params.p_now),
          locked_until: lockedUntil,
          lockout_count: isLocked ? (existing?.lockout_count ?? 0) + 1 : (existing?.lockout_count ?? 0),
        });
        return {
          data: [{
            is_locked: isLocked,
            failed_attempts: nextFailures,
            remaining_attempts: Math.max(0, maxAttempts - nextFailures),
            remaining_lockout_seconds: isLocked ? lockoutSec : 0,
            locked_until: lockedUntil,
          }],
          error: null,
        };
      }

      if (fn === "issue_email_otp_challenge") {
        if (state.nextOtpDecision) {
          const d = state.nextOtpDecision;
          state.nextOtpDecision = undefined;
          return {
            data: [{
              outcome: d.outcome,
              challenge_id: crypto.randomUUID(),
              expires_at: new Date(Date.parse(String(params.p_now)) + 600_000).toISOString(),
              resend_available_at: new Date(Date.parse(String(params.p_now)) + 60_000).toISOString(),
              resend_count: 1,
              retry_after_seconds: d.retryAfterSeconds ?? 60,
            }],
            error: null,
          };
        }
        const email = String(params.p_email);
        const purpose = String(params.p_purpose);
        const nowMs = Date.parse(String(params.p_now));
        const existing = [...state.otpChallenges.values()]
          .filter((c) => c.email === email && c.purpose === purpose && c.verified_at === null)
          .sort((a, b) => b.created_at.localeCompare(a.created_at))[0];
        if (existing) {
          if (Date.parse(existing.resend_available_at) > nowMs) {
            return { data: [{ outcome: "COOLDOWN", challenge_id: existing.id, expires_at: existing.expires_at, resend_available_at: existing.resend_available_at, resend_count: existing.resend_count, retry_after_seconds: 60 }], error: null };
          }
          if (Date.parse(existing.expires_at) > nowMs && existing.resend_count >= Number(params.p_max_resends)) {
            return { data: [{ outcome: "MAX_RESENDS", challenge_id: existing.id, expires_at: existing.expires_at, resend_available_at: existing.resend_available_at, resend_count: existing.resend_count, retry_after_seconds: 600 }], error: null };
          }
        }
        const id = crypto.randomUUID();
        const nextResend = existing && Date.parse(existing.expires_at) > nowMs ? existing.resend_count + 1 : 0;
        const created = {
          id,
          email,
          purpose,
          resend_count: nextResend,
          failed_attempts: 0,
          last_sent_at: String(params.p_now),
          resend_available_at: new Date(nowMs + Number(params.p_cooldown_seconds) * 1000).toISOString(),
          expires_at: new Date(nowMs + Number(params.p_expiration_seconds) * 1000).toISOString(),
          verified_at: null,
          created_at: new Date(nowMs).toISOString(),
        };
        state.otpChallenges.set(id, created);
        return { data: [{ outcome: "ISSUED", challenge_id: id, expires_at: created.expires_at, resend_available_at: created.resend_available_at, resend_count: nextResend, retry_after_seconds: 0 }], error: null };
      }

      if (fn === "record_otp_verification_result") {
        const email = String(params.p_email);
        const challengeId = params.p_challenge_id as string | null;
        const success = Boolean(params.p_success);
        const subjectKey = `otp_verify:${email}`;
        if (success) {
          state.lockouts.delete(subjectKey);
          if (challengeId) {
            const c = state.otpChallenges.get(challengeId);
            if (!c || c.verified_at !== null) {
              return { data: [{ outcome: "ALREADY_USED", is_locked: false, remaining_attempts: 0, remaining_lockout_seconds: 0 }], error: null };
            }
            c.verified_at = String(params.p_now);
          }
          return { data: [{ outcome: "VERIFIED", is_locked: false, remaining_attempts: 5, remaining_lockout_seconds: 0 }], error: null };
        }
        if (challengeId) {
          const c = state.otpChallenges.get(challengeId);
          if (c) c.failed_attempts += 1;
        }
        const failRes: { data: unknown; error: { code?: string; message: string } | null } =
          await client.rpc("check_and_record_auth_failure", {
            p_subject_key: subjectKey,
            p_action_type: "otp_verify",
            p_max_attempts: params.p_max_attempts,
            p_lockout_seconds: params.p_lockout_seconds,
            p_window_seconds: params.p_window_seconds,
            p_now: params.p_now,
          });
        const r = (failRes.data as Array<Record<string, unknown>>)[0];
        return {
          data: [{
            outcome: r.is_locked ? "LOCKED" : "FAILED",
            is_locked: r.is_locked,
            remaining_attempts: r.remaining_attempts,
            remaining_lockout_seconds: r.remaining_lockout_seconds,
          }],
          error: null,
        };
      }

      return { data: null, error: null };
    },
  };

  return client as unknown as SupabaseClient;
}

Deno.test("CORS policy restricts origins without wildcard *", () => {
  const env = createTestEnv({ ALLOWED_CORS_ORIGINS: "https://app.roshani.edu" });

  const allowedHeaders = buildCorsHeaders(
    new Request("https://example.com", { headers: { Origin: "https://app.roshani.edu" } }),
    env,
  );
  assertEquals(allowedHeaders["Access-Control-Allow-Origin"], "https://app.roshani.edu");

  const blockedHeaders = buildCorsHeaders(
    new Request("https://example.com", { headers: { Origin: "https://evil.example" } }),
    env,
  );
  assertEquals(blockedHeaders["Access-Control-Allow-Origin"], undefined);

  const preflightBlocked = handleCorsPreflight(
    new Request("https://example.com", { method: "OPTIONS", headers: { Origin: "https://evil.example" } }),
    env,
  );
  assertEquals(preflightBlocked?.status, 403);
});

Deno.test("OAuth callback rejects unauthenticated callers, forged userId, forged refreshToken, missing nonce, and replays", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  const nowMs = 1_700_000_000_000;
  const nonce = "high-entropy-client-nonce-123456";

  const { stateToken, payload } = await createSignedCsrfState({
    secret: TEST_CSRF_SECRET,
    provider: "google",
    redirectUri: "learnhub://auth-callback",
    clientNonce: nonce,
    nowMs,
    ttlMs: 300_000,
  });
  db.csrfStates.set(payload.stateId, {
    state_id: payload.stateId,
    client_nonce: nonce,
    provider: "google",
    redirect_uri: "learnhub://auth-callback",
    pkce_code_challenge: VALID_PKCE_CHALLENGE,
    expires_at: new Date(nowMs + 300_000).toISOString(),
    consumed_at: null,
  });

  // 1. Unauthenticated callback -> 401
  const unauthResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      body: JSON.stringify({ state: stateToken, clientNonce: nonce }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(unauthResp.status, 401);

  // 2. Spoofed client-supplied userId -> 403
  const spoofResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-attacker" },
      body: JSON.stringify({
        state: stateToken,
        clientNonce: nonce,
        userId: "11111111-1111-1111-1111-111111111111",
      }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(spoofResp.status, 403);

  // 3. Missing clientNonce -> 403 (state NOT consumed yet)
  const missingNonceResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ state: stateToken }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(missingNonceResp.status, 403);

  // 4. Valid authenticated request succeeds and derives userId from JWT
  const validResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ state: stateToken, clientNonce: nonce, redirectUri: "learnhub://auth-callback" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(validResp.status, 200);
  const validBody = await validResp.json();
  assertEquals(validBody.userId, "11111111-1111-1111-1111-111111111111");

  // 5. Replayed state -> 403
  const replayResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ state: stateToken, clientNonce: nonce }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(replayResp.status, 403);

  // 6. Forged refreshToken owned by another user -> 401
  const { stateToken: state2, payload: payload2 } = await createSignedCsrfState({
    secret: TEST_CSRF_SECRET,
    provider: "google",
    redirectUri: "learnhub://auth-callback",
    clientNonce: nonce,
    nowMs,
    ttlMs: 300_000,
  });
  db.csrfStates.set(payload2.stateId, {
    state_id: payload2.stateId,
    client_nonce: nonce,
    provider: "google",
    redirect_uri: "learnhub://auth-callback",
    pkce_code_challenge: VALID_PKCE_CHALLENGE,
    expires_at: new Date(nowMs + 300_000).toISOString(),
    consumed_at: null,
  });
  const forgedRefreshResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ state: state2, clientNonce: nonce, refreshToken: "forged-rt-token-value" }),
    }),
    {
      adminClient,
      env,
      nowMs: () => nowMs,
      verifyRefreshTokenOwner: async () => false,
    },
  );
  assertEquals(forgedRefreshResp.status, 401);
});

Deno.test("OAuth init requires valid PKCE codeChallenge, rejects non-allowlisted redirectUri, and embeds PKCE params", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);

  const missingChallenge = await handleOAuthInit(
    new Request("https://fn.local/auth-oauth-init", {
      method: "POST",
      body: JSON.stringify({
        redirectUri: "learnhub://auth-callback",
        clientNonce: "nonce-1234567890123456",
      }),
    }),
    { adminClient, env },
  );
  assertEquals(missingChallenge.status, 400);
  assertEquals((await missingChallenge.json()).error.code, "PKCE_CHALLENGE_REQUIRED");

  const malformedChallenge = await handleOAuthInit(
    new Request("https://fn.local/auth-oauth-init", {
      method: "POST",
      body: JSON.stringify({
        redirectUri: "learnhub://auth-callback",
        clientNonce: "nonce-1234567890123456",
        codeChallenge: "short",
      }),
    }),
    { adminClient, env },
  );
  assertEquals(malformedChallenge.status, 400);
  assertEquals((await malformedChallenge.json()).error.code, "INVALID_CODE_CHALLENGE");

  const badRedirect = await handleOAuthInit(
    new Request("https://fn.local/auth-oauth-init", {
      method: "POST",
      body: JSON.stringify({
        redirectUri: "learnhub://evil-redirect",
        clientNonce: "nonce-1234567890123456",
        codeChallenge: VALID_PKCE_CHALLENGE,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(badRedirect.status, 400);

  const ok = await handleOAuthInit(
    new Request("https://fn.local/auth-oauth-init", {
      method: "POST",
      body: JSON.stringify({
        redirectUri: "learnhub://auth-callback",
        clientNonce: "nonce-1234567890123456",
        codeChallenge: VALID_PKCE_CHALLENGE,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(ok.status, 200);
  const okBody = await ok.json();
  assertStringIncludes(okBody.authorizationUrl, `code_challenge=${VALID_PKCE_CHALLENGE}`);
  assertStringIncludes(okBody.authorizationUrl, "code_challenge_method=s256");
});

Deno.test("admin-update-role enforces strict RBAC without leaking caller role", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  const studentId = "11111111-1111-1111-1111-111111111111";

  const studentAttempt = await handleAdminUpdateRole(
    new Request("https://fn.local/admin-update-role", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ targetUserId: studentId, newRole: "Admin" }),
    }),
    { adminClient, env },
  );
  assertEquals(studentAttempt.status, 403);
  const errBody = await studentAttempt.json();
  assertFalse(errBody.error.message.includes("Student"));

  const facultyAttempt = await handleAdminUpdateRole(
    new Request("https://fn.local/admin-update-role", {
      method: "POST",
      headers: { Authorization: "Bearer token-faculty" },
      body: JSON.stringify({ targetUserId: studentId, newRole: "Admin" }),
    }),
    { adminClient, env },
  );
  assertEquals(facultyAttempt.status, 403);

  const adminSuccess = await handleAdminUpdateRole(
    new Request("https://fn.local/admin-update-role", {
      method: "POST",
      headers: { Authorization: "Bearer token-admin" },
      body: JSON.stringify({ targetUserId: studentId, newRole: "Faculty" }),
    }),
    { adminClient, env },
  );
  assertEquals(adminSuccess.status, 200);
  assertEquals(db.usersByToken.get("token-student")?.role, "Faculty");
});

Deno.test("auth-token-session validates tokens, detects reuse, handles key-rotation conflicts, and verifies revoke ownership", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);

  // Reject malformed short refresh token & unsupported provider
  const badTokenResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "store", refreshToken: "short" }),
    }),
    { adminClient, env },
  );
  assertEquals(badTokenResp.status, 400);
  assertEquals((await badTokenResp.json()).error.code, "INVALID_REFRESH_TOKEN");

  const badProviderResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "store", refreshToken: "valid-refresh-token-1", provider: "evil_idp" }),
    }),
    { adminClient, env },
  );
  assertEquals(badProviderResp.status, 400);
  assertEquals((await badProviderResp.json()).error.code, "INVALID_PROVIDER");

  const storeResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "store", refreshToken: "valid-refresh-token-1", provider: "email" }),
    }),
    { adminClient, env },
  );
  assertEquals(storeResp.status, 200);
  const { tokenRecordId } = await storeResp.json();

  // Key rotation conflict -> 409 KEY_ROTATION_CONFLICT
  const v2Env = createTestEnv({ TOKEN_ENCRYPTION_KEY: TEST_KEY_V2, TOKEN_ENCRYPTION_KEY_VERSION: "v2" });
  db.forceRekeyConflict = true;
  const conflictResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "rotate_key" }),
    }),
    { adminClient, env: v2Env },
  );
  assertEquals(conflictResp.status, 409);
  assertEquals((await conflictResp.json()).error.code, "KEY_ROTATION_CONFLICT");
  db.forceRekeyConflict = false;

  // Legitimate rotation valid-refresh-token-1 -> valid-refresh-token-2
  const rotate1 = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({
        action: "rotate",
        tokenRecordId,
        previousRefreshToken: "valid-refresh-token-1",
        newRefreshToken: "valid-refresh-token-2",
        expectedRotationCount: 0,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(rotate1.status, 200);

  // Revoking another user's recordId -> 404 TOKEN_RECORD_NOT_FOUND
  const crossRevoke = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-attacker" },
      body: JSON.stringify({ action: "revoke", tokenRecordId }),
    }),
    { adminClient, env },
  );
  assertEquals(crossRevoke.status, 404);
  assertEquals((await crossRevoke.json()).error.code, "TOKEN_RECORD_NOT_FOUND");

  // Replay of old valid-refresh-token-1 triggers TOKEN_REUSE_DETECTED and revokes family
  const replay = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({
        action: "rotate",
        tokenRecordId,
        previousRefreshToken: "valid-refresh-token-1",
        newRefreshToken: "valid-refresh-token-evil",
        expectedRotationCount: 0,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(replay.status, 401);
  const replayErr = await replay.json();
  assertEquals(replayErr.error.code, "TOKEN_REUSE_DETECTED");

  // Revoking an already-revoked record owned by caller returns revoked=true, alreadyRevoked=true, revokedCount=0
  const idempotentRevoke = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "revoke", tokenRecordId }),
    }),
    { adminClient, env },
  );
  assertEquals(idempotentRevoke.status, 200);
  const revokeBody = await idempotentRevoke.json();
  assertEquals(revokeBody.revoked, true);
  assertEquals(revokeBody.revokedCount, 0);
  assertEquals(revokeBody.alreadyRevoked, true);

  // Subsequent attempt even with valid-refresh-token-2 is rejected because family was revoked
  const afterRevoke = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({
        action: "rotate",
        tokenRecordId,
        previousRefreshToken: "valid-refresh-token-2",
        newRefreshToken: "valid-refresh-token-3",
        expectedRotationCount: 1,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(afterRevoke.status, 401);
  const afterErr = await afterRevoke.json();
  assertEquals(afterErr.error.code, "TOKEN_REVOKED");
});

Deno.test("auth-login-guard blocks record_failure DoS, scopes IP+email 15m lockout on login, and secures checks", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  let nowMs = 1_700_000_000_000;

  const mockVerifyPassword = async (email: string, password: string): Promise<PasswordGrantResult> => {
    if (email === "student@learnhub.com" && password === "CorrectPass1!") {
      return {
        ok: true,
        status: 200,
        session: {
          access_token: "guard-access-token",
          refresh_token: "guard-refresh-token-1234",
          expires_in: 3600,
          token_type: "bearer",
          user: { id: "11111111-1111-1111-1111-111111111111", email },
        },
      };
    }
    return {
      ok: false,
      status: 400,
      errorCode: "invalid_credentials",
      errorMessage: "Invalid login credentials",
    };
  };

  // Unauthenticated direct record_failure -> 403 (prevents victim lockout DoS)
  const dosAttempt = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", action: "record_failure" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(dosAttempt.status, 403);
  assertEquals((await dosAttempt.json()).error.code, "DIRECT_FAILURE_REPORT_FORBIDDEN");
  assertEquals(db.lockouts.size, 0);

  // Unauthenticated check / record_success -> 401
  const unauthCheck = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", action: "check" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(unauthCheck.status, 401);

  const unauthClear = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", action: "record_success" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(unauthClear.status, 401);

  // Cross-user check / record_success -> 403
  const crossUserClear = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { Authorization: "Bearer token-attacker" },
      body: JSON.stringify({ email: "student@learnhub.com", action: "record_success" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(crossUserClear.status, 403);

  // 5 failed login attempts from attacker IP 198.51.100.10 trigger 429 lockout for that IP+email
  for (let i = 0; i < 4; i++) {
    const r = await handleLoginGuard(
      new Request("https://fn.local/auth-login-guard", {
        method: "POST",
        headers: { "x-real-ip": "198.51.100.10" },
        body: JSON.stringify({ email: "student@learnhub.com", password: "Wrong", action: "login" }),
      }),
      { adminClient, env, nowMs: () => nowMs, verifyPasswordGrant: mockVerifyPassword },
    );
    assertEquals(r.status, 401);
  }
  const fifth = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { "x-real-ip": "198.51.100.10" },
      body: JSON.stringify({ email: "student@learnhub.com", password: "Wrong", action: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs, verifyPasswordGrant: mockVerifyPassword },
  );
  assertEquals(fifth.status, 429);

  // Legitimate user on a different IP is NOT locked out by attacker's IP attempts
  const differentIpLogin = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { "x-real-ip": "203.0.113.5" },
      body: JSON.stringify({ email: "student@learnhub.com", password: "CorrectPass1!", action: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs, verifyPasswordGrant: mockVerifyPassword },
  );
  assertEquals(differentIpLogin.status, 200);
  const diffBody = await differentIpLogin.json();
  assertEquals(diffBody.authenticated, true);

  // Original locked IP stays blocked during 15m window, then unlocks after 15m + 1ms
  const stillLocked = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { "x-real-ip": "198.51.100.10" },
      body: JSON.stringify({ email: "student@learnhub.com", password: "CorrectPass1!", action: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 5 * 60_000, verifyPasswordGrant: mockVerifyPassword },
  );
  assertEquals(stillLocked.status, 429);

  nowMs += 15 * 60_000 + 1;
  const afterExpiryLogin = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { "x-real-ip": "198.51.100.10" },
      body: JSON.stringify({ email: "student@learnhub.com", password: "CorrectPass1!", action: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs, verifyPasswordGrant: mockVerifyPassword },
  );
  assertEquals(afterExpiryLogin.status, 200);

  // Verify no plaintext email leaked into audit metadata
  const latestAudit = db.auditLogs[db.auditLogs.length - 1];
  assertEquals((latestAudit.metadata as Record<string, unknown>).email, undefined);
  assertEquals(
    (latestAudit.metadata as Record<string, unknown>).email_hash,
    await hashSha256Hex("student@learnhub.com"),
  );
});

Deno.test("auth-otp-send & auth-otp-verify enforce active challenge, prevent enumeration, resend abuse, and refresh_token leakage", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  let nowMs = 1_700_000_000_000;

  // Verifying OTP without an issued active challenge -> 400 OTP_CHALLENGE_NOT_FOUND
  db.otpVerifySucceeds = true;
  const unissuedVerify = await handleOtpVerify(
    new Request("https://fn.local/auth-otp-verify", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", token: "123456" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(unissuedVerify.status, 400);
  assertEquals((await unissuedVerify.json()).error.code, "OTP_CHALLENGE_NOT_FOUND");
  db.otpVerifySucceeds = false;

  // Dispatch error does not leak internal Supabase message (account enumeration protection)
  const dispatchErrResp = await handleOtpSend(
    new Request("https://fn.local/auth-otp-send", {
      method: "POST",
      body: JSON.stringify({ email: "unknown-dispatch-fail@learnhub.com", purpose: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(dispatchErrResp.status, 400);
  const dispatchErrBody = await dispatchErrResp.json();
  assertFalse(dispatchErrBody.error.message.includes("User not found"));

  // Normal send succeeds, immediate resend hits cooldown
  const sendOk = await handleOtpSend(
    new Request("https://fn.local/auth-otp-send", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", purpose: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(sendOk.status, 200);

  const resendTooSoon = await handleOtpSend(
    new Request("https://fn.local/auth-otp-send", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", purpose: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 5_000 },
  );
  assertEquals(resendTooSoon.status, 429);

  // Purpose mismatch on verify (signup vs issued login) -> 400 OTP_CHALLENGE_NOT_FOUND
  db.otpVerifySucceeds = true;
  const wrongPurposeVerify = await handleOtpVerify(
    new Request("https://fn.local/auth-otp-verify", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", token: "123456", type: "signup" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 10_000 },
  );
  assertEquals(wrongPurposeVerify.status, 400);
  assertEquals((await wrongPurposeVerify.json()).error.code, "OTP_CHALLENGE_NOT_FOUND");

  // Successful verification sanitizes session (no refresh_token in body) and returns tokenRecordId
  const verifyOk = await handleOtpVerify(
    new Request("https://fn.local/auth-otp-verify", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", token: "123456" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 10_000 },
  );
  assertEquals(verifyOk.status, 200);
  const verifyBody = await verifyOk.json();
  assertEquals(verifyBody.session.refresh_token, undefined);
  assertStringIncludes(verifyBody.session.access_token, "otp-access-token");
  assertFalse(!verifyBody.tokenRecordId);

  // Re-encrypting verified token stored encrypted row on backend
  assertEquals(db.tokens.size, 1);

  // Replay verify after challenge consumed -> 400 OTP_CHALLENGE_NOT_FOUND
  const replayVerify = await handleOtpVerify(
    new Request("https://fn.local/auth-otp-verify", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", token: "123456" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 11_000 },
  );
  assertEquals(replayVerify.status, 400);
  assertEquals((await replayVerify.json()).error.code, "OTP_CHALLENGE_NOT_FOUND");
});

Deno.test("auth-otp-send & auth-otp-verify enforce OTP max resends and expiration", async () => {
  const env = createTestEnv({
    OTP_EXPIRATION_SECONDS: "600",
    OTP_RESEND_COOLDOWN_SECONDS: "60",
    OTP_MAX_RESENDS: "5",
  });
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  let nowMs = 1_700_000_000_000;

  // Initial send + 5 allowed resends spaced 65s apart (total 6 sends in < 600s)
  for (let i = 0; i <= 5; i++) {
    const resp = await handleOtpSend(
      new Request("https://fn.local/auth-otp-send", {
        method: "POST",
        headers: { "x-real-ip": `198.51.100.${10 + i}` },
        body: JSON.stringify({ email: "student@learnhub.com", purpose: "login" }),
      }),
      { adminClient, env, nowMs: () => nowMs },
    );
    assertEquals(resp.status, 200);
    nowMs += 65_000;
  }

  // 6th resend within the 600s window exceeds OTP_MAX_RESENDS -> 429 OTP_MAX_RESENDS_EXCEEDED
  const maxResendsResp = await handleOtpSend(
    new Request("https://fn.local/auth-otp-send", {
      method: "POST",
      headers: { "x-real-ip": "198.51.100.99" },
      body: JSON.stringify({ email: "student@learnhub.com", purpose: "login" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(maxResendsResp.status, 429);
  assertEquals((await maxResendsResp.json()).error.code, "OTP_MAX_RESENDS_EXCEEDED");

  // Advance past latest challenge's 600s expiration -> verify rejects with 410 OTP_EXPIRED
  db.otpVerifySucceeds = true;
  const expiredVerifyResp = await handleOtpVerify(
    new Request("https://fn.local/auth-otp-verify", {
      method: "POST",
      body: JSON.stringify({ email: "student@learnhub.com", token: "123456" }),
    }),
    { adminClient, env, nowMs: () => nowMs + 601_000 },
  );
  assertEquals(expiredVerifyResp.status, 410);
  assertEquals((await expiredVerifyResp.json()).error.code, "OTP_EXPIRED");
});

Deno.test("auth-token-session handles concurrent rotation race and cross-user isolation", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);

  const storeResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ action: "store", refreshToken: "concurrent-init-rt-123", provider: "email" }),
    }),
    { adminClient, env },
  );
  assertEquals(storeResp.status, 200);
  const { tokenRecordId } = await storeResp.json();

  // Cross-user rotate attempt by attacker -> 404 TOKEN_RECORD_NOT_FOUND without mutating student's row
  const crossRotate = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-attacker" },
      body: JSON.stringify({
        action: "rotate",
        tokenRecordId,
        previousRefreshToken: "concurrent-init-rt-123",
        newRefreshToken: "attacker-injected-rt-999",
        expectedRotationCount: 0,
      }),
    }),
    { adminClient, env },
  );
  assertEquals(crossRotate.status, 404);
  assertEquals((await crossRotate.json()).error.code, "TOKEN_RECORD_NOT_FOUND");
  assertEquals(db.tokens.get(tokenRecordId)?.revoked_at, null);
  assertEquals(db.tokens.get(tokenRecordId)?.rotation_count, 0);

  // Concurrent rotation requests racing with same previousRefreshToken and expectedRotationCount=0
  const [raceA, raceB] = await Promise.all([
    handleTokenSession(
      new Request("https://fn.local/auth-token-session", {
        method: "POST",
        headers: { Authorization: "Bearer token-student" },
        body: JSON.stringify({
          action: "rotate",
          tokenRecordId,
          previousRefreshToken: "concurrent-init-rt-123",
          newRefreshToken: "concurrent-next-rt-A",
          expectedRotationCount: 0,
        }),
      }),
      { adminClient, env },
    ),
    handleTokenSession(
      new Request("https://fn.local/auth-token-session", {
        method: "POST",
        headers: { Authorization: "Bearer token-student" },
        body: JSON.stringify({
          action: "rotate",
          tokenRecordId,
          previousRefreshToken: "concurrent-init-rt-123",
          newRefreshToken: "concurrent-next-rt-B",
          expectedRotationCount: 0,
        }),
      }),
      { adminClient, env },
    ),
  ]);

  const statuses = [raceA.status, raceB.status].sort((a, b) => a - b);
  assertEquals(statuses, [200, 401]);
  const failedBody = raceA.status === 401 ? await raceA.json() : await raceB.json();
  assertEquals(failedBody.error.code, "TOKEN_REUSE_DETECTED");
  assertFalse(!db.tokens.get(tokenRecordId)?.revoked_at);
});

Deno.test("OAuth callback rejects tampered CSRF state and cross-user login-guard check fails closed", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);
  const nowMs = 1_700_000_000_000;
  const nonce = "high-entropy-client-nonce-abcdef";

  const { stateToken } = await createSignedCsrfState({
    secret: TEST_CSRF_SECRET,
    provider: "google",
    redirectUri: "learnhub://auth-callback",
    clientNonce: nonce,
    nowMs,
    ttlMs: 300_000,
  });
  const tamperedState = stateToken.slice(0, -4) + (stateToken.endsWith("AAAA") ? "BBBB" : "AAAA");

  const tamperedResp = await handleOAuthCallback(
    new Request("https://fn.local/auth-oauth-callback", {
      method: "POST",
      headers: { Authorization: "Bearer token-student" },
      body: JSON.stringify({ state: tamperedState, clientNonce: nonce, redirectUri: "learnhub://auth-callback" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(tamperedResp.status, 403);
  assertEquals((await tamperedResp.json()).error.code, "CSRF_SIGNATURE_MISMATCH");

  const crossCheckResp = await handleLoginGuard(
    new Request("https://fn.local/auth-login-guard", {
      method: "POST",
      headers: { Authorization: "Bearer token-attacker" },
      body: JSON.stringify({ email: "student@learnhub.com", action: "check" }),
    }),
    { adminClient, env, nowMs: () => nowMs },
  );
  assertEquals(crossCheckResp.status, 403);
  assertEquals((await crossCheckResp.json()).error.code, "FORBIDDEN");
});

Deno.test("auth-token-session enforces ACTIVE account_status and rejects missing profiles fail-closed", async () => {
  const env = createTestEnv();
  const db = createInitialDbState();
  const adminClient = createMockAdminClient(db);

  const suspendedResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-suspended" },
      body: JSON.stringify({ action: "store", refreshToken: "valid-refresh-token-susp", provider: "email" }),
    }),
    { adminClient, env },
  );
  assertEquals(suspendedResp.status, 403);
  assertEquals((await suspendedResp.json()).error.code, "ACCOUNT_SUSPENDED");

  const missingProfileResp = await handleTokenSession(
    new Request("https://fn.local/auth-token-session", {
      method: "POST",
      headers: { Authorization: "Bearer token-missing-profile" },
      body: JSON.stringify({ action: "store", refreshToken: "valid-refresh-token-miss", provider: "email" }),
    }),
    { adminClient, env },
  );
  assertEquals(missingProfileResp.status, 403);
  assertEquals((await missingProfileResp.json()).error.code, "PROFILE_NOT_FOUND");
});
