/**
 * راه‌اندازی اولیه: فقط یک‌بار و فقط با کد یک‌بارمصرف (Secret به نام SETUP_CODE).
 * پس از ساخت مدیر کل، setup قفل می‌شود و کد دیگر پذیرفته نیست.
 */
import { safeEqual } from "../lib/crypto.js";
import { HttpError, json } from "../lib/http.js";
import {
  createSession,
  csrfCookieHeader,
  hashPassword,
  rateLimit,
  sessionCookieHeader,
  revokeUserSessions,
} from "../lib/auth.js";
import { audit } from "../lib/audit.js";
import { cleanText, checkPassword, normalizeMobile, validEmail, validUsername } from "../lib/validate.js";

const SETUP_LOCK = "setup";

export function jsonWithCookies(data, cookies, status = 200) {
  const headers = new Headers({
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
  });
  for (const cookie of cookies) headers.append("set-cookie", cookie);
  return new Response(JSON.stringify(data), { status, headers });
}

export async function isSetupDone(env) {
  const row = await env.DB.prepare("SELECT v FROM meta WHERE k = ? LIMIT 1").bind(SETUP_LOCK).first();
  return row?.v === "1";
}

export async function sessionResponse(env, request, user, data, status = 200) {
  const session = await createSession(env, request, user);
  return jsonWithCookies(data, [
    sessionCookieHeader(request, session.token, session.maxAge),
    csrfCookieHeader(request, session.csrf, session.maxAge),
  ], status);
}

export function registerSetupRoutes(r) {
  r.get("/api/setup/status", async ({ env }) => {
    const done = await isSetupDone(env);
    return json({
      ok: true,
      setupDone: done,
      codeConfigured: Boolean(env.SETUP_CODE && String(env.SETUP_CODE).length >= 16),
      appName: env.APP_NAME || "مدرسه",
    });
  });

  r.post("/api/setup", async (ctx) => {
    const { env, request, body, ip } = ctx;

    if (await isSetupDone(env)) {
      throw new HttpError(409, "already_setup", "سامانه قبلاً راه‌اندازی شده است. از صفحهٔ ورود استفاده کنید.");
    }
    if (!env.SETUP_CODE || String(env.SETUP_CODE).length < 16) {
      throw new HttpError(503, "setup_code_missing", "کد راه‌اندازی روی سرور تنظیم نشده است (Secret با نام SETUP_CODE).");
    }

    const limit = await rateLimit(env, null, `setup:${ip}`, 8, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تلاش‌های زیاد. یک ساعت دیگر امتحان کنید.");

    const code = String(body.setupCode || "").trim();
    if (!safeEqual(code, String(env.SETUP_CODE))) {
      await audit(env, { action: "setup.bad_code", ip });
      throw new HttpError(403, "bad_setup_code", "کد راه‌اندازی درست نیست.");
    }

    const name = cleanText(body.name, 80);
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام را کامل وارد کنید.");

    const mobile = normalizeMobile(body.mobile);
    if (!mobile) throw new HttpError(400, "invalid_mobile", "شمارهٔ موبایل معتبر نیست (مثل ۰۹۱۲۱۲۳۴۵۶۷).");

    const username = validUsername(body.username);
    if (!username) throw new HttpError(400, "invalid_username", "نام کاربری باید ۳ تا ۳۲ نویسهٔ انگلیسی/عدد باشد.");

    const email = validEmail(body.email);
    if (!email) throw new HttpError(400, "invalid_email", "ایمیل معتبر نیست.");

    const passError = checkPassword(body.password);
    if (passError) throw new HttpError(400, "weak_password", passError);

    const exists = await env.DB.prepare("SELECT id FROM users WHERE username = ? LIMIT 1").bind(username).first();
    if (exists) throw new HttpError(409, "username_taken", "این نام کاربری قبلاً ثبت شده است.");

    const { salt, hash, iter } = await hashPassword(env, null, String(body.password));
    const now = Date.now();
    const res = await env.DB.prepare(
      `INSERT INTO users (school_id, role, name, mobile, username, email, pass_hash, pass_salt, pass_iter,
                          status, must_set_pass, created_at, updated_at)
       VALUES (NULL, 'super_admin', ?, ?, ?, ?, ?, ?, ?, 'active', 0, ?, ?)`,
    )
      .bind(name, mobile, username, email, hash, salt, iter, now, now)
      .run();

    const userId = Number(res.meta?.last_row_id || 0);
    await env.DB.prepare("INSERT INTO meta (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")
      .bind(SETUP_LOCK, "1")
      .run();
    await env.DB.prepare("INSERT INTO meta (k, v) VALUES ('setup_at', ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")
      .bind(String(now))
      .run();

    const user = { id: userId, school_id: null, role: "super_admin", name, username, mobile, email };
    await revokeUserSessions(env, userId);
    await audit(env, { actor: user, action: "setup.completed", target: username, ip });

    return sessionResponse(env, request, user, {
      ok: true,
      user: { id: userId, role: "super_admin", name, username, email, mobile },
    });
  });
}
