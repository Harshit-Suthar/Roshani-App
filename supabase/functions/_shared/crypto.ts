export class CryptoSecurityError extends Error {
  readonly code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = "CryptoSecurityError";
    this.code = code;
  }
}

export interface EncryptedTokenEnvelope {
  keyVersion: string;
  ivB64: string;
  ciphertextB64: string;
  aad: string;
}

export interface CsrfStatePayload {
  stateId: string;
  provider: string;
  redirectUri: string;
  clientNonce: string;
  issuedAtMs: number;
  expiresAtMs: number;
}

const AES_GCM_IV_BYTES = 12;
const AES_256_KEY_BYTES = 32;
const AES_GCM_TAG_BITS = 128;
const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

function toArrayBufferBytes(bytes: Uint8Array): Uint8Array<ArrayBuffer> {
  const copy = new Uint8Array(new ArrayBuffer(bytes.byteLength));
  copy.set(bytes);
  return copy;
}

export function toBase64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

export function fromBase64(b64: string): Uint8Array {
  try {
    const normalized = b64.trim();
    const binary = atob(normalized);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  } catch {
    throw new CryptoSecurityError(
      "INVALID_BASE64",
      "Malformed base64 encoding in cryptographic payload.",
    );
  }
}

export function toBase64Url(bytes: Uint8Array): string {
  return toBase64(bytes)
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/g, "");
}

export function fromBase64Url(value: string): Uint8Array {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/") +
    "=".repeat((4 - (value.length % 4)) % 4);
  return fromBase64(padded);
}

export function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

export function parseKeyringFromEnv(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): { activeVersion: string; keys: Map<string, Uint8Array> } {
  const activeVersion = (env.TOKEN_ENCRYPTION_KEY_VERSION || "v1").trim();
  const keys = new Map<string, Uint8Array>();

  const primaryB64 = env.TOKEN_ENCRYPTION_KEY?.trim();
  if (primaryB64) {
    const raw = fromBase64(primaryB64);
    if (raw.length !== AES_256_KEY_BYTES) {
      throw new CryptoSecurityError(
        "INVALID_KEY_LENGTH",
        `TOKEN_ENCRYPTION_KEY must decode to ${AES_256_KEY_BYTES} bytes for AES-256-GCM.`,
      );
    }
    keys.set(activeVersion, raw);
  }

  const keyringRaw = env.TOKEN_ENCRYPTION_KEYRING?.trim();
  if (keyringRaw) {
    for (const entry of keyringRaw.split(",")) {
      const trimmed = entry.trim();
      if (!trimmed) continue;
      const sep = trimmed.indexOf(":");
      if (sep <= 0) {
        throw new CryptoSecurityError(
          "INVALID_KEYRING_FORMAT",
          "TOKEN_ENCRYPTION_KEYRING entries must be formatted as version:base64Key.",
        );
      }
      const version = trimmed.slice(0, sep).trim();
      const keyBytes = fromBase64(trimmed.slice(sep + 1).trim());
      if (keyBytes.length !== AES_256_KEY_BYTES) {
        throw new CryptoSecurityError(
          "INVALID_KEY_LENGTH",
          `Key '${version}' in TOKEN_ENCRYPTION_KEYRING must be ${AES_256_KEY_BYTES} bytes.`,
        );
      }
      keys.set(version, keyBytes);
    }
  }

  if (!keys.has(activeVersion)) {
    throw new CryptoSecurityError(
      "MISSING_ENCRYPTION_KEY",
      `Active AES-256-GCM key '${activeVersion}' is not configured.`,
    );
  }

  return { activeVersion, keys };
}

async function importAes256GcmKey(rawKey: Uint8Array): Promise<CryptoKey> {
  if (rawKey.length !== AES_256_KEY_BYTES) {
    throw new CryptoSecurityError(
      "INVALID_KEY_LENGTH",
      `AES-256-GCM requires a 32-byte key; received ${rawKey.length} bytes.`,
    );
  }
  return await crypto.subtle.importKey(
    "raw",
    toArrayBufferBytes(rawKey),
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"],
  );
}

export function buildTokenAad(
  userId: string,
  keyVersion: string,
  purpose = "oauth_refresh",
): string {
  const cleanUserId = userId.trim();
  const cleanKeyVersion = keyVersion.trim();
  const cleanPurpose = purpose.trim();
  if (!cleanUserId || !cleanKeyVersion || !cleanPurpose) {
    throw new CryptoSecurityError(
      "INVALID_AAD_PARAMS",
      "userId, keyVersion, and purpose are required for AAD binding.",
    );
  }
  return `roshani:${cleanPurpose}:user=${cleanUserId}:kv=${cleanKeyVersion}`;
}

export async function encryptTokenAes256Gcm(params: {
  plaintext: string;
  userId: string;
  keyBytes: Uint8Array;
  keyVersion: string;
  purpose?: string;
}): Promise<EncryptedTokenEnvelope> {
  const { plaintext, userId, keyBytes, keyVersion, purpose = "oauth_refresh" } = params;
  if (!plaintext) {
    throw new CryptoSecurityError("EMPTY_TOKEN", "Token plaintext must not be empty.");
  }

  const key = await importAes256GcmKey(keyBytes);
  const iv = crypto.getRandomValues(new Uint8Array(AES_GCM_IV_BYTES));
  const aad = buildTokenAad(userId, keyVersion, purpose);

  const encryptedBuffer = await crypto.subtle.encrypt(
    {
      name: "AES-GCM",
      iv,
      additionalData: textEncoder.encode(aad),
      tagLength: AES_GCM_TAG_BITS,
    },
    key,
    textEncoder.encode(plaintext),
  );

  return {
    keyVersion,
    ivB64: toBase64(iv),
    ciphertextB64: toBase64(new Uint8Array(encryptedBuffer)),
    aad,
  };
}

export async function decryptTokenAes256Gcm(params: {
  envelope: EncryptedTokenEnvelope;
  expectedUserId: string;
  keys: Map<string, Uint8Array>;
  purpose?: string;
}): Promise<string> {
  const { envelope, expectedUserId, keys, purpose = "oauth_refresh" } = params;
  const keyBytes = keys.get(envelope.keyVersion);
  if (!keyBytes) {
    throw new CryptoSecurityError(
      "UNKNOWN_KEY_VERSION",
      `Unknown encryption key version: ${envelope.keyVersion}`,
    );
  }

  const expectedAad = buildTokenAad(expectedUserId, envelope.keyVersion, purpose);
  if (
    !envelope.aad ||
    !timingSafeEqual(textEncoder.encode(envelope.aad), textEncoder.encode(expectedAad))
  ) {
    throw new CryptoSecurityError(
      "AAD_MISMATCH",
      "Encrypted token AAD binding mismatch; ciphertext rejected.",
    );
  }

  const iv = fromBase64(envelope.ivB64);
  if (iv.length !== AES_GCM_IV_BYTES) {
    throw new CryptoSecurityError(
      "INVALID_IV_LENGTH",
      "AES-256-GCM requires a 12-byte IV.",
    );
  }

  const ciphertext = fromBase64(envelope.ciphertextB64);
  if (ciphertext.length <= 16) {
    throw new CryptoSecurityError(
      "INVALID_CIPHERTEXT",
      "Ciphertext payload is too short to contain a valid GCM auth tag.",
    );
  }

  const key = await importAes256GcmKey(keyBytes);
  try {
    const decryptedBuffer = await crypto.subtle.decrypt(
      {
        name: "AES-GCM",
        iv: toArrayBufferBytes(iv),
        additionalData: textEncoder.encode(expectedAad),
        tagLength: AES_GCM_TAG_BITS,
      },
      key,
      toArrayBufferBytes(ciphertext),
    );
    return textDecoder.decode(decryptedBuffer);
  } catch {
    throw new CryptoSecurityError(
      "TAMPERED_CIPHERTEXT",
      "AES-256-GCM authentication tag verification failed; token rejected.",
    );
  }
}

export async function rotateTokenEncryptionAes256Gcm(params: {
  envelope: EncryptedTokenEnvelope;
  userId: string;
  keys: Map<string, Uint8Array>;
  targetKeyVersion: string;
  purpose?: string;
}): Promise<EncryptedTokenEnvelope> {
  const { envelope, userId, keys, targetKeyVersion, purpose = "oauth_refresh" } = params;
  const targetKey = keys.get(targetKeyVersion);
  if (!targetKey) {
    throw new CryptoSecurityError(
      "UNKNOWN_TARGET_KEY_VERSION",
      `Target encryption key version '${targetKeyVersion}' is missing.`,
    );
  }

  const plaintext = await decryptTokenAes256Gcm({
    envelope,
    expectedUserId: userId,
    keys,
    purpose,
  });

  return await encryptTokenAes256Gcm({
    plaintext,
    userId,
    keyBytes: targetKey,
    keyVersion: targetKeyVersion,
    purpose,
  });
}

async function importHmacKey(secret: string): Promise<CryptoKey> {
  const bytes = textEncoder.encode(secret.trim());
  if (bytes.length < 32) {
    throw new CryptoSecurityError(
      "WEAK_HMAC_SECRET",
      "CSRF_HMAC_SECRET must be at least 32 bytes.",
    );
  }
  return await crypto.subtle.importKey(
    "raw",
    bytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"],
  );
}

export async function createSignedCsrfState(params: {
  secret: string;
  provider: string;
  redirectUri: string;
  clientNonce: string;
  nowMs?: number;
  ttlMs?: number;
}): Promise<{ stateToken: string; payload: CsrfStatePayload; signatureB64Url: string }> {
  const nowMs = params.nowMs ?? Date.now();
  const ttlMs = params.ttlMs ?? 10 * 60 * 1000;
  const stateId = crypto.randomUUID();
  const payload: CsrfStatePayload = {
    stateId,
    provider: params.provider,
    redirectUri: params.redirectUri,
    clientNonce: params.clientNonce,
    issuedAtMs: nowMs,
    expiresAtMs: nowMs + ttlMs,
  };

  const payloadB64Url = toBase64Url(textEncoder.encode(JSON.stringify(payload)));
  const key = await importHmacKey(params.secret);
  const signatureBuf = await crypto.subtle.sign(
    "HMAC",
    key,
    textEncoder.encode(payloadB64Url),
  );
  const signatureB64Url = toBase64Url(new Uint8Array(signatureBuf));
  return {
    stateToken: `${payloadB64Url}.${signatureB64Url}`,
    payload,
    signatureB64Url,
  };
}

export async function verifySignedCsrfState(params: {
  stateToken: string;
  secret: string;
  expectedProvider?: string;
  expectedRedirectUri?: string;
  nowMs?: number;
}): Promise<CsrfStatePayload> {
  const { stateToken, secret, expectedProvider, expectedRedirectUri, nowMs = Date.now() } = params;
  if (!stateToken || !stateToken.includes(".")) {
    throw new CryptoSecurityError("INVALID_CSRF_STATE", "Missing or malformed CSRF state token.");
  }

  const parts = stateToken.split(".");
  if (parts.length !== 2 || !parts[0] || !parts[1]) {
    throw new CryptoSecurityError("INVALID_CSRF_STATE", "Malformed CSRF state structure.");
  }

  const [payloadB64Url, signatureB64Url] = parts;
  const key = await importHmacKey(secret);
  const expectedSigBuf = await crypto.subtle.sign(
    "HMAC",
    key,
    textEncoder.encode(payloadB64Url),
  );
  const expectedSig = new Uint8Array(expectedSigBuf);
  const providedSig = fromBase64Url(signatureB64Url);

  if (!timingSafeEqual(expectedSig, providedSig)) {
    throw new CryptoSecurityError(
      "CSRF_SIGNATURE_MISMATCH",
      "CSRF state HMAC signature verification failed.",
    );
  }

  let payload: CsrfStatePayload;
  try {
    payload = JSON.parse(textDecoder.decode(fromBase64Url(payloadB64Url))) as CsrfStatePayload;
  } catch {
    throw new CryptoSecurityError("INVALID_CSRF_STATE", "Unable to parse CSRF state payload.");
  }

  if (payload.expiresAtMs <= nowMs) {
    throw new CryptoSecurityError("CSRF_STATE_EXPIRED", "CSRF state token has expired.");
  }
  if (expectedProvider && payload.provider !== expectedProvider) {
    throw new CryptoSecurityError("CSRF_PROVIDER_MISMATCH", "CSRF state provider mismatch.");
  }
  if (expectedRedirectUri && payload.redirectUri !== expectedRedirectUri) {
    throw new CryptoSecurityError(
      "CSRF_REDIRECT_MISMATCH",
      "CSRF state redirect URI mismatch.",
    );
  }

  return payload;
}
