/**
 * فاز ۲ — کلاس زنده.
 *
 * مسیر اتصال: مرورگر → Worker (بررسی نشست، نقش و زنگ) → توکن امضاشده → Durable Object.
 * هیچ تصمیم دسترسی‌ای در کلاینت گرفته نمی‌شود؛ Durable Object هم توکن را بررسی می‌کند
 * و هم برای اقدام‌های مدیریتی دسترسی را از D1 بازبینی می‌کند.
 */
import { HttpError, json } from "../lib/http.js";
import { rateLimit, requireUser, requireCsrf, schoolStub } from "../lib/auth.js";
import { classAccess, getClassRow, teacherToday } from "../lib/access.js";
import { signWsToken, verifyWsToken, wsSecret } from "../lib/wsToken.js";
import { audit } from "../lib/audit.js";
import { cleanText } from "../lib/validate.js";
import { DAY_NAMES, minutesToHHMM, tehranParts } from "../lib/time.js";
import { serializeUser } from "../lib/users.js";

async function liveSession(env, classId) {
  return env.DB.prepare(
    `SELECT * FROM live_sessions WHERE class_id = ? AND status = 'live' AND ends_at > ?
     ORDER BY id DESC LIMIT 1`,
  )
    .bind(classId, Date.now())
    .first();
}

async function openRoom(env, { classId, sessionId, teacherId, schoolId, endsAt }) {
  const stub = schoolStub(env, schoolId);
  const res = await stub.fetch("https://school.internal/room/open", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ classId, sessionId, teacherId, schoolId, endsAt }),
  });
  return res.json();
}

async function teacherTeachesClass(env, teacherId, classId) {
  const row = await env.DB.prepare("SELECT id FROM timetable WHERE teacher_id = ? AND class_id = ? LIMIT 1")
    .bind(teacherId, classId)
    .first();
  return Boolean(row);
}

export function registerClassroomRoutes(r) {
  /* ─────────── ورود به کلاس ─────────── */
  r.post("/api/class/:id/enter", async (ctx) => {
    const user = requireUser(ctx);
    requireCsrf(ctx.request, ctx.session);
    if (!wsSecret(ctx.env)) {
      throw new HttpError(503, "ws_secret_missing", "کلید اتصال زنده روی سرور تنظیم نشده است (WS_SECRET).");
    }
    const classId = Number(ctx.params.id);
    const cls = await getClassRow(ctx.env, classId);
    if (!cls || Number(cls.school_id) !== Number(user.school_id)) {
      throw new HttpError(404, "not_found", "کلاس پیدا نشد.");
    }
    if (cls.status !== "active") throw new HttpError(403, "class_archived", "این کلاس بایگانی شده است.");

    const access = await classAccess(ctx.env, user, cls);
    if (!access.allowed) throw new HttpError(403, "not_allowed", access.reason || "دسترسی به این کلاس ندارید.");

    const now = Date.now();
    if (user.role === "student") {
      const session = await liveSession(ctx.env, classId);
      if (!session) {
        return json({ ok: true, waiting: true, message: "معلم هنوز کلاس را شروع نکرده است." });
      }
      await openRoom(ctx.env, {
        classId,
        sessionId: session.id,
        teacherId: session.teacher_id,
        schoolId: cls.school_id,
        endsAt: session.ends_at,
      });
      const token = await signWsToken(ctx.env, {
        u: user.id,
        r: user.role,
        n: user.name,
        c: classId,
        s: session.id,
        k: cls.school_id,
        e: now + 4 * 3600_000,
      });
      return json({ ok: true, socketPath: `/api/class/${classId}/socket`, token, endsAt: session.ends_at });
    }

    // معلم/مدیر: نشست زنده را ایجاد یا تمدید می‌کنیم
    let session = await liveSession(ctx.env, classId);
    if (!session) {
      const res = await ctx.env.DB.prepare(
        `INSERT INTO live_sessions (school_id, class_id, timetable_id, teacher_id, started_at, ends_at, status)
         VALUES (?, ?, ?, ?, ?, ?, 'live')`,
      )
        .bind(cls.school_id, classId, access.timetableId ?? null, user.id, now, access.endsAt || now + 45 * 60_000)
        .run();
      session = {
        id: Number(res.meta?.last_row_id || 0),
        teacher_id: user.id,
        ends_at: access.endsAt || now + 45 * 60_000,
      };
      await audit(ctx.env, {
        schoolId: cls.school_id,
        actor: user,
        action: "class.live_started",
        target: `class:${classId}`,
        meta: { base: access.base, period: access.period ?? null },
        ip: ctx.ip,
      });
    } else if (Number(access.endsAt || 0) > Number(session.ends_at)) {
      await ctx.env.DB.prepare("UPDATE live_sessions SET ends_at = ? WHERE id = ?")
        .bind(access.endsAt, session.id)
        .run();
      session.ends_at = access.endsAt;
    }

    await openRoom(ctx.env, {
      classId,
      sessionId: session.id,
      teacherId: session.teacher_id,
      schoolId: cls.school_id,
      endsAt: session.ends_at,
    });

    const token = await signWsToken(ctx.env, {
      u: user.id,
      r: user.role,
      n: user.name,
      c: classId,
      s: session.id,
      k: cls.school_id,
      e: Math.min(now + 4 * 3600_000, Number(session.ends_at) + 60_000),
    });

    return json({
      ok: true,
      socketPath: `/api/class/${classId}/socket`,
      token,
      endsAt: session.ends_at,
      className: cls.name,
      accessBase: access.base,
    });
  });

  /* ─────────── ارتقای اتصال به WebSocket ─────────── */
  r.get("/api/class/:id/socket", async (ctx) => {
    const token = ctx.url.searchParams.get("t") || "";
    const payload = await verifyWsToken(ctx.env, token);
    if (!payload || Number(payload.c) !== Number(ctx.params.id)) {
      throw new HttpError(403, "bad_token", "اتصال معتبر نیست.");
    }
    const stub = schoolStub(ctx.env, payload.k ?? null);
    const headers = new Headers(ctx.request.headers);
    headers.set("x-ws-token", token);
    return stub.fetch(
      new Request(`https://school.internal/room/ws?t=${encodeURIComponent(token)}`, { method: "GET", headers }),
    );
  });

  /* ─────────── جایگزین HTTP برای شبکهٔ ضعیف ─────────── */
  r.get("/api/class/:id/state", async (ctx) => {
    const body = { t: ctx.url.searchParams.get("t") || "" };
    return forwardRoom(ctx, "/room/state", body);
  });

  r.get("/api/class/:id/poll", async (ctx) => {
    const body = { t: ctx.url.searchParams.get("t") || "", cursor: Number(ctx.url.searchParams.get("cursor") || 0) };
    return forwardRoom(ctx, "/room/poll", body);
  });

  r.post("/api/class/:id/send", async (ctx) => {
    return forwardRoom(ctx, "/room/send", { t: ctx.body.t, text: ctx.body.text });
  });

  r.post("/api/class/:id/act", async (ctx) => {
    return forwardRoom(ctx, "/room/act", { t: ctx.body.t, ...ctx.body });
  });

  /* ─────────── اعضا و تأیید (معلم و مدیر) ─────────── */
  r.get("/api/class/:id/members", async (ctx) => {
    const user = requireUser(ctx);
    if (!["teacher", "manager"].includes(user.role)) throw new HttpError(403, "forbidden", "دسترسی ندارید.");
    const classId = Number(ctx.params.id);
    const cls = await getClassRow(ctx.env, classId);
    if (!cls || Number(cls.school_id) !== Number(user.school_id)) throw new HttpError(404, "not_found", "کلاس پیدا نشد.");
    if (user.role === "teacher" && !(await teacherTeachesClass(ctx.env, user.id, classId))) {
      throw new HttpError(403, "forbidden", "شما در این کلاس درس نمی‌دهید.");
    }
    const { results } = await ctx.env.DB.prepare(
      `SELECT m.status, m.requested_at, u.id AS user_id, u.name
       FROM class_members m JOIN users u ON u.id = m.user_id
       WHERE m.class_id = ? ORDER BY CASE m.status WHEN 'pending' THEN 0 ELSE 1 END, m.requested_at DESC LIMIT 200`,
    )
      .bind(classId)
      .all();
    return json({ ok: true, className: cls.name, members: results || [] });
  });

  r.post("/api/class/:id/members/:userId/decide", async (ctx) => {
    const user = requireUser(ctx);
    requireCsrf(ctx.request, ctx.session);
    if (!["teacher", "manager"].includes(user.role)) throw new HttpError(403, "forbidden", "دسترسی ندارید.");
    const classId = Number(ctx.params.id);
    const userId = Number(ctx.params.userId);
    const cls = await getClassRow(ctx.env, classId);
    if (!cls || Number(cls.school_id) !== Number(user.school_id)) throw new HttpError(404, "not_found", "کلاس پیدا نشد.");
    if (user.role === "teacher" && !(await teacherTeachesClass(ctx.env, user.id, classId))) {
      throw new HttpError(403, "forbidden", "شما در این کلاس درس نمی‌دهید.");
    }
    const approve = ctx.body.approve === true;
    const res = await ctx.env.DB.prepare(
      `UPDATE class_members SET status = ?, decided_at = ?, decided_by = ?
       WHERE class_id = ? AND user_id = ? AND school_id = ?`,
    )
      .bind(approve ? "approved" : "removed", Date.now(), user.id, classId, userId, cls.school_id)
      .run();
    if (!res.meta?.changes) throw new HttpError(404, "not_found", "این درخواست پیدا نشد.");
    await audit(ctx.env, {
      schoolId: cls.school_id,
      actor: user,
      action: approve ? "member.approved" : "member.rejected",
      target: `user:${userId}`,
      meta: { classId },
      ip: ctx.ip,
    });
    return json({ ok: true });
  });

  /* ─────────── ورود دانش‌آموز با کد کلاس ─────────── */
  r.post("/api/join", async (ctx) => {
    const { env, body, ip } = ctx;
    const limit = await rateLimit(env, null, `join:${ip}`, 30, 3600);
    if (!limit.ok) throw new HttpError(429, "rate_limited", "تلاش‌های زیاد. یک ساعت دیگر امتحان کنید.");

    const code = String(body.classCode || "").replace(/[^A-Za-z0-9]/g, "").toUpperCase().slice(0, 12);
    const name = cleanText(body.name, 40);
    if (code.length < 4) throw new HttpError(400, "invalid_code", "کد کلاس را کامل وارد کنید.");
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام و نام خانوادگی را وارد کنید.");

    const cls = await env.DB.prepare("SELECT * FROM classes WHERE code = ? LIMIT 1").bind(code).first();
    if (!cls || cls.status !== "active") throw new HttpError(404, "class_not_found", "کد کلاس درست نیست.");
    const school = await env.DB.prepare("SELECT id, name, status FROM schools WHERE id = ? LIMIT 1")
      .bind(cls.school_id)
      .first();
    if (!school || school.status !== "active") throw new HttpError(403, "school_archived", "این مدرسه غیرفعال است.");

    let student = await env.DB.prepare(
      `SELECT u.*, m.status AS member_status FROM users u
       JOIN class_members m ON m.user_id = u.id
       WHERE m.class_id = ? AND u.role = 'student' AND u.name = ?
       LIMIT 1`,
    )
      .bind(cls.id, name)
      .first();

    let status = "pending";
    if (student) {
      if (student.member_status === "removed") {
        throw new HttpError(403, "removed", "دسترسی شما به این کلاس بسته شده است. با معلم تماس بگیرید.");
      }
      status = student.member_status;
    } else {
      const now = Date.now();
      const res = await env.DB.prepare(
        `INSERT INTO users (school_id, role, name, mobile, username, email, status, created_at, updated_at)
         VALUES (?, 'student', ?, '', NULL, NULL, 'active', ?, ?)`,
      )
        .bind(cls.school_id, name, now, now)
        .run();
      const userId = Number(res.meta?.last_row_id || 0);
      await env.DB.prepare(
        `INSERT INTO class_members (school_id, class_id, user_id, status, requested_at)
         VALUES (?, ?, ?, 'pending', ?)`,
      )
        .bind(cls.school_id, cls.id, userId, now)
        .run();
      student = { id: userId, name, school_id: cls.school_id, role: "student", status: "active" };
      await audit(env, {
        schoolId: cls.school_id,
        action: "member.requested",
        target: `user:${userId}`,
        meta: { classId: cls.id },
        ip,
      });
    }

    const { sessionResponse } = await import("./setup.js");
    return sessionResponse(
      env,
      ctx.request,
      student,
      {
        ok: true,
        status,
        className: cls.name,
        schoolName: school.name,
        user: serializeUser({ ...student, status: "active" }),
      },
    );
  });

  r.get("/api/student/state", async (ctx) => {
    const user = requireUser(ctx);
    if (user.role !== "student") throw new HttpError(403, "forbidden", "این بخش برای دانش‌آموز است.");
    const { results } = await ctx.env.DB.prepare(
      `SELECT m.status AS member_status, c.id, c.name, c.grade, c.status AS class_status, sch.name AS school_name
       FROM class_members m
       JOIN classes c ON c.id = m.class_id
       JOIN schools sch ON sch.id = c.school_id
       WHERE m.user_id = ? ORDER BY m.id DESC LIMIT 20`,
    )
      .bind(user.id)
      .all();
    const classes = [];
    for (const row of results || []) {
      const live = await liveSession(ctx.env, row.id);
      classes.push({
        classId: row.id,
        name: row.name,
        grade: row.grade,
        schoolName: row.school_name,
        status: row.member_status,
        classStatus: row.class_status,
        live: live ? { endsAt: live.ends_at } : null,
      });
    }
    return json({ ok: true, student: serializeUser(user), classes });
  });

  /* ─────────── برنامهٔ معلم ─────────── */
  r.get("/api/teacher/schedule", async (ctx) => {
    const user = requireUser(ctx);
    if (user.role !== "teacher") throw new HttpError(403, "forbidden", "این بخش برای معلم است.");
    const today = await teacherToday(ctx.env, user);
    const { results } = await ctx.env.DB.prepare(
      `SELECT t.day, t.period_idx, c.name AS class_name, c.id AS class_id, s.name AS subject_name
       FROM timetable t JOIN classes c ON c.id = t.class_id JOIN subjects s ON s.id = t.subject_id
       WHERE t.teacher_id = ? AND t.school_id = ? ORDER BY t.day, t.period_idx`,
    )
      .bind(user.id, user.school_id)
      .all();
    return json({
      ok: true,
      today: {
        day: today.parts.day,
        dayName: DAY_NAMES[today.parts.day],
        time: today.parts.hhmm,
        slots: today.slots,
      },
      periods: today.periods.map((p) => ({
        idx: p.idx,
        start: minutesToHHMM(p.start_min),
        end: minutesToHHMM(p.end_min),
      })),
      week: (results || []).map((row) => ({
        day: row.day,
        dayName: DAY_NAMES[row.day],
        periodIdx: row.period_idx,
        classId: row.class_id,
        className: row.class_name,
        subject: row.subject_name,
      })),
      serverTime: Date.now(),
    });
  });

  /* ─────────── کلاس فعلی (برای نمایش در پنل) ─────────── */
  r.get("/api/teacher/now", async (ctx) => {
    const user = requireUser(ctx);
    if (!["teacher", "manager"].includes(user.role)) throw new HttpError(403, "forbidden", "دسترسی ندارید.");
    const today = await teacherToday(ctx.env, user);
    const parts = tehranParts();
    const active = today.slots.find((slot) => {
      if (slot.start === null || slot.end === null) return false;
      return parts.minutes >= slot.start - 10 && parts.minutes <= slot.end + 10;
    });
    if (!active) return json({ ok: true, active: null });
    const cls = await getClassRow(ctx.env, active.classId);
    const access = await classAccess(ctx.env, user, cls);
    return json({
      ok: true,
      active: { ...active, access: { allowed: access.allowed, base: access.base, reason: access.reason || null } },
    });
  });
}

async function forwardRoom(ctx, path, body) {
  const payload = await verifyWsToken(ctx.env, body.t);
  if (!payload || Number(payload.c) !== Number(ctx.params.id)) {
    throw new HttpError(403, "bad_token", "اتصال معتبر نیست.");
  }
  const stub = schoolStub(ctx.env, payload.k ?? null);
  const res = await stub.fetch(`https://school.internal${path}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(body),
  });
  const data = await res.json();
  return json(data, res.status);
}
