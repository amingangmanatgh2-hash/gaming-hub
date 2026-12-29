/**
 * نشست‌ها، نقش‌ها و بررسی دسترسی.
 *
 * اصول:
 *  - توکن نشست فقط یک‌بار به مرورگر داده می‌شود؛ در D1 هش SHA-256 آن ذخیره می‌گردد.
 *  - کوکی HttpOnly + SameSite=Lax (+ Secure روی https).
 *  - هر درخواست تغییردهنده علاوه بر Origin، توکن CSRF هم می‌خواهد.
 *  - دسترسی نقش‌ها همیشه سمت سرور و بر پایهٔ رکورد کاربر در D1 است، نه چیزی که کلاینت می‌گوید.
 *
 * هش رمز عبور (PBKDF2) عمداً داخل Durable Object هر مدرسه انجام می‌شود؛
 * سهمیهٔ CPU پلن رایگان Workers برای هر درخواست ۱۰ میلی‌ثانیه است و PBKDF2 با
 * ۱۰۰٬۰۰۰ دور حدود ۲۰ میلی‌ثانیه CPU می‌برد. Durable Object سقف ۳۰ ثانیه دارد.
 */
import { randomToken, safeEqual, sha256Hex } from "./crypto.js";
import { parseCookies, serializeCookie, isSecureRequest, HttpError } from "./http.js";

export const SESSION_COOKIE = "madrese_sid";
export const CSRF_COOKIE = "madrese_csrf";

export function schoolStub(env, schoolId) {
  const name = schoolId === null || schoolId === undefined ? "platform" : `school:${schoolId}`;
  return env.SCHOOLS.get(env.SCHOOLS.idFromName(name));
}

async function doJson(env, schoolId, path, payload) {
  const stub = schoolStub(env, schoolId);
  const res = await stub.fetch(`https://school.internal${path}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload ?? {}),
  });
  if (!res.ok) throw new HttpError(503, "storage_unavailable", "سرویس داخلی مدرسه پاسخ نداد.");
  return res.json();
}

export function hashPassword(env, schoolId, password) {
  return doJson(env, schoolId, "/internal/hash", {
    password,
    iter: Number(env.PBKDF2_ITERATIONS || 100000),
  });
}

export async function verifyPassword(env, schoolId, password, user) {
  if (!user?.pass_hash || !user?.pass_salt) return false;
  const out = await doJson(env, schoolId, "/internal/verify", {
    password,
    salt: user.pass_salt,
    hash: user.pass_hash,
    iter: Number(user.pass_iter || env.PBKDF2_ITERATIONS || 100000),
  });
  return out.ok === true;
}

/** محدودیت نرخ بر پایهٔ SQLite همان Durable Object (بدون سرویس بیرونی) */
export async function rateLimit(env, schoolId, key, max, windowSec) {
  return doJson(env, schoolId, "/internal/rate", { k: key, limit: max, win: windowSec });
}

export function sessionCookieHeader(request, token, maxAge) {
  return serializeCookie(SESSION_COOKIE, token, {
    maxAge,
    httpOnly: true,
    secure: isSecureRequest(request),
    sameSite: "Lax",
  });
}

export function csrfCookieHeader(request, token, maxAge) {
  return serializeCookie(CSRF_COOKIE, token, {
    maxAge,
    httpOnly: false, // کلاینت باید آن را بخواند و در هدر بفرستد (double-submit)
    secure: isSecureRequest(request),
    sameSite: "Lax",
  });
}

export async function createSession(env, request, user) {
  const token = randomToken(32);
  const id = await sha256Hex(token);
  const csrf = randomToken(24);
  const now = Date.now();
  const days = Number(env.SESSION_DAYS || 7);
  const expiresAt = now + days * 86400_000;
  await env.DB.prepare(
    `INSERT INTO sessions (id, user_id, school_id, csrf, created_at, last_seen, expires_at, ip, ua)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  )
    .bind(
      id,
      user.id,
      user.school_id ?? null,
      csrf,
      now,
      now,
      expiresAt,
      request.headers.get("cf-connecting-ip") || "",
      (request.headers.get("user-agent") || "").slice(0, 200),
    )
    .run();
  return { token, csrf, maxAge: days * 86400, expiresAt };
}

/**
 * خواندن نشست از کوکی. خروجی: { user, session } یا null.
 * به‌روزرسانی last_seen حداکثر یک‌بار در ساعت انجام می‌شود تا نوشتن D1 کم بماند.
 */
export async function loadSession(env, request) {
  const cookies = parseCookies(request);
  const token = cookies[SESSION_COOKIE];
  if (!token || token.length < 20) return null;
  const id = await sha256Hex(token);
  const row = await env.DB.prepare(
    `SELECT s.id AS sid, s.user_id, s.csrf, s.expires_at, s.revoked_at, s.last_seen,
            u.id, u.school_id, u.role, u.name, u.username, u.mobile, u.email, u.status, u.perms
     FROM sessions s JOIN users u ON u.id = s.user_id
     WHERE s.id = ? LIMIT 1`,
  )
    .bind(id)
    .first();
  if (!row) return null;
  const now = Date.now();
  if (row.revoked_at || row.expires_at <= now) return null;
  if (row.status !== "active") return null;

  if (now - row.last_seen > 3600_000) {
    await env.DB.prepare("UPDATE sessions SET last_seen = ? WHERE id = ?").bind(now, id).run();
  }

  const user = {
    id: row.id,
    school_id: row.school_id,
    role: row.role,
    name: row.name,
    username: row.username,
    mobile: row.mobile,
    email: row.email,
    perms: safeJson(row.perms),
  };
  return { user, session: { id: row.sid, csrf: row.csrf, expiresAt: row.expires_at } };
}

export function safeJson(value, fallback = {}) {
  try {
    const parsed = JSON.parse(value ?? "");
    return parsed && typeof parsed === "object" ? parsed : fallback;
  } catch {
    return fallback;
  }
}

/** کوکی‌های پاک‌کنندهٔ نشست */
export function clearSessionCookies(request) {
  return [
    sessionCookieHeader(request, "", 0),
    csrfCookieHeader(request, "", 0),
  ];
}

export function requireCsrf(request, session) {
  const header = request.headers.get("x-csrf") || "";
  if (!session?.csrf || !safeEqual(header, session.csrf)) {
    throw new HttpError(403, "csrf_failed", "اعتبار درخواست تأیید نشد. صفحه را دوباره بار کنید.");
  }
}

export function requireUser(ctx) {
  if (!ctx.user) throw new HttpError(401, "auth_required", "برای ادامه باید وارد شوید.");
  return ctx.user;
}

export function requireRole(ctx, ...roles) {
  const user = requireUser(ctx);
  if (!roles.includes(user.role)) {
    throw new HttpError(403, "forbidden", "شما به این بخش دسترسی ندارید.");
  }
  return user;
}

/** مدیر مدرسه فقط به دادهٔ همان مدرسه دسترسی دارد. */
export function requireSameSchool(ctx, schoolId) {
  const user = requireRole(ctx, "manager");
  if (Number(user.school_id) !== Number(schoolId)) {
    throw new HttpError(403, "forbidden", "این مدرسه در محدودهٔ دسترسی شما نیست.");
  }
  return user;
}

export async function revokeUserSessions(env, userId, exceptSessionId = null) {
  if (exceptSessionId) {
    await env.DB.prepare("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND id <> ? AND revoked_at IS NULL")
      .bind(Date.now(), userId, exceptSessionId)
      .run();
  } else {
    await env.DB.prepare("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL")
      .bind(Date.now(), userId)
      .run();
  }
}
