const BASE_SECURITY_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-csrf-state",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Vary": "Origin",
  "X-Content-Type-Options": "nosniff",
  "Cache-Control": "no-store",
};

export const corsHeaders: Record<string, string> = { ...BASE_SECURITY_HEADERS };

export function parseAllowedCorsOrigins(
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Set<string> {
  const raw = env.ALLOWED_CORS_ORIGINS ?? "";
  const allowed = new Set<string>();
  for (const part of raw.split(",")) {
    const trimmed = part.trim();
    if (trimmed && trimmed !== "*") {
      allowed.add(trimmed);
    }
  }
  return allowed;
}

export function buildCorsHeaders(
  req?: Request,
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Record<string, string> {
  const headers: Record<string, string> = { ...BASE_SECURITY_HEADERS };
  const origin = req?.headers.get("Origin")?.trim();
  if (origin) {
    const allowedOrigins = parseAllowedCorsOrigins(env);
    if (allowedOrigins.has(origin)) {
      headers["Access-Control-Allow-Origin"] = origin;
    }
  }
  return headers;
}

export function handleCorsPreflight(
  req: Request,
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Response | null {
  if (req.method !== "OPTIONS") {
    return null;
  }
  const origin = req.headers.get("Origin")?.trim();
  if (origin) {
    const allowedOrigins = parseAllowedCorsOrigins(env);
    if (!allowedOrigins.has(origin)) {
      return errorResponse("CORS_ORIGIN_FORBIDDEN", "Origin is not allowed.", 403, undefined, req, env);
    }
  }
  return new Response("ok", {
    status: 200,
    headers: buildCorsHeaders(req, env),
  });
}

export function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {},
  req?: Request,
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...buildCorsHeaders(req, env),
      "Content-Type": "application/json; charset=utf-8",
      ...extraHeaders,
    },
  });
}

export function errorResponse(
  code: string,
  message: string,
  status = 400,
  details?: Record<string, unknown>,
  req?: Request,
  env: Record<string, string | undefined> = Deno.env.toObject(),
): Response {
  return jsonResponse(
    {
      error: {
        code,
        message,
        ...(details ? { details } : {}),
      },
    },
    status,
    {},
    req,
    env,
  );
}
