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
