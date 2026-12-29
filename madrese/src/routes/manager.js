/** پنل مدیر مدرسه: افزودن معلم با شمارهٔ موبایل، صدور کد، غیرفعال‌سازی، لاگ مدرسه */
import { HttpError, json } from "../lib/http.js";
import { rateLimit, requireCsrf, requireRole, revokeUserSessions } from "../lib/auth.js";
import { audit } from "../lib/audit.js";
import { createActivation, insertStaffUser, serializeUser } from "../lib/users.js";
import { validateStaffInput } from "./admin.js";

async function ownSchool(ctx) {
  const mgr = requireRole(ctx, "manager");
  const school = await ctx.env.DB.prepare("SELECT * FROM schools WHERE id = ? LIMIT 1").bind(mgr.school_id).first();
  if (!school) throw new HttpError(403, "no_school", "مدرسهٔ شما پیدا نشد.");
  if (school.status !== "active") throw new HttpError(403, "school_archived", "این مدرسه غیرفعال است.");
  return { mgr, school };
}

export function registerManagerRoutes(r) {
  r.get("/api/mgr/overview", async (ctx) => {
    const { mgr, school } = await ownSchool(ctx);
    const { env } = ctx;
    const [teachers, students, pending] = await Promise.all([
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE school_id = ? AND role = 'teacher' AND status <> 'deleted'")
        .bind(school.id)
        .first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE school_id = ? AND role = 'student' AND status = 'active'")
        .bind(school.id)
        .first(),
      env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE school_id = ? AND status = 'pending'")
        .bind(school.id)
        .first(),
    ]);
    return json({
      ok: true,
      school: { id: school.id, code: school.code, name: school.name, status: school.status },
      manager: serializeUser(mgr, { revealMobile: true }),
      counts: { teachers: teachers?.c || 0, students: students?.c || 0, pending: pending?.c || 0 },
      phase: 1,
    });
  });

  r.get("/api/mgr/teachers", async (ctx) => {
    const { school } = await ownSchool(ctx);
    const { results } = await ctx.env.DB.prepare(
      `SELECT * FROM users WHERE school_id = ? AND role = 'teacher' AND status <> 'deleted'
       ORDER BY id DESC LIMIT 300`,
    )
      .bind(school.id)
      .all();
    return json({ ok: true, teachers: (results || []).map((u) => serializeUser(u, { revealMobile: true })) });
  });

  r.post("/api/mgr/teachers", async (ctx) => {
    const { mgr, school } = await ownSchool(ctx);
    requireCsrf(ctx.request, ctx.session);
    const { env, body, ip } = ctx;

    const limit = await rateLimit(env, school.id, `mgr:create-teacher:${mgr.id}`, 120, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تعداد ساخت حساب در یک ساعت بیش از حد مجاز است.");

    const { name, mobile, username, email } = validateStaffInput(body);
    const dup = await env.DB.prepare("SELECT id FROM users WHERE username = ? LIMIT 1").bind(username).first();
    if (dup) throw new HttpError(409, "username_taken", "این نام کاربری قبلاً استفاده شده است.");

    const userId = await insertStaffUser(env, {
      schoolId: school.id,
      role: "teacher",
      name,
      mobile,
      username,
      email,
    });
    const activation = await createActivation(env, {
      userId,
      schoolId: school.id,
      createdBy: mgr.id,
      ttlHours: Number(env.ACTIVATION_TTL_HOURS || 168),
    });
    await audit(env, {
      schoolId: school.id,
      actor: mgr,
      action: "teacher.created",
      target: `user:${userId}`,
      meta: { username },
      ip,
    });

    return json(
      {
        ok: true,
        teacher: { id: userId, name, username, mobile, email, role: "teacher", status: "pending", schoolId: school.id },
        activation,
        message: "کد فعال‌سازی فقط یک‌بار نمایش داده می‌شود؛ آن را حضوری به معلم بدهید.",
      },
      201,
    );
  });

  r.post("/api/mgr/teachers/:id/reset-password", async (ctx) => {
    const { mgr, school } = await ownSchool(ctx);
    requireCsrf(ctx.request, ctx.session);
    const { env, params, ip } = ctx;
    const id = Number(params.id);

    const user = await env.DB.prepare(
      "SELECT * FROM users WHERE id = ? AND school_id = ? AND role = 'teacher' LIMIT 1",
    )
      .bind(id, school.id)
      .first();
    if (!user) throw new HttpError(404, "not_found", "معلم پیدا نشد.");

    await env.DB.prepare("UPDATE users SET must_set_pass = 1, updated_at = ? WHERE id = ?")
      .bind(Date.now(), id)
      .run();
    await revokeUserSessions(env, id);
    const activation = await createActivation(env, {
      userId: id,
      schoolId: school.id,
      createdBy: mgr.id,
      ttlHours: Number(env.ACTIVATION_TTL_HOURS || 168),
    });
    await audit(env, {
      schoolId: school.id,
      actor: mgr,
      action: "teacher.password_reset",
      target: `user:${id}`,
      ip,
    });
    return json({ ok: true, activation, message: "کد تازه صادر شد و نشست‌های قبلی بسته شدند." });
  });

  r.patch("/api/mgr/teachers/:id", async (ctx) => {
    const { mgr, school } = await ownSchool(ctx);
    requireCsrf(ctx.request, ctx.session);
    const { env, params, body, ip } = ctx;
    const id = Number(params.id);
    const status = ["active", "suspended", "deleted"].includes(body.status) ? body.status : null;
    if (!status) throw new HttpError(400, "invalid_request", "وضعیت معتبر نیست.");

    const user = await env.DB.prepare(
      "SELECT * FROM users WHERE id = ? AND school_id = ? AND role = 'teacher' LIMIT 1",
    )
      .bind(id, school.id)
      .first();
    if (!user) throw new HttpError(404, "not_found", "معلم پیدا نشد.");

    await env.DB.prepare("UPDATE users SET status = ?, updated_at = ? WHERE id = ?")
      .bind(status, Date.now(), id)
      .run();
    if (status !== "active") await revokeUserSessions(env, id);
    await audit(env, {
      schoolId: school.id,
      actor: mgr,
      action: "teacher.status_changed",
      target: `user:${id}`,
      meta: { status },
      ip,
    });
    return json({ ok: true });
  });

  r.get("/api/mgr/audit", async (ctx) => {
    const { school } = await ownSchool(ctx);
    const limit = Math.min(200, Math.max(1, Number(ctx.url.searchParams.get("limit") || 50)));
    const { results } = await ctx.env.DB.prepare(
      "SELECT * FROM audit_log WHERE school_id = ? ORDER BY at DESC LIMIT ?",
    )
      .bind(school.id, limit)
      .all();
    return json({
      ok: true,
      entries: (results || []).map((row) => ({
        id: row.id,
        action: row.action,
        actorRole: row.actor_role,
        target: row.target,
        at: row.at,
      })),
    });
  });
}

export function registerTeacherRoutes(r) {
  r.get("/api/teacher/overview", async (ctx) => {
    const user = requireRole(ctx, "teacher");
    const school = await ctx.env.DB.prepare("SELECT id, code, name, status FROM schools WHERE id = ? LIMIT 1")
      .bind(user.school_id)
      .first();
    return json({
      ok: true,
      teacher: serializeUser(user, { revealMobile: true }),
      school: school ? { id: school.id, code: school.code, name: school.name, status: school.status } : null,
      phase: 1,
      message: "کلاس‌ها و برنامهٔ هفتگی در فاز ۲ فعال می‌شوند.",
    });
  });
}
