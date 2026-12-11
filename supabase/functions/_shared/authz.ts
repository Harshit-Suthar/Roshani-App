import { createClient, SupabaseClient, User } from "https://esm.sh/@supabase/supabase-js@2.49.4";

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
  accessToken: string;
  adminClient: SupabaseClient;
}

export function createAdminSupabaseClient(): SupabaseClient {
  const supabaseUrl = Deno.env.get("SUPABASE_URL")?.trim();
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")?.trim();

  if (!supabaseUrl || !serviceRoleKey) {
    throw new HttpAuthError(
      500,
      "SERVER_MISCONFIGURED",
      "SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY must be configured on the backend.",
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
    throw new HttpAuthError(401, "MISSING_TOKEN", "Missing Bearer access token.");
  }
  const token = authHeader.slice("Bearer ".length).trim();
  if (!token) {
    throw new HttpAuthError(401, "INVALID_TOKEN", "Empty Bearer access token.");
  }
  return token;
}

export async function requireAuthenticatedUser(req: Request): Promise<AuthContext> {
  const accessToken = extractBearerToken(req);
  const adminClient = createAdminSupabaseClient();

  const { data: userData, error: userError } = await adminClient.auth.getUser(accessToken);
  if (userError || !userData.user) {
    throw new HttpAuthError(
      401,
      "UNAUTHORIZED",
      userError?.message ?? "Invalid or expired access token.",
    );
  }

  const { data: profile, error: profileError } = await adminClient
    .from("profiles")
    .select("id, role")
    .eq("id", userData.user.id)
    .maybeSingle();

  if (profileError) {
    throw new HttpAuthError(
      500,
      "PROFILE_LOOKUP_FAILED",
      `Failed to verify caller role: ${profileError.message}`,
    );
  }

  const roleValue = (profile?.role ?? "Student") as AppRole;
  if (!VALID_ROLES.has(roleValue)) {
    throw new HttpAuthError(403, "INVALID_ROLE", "Account has an unrecognized role.");
  }

  return {
    user: userData.user,
    role: roleValue,
    accessToken,
    adminClient,
  };
}

export function requireRole(authContext: AuthContext, allowedRoles: readonly AppRole[]): void {
  if (!isAllowedRole(authContext.role, allowedRoles)) {
    throw new HttpAuthError(
      403,
      "FORBIDDEN_ROLE",
      `Operation requires one of [${allowedRoles.join(", ")}], but caller has role '${authContext.role}'.`,
    );
  }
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
