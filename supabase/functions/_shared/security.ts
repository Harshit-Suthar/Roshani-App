export interface BruteForcePolicy {
  maxFailedAttempts: number;
  lockoutDurationMs: number;
  attemptWindowMs: number;
}

export interface LockoutRecord {
  subject_key: string;
  action_type: string;
  failed_attempts: number;
  first_failed_at: string | null;
  last_failed_at: string | null;
  locked_until: string | null;
  lockout_count: number;
}

export interface LockoutEvaluation {
  isLocked: boolean;
  failedAttempts: number;
  remainingAttempts: number;
  remainingLockoutMs: number;
  lockedUntilIso: string | null;
}

export interface OtpPolicy {
  expirationSeconds: number;
  resendCooldownSeconds: number;
  maxResends: number;
}

export class JsonParseError extends Error {
  constructor() {
    super("Request body must be valid JSON.");
    this.name = "JsonParseError";
  }
}

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const textEncoder = new TextEncoder();

export function isUuid(value: string): boolean {
  return UUID_REGEX.test(value.trim());
}

export async function hashSha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", textEncoder.encode(value));
  const bytes = new Uint8Array(digest);
  let hex = "";
  for (let i = 0; i < bytes.length; i++) {
    hex += bytes[i].toString(16).padStart(2, "0");
  }
  return hex;
}

export function extractClientIp(req: Request): string {
  const cfIp = req.headers.get("cf-connecting-ip")?.trim();
  if (cfIp) return cfIp;

  const realIp = req.headers.get("x-real-ip")?.trim();
  if (realIp) return realIp;

  // Use the rightmost entry appended by the trusted edge proxy rather than leftmost client header.
  const forwarded = req.headers.get("x-forwarded-for")
    ?.split(",")
    .map((part) => part.trim())
    .filter((part) => part.length > 0)
    .pop();
  if (forwarded) return forwarded;

  return "unknown";
}

export async function buildIpRateKey(scope: string, req: Request): Promise<string> {
  const ipHash = await hashSha256Hex(extractClientIp(req));
  return `${scope}:${ipHash.slice(0, 32)}`;
}

export async function readJsonBody<T>(req: Request): Promise<T> {
  let parsed: unknown;
  try {
    parsed = await req.json();
  } catch {
    throw new JsonParseError();
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new JsonParseError();
  }
  return parsed as T;
}

export function getAllowedRedirectUris(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Set<string> {
  const allowed = new Set<string>();
  const primary = env.OAUTH_REDIRECT_URI?.trim() || "learnhub://auth-callback";
  allowed.add(primary);

  const extra = env.ALLOWED_OAUTH_REDIRECT_URIS ?? "";
  for (const item of extra.split(",")) {
    const trimmed = item.trim();
    if (trimmed) {
      allowed.add(trimmed);
    }
  }
  return allowed;
}

export function validateStrictRedirectUri(
  rawUri: string,
  env: Record<string, string | undefined> = Deno.env.toObject(),
): string | null {
  const trimmed = rawUri.trim();
  if (!trimmed) return null;

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }

  if (parsed.username || parsed.password || parsed.search || parsed.hash) {
    return null;
  }

  const normalized = trimmed;
  const allowed = getAllowedRedirectUris(env);
  return allowed.has(normalized) ? normalized : null;
}

export function sanitizeSessionForClient(
  session: Record<string, unknown> | null | undefined,
): Record<string, unknown> | null {
  if (!session) return null;
  const sanitized: Record<string, unknown> = {};
  const allowedKeys = ["access_token", "token_type", "expires_in", "expires_at", "user"];
  for (const key of allowedKeys) {
    if (key in session && session[key] !== undefined) {
      sanitized[key] = session[key];
    }
  }
  return sanitized;
}

export function loadBruteForcePolicy(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): BruteForcePolicy {
  const maxFailedAttempts = Math.max(
    1,
    Number.parseInt(env.AUTH_MAX_FAILED_ATTEMPTS ?? "5", 10) || 5,
  );
  const lockoutMinutes = Math.max(
    1,
    Number.parseInt(env.AUTH_LOCKOUT_DURATION_MINUTES ?? "15", 10) || 15,
  );
  const windowMinutes = Math.max(
    1,
    Number.parseInt(env.AUTH_ATTEMPT_WINDOW_MINUTES ?? "15", 10) || 15,
  );

  return {
    maxFailedAttempts,
    lockoutDurationMs: lockoutMinutes * 60_000,
    attemptWindowMs: windowMinutes * 60_000,
  };
}

export function loadOtpPolicy(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): OtpPolicy {
  return {
    expirationSeconds: Math.max(
      60,
      Number.parseInt(env.OTP_EXPIRATION_SECONDS ?? "600", 10) || 600,
    ),
    resendCooldownSeconds: Math.max(
      15,
      Number.parseInt(env.OTP_RESEND_COOLDOWN_SECONDS ?? "60", 10) || 60,
    ),
    maxResends: Math.max(
      1,
      Number.parseInt(env.OTP_MAX_RESENDS ?? "5", 10) || 5,
    ),
  };
}

export function normalizeEmail(email: string): string {
  return email.trim().toLowerCase();
}

export function isValidEmail(email: string): boolean {
  const normalized = normalizeEmail(email);
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(normalized);
}

export function buildLockoutSubjectKey(actionType: string, email: string): string {
  return `${actionType}:${normalizeEmail(email)}`;
}

export function evaluateLockout(
  record: LockoutRecord | null,
  nowMs: number,
  policy: BruteForcePolicy,
): LockoutEvaluation {
  if (!record) {
    return {
      isLocked: false,
      failedAttempts: 0,
      remainingAttempts: policy.maxFailedAttempts,
      remainingLockoutMs: 0,
      lockedUntilIso: null,
    };
  }

  const lockedUntilMs = record.locked_until ? Date.parse(record.locked_until) : 0;
  if (lockedUntilMs > nowMs) {
    return {
      isLocked: true,
      failedAttempts: record.failed_attempts,
      remainingAttempts: 0,
      remainingLockoutMs: lockedUntilMs - nowMs,
      lockedUntilIso: record.locked_until,
    };
  }

  // If the prior lockout expired or the attempt window elapsed, reset effective count.
  const lastFailedMs = record.last_failed_at ? Date.parse(record.last_failed_at) : 0;
  const expiredWindow =
    (lockedUntilMs > 0 && lockedUntilMs <= nowMs) ||
    (lastFailedMs > 0 && nowMs - lastFailedMs > policy.attemptWindowMs);

  const effectiveFailures = expiredWindow ? 0 : record.failed_attempts;
  return {
    isLocked: false,
    failedAttempts: effectiveFailures,
    remainingAttempts: Math.max(0, policy.maxFailedAttempts - effectiveFailures),
    remainingLockoutMs: 0,
    lockedUntilIso: null,
  };
}

export function computeNextFailureState(
  existing: LockoutRecord | null,
  subjectKey: string,
  actionType: string,
  nowMs: number,
  policy: BruteForcePolicy,
): LockoutRecord & { evaluation: LockoutEvaluation } {
  const current = evaluateLockout(existing, nowMs, policy);
  if (current.isLocked && existing) {
    return {
      ...existing,
      evaluation: current,
    };
  }

  const nextFailures = current.failedAttempts + 1;
  const shouldLock = nextFailures >= policy.maxFailedAttempts;
  const nowIso = new Date(nowMs).toISOString();
  const lockedUntilIso = shouldLock
    ? new Date(nowMs + policy.lockoutDurationMs).toISOString()
    : null;

  const firstFailedAt = current.failedAttempts === 0 || !existing?.first_failed_at
    ? nowIso
    : existing.first_failed_at;

  const nextRecord: LockoutRecord = {
    subject_key: subjectKey,
    action_type: actionType,
    failed_attempts: nextFailures,
    first_failed_at: firstFailedAt,
    last_failed_at: nowIso,
    locked_until: lockedUntilIso,
    lockout_count: shouldLock ? (existing?.lockout_count ?? 0) + 1 : (existing?.lockout_count ?? 0),
  };

  return {
    ...nextRecord,
    evaluation: evaluateLockout(nextRecord, nowMs, policy),
  };
}
