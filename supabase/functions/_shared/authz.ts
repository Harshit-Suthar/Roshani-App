import { createClient, SupabaseClient, User } from "https://esm.sh/@supabase/supabase-js@2.49.4";
import { buildIpRateKey } from "./security.ts";

export class HttpAuthError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = "HttpAuthError";
    this.status = status;
    this.code = code;
  }
}

export type AppRole = "Student" | "Instructor" | "Faculty" | "Admin";

export const VALID_ROLES: ReadonlySet<string> = new Set([
  "Student",
  "Instructor",
  "Faculty",
  "Admin",
]);

export function canonicalRoleGroup(role: string): "Student" | "Faculty" | "Admin" {
  switch (role.trim()) {
    case "Admin":
      return "Admin";
    case "Instructor":
    case "Faculty":
      return "Faculty";
    default:
      return "Student";
  }
}

export function isAllowedRole(userRole: string, allowedRoles: readonly AppRole[]): boolean {
  const userGroup = canonicalRoleGroup(userRole);
  return allowedRoles.some((allowed) =>
    allowed === userRole || canonicalRoleGroup(allowed) === userGroup
  );
}

export interface AuthContext {
  user: User;
  role: AppRole;
  accountStatus: "ACTIVE";
  accessToken: string;
  adminClient: SupabaseClient;
}

export function createAdminSupabaseClient(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): SupabaseClient {
  const supabaseUrl = env.SUPABASE_URL?.trim();
  const serviceRoleKey = env.SUPABASE_SERVICE_ROLE_KEY?.trim();

  if (!supabaseUrl || !serviceRoleKey) {
    throw new HttpAuthError(
      500,
      "SERVER_MISCONFIGURED",
      "Authentication service is temporarily unavailable.",
    );
  }

  return createClient(supabaseUrl, serviceRoleKey, {
    auth: {
      persistSession: false,
      autoRefreshToken: false,
    },
  });
}

export function extractBearerToken(req: Request): string {
  const authHeader = req.headers.get("Authorization") ?? req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    throw new HttpAuthError(401, "MISSING_TOKEN", "Authentication required.");
  }
  const token = authHeader.slice("Bearer ".length).trim();
  if (!token) {
    throw new HttpAuthError(401, "INVALID_TOKEN", "Authentication required.");
  }
  return token;
}

export async function requireAuthenticatedUser(
  req: Request,
  providedAdminClient?: SupabaseClient,
): Promise<AuthContext> {
  const accessToken = extractBearerToken(req);
  const adminClient = providedAdminClient ?? createAdminSupabaseClient();

  const { data: userData, error: userError } = await adminClient.auth.getUser(accessToken);
  if (userError || !userData.user) {
    throw new HttpAuthError(
      401,
      "UNAUTHORIZED",
      "Invalid or expired access token.",
    );
  }

  // Always verify authoritative role and account_status from public.profiles (never trust JWT metadata).
  const { data: profile, error: profileError } = await adminClient
    .from("profiles")
    .select("id, role, account_status")
    .eq("id", userData.user.id)
    .maybeSingle();

  if (profileError) {
    throw new HttpAuthError(
      500,
      "PROFILE_LOOKUP_FAILED",
      "Unable to verify caller authorization.",
    );
  }

  if (!profile) {
    throw new HttpAuthError(
      403,
      "PROFILE_NOT_FOUND",
      "Account profile is missing or not provisioned.",
    );
  }

  const rawStatus = (profile as { account_status?: unknown }).account_status;
  const accountStatus = typeof rawStatus === "string" ? rawStatus.trim().toUpperCase() : "";
  if (accountStatus === "SUSPENDED") {
    throw new HttpAuthError(
      403,
      "ACCOUNT_SUSPENDED",
      "This account has been suspended. Contact an administrator.",
    );
  }
  if (accountStatus !== "ACTIVE") {
    throw new HttpAuthError(
      403,
      "ACCOUNT_INACTIVE",
      "Account status is invalid or inactive.",
    );
  }

  const rawRole = (profile as { role?: unknown }).role;
  const roleValue = typeof rawRole === "string" ? rawRole.trim() : "";
  if (!VALID_ROLES.has(roleValue)) {
    throw new HttpAuthError(403, "INVALID_ROLE", "Account has an unrecognized role.");
  }

  return {
    user: userData.user,
    role: roleValue as AppRole,
    accountStatus: "ACTIVE",
    accessToken,
    adminClient,
  };
}

export function requireRole(authContext: AuthContext, allowedRoles: readonly AppRole[]): void {
  if (!isAllowedRole(authContext.role, allowedRoles)) {
    throw new HttpAuthError(
      403,
      "FORBIDDEN_ROLE",
      "Insufficient permissions for this operation.",
    );
  }
}

export async function enforceIpRateLimit(
  adminClient: SupabaseClient,
  req: Request,
  scope: string,
  maxRequests: number,
  windowSeconds: number,
  nowIso: string = new Date().toISOString(),
): Promise<{ allowed: boolean; retryAfterSeconds: number }> {
  const rateKey = await buildIpRateKey(scope, req);
  const { data, error } = await adminClient.rpc("check_ip_rate_limit", {
    p_rate_key: rateKey,
    p_max_requests: maxRequests,
    p_window_seconds: windowSeconds,
    p_now: nowIso,
  });

  if (error) {
    // Fail-open ONLY if rate limit RPC fails unexpectedly? No: fail closed on security endpoints.
    throw new HttpAuthError(503, "RATE_LIMIT_UNAVAILABLE", "Security service temporarily unavailable.");
  }

  const row = Array.isArray(data) ? data[0] : data;
  if (!row) {
    return { allowed: true, retryAfterSeconds: 0 };
  }
  return {
    allowed: Boolean(row.allowed),
    retryAfterSeconds: Number(row.retry_after_seconds ?? 0),
  };
}

export async function writeSecurityAuditLog(
  adminClient: SupabaseClient,
  entry: {
    actorUserId?: string | null;
    targetUserId?: string | null;
    eventType: string;
    status: "ALLOWED" | "DENIED" | "SUCCESS" | "FAILED" | "LOCKED";
    metadata?: Record<string, unknown>;
  },
): Promise<void> {
  await adminClient.from("auth_security_audit_logs").insert({
    actor_user_id: entry.actorUserId ?? null,
    target_user_id: entry.targetUserId ?? null,
    event_type: entry.eventType,
    status: entry.status,
    metadata: entry.metadata ?? {},
  });
}
