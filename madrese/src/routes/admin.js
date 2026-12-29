/** پنل مدیر کل (Amin): مدرسه‌ها، مدیران مدرسه، کاربران، لاگ و مصرف */
import { randomToken } from "../lib/crypto.js";
import { HttpError, json } from "../lib/http.js";
import { rateLimit, requireCsrf, requireRole, revokeUserSessions } from "../lib/auth.js";
import { audit } from "../lib/audit.js";
import { checkPassword, cleanText, normalizeMobile, validEmail, validUsername } from "../lib/validate.js";
import { createActivation, insertStaffUser, serializeUser } from "../lib/users.js";

function newSchoolCode() {
  return "s" + randomToken(6).replace(/[^a-z0-9]/g, "").slice(0, 6).toLowerCase();
}

export function registerAdminRoutes(r) {
  r.get("/api/admin/overview", async (ctx) => {
    requireRole(ctx, "super_admin");
    const { env } = ctx;
    const [schools, managers, teachers, students, activeSessions, recentAudit] = await Promise.all([
      env.DB.prepare("SELECT COUNT(*) AS c FROM schools WHERE status = 'active'").first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE role = 'manager' AND status = 'active'").first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE role = 'teacher' AND status = 'active'").first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE role = 'student' AND status = 'active'").first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM sessions WHERE revoked_at IS NULL AND expires_at > ?")
        .bind(Date.now())
        .first(),
      env.DB.prepare("SELECT * FROM audit_log ORDER BY at DESC LIMIT 8").all(),
    ]);
    return json({
      ok: true,
      counts: {
        schools: schools?.c || 0,
        managers: managers?.c || 0,
        teachers: teachers?.c || 0,
        students: students?.c || 0,
        activeSessions: activeSessions?.c || 0,
      },
      recentAudit: (recentAudit.results || []).map(mapAudit),
    });
  });

  r.get("/api/admin/schools", async (ctx) => {
    requireRole(ctx, "super_admin");
    const { results } = await ctx.env.DB.prepare(
      `SELECT s.*,
              (SELECT COUNT(*) FROM users u WHERE u.school_id = s.id AND u.role = 'manager') AS managers,
              (SELECT COUNT(*) FROM users u WHERE u.school_id = s.id AND u.role = 'teacher') AS teachers,
              (SELECT COUNT(*) FROM users u WHERE u.school_id = s.id AND u.role = 'student') AS students
       FROM schools s ORDER BY s.id DESC LIMIT 200`,
    ).all();
    return json({
      ok: true,
      schools: (results || []).map((s) => ({
        id: s.id,
        code: s.code,
        name: s.name,
        status: s.status,
        createdAt: s.created_at,
        counts: { managers: s.managers, teachers: s.teachers, students: s.students },
      })),
    });
  });

  r.post("/api/admin/schools", async (ctx) => {
    const admin = requireRole(ctx, "super_admin");
    requireCsrf(ctx.request, ctx.session);
    const { env, request, body, ip } = ctx;

    const limit = await rateLimit(env, null, `admin:schools:${admin.id}`, 60, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تعداد درخواست‌ها زیاد است.");

    const name = cleanText(body.name, 100);
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام مدرسه را کامل وارد کنید.");

    let code = String(body.code || "").trim().toLowerCase();
    if (code && !/^[a-z][a-z0-9-]{2,19}$/.test(code)) {
      throw new HttpError(400, "invalid_code", "کد مدرسه باید با حرف انگلیسی شروع شود و ۳ تا ۲۰ نویسه باشد.");
    }
    if (!code) code = newSchoolCode();

    const dup = await env.DB.prepare("SELECT id FROM schools WHERE code = ? LIMIT 1").bind(code).first();
    if (dup) throw new HttpError(409, "duplicate_code", "این کد مدرسه قبلاً استفاده شده است.");

    const now = Date.now();
    const res = await env.DB.prepare("INSERT INTO schools (code, name, status, created_at) VALUES (?, ?, 'active', ?)")
      .bind(code, name, now)
      .run();
    const id = Number(res.meta?.last_row_id || 0);
    await audit(env, { actor: admin, action: "school.created", target: `school:${id}`, meta: { name, code }, ip });

    return json({ ok: true, school: { id, code, name, status: "active", createdAt: now } }, 201);
  });

  r.patch("/api/admin/schools/:id", async (ctx) => {
    const admin = requireRole(ctx, "super_admin");
    requireCsrf(ctx.request, ctx.session);
    const { env, body, ip, params } = ctx;
    const id = Number(params.id);
    const status = body.status === "archived" ? "archived" : body.status === "active" ? "active" : null;
    if (!id || !status) throw new HttpError(400, "invalid_request", "درخواست معتبر نیست.");

    const school = await env.DB.prepare("SELECT * FROM schools WHERE id = ? LIMIT 1").bind(id).first();
    if (!school) throw new HttpError(404, "not_found", "مدرسه پیدا نشد.");

    await env.DB.prepare("UPDATE schools SET status = ? WHERE id = ?").bind(status, id).run();
    if (status === "archived") {
      await env.DB.prepare(
        `UPDATE sessions SET revoked_at = ? WHERE revoked_at IS NULL AND user_id IN (SELECT id FROM users WHERE school_id = ?)`,
      )
        .bind(Date.now(), id)
        .run();
    }
    await audit(env, { actor: admin, action: "school.status_changed", target: `school:${id}`, meta: { status }, ip });
    return json({ ok: true });
  });

  r.post("/api/admin/managers", async (ctx) => {
    const admin = requireRole(ctx, "super_admin");
    requireCsrf(ctx.request, ctx.session);
    const { env, body, ip } = ctx;

    const schoolId = Number(body.schoolId);
    const school = await env.DB.prepare("SELECT * FROM schools WHERE id = ? LIMIT 1").bind(schoolId).first();
    if (!school || school.status !== "active") throw new HttpError(400, "invalid_school", "مدرسهٔ فعال انتخاب کنید.");

    const name = cleanText(body.name, 80);
    const mobile = normalizeMobile(body.mobile);
    const username = validUsername(body.username);
    const email = validEmail(body.email);
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام را کامل وارد کنید.");
    if (!mobile) throw new HttpError(400, "invalid_mobile", "شمارهٔ موبایل معتبر نیست.");
    if (!username) throw new HttpError(400, "invalid_username", "نام کاربری معتبر نیست (۳ تا ۳۲ نویسهٔ انگلیسی).");
    if (!email) throw new HttpError(400, "invalid_email", "ایمیل معتبر نیست.");

    const dup = await env.DB.prepare("SELECT id FROM users WHERE username = ? LIMIT 1").bind(username).first();
    if (dup) throw new HttpError(409, "username_taken", "این نام کاربری قبلاً استفاده شده است.");

    const userId = await insertStaffUser(env, {
      schoolId,
      role: "manager",
      name,
      mobile,
      username,
      email,
    });
    const ttl = Number(env.ACTIVATION_TTL_HOURS || 168);
    const activation = await createActivation(env, { userId, schoolId, createdBy: admin.id, ttlHours: ttl });
    await audit(env, { actor: admin, action: "manager.created", target: `user:${userId}`, meta: { username }, ip });

    return json(
      {
        ok: true,
        user: { id: userId, name, username, mobile, email, role: "manager", status: "pending", schoolId },
        activation,
        message: "کد فعال‌سازی فقط یک‌بار نمایش داده می‌شود؛ آن را حضوری به مدیر مدرسه بدهید.",
      },
      201,
    );
  });

  r.get("/api/admin/users", async (ctx) => {
    requireRole(ctx, "super_admin");
    const { env, url } = ctx;
    const schoolId = url.searchParams.get("schoolId");
    const role = url.searchParams.get("role");
    const q = (url.searchParams.get("q") || "").trim();

    let sql =
      "SELECT u.*, s.name AS school_name FROM users u LEFT JOIN schools s ON s.id = u.school_id WHERE 1 = 1";
    const binds = [];
    if (schoolId) {
      sql += " AND u.school_id = ?";
      binds.push(Number(schoolId));
    }
    if (role && ["manager", "teacher", "student", "super_admin"].includes(role)) {
      sql += " AND u.role = ?";
      binds.push(role);
    }
    if (q) {
      sql += " AND (u.username LIKE ? OR u.name LIKE ? OR u.mobile LIKE ?)";
      binds.push(`%${q}%`, `%${q}%`, `%${q}%`);
    }
    sql += " ORDER BY u.id DESC LIMIT 200";

    const { results } = await env.DB.prepare(sql).bind(...binds).all();
    return json({
      ok: true,
      users: (results || []).map((u) => ({ ...serializeUser(u), schoolName: u.school_name })),
    });
  });

  r.post("/api/admin/users/:id/reset-password", async (ctx) => {
    const admin = requireRole(ctx, "super_admin");
    requireCsrf(ctx.request, ctx.session);
    const { env, params, ip } = ctx;
    const id = Number(params.id);
    const user = await env.DB.prepare("SELECT * FROM users WHERE id = ? LIMIT 1").bind(id).first();
    if (!user) throw new HttpError(404, "not_found", "کاربر پیدا نشد.");
    if (user.role === "super_admin") throw new HttpError(403, "forbidden", "برای مدیر کل از تغییر رمز خودش استفاده کنید.");

    const now = Date.now();
    await env.DB.prepare("UPDATE users SET must_set_pass = 1, updated_at = ? WHERE id = ?").bind(now, id).run();
    await revokeUserSessions(env, id);
    const activation = await createActivation(env, {
      userId: id,
      schoolId: user.school_id,
      createdBy: admin.id,
      ttlHours: Number(env.ACTIVATION_TTL_HOURS || 168),
    });
    await audit(env, { actor: admin, action: "user.password_reset", target: `user:${id}`, ip });
    return json({ ok: true, activation, message: "کد تازه صادر شد و نشست‌های قبلی بسته شدند." });
  });

  r.patch("/api/admin/users/:id", async (ctx) => {
    const admin = requireRole(ctx, "super_admin");
    requireCsrf(ctx.request, ctx.session);
    const { env, params, body, ip } = ctx;
    const id = Number(params.id);
    const status = ["active", "suspended", "deleted"].includes(body.status) ? body.status : null;
    if (!id || !status) throw new HttpError(400, "invalid_request", "درخواست معتبر نیست.");

    const user = await env.DB.prepare("SELECT * FROM users WHERE id = ? LIMIT 1").bind(id).first();
    if (!user) throw new HttpError(404, "not_found", "کاربر پیدا نشد.");
    if (user.role === "super_admin") throw new HttpError(403, "forbidden", "حساب مدیر کل تغییر وضعیت نمی‌شود.");

    await env.DB.prepare("UPDATE users SET status = ?, updated_at = ? WHERE id = ?").bind(status, Date.now(), id).run();
    if (status !== "active") await revokeUserSessions(env, id);
    await audit(env, { actor: admin, action: "user.status_changed", target: `user:${id}`, meta: { status }, ip });
    return json({ ok: true });
  });

  r.get("/api/admin/audit", async (ctx) => {
    requireRole(ctx, "super_admin");
    const { env, url } = ctx;
    const limit = Math.min(200, Math.max(1, Number(url.searchParams.get("limit") || 50)));
    const schoolId = url.searchParams.get("schoolId");
    let sql = "SELECT * FROM audit_log";
    const binds = [];
    if (schoolId) {
      sql += " WHERE school_id = ?";
      binds.push(Number(schoolId));
    }
    sql += " ORDER BY at DESC LIMIT ?";
    binds.push(limit);
    const { results } = await env.DB.prepare(sql).bind(...binds).all();
    return json({ ok: true, entries: (results || []).map(mapAudit) });
  });

  r.get("/api/admin/usage", async (ctx) => {
    requireRole(ctx, "super_admin");
    const { env } = ctx;
    const since = Date.now() - 86400_000;
    const [logins, failed, codeIssued, doHealth] = await Promise.all([
      env.DB.prepare("SELECT COUNT(*) AS c FROM audit_log WHERE action = 'auth.login' AND at > ?").bind(since).first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM audit_log WHERE action = 'auth.login_failed' AND at > ?")
        .bind(since)
        .first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM activation_codes WHERE created_at > ?").bind(since).first(),
      env.SCHOOLS.get(env.SCHOOLS.idFromName("platform"))
        .fetch("https://school.internal/internal/health")
        .then((res) => res.json())
        .catch(() => ({ ok: false })),
    ]);
    return json({
      ok: true,
      windowHours: 24,
      counters: {
        logins: logins?.c || 0,
        loginFailed: failed?.c || 0,
        activationCodes: codeIssued?.c || 0,
      },
      quota: {
        // ارقام سهمیهٔ رایگان Cloudflare (دسامبر ۲۰۲۶) برای نمایش در پنل
        workersRequestsPerDay: 100000,
        d1RowsReadPerDay: 5000000,
        d1RowsWrittenPerDay: 100000,
        doRequestsPerDay: 100000,
        workersAiNeuronsPerDay: 10000,
      },
      note: "شمارندهٔ دقیق درخواست‌ها/CPU در فاز ۵ به پنل اضافه می‌شود؛ این ارقام سهمیهٔ رسمی Cloudflare هستند.",
      durableObject: doHealth,
    });
  });
}

function mapAudit(row) {
  let meta = null;
  try {
    meta = row.meta ? JSON.parse(row.meta) : null;
  } catch {
    meta = null;
  }
  return {
    id: row.id,
    schoolId: row.school_id,
    actorId: row.actor_id,
    actorRole: row.actor_role,
    action: row.action,
    target: row.target,
    meta,
    ip: row.ip,
    at: row.at,
  };
}

export function validateStaffInput(body) {
  const name = cleanText(body.name, 80);
  const mobile = normalizeMobile(body.mobile);
  const username = validUsername(body.username);
  const email = validEmail(body.email);
  if (name.length < 2) throw new HttpError(400, "invalid_name", "نام را کامل وارد کنید.");
  if (!mobile) throw new HttpError(400, "invalid_mobile", "شمارهٔ موبایل معتبر نیست.");
  if (!username) throw new HttpError(400, "invalid_username", "نام کاربری معتبر نیست.");
  if (!email) throw new HttpError(400, "invalid_email", "ایمیل معتبر نیست.");
  return { name, mobile, username, email };
}

export function assertPasswordOrThrow(password) {
  const err = checkPassword(password);
  if (err) throw new HttpError(400, "weak_password", err);
}
