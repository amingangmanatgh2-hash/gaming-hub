/** ورود، خروج، فعال‌سازی حساب با کد یک‌بارمصرف و تغییر رمز */
import { normalizeCode, sha256Hex } from "../lib/crypto.js";
import { HttpError, json, parseCookies } from "../lib/http.js";
import {
  clearSessionCookies,
  hashPassword,
  rateLimit,
  requireUser,
  revokeUserSessions,
  verifyPassword,
  loadSession,
  requireCsrf,
} from "../lib/auth.js";
import { audit } from "../lib/audit.js";
import { checkPassword, cleanText } from "../lib/validate.js";
import { findUserByUsername, serializeUser } from "../lib/users.js";
import { jsonWithCookies, sessionResponse } from "./setup.js";

export function registerAuthRoutes(r) {
  r.post("/api/auth/login", async (ctx) => {
    const { env, request, body, ip } = ctx;
    const username = String(body.username || "").trim().toLowerCase().slice(0, 40);
    const password = String(body.password || "").slice(0, 200);
    if (!username || !password) throw new HttpError(400, "missing_fields", "نام کاربری و رمز عبور لازم است.");

    // محدودیت IP سخاوتمند است چون یک مدرسه می‌تواند پشت یک IP مشترک باشد؛
    // محدودیت نام کاربری سخت‌گیرانه است تا حدس رمز ممکن نباشد.
    const [ipLimit, userLimit] = await Promise.all([
      rateLimit(env, null, `login-ip:${ip}`, 1200, 900),
      rateLimit(env, null, `login-user:${username}`, 8, 300),
    ]);
    if (!ipLimit.ok || !userLimit.ok) {
      throw new HttpError(429, "rate_limited", "تلاش‌های ورود زیاد بوده است. چند دقیقه بعد دوباره امتحان کنید.");
    }

    const user = await findUserByUsername(env, username);
    const generic = new HttpError(401, "bad_credentials", "نام کاربری یا رمز عبور درست نیست.");

    if (!user) throw generic;
    if (user.status === "suspended") {
      throw new HttpError(403, "suspended", "حساب شما غیرفعال است. با مدیر مدرسه تماس بگیرید.");
    }
    if (user.status !== "active" || !user.pass_hash) {
      throw new HttpError(403, "needs_activation", "این حساب هنوز فعال نشده است. کد فعال‌سازی را وارد کنید.");
    }

    const okPass = await verifyPassword(env, user.school_id, password, user);
    if (!okPass) {
      await audit(env, { schoolId: user.school_id, action: "auth.login_failed", target: username, ip });
      throw generic;
    }

    await audit(env, { schoolId: user.school_id, actor: user, action: "auth.login", target: username, ip });
    return sessionResponse(
      env,
      request,
      user,
      {
        ok: true,
        user: serializeUser(user),
        redirect: redirectForRole(user.role),
      },
    );
  });

  r.post("/api/auth/logout", async (ctx) => {
    const { env, request, ip } = ctx;
    const cookies = parseCookies(request);
    const session = await loadSession(env, request);
    if (session) {
      await env.DB.prepare("UPDATE sessions SET revoked_at = ? WHERE id = ?")
        .bind(Date.now(), session.session.id)
        .run();
      await audit(env, {
        schoolId: session.user.school_id,
        actor: session.user,
        action: "auth.logout",
        ip,
      });
    } else if (cookies.madrese_sid) {
      // کوکی نامعتبر: فقط پاک می‌شود.
    }
    return jsonWithCookies({ ok: true }, clearSessionCookies(request));
  });

  r.get("/api/me", async (ctx) => {
    const { env } = ctx;
    if (!ctx.user) return json({ ok: true, user: null });
    let school = null;
    if (ctx.user.school_id) {
      school = await env.DB.prepare("SELECT id, code, name, status FROM schools WHERE id = ? LIMIT 1")
        .bind(ctx.user.school_id)
        .first();
    }
    return json({
      ok: true,
      user: { ...serializeUser(ctx.user), perms: ctx.user.perms },
      school: school ? { id: school.id, code: school.code, name: school.name, status: school.status } : null,
      serverTime: Date.now(),
    });
  });

  r.post("/api/auth/activate", async (ctx) => {
    const { env, request, body, ip } = ctx;
    const rawCode = String(body.code || "");
    const password = String(body.password || "");
    const code = normalizeCode(rawCode);
    if (code.length < 8) throw new HttpError(400, "invalid_code", "کد فعال‌سازی را کامل وارد کنید.");

    const limit = await rateLimit(env, null, `activate:${ip}`, 30, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تلاش‌های زیاد. یک ساعت دیگر امتحان کنید.");

    const passError = checkPassword(password);
    if (passError) throw new HttpError(400, "weak_password", passError);

    const hash = await sha256Hex(code);
    const row = await env.DB.prepare(
      "SELECT * FROM activation_codes WHERE code_hash = ? LIMIT 1",
    )
      .bind(hash)
      .first();

    if (!row || row.used_at) {
      throw new HttpError(400, "bad_code", "این کد معتبر نیست یا قبلاً استفاده شده است.");
    }
    if (row.expires_at <= Date.now()) {
      throw new HttpError(400, "expired_code", "این کد منقضی شده است. از مدیر مدرسه کد تازه بگیرید.");
    }
    if (row.attempts >= 12) {
      throw new HttpError(429, "too_many_attempts", "تلاش‌های ناموفق زیاد بوده است. کد تازه بگیرید.");
    }

    const user = await env.DB.prepare("SELECT * FROM users WHERE id = ? LIMIT 1").bind(row.user_id).first();
    if (!user || user.status === "suspended") {
      throw new HttpError(400, "bad_code", "این کد معتبر نیست.");
    }

    const { salt, hash: passHash, iter } = await hashPassword(env, user.school_id, password);
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare(
        `UPDATE users SET pass_hash = ?, pass_salt = ?, pass_iter = ?, status = 'active',
                          must_set_pass = 0, updated_at = ? WHERE id = ?`,
      ).bind(passHash, salt, iter, now, user.id),
      env.DB.prepare("UPDATE activation_codes SET used_at = ?, attempts = attempts + 1 WHERE id = ?").bind(
        now,
        row.id,
      ),
      env.DB.prepare("UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL").bind(now, user.id),
    ]);

    const fresh = { ...user, status: "active" };
    await audit(env, {
      schoolId: user.school_id,
      actor: fresh,
      action: "auth.activated",
      target: user.username,
      ip,
    });
    return sessionResponse(
      env,
      request,
      fresh,
      { ok: true, user: serializeUser(fresh), redirect: redirectForRole(user.role) },
    );
  });

  r.post("/api/auth/change-password", async (ctx) => {
    const { env, request, body, ip } = ctx;
    const user = requireUser(ctx);
    requireCsrf(request, ctx.session);

    const current = String(body.currentPassword || "");
    const next = String(body.newPassword || "");
    const passError = checkPassword(next);
    if (passError) throw new HttpError(400, "weak_password", passError);

    const row = await env.DB.prepare("SELECT * FROM users WHERE id = ? LIMIT 1").bind(user.id).first();
    if (!row) throw new HttpError(401, "auth_required", "حساب پیدا نشد.");
    const okPass = await verifyPassword(env, row.school_id, current, row);
    if (!okPass) throw new HttpError(400, "bad_password", "رمز فعلی درست نیست.");

    const { salt, hash, iter } = await hashPassword(env, row.school_id, next);
    await env.DB.prepare(
      "UPDATE users SET pass_hash = ?, pass_salt = ?, pass_iter = ?, must_set_pass = 0, updated_at = ? WHERE id = ?",
    )
      .bind(hash, salt, iter, Date.now(), user.id)
      .run();
    await revokeUserSessions(env, user.id, ctx.session.id);
    await audit(env, { schoolId: row.school_id, actor: user, action: "auth.password_changed", ip });

    return json({ ok: true, message: "رمز عبور تغییر کرد. دستگاه‌های دیگر از حساب خارج شدند." });
  });

  r.get("/api/auth/schools", async (ctx) => {
    // فقط برای رفع ابهام ورود: نام مدارس عمومی نیست، ولی کد مدرسه لازم نیست.
    return json({ ok: true, schools: [] });
  });

  r.get("/api/health", async ({ env }) => {
    const setupDone = await env.DB.prepare("SELECT v FROM meta WHERE k = 'setup' LIMIT 1").first();
    return json({ ok: true, service: "madrese", setupDone: setupDone?.v === "1", now: Date.now() });
  });

  r.get("/api/version", async () => json({ ok: true, version: "0.1.0-phase1" }));
}

export function redirectForRole(role) {
  switch (role) {
    case "super_admin":
      return "/app#/admin";
    case "manager":
      return "/app#/manager";
    case "teacher":
      return "/app#/teacher";
    default:
      return "/app";
  }
}

export function unusedCleanText(value) {
  return cleanText(value, 80);
}
