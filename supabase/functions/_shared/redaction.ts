const SENSITIVE_KEY_PATTERNS = [
  /password/i,
  /token/i,
  /secret/i,
  /otp/i,
  /ciphertext/i,
  /^iv(_b64)?$/i,
  /^aad$/i,
  /hmac/i,
  /private_key/i,
  /service_role/i,
  /authorization/i,
  /cookie/i,
];

const SAFE_AUDIT_METADATA_KEYS = new Set([
  "old_role",
  "new_role",
  "attempted_role",
  "caller_role",
  "old_status",
  "new_status",
  "reason",
  "course_id",
  "course_title",
  "batch_id",
  "batch_code",
  "assignment_role",
  "setting_key",
  "audience_scope",
  "provider",
  "action_type",
  "failed_attempts",
  "remaining_attempts",
  "lockout_seconds",
  "key_version",
  "rotation_count",
  "category_name",
  "fields_updated",
]);

function isSensitiveKey(key: string): boolean {
  return SENSITIVE_KEY_PATTERNS.some((pattern) => pattern.test(key));
}

export function redactAuditMetadata(raw: unknown): Record<string, unknown> {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return {};
  }
  const source = raw as Record<string, unknown>;
  const safe: Record<string, unknown> = {};
  for (const [key, value] of Object.entries(source)) {
    if (isSensitiveKey(key)) {
      safe[key] = "[REDACTED]";
      continue;
    }
    if (!SAFE_AUDIT_METADATA_KEYS.has(key)) {
      continue;
    }
    if (typeof value === "string") {
      safe[key] = value.length > 200 ? `${value.slice(0, 200)}...` : value;
    } else if (typeof value === "number" || typeof value === "boolean" || value === null) {
      safe[key] = value;
    } else if (Array.isArray(value)) {
      safe[key] = value
        .slice(0, 20)
        .map((item) => (typeof item === "string" || typeof item === "number" ? item : "[OBJECT]"));
    }
  }
  return safe;
}

export function clampPageSize(raw: number | undefined, defaultSize = 20, maxSize = 100): number {
  if (typeof raw !== "number" || !Number.isFinite(raw)) return defaultSize;
  return Math.max(1, Math.min(maxSize, Math.trunc(raw)));
}

export function clampPage(raw: number | undefined): number {
  if (typeof raw !== "number" || !Number.isFinite(raw)) return 0;
  return Math.max(0, Math.trunc(raw));
}
