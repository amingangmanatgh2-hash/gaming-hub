/**
 * نقطهٔ ورود همهٔ مسیرهای /api/*
 * لایه‌ها: بررسی Origin → بارگذاری نشست → بررسی CSRF → اجرای هندلر → خطای استاندارد فارسی
 */
import { createRouter } from "./router.js";
import { SCHEMA_SQL, SCHEMA_VERSION } from "./schema.js";
import { HttpError, errorResponse, json, sameOrigin, clientIp, readJson } from "./lib/http.js";
import { loadSession, requireCsrf } from "./lib/auth.js";
import { registerSetupRoutes } from "./routes/setup.js";
import { registerAuthRoutes } from "./routes/auth.js";
import { registerAdminRoutes } from "./routes/admin.js";
import { registerManagerRoutes, registerTeacherRoutes } from "./routes/manager.js";
import { registerCurriculumRoutes } from "./routes/curriculum.js";
import { registerClassroomRoutes } from "./routes/classroom.js";

export const router = createRouter();
registerSetupRoutes(router);
registerAuthRoutes(router);
registerAdminRoutes(router);
registerManagerRoutes(router);
registerTeacherRoutes(router);
registerCurriculumRoutes(router);
registerClassroomRoutes(router);

let schemaPromise = null;

export function ensureSchema(env) {
  if (schemaPromise) return schemaPromise;
  schemaPromise = (async () => {
    try {
      const row = await env.DB.prepare("SELECT v FROM meta WHERE k = 'schema_version' LIMIT 1").first();
      if (row?.v === SCHEMA_VERSION) return;
    } catch {
      // جدول meta وجود ندارد → نصب اولیه
    }
    // D1's exec() splits input on newlines, so multi-line statements must be sent
    // as individual prepared statements inside one batch (atomic).
    const statements = SCHEMA_SQL.split(";")
      .map((part) => part.replace(/--[^\n]*/g, "").trim())
      .filter(Boolean)
      .map((sql) => env.DB.prepare(sql));
    for (let i = 0; i < statements.length; i += 20) {
      await env.DB.batch(statements.slice(i, i + 20));
    }
    await env.DB.prepare("INSERT INTO meta (k, v) VALUES ('schema_version', ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")
      .bind(SCHEMA_VERSION)
      .run();
  })().catch((err) => {
    schemaPromise = null;
    throw err;
  });
  return schemaPromise;
}

const MUTATING = new Set(["POST", "PATCH", "PUT", "DELETE"]);
const CSRF_EXEMPT = new Set([
  "POST /api/auth/login",
  "POST /api/auth/logout",
  "POST /api/auth/activate",
  "POST /api/setup",
  "POST /api/join",
]);

function withSecurityHeaders(response) {
  const headers = new Headers(response.headers);
  headers.set("x-frame-options", "DENY");
  headers.set("referrer-policy", "no-referrer");
  headers.set("x-content-type-options", "nosniff");
  return new Response(response.body, { status: response.status, headers });
}

export async function handleApi(request, env) {
  const url = new URL(request.url);

  try {
    await ensureSchema(env);
  } catch (err) {
    return errorResponse(500, "db_unavailable", "پایگاه‌داده در دسترس نیست. کمی بعد تلاش کنید.", String(err?.message));
  }

  const matched = router.match(request.method, url.pathname);
  if (!matched) {
    const otherMethod = ["GET", "POST", "PATCH", "PUT", "DELETE"].some(
      (m) => m !== request.method && router.match(m, url.pathname),
    );
    if (otherMethod) {
      return errorResponse(405, "method_not_allowed", "این روش درخواست پشتیبانی نمی‌شود.");
    }
    return errorResponse(404, "not_found", "این مسیر وجود ندارد.");
  }

  const { route, params } = matched;
  const ctx = {
    request,
    env,
    url,
    params,
    ip: clientIp(request),
    body: {},
    user: null,
    session: null,
  };

  try {
    if (MUTATING.has(request.method) && !sameOrigin(request)) {
      throw new HttpError(403, "bad_origin", "درخواست از منبع ناشناس رد شد.");
    }

    const session = await loadSession(env, request);
    if (session) {
      ctx.user = session.user;
      ctx.session = session.session;
    }

    if (MUTATING.has(request.method)) {
      if (ctx.session && !CSRF_EXEMPT.has(`${request.method} ${route.pattern}`)) {
        requireCsrf(request, ctx.session);
      }
      if (request.method !== "DELETE") {
        ctx.body = await readJson(request);
      }
    }

    const result = await route.handler(ctx);
    // پاسخ ۱۰۱ (ارتقای WebSocket) نباید بازنویسی شود، وگرنه اتصال قطع می‌شود.
    if (result instanceof Response && result.status === 101) return result;
    if (result instanceof Response) return withSecurityHeaders(result);
    return withSecurityHeaders(json(result));
  } catch (err) {
    if (err instanceof HttpError) {
      return withSecurityHeaders(
        errorResponse(err.status, err.code, err.message, err.extra),
      );
    }
    console.error("api_error", route.pattern, err?.stack || err);
    return withSecurityHeaders(
      errorResponse(500, "internal_error", "خطای غیرمنتظره در سرور. اگر ادامه داشت به مدیر خبر دهید."),
    );
  }
}
