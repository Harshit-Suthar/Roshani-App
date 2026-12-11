import {
  assertEquals,
  assertRejects,
} from "https://deno.land/std@0.224.0/assert/mod.ts";
import {
  createSignedCsrfState,
  CryptoSecurityError,
  decryptTokenAes256Gcm,
  encryptTokenAes256Gcm,
  rotateTokenEncryptionAes256Gcm,
  verifySignedCsrfState,
} from "./crypto.ts";
import {
  computeNextFailureState,
  evaluateLockout,
  loadBruteForcePolicy,
} from "./security.ts";
import { isAllowedRole } from "./authz.ts";

Deno.test("AES-256-GCM encrypts, decrypts, and rejects tampered ciphertext", async () => {
  const keyV1 = crypto.getRandomValues(new Uint8Array(32));
  const keyV2 = crypto.getRandomValues(new Uint8Array(32));
  const keys = new Map<string, Uint8Array>([
    ["v1", keyV1],
    ["v2", keyV2],
  ]);

  const userId = "11111111-1111-1111-1111-111111111111";
  const secretToken = "refresh_token_sensitive_value_123";

  const envelope = await encryptTokenAes256Gcm({
    plaintext: secretToken,
    userId,
    keyBytes: keyV1,
    keyVersion: "v1",
  });

  const decrypted = await decryptTokenAes256Gcm({
    envelope,
    expectedUserId: userId,
    keys,
  });
  assertEquals(decrypted, secretToken);

  // Tamper ciphertext byte
  const tamperedCipherBytes = Uint8Array.from(atob(envelope.ciphertextB64), (c) => c.charCodeAt(0));
  tamperedCipherBytes[0] ^= 0xff;
  let tamperedBinary = "";
  for (const b of tamperedCipherBytes) tamperedBinary += String.fromCharCode(b);

  await assertRejects(
    () =>
      decryptTokenAes256Gcm({
        envelope: { ...envelope, ciphertextB64: btoa(tamperedBinary) },
        expectedUserId: userId,
        keys,
      }),
    CryptoSecurityError,
  );

  // Wrong user AAD binding rejected
  await assertRejects(
    () =>
      decryptTokenAes256Gcm({
        envelope,
        expectedUserId: "22222222-2222-2222-2222-222222222222",
        keys,
      }),
    CryptoSecurityError,
  );

  // Key rotation from v1 -> v2
  const rotated = await rotateTokenEncryptionAes256Gcm({
    envelope,
    userId,
    keys,
    targetKeyVersion: "v2",
  });
  assertEquals(rotated.keyVersion, "v2");
  const rotatedPlain = await decryptTokenAes256Gcm({
    envelope: rotated,
    expectedUserId: userId,
    keys,
  });
  assertEquals(rotatedPlain, secretToken);
});

Deno.test("HMAC-SHA256 CSRF state validates, rejects tampering, and rejects expiration", async () => {
  const secret = "super-secret-hmac-key-at-least-32-bytes-long";
  const now = 1_700_000_000_000;
  const { stateToken } = await createSignedCsrfState({
    secret,
    provider: "google",
    redirectUri: "learnhub://auth-callback",
    clientNonce: "client-nonce-1234567890",
    nowMs: now,
    ttlMs: 60_000,
  });

  const verified = await verifySignedCsrfState({
    stateToken,
    secret,
    expectedProvider: "google",
    expectedRedirectUri: "learnhub://auth-callback",
    nowMs: now + 5_000,
  });
  assertEquals(verified.provider, "google");

  // Tampered state signature
  const tampered = stateToken.slice(0, -4) + "AAAA";
  await assertRejects(
    () => verifySignedCsrfState({ stateToken: tampered, secret, nowMs: now + 5_000 }),
    CryptoSecurityError,
  );

  // Expired state
  await assertRejects(
    () => verifySignedCsrfState({ stateToken, secret, nowMs: now + 120_000 }),
    CryptoSecurityError,
  );
});

Deno.test("Brute-force 15-minute lockout enforces max attempts and unlocks after 15m", () => {
  const policy = loadBruteForcePolicy({
    AUTH_MAX_FAILED_ATTEMPTS: "5",
    AUTH_LOCKOUT_DURATION_MINUTES: "15",
  });
  const baseMs = 1_700_000_000_000;
  let record = null;

  for (let i = 0; i < 5; i++) {
    const next = computeNextFailureState(
      record,
      "password_login:student@learnhub.com",
      "password_login",
      baseMs + i * 1000,
      policy,
    );
    record = next;
  }

  const lockedEval = evaluateLockout(record, baseMs + 10_000, policy);
  assertEquals(lockedEval.isLocked, true);

  const unlockedEval = evaluateLockout(record, baseMs + 4_000 + 15 * 60_000 + 1, policy);
  assertEquals(unlockedEval.isLocked, false);
});

Deno.test("Backend role authorization preserves Student, Faculty/Instructor, and Admin", () => {
  assertEquals(isAllowedRole("Admin", ["Admin"]), true);
  assertEquals(isAllowedRole("Instructor", ["Admin"]), false);
  assertEquals(isAllowedRole("Faculty", ["Admin"]), false);
  assertEquals(isAllowedRole("Student", ["Admin"]), false);
  assertEquals(isAllowedRole("Faculty", ["Instructor"]), true);
  assertEquals(isAllowedRole("Instructor", ["Faculty"]), true);
});
