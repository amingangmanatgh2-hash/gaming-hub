/**
 * فاز ۲ — مدیر مدرسه: کلاس‌ها، درس‌ها، زنگ‌ها، برنامهٔ هفتگی، جانشین‌ها، مجوزهای ورود.
 * همهٔ کوئری‌ها با school_id محدود می‌شوند تا مدیر یک مدرسه هرگز دادهٔ مدرسهٔ دیگر را نبیند.
 */
import { randomToken } from "../lib/crypto.js";
import { HttpError, json } from "../lib/http.js";
import { requireCsrf, requireRole } from "../lib/auth.js";
import { audit } from "../lib/audit.js";
import { cleanText } from "../lib/validate.js";
import { DAY_NAMES, hhmmToMinutes, minutesToHHMM, tehranParts } from "../lib/time.js";

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

function newClassCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(6));
  let out = "";
  for (const b of bytes) out += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return out;
}

async function schoolOf(ctx) {
  const mgr = requireRole(ctx, "manager");
  const school = await ctx.env.DB.prepare("SELECT * FROM schools WHERE id = ? LIMIT 1").bind(mgr.school_id).first();
  if (!school) throw new HttpError(403, "no_school", "مدرسهٔ شما پیدا نشد.");
  if (school.status !== "active") throw new HttpError(403, "school_archived", "این مدرسه غیرفعال است.");
  return { mgr, school };
}

async function ensureTeacher(env, schoolId, teacherId) {
  const teacher = await env.DB.prepare(
    "SELECT id, name FROM users WHERE id = ? AND school_id = ? AND role = 'teacher' AND status = 'active' LIMIT 1",
  )
    .bind(teacherId, schoolId)
    .first();
  if (!teacher) throw new HttpError(400, "invalid_teacher", "معلم انتخاب‌شده در این مدرسه فعال نیست.");
  return teacher;
}

export function registerCurriculumRoutes(r) {
  /* ─────────── درس‌ها ─────────── */
  r.get("/api/mgr/subjects", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const { results } = await ctx.env.DB.prepare(
      "SELECT * FROM subjects WHERE school_id = ? ORDER BY name",
    )
      .bind(school.id)
      .all();
    return json({ ok: true, subjects: results || [] });
  });

  r.post("/api/mgr/subjects", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const name = cleanText(ctx.body.name, 40);
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام درس را کامل وارد کنید.");
    const dup = await ctx.env.DB.prepare("SELECT id FROM subjects WHERE school_id = ? AND name = ? LIMIT 1")
      .bind(school.id, name)
      .first();
    if (dup) throw new HttpError(409, "duplicate", "این درس قبلاً ثبت شده است.");
    const res = await ctx.env.DB.prepare("INSERT INTO subjects (school_id, name, created_at) VALUES (?, ?, ?)")
      .bind(school.id, name, Date.now())
      .run();
    const id = Number(res.meta?.last_row_id || 0);
    await audit(ctx.env, { schoolId: school.id, actor: mgr, action: "subject.created", target: `subject:${id}`, ip: ctx.ip });
    return json({ ok: true, subject: { id, name } }, 201);
  });

  r.del("/api/mgr/subjects/:id", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const id = Number(ctx.params.id);
    const used = await ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM timetable WHERE subject_id = ? AND school_id = ?")
      .bind(id, school.id)
      .first();
    if ((used?.c || 0) > 0) {
      throw new HttpError(409, "in_use", "این درس در برنامهٔ هفتگی استفاده می‌شود؛ اول خانه‌های برنامه را خالی کنید.");
    }
    await ctx.env.DB.prepare("DELETE FROM subjects WHERE id = ? AND school_id = ?").bind(id, school.id).run();
    await audit(ctx.env, { schoolId: school.id, actor: mgr, action: "subject.deleted", target: `subject:${id}`, ip: ctx.ip });
    return json({ ok: true });
  });

  /* ─────────── کلاس‌ها ─────────── */
  r.get("/api/mgr/classes", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const { results } = await ctx.env.DB.prepare(
      `SELECT c.*,
              (SELECT COUNT(*) FROM class_members m WHERE m.class_id = c.id AND m.status = 'approved') AS students,
              (SELECT COUNT(*) FROM class_members m WHERE m.class_id = c.id AND m.status = 'pending') AS pending,
              (SELECT COUNT(*) FROM timetable t WHERE t.class_id = c.id) AS lessons
       FROM classes c WHERE c.school_id = ? ORDER BY c.grade, c.name`,
    )
      .bind(school.id)
      .all();
    return json({ ok: true, classes: results || [] });
  });

  r.post("/api/mgr/classes", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const grade = Number(ctx.body.grade);
    if (![7, 8, 9].includes(grade)) throw new HttpError(400, "invalid_grade", "پایه باید ۷، ۸ یا ۹ باشد.");
    const name = cleanText(ctx.body.name, 40);
    if (name.length < 2) throw new HttpError(400, "invalid_name", "نام کلاس را وارد کنید (مثلاً هفتم الف).");

    let code = String(ctx.body.code || "").trim().toUpperCase();
    if (code && !/^[A-Z0-9]{4,12}$/.test(code)) {
      throw new HttpError(400, "invalid_code", "کد کلاس باید ۴ تا ۱۲ نویسهٔ انگلیسی/عدد باشد.");
    }
    if (!code) {
      for (let attempt = 0; attempt < 6; attempt++) {
        const candidate = newClassCode();
        const exists = await ctx.env.DB.prepare("SELECT id FROM classes WHERE code = ? LIMIT 1").bind(candidate).first();
        if (!exists) {
          code = candidate;
          break;
        }
      }
    }
    if (!code) throw new HttpError(500, "code_generation", "ساخت کد کلاس ناموفق بود؛ دوباره تلاش کنید.");

    const dup = await ctx.env.DB.prepare("SELECT id FROM classes WHERE code = ? LIMIT 1").bind(code).first();
    if (dup) throw new HttpError(409, "duplicate_code", "این کد کلاس قبلاً استفاده شده است.");

    const res = await ctx.env.DB.prepare(
      "INSERT INTO classes (school_id, grade, name, code, status, created_at) VALUES (?, ?, ?, ?, 'active', ?)",
    )
      .bind(school.id, grade, name, code, Date.now())
      .run();
    const id = Number(res.meta?.last_row_id || 0);
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "class.created",
      target: `class:${id}`,
      meta: { name, grade, code },
      ip: ctx.ip,
    });
    return json({ ok: true, class: { id, grade, name, code, status: "active", students: 0, pending: 0, lessons: 0 } }, 201);
  });

  r.patch("/api/mgr/classes/:id", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const id = Number(ctx.params.id);
    const status = ctx.body.status === "archived" ? "archived" : ctx.body.status === "active" ? "active" : null;
    if (!status) throw new HttpError(400, "invalid_request", "وضعیت معتبر نیست.");
    const row = await ctx.env.DB.prepare("SELECT * FROM classes WHERE id = ? AND school_id = ? LIMIT 1")
      .bind(id, school.id)
      .first();
    if (!row) throw new HttpError(404, "not_found", "کلاس پیدا نشد.");
    await ctx.env.DB.prepare("UPDATE classes SET status = ? WHERE id = ?").bind(status, id).run();
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "class.status_changed",
      target: `class:${id}`,
      meta: { status },
      ip: ctx.ip,
    });
    return json({ ok: true });
  });

  /* ─────────── زنگ‌ها ─────────── */
  r.get("/api/mgr/periods", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const { results } = await ctx.env.DB.prepare("SELECT * FROM periods WHERE school_id = ? ORDER BY idx")
      .bind(school.id)
      .all();
    return json({
      ok: true,
      periods: (results || []).map((p) => ({
        idx: p.idx,
        start: minutesToHHMM(p.start_min),
        end: minutesToHHMM(p.end_min),
      })),
    });
  });

  r.put("/api/mgr/periods", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const input = Array.isArray(ctx.body.periods) ? ctx.body.periods : null;
    if (!input || input.length === 0 || input.length > 12) {
      throw new HttpError(400, "invalid_periods", "بین ۱ تا ۱۲ زنگ تعریف کنید.");
    }
    const parsed = [];
    for (const row of input) {
      const start = hhmmToMinutes(row.start);
      const end = hhmmToMinutes(row.end);
      if (start === null || end === null) throw new HttpError(400, "invalid_time", "ساعت را به شکل 08:00 وارد کنید.");
      if (end <= start) throw new HttpError(400, "invalid_range", "پایان هر زنگ باید بعد از شروع آن باشد.");
      parsed.push({ start_min: start, end_min: end });
    }
    parsed.sort((a, b) => a.start_min - b.start_min);
    for (let i = 1; i < parsed.length; i++) {
      if (parsed[i].start_min < parsed[i - 1].end_min) {
        throw new HttpError(400, "overlap", "زنگ‌ها نباید با هم هم‌پوشانی داشته باشند.");
      }
    }

    const statements = [ctx.env.DB.prepare("DELETE FROM periods WHERE school_id = ?").bind(school.id)];
    parsed.forEach((p, index) => {
      statements.push(
        ctx.env.DB.prepare("INSERT INTO periods (school_id, idx, start_min, end_min) VALUES (?, ?, ?, ?)").bind(
          school.id,
          index + 1,
          p.start_min,
          p.end_min,
        ),
      );
    });
    // حذف خانه‌های برنامه که زنگ‌شان دیگر وجود ندارد
    statements.push(
      ctx.env.DB.prepare(
        `DELETE FROM timetable WHERE school_id = ? AND period_idx > ?`,
      ).bind(school.id, parsed.length),
    );
    await ctx.env.DB.batch(statements);
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "periods.updated",
      target: "periods",
      meta: { count: parsed.length },
      ip: ctx.ip,
    });
    return json({ ok: true, count: parsed.length });
  });

  /* ─────────── برنامهٔ هفتگی ─────────── */
  r.get("/api/mgr/timetable", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const classId = Number(ctx.url.searchParams.get("classId") || 0);
    const { results } = await ctx.env.DB.prepare(
      `SELECT t.id, t.class_id, t.day, t.period_idx, t.subject_id, t.teacher_id,
              s.name AS subject_name, u.name AS teacher_name
       FROM timetable t
       JOIN subjects s ON s.id = t.subject_id
       JOIN users u ON u.id = t.teacher_id
       WHERE t.school_id = ? ${classId ? "AND t.class_id = ?" : ""}
       ORDER BY t.day, t.period_idx`,
    )
      .bind(...(classId ? [school.id, classId] : [school.id]))
      .all();
    return json({ ok: true, entries: results || [] });
  });

  r.post("/api/mgr/timetable", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const classId = Number(ctx.body.classId);
    const day = Number(ctx.body.day);
    const periodIdx = Number(ctx.body.periodIdx);
    if (!Number.isInteger(day) || day < 0 || day > 6) throw new HttpError(400, "invalid_day", "روز معتبر نیست.");
    if (!Number.isInteger(periodIdx) || periodIdx < 1) throw new HttpError(400, "invalid_period", "زنگ معتبر نیست.");

    const cls = await ctx.env.DB.prepare("SELECT * FROM classes WHERE id = ? AND school_id = ? LIMIT 1")
      .bind(classId, school.id)
      .first();
    if (!cls) throw new HttpError(404, "not_found", "کلاس پیدا نشد.");
    const period = await ctx.env.DB.prepare("SELECT * FROM periods WHERE school_id = ? AND idx = ? LIMIT 1")
      .bind(school.id, periodIdx)
      .first();
    if (!period) throw new HttpError(400, "invalid_period", "این زنگ تعریف نشده است.");

    // خالی‌کردن خانه
    if (!ctx.body.subjectId) {
      await ctx.env.DB.prepare("DELETE FROM timetable WHERE class_id = ? AND day = ? AND period_idx = ?")
        .bind(classId, day, periodIdx)
        .run();
      return json({ ok: true, entry: null });
    }

    const subjectId = Number(ctx.body.subjectId);
    const teacherId = Number(ctx.body.teacherId);
    const subject = await ctx.env.DB.prepare("SELECT * FROM subjects WHERE id = ? AND school_id = ? LIMIT 1")
      .bind(subjectId, school.id)
      .first();
    if (!subject) throw new HttpError(400, "invalid_subject", "درس معتبر نیست.");
    await ensureTeacher(ctx.env, school.id, teacherId);

    // تعارض معلم در همان زنگ و روز با کلاس دیگر
    const clash = await ctx.env.DB.prepare(
      `SELECT t.id, c.name AS class_name FROM timetable t JOIN classes c ON c.id = t.class_id
       WHERE t.school_id = ? AND t.day = ? AND t.period_idx = ? AND t.teacher_id = ? AND t.class_id <> ?
       LIMIT 1`,
    )
      .bind(school.id, day, periodIdx, teacherId, classId)
      .first();
    if (clash) {
      throw new HttpError(409, "teacher_clash", `این معلم در همین زنگ در کلاس «${clash.class_name}» است.`);
    }

    await ctx.env.DB.prepare(
      `INSERT INTO timetable (school_id, class_id, day, period_idx, subject_id, teacher_id, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(class_id, day, period_idx) DO UPDATE SET
         subject_id = excluded.subject_id, teacher_id = excluded.teacher_id`,
    )
      .bind(school.id, classId, day, periodIdx, subjectId, teacherId, Date.now())
      .run();

    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "timetable.saved",
      target: `class:${classId}`,
      meta: { day, periodIdx, subjectId, teacherId },
      ip: ctx.ip,
    });
    return json({ ok: true });
  });

  /* ─────────── جانشین‌ها ─────────── */
  r.get("/api/mgr/substitutions", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const date = (ctx.url.searchParams.get("date") || tehranParts().dateStr).slice(0, 10);
    const { results } = await ctx.env.DB.prepare(
      `SELECT sub.id, sub.date, sub.teacher_id, t.id AS timetable_id, t.day, t.period_idx,
              c.name AS class_name, s.name AS subject_name, u.name AS teacher_name, u2.name AS substitute_name
       FROM substitutions sub
       JOIN timetable t ON t.id = sub.timetable_id
       JOIN classes c ON c.id = t.class_id
       JOIN subjects s ON s.id = t.subject_id
       JOIN users u ON u.id = t.teacher_id
       JOIN users u2 ON u2.id = sub.teacher_id
       WHERE sub.school_id = ? AND sub.date = ?
       ORDER BY t.period_idx`,
    )
      .bind(school.id, date)
      .all();
    return json({ ok: true, date, substitutions: results || [] });
  });

  r.post("/api/mgr/substitutions", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const timetableId = Number(ctx.body.timetableId);
    const teacherId = Number(ctx.body.teacherId);
    const date = String(ctx.body.date || tehranParts().dateStr).slice(0, 10);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) throw new HttpError(400, "invalid_date", "تاریخ معتبر نیست.");

    const slot = await ctx.env.DB.prepare("SELECT * FROM timetable WHERE id = ? AND school_id = ? LIMIT 1")
      .bind(timetableId, school.id)
      .first();
    if (!slot) throw new HttpError(404, "not_found", "این زنگ در برنامه پیدا نشد.");
    await ensureTeacher(ctx.env, school.id, teacherId);

    await ctx.env.DB.prepare(
      `INSERT INTO substitutions (school_id, timetable_id, date, teacher_id, created_by, created_at)
       VALUES (?, ?, ?, ?, ?, ?)
       ON CONFLICT(timetable_id, date) DO UPDATE SET teacher_id = excluded.teacher_id`,
    )
      .bind(school.id, timetableId, date, teacherId, mgr.id, Date.now())
      .run();
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "substitution.saved",
      target: `timetable:${timetableId}`,
      meta: { date, teacherId },
      ip: ctx.ip,
    });
    return json({ ok: true });
  });

  r.del("/api/mgr/substitutions/:id", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    await ctx.env.DB.prepare("DELETE FROM substitutions WHERE id = ? AND school_id = ?")
      .bind(Number(ctx.params.id), school.id)
      .run();
    await audit(ctx.env, { schoolId: school.id, actor: mgr, action: "substitution.deleted", ip: ctx.ip });
    return json({ ok: true });
  });

  /* ─────────── مجوز ورود معلم به کلاس ─────────── */
  r.get("/api/mgr/grants", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const { results } = await ctx.env.DB.prepare(
      `SELECT g.*, u.name AS teacher_name, c.name AS class_name
       FROM teacher_grants g
       JOIN users u ON u.id = g.teacher_id
       JOIN classes c ON c.id = g.class_id
       WHERE g.school_id = ? AND g.expires_at > ?
       ORDER BY g.expires_at DESC LIMIT 100`,
    )
      .bind(school.id, Date.now())
      .all();
    return json({ ok: true, grants: results || [] });
  });

  r.post("/api/mgr/grants", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const teacherId = Number(ctx.body.teacherId);
    const classId = Number(ctx.body.classId);
    const minutes = Math.max(5, Math.min(720, Number(ctx.body.minutes) || 60));
    const reason = cleanText(ctx.body.reason, 100);
    await ensureTeacher(ctx.env, school.id, teacherId);
    const cls = await ctx.env.DB.prepare("SELECT id FROM classes WHERE id = ? AND school_id = ? LIMIT 1")
      .bind(classId, school.id)
      .first();
    if (!cls) throw new HttpError(404, "not_found", "کلاس پیدا نشد.");

    const expiresAt = Date.now() + minutes * 60_000;
    await ctx.env.DB.prepare(
      `INSERT INTO teacher_grants (school_id, teacher_id, class_id, expires_at, reason, created_by, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(school.id, teacherId, classId, expiresAt, reason || null, mgr.id, Date.now())
      .run();
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: "grant.created",
      target: `class:${classId}`,
      meta: { teacherId, minutes },
      ip: ctx.ip,
    });
    return json({ ok: true, expiresAt });
  });

  r.del("/api/mgr/grants/:id", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    await ctx.env.DB.prepare("DELETE FROM teacher_grants WHERE id = ? AND school_id = ?")
      .bind(Number(ctx.params.id), school.id)
      .run();
    await audit(ctx.env, { schoolId: school.id, actor: mgr, action: "grant.revoked", ip: ctx.ip });
    return json({ ok: true });
  });

  /* ─────────── اعضای کلاس و تأیید دانش‌آموز ─────────── */
  r.get("/api/mgr/class/:id/members", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const classId = Number(ctx.params.id);
    const { results } = await ctx.env.DB.prepare(
      `SELECT m.id, m.status, m.requested_at, m.decided_at, u.id AS user_id, u.name, u.created_at
       FROM class_members m JOIN users u ON u.id = m.user_id
       WHERE m.class_id = ? AND m.school_id = ?
       ORDER BY CASE m.status WHEN 'pending' THEN 0 ELSE 1 END, m.requested_at DESC LIMIT 300`,
    )
      .bind(classId, school.id)
      .all();
    return json({ ok: true, members: results || [] });
  });

  r.post("/api/mgr/class/:id/members/:userId/decide", async (ctx) => {
    const { mgr, school } = await schoolOf(ctx);
    requireCsrf(ctx.request, ctx.session);
    const classId = Number(ctx.params.id);
    const userId = Number(ctx.params.userId);
    const approve = ctx.body.approve === true;
    const res = await ctx.env.DB.prepare(
      `UPDATE class_members SET status = ?, decided_at = ?, decided_by = ?
       WHERE class_id = ? AND user_id = ? AND school_id = ?`,
    )
      .bind(approve ? "approved" : "removed", Date.now(), mgr.id, classId, userId, school.id)
      .run();
    if (!res.meta?.changes) throw new HttpError(404, "not_found", "این درخواست پیدا نشد.");
    await audit(ctx.env, {
      schoolId: school.id,
      actor: mgr,
      action: approve ? "member.approved" : "member.rejected",
      target: `user:${userId}`,
      meta: { classId },
      ip: ctx.ip,
    });
    return json({ ok: true });
  });

  /* ─────────── نمای کلی فاز ۲ ─────────── */
  r.get("/api/mgr/school-stats", async (ctx) => {
    const { school } = await schoolOf(ctx);
    const parts = tehranParts();
    const [classes, subjects, periods, pending, teachers] = await Promise.all([
      ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM classes WHERE school_id = ? AND status = 'active'").bind(school.id).first(),
      ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM subjects WHERE school_id = ?").bind(school.id).first(),
      ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM periods WHERE school_id = ?").bind(school.id).first(),
      ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM class_members WHERE school_id = ? AND status = 'pending'").bind(school.id).first(),
      ctx.env.DB.prepare("SELECT COUNT(*) AS c FROM users WHERE school_id = ? AND role = 'teacher' AND status = 'active'").bind(school.id).first(),
    ]);
    return json({
      ok: true,
      counts: {
        classes: classes?.c || 0,
        subjects: subjects?.c || 0,
        periods: periods?.c || 0,
        pendingMembers: pending?.c || 0,
        teachers: teachers?.c || 0,
      },
      today: { day: parts.day, dayName: DAY_NAMES[parts.day], date: parts.dateStr, time: parts.hhmm },
    });
  });
}
