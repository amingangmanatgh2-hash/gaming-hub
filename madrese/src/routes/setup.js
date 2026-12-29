/**
 * راه‌اندازی اولیه — بدون هیچ کد راه‌اندازی.
 *
 *  • اولین کسی که این فرم را پر کند مدیر کل می‌شود.
 *  • تصمیم «چه کسی مدیر می‌شود» اتمیک است: کل ثبت‌نام داخل Durable Object
 *    سراسری (نمونهٔ «platform») اجرا می‌شود که درخواست‌ها را سریالی می‌کند؛
 *    ایندکس یکتای جزئی در D1 هم به‌عنوان لایهٔ دوم هرگز دو مدیر کل نمی‌پذیرد.
 *  • پس از اولین ثبت‌نام، /setup برای همیشه بسته است (پاسخ ۴۱۰) و
 *    «ثبت‌نام آزاد مدیر» وجود ندارد.
 *  • تنها راه بازکردن دوباره: توکن بازیابی یک‌بارمصرف که فقط از طریق
 *    گردش‌کار GitHub (scripts/reset-super-admin.mjs) صادر می‌شود.
 */
import { HttpError, json } from "../lib/http.js";
import {
  createSession,
  csrfCookieHeader,
  rateLimit,
  revokeUserSessions,
  schoolStub,
  sessionCookieHeader,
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

const CLOSED_MESSAGE =
  "سامانه قبلاً راه‌اندازی شده است. ثبت‌نام آزاد مدیر برای همیشه بسته شده؛ از صفحهٔ ورود استفاده کنید.";

export function registerSetupRoutes(r) {
  r.get("/api/setup/status", async ({ env }) => {
    const done = await isSetupDone(env);
    return json({
      ok: true,
      setupDone: done,
      setupOpen: !done,
      appName: env.APP_NAME || "مدرسه",
    });
  });

  r.post("/api/setup", async (ctx) => {
    const { env, request, body, ip } = ctx;

    const limit = await rateLimit(env, null, `setup:${ip}`, 20, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تلاش‌های زیاد. یک ساعت دیگر امتحان کنید.");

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

    const recoveryToken = body.recoveryToken ? String(body.recoveryToken).slice(0, 200) : null;

    // همهٔ تصمیم و نوشتن در یک Durable Object ⇒ اتمیک
    const stub = schoolStub(env, null);
    const res = await stub.fetch("https://school.internal/internal/claim-setup", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        name,
        mobile,
        username,
        email,
        password: String(body.password),
        recoveryToken,
        iter: Number(env.PBKDF2_ITERATIONS || 100000),
      }),
    });
    const out = await res.json();

    if (!out.ok) {
      switch (out.error) {
        case "setup_closed":
        case "already_setup":
          throw new HttpError(410, "setup_closed", CLOSED_MESSAGE);
        case "bad_recovery":
        case "used_recovery":
        case "expired_recovery":
          await audit(env, { action: "setup.bad_recovery", ip });
          throw new HttpError(403, "bad_recovery", "لینک بازیابی معتبر نیست یا منقضی شده است.");
        case "username_taken":
          throw new HttpError(409, "username_taken", "این نام کاربری قبلاً ثبت شده است.");
        default:
          console.error("claim_setup_failed", JSON.stringify(out));
          throw new HttpError(500, "db_error", "ساخت حساب مدیر کل انجام نشد. کمی بعد دوباره تلاش کنید.");
      }
    }

    const user = {
      id: Number(out.user.id),
      school_id: null,
      role: "super_admin",
      name: out.user.name,
      username: out.user.username,
      mobile: out.user.mobile,
      email: out.user.email,
    };
    await revokeUserSessions(env, user.id);
    await audit(env, {
      actor: user,
      action: out.recovered ? "setup.recovered" : "setup.completed",
      target: username,
      ip,
    });

    return sessionResponse(env, request, user, {
      ok: true,
      user: { id: user.id, role: "super_admin", name: user.name, username: user.username, email: user.email, mobile: user.mobile },
      recovered: Boolean(out.recovered),
    });
  });
}
