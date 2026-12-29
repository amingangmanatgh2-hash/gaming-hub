/**
 * تصمیم دسترسی به کلاس — همیشه سمت سرور.
 *
 * قاعدهٔ اصلی: معلم فقط در زنگ خودش (به‌علاوهٔ مهلت) یا با اجازهٔ مدیر یا
 * به‌عنوان جانشین همان روز وارد کلاس می‌شود. دانش‌آموز فقط اگر عضویتش
 * تأیید شده باشد. کلاینت هیچ نقشی در این تصمیم ندارد و همین تابع در لحظهٔ
 * اتصال WebSocket و در بررسی‌های دوره‌ای دوباره اجرا می‌شود.
 */
import { tehranParts } from "./time.js";

const DEFAULT_GRACE_MINUTES = 10;

export function graceMinutes(env) {
  const value = Number(env.CLASS_GRACE_MINUTES ?? DEFAULT_GRACE_MINUTES);
  return Number.isFinite(value) ? Math.max(0, Math.min(60, value)) : DEFAULT_GRACE_MINUTES;
}

export async function getClassRow(env, classId) {
  return env.DB.prepare("SELECT * FROM classes WHERE id = ? LIMIT 1").bind(classId).first();
}

export async function getPeriods(env, schoolId) {
  const { results } = await env.DB.prepare("SELECT * FROM periods WHERE school_id = ? ORDER BY idx").bind(schoolId).all();
  return results || [];
}

/** زنگی که اکنون جریان دارد (با مهلت پیش و پس از زنگ) */
export async function currentPeriod(env, schoolId, now = Date.now()) {
  const parts = tehranParts(now);
  const periods = await getPeriods(env, schoolId);
  const grace = graceMinutes(env);
  const period = periods.find((p) => parts.minutes >= p.start_min - grace && parts.minutes <= p.end_min + grace);
  if (!period) return { period: null, parts, grace };
  const endsAt = now + (period.end_min + grace - parts.minutes) * 60_000;
  return { period, parts, grace, endsAt };
}

/**
 * @returns {{allowed:boolean, reason?:string, base?:string, timetableId?:number|null, endsAt?:number}}
 */
export async function classAccess(env, user, cls, now = Date.now()) {
  if (!user) return { allowed: false, reason: "برای ورود باید وارد شوید." };
  if (user.role === "student") {
    const member = await env.DB.prepare(
      "SELECT * FROM class_members WHERE class_id = ? AND user_id = ? LIMIT 1",
    )
      .bind(cls.id, user.id)
      .first();
    if (!member) return { allowed: false, reason: "شما عضو این کلاس نیستید." };
    if (member.status === "pending") return { allowed: false, reason: "عضویت شما هنوز تأیید نشده است." };
    if (member.status !== "approved") return { allowed: false, reason: "دسترسی شما به این کلاس بسته شده است." };
    return { allowed: true, base: "member", endsAt: null };
  }

  if (user.role === "manager") {
    const { period, endsAt } = await currentPeriod(env, user.school_id, now);
    return {
      allowed: true,
      base: "manager",
      timetableId: null,
      endsAt: endsAt || now + 45 * 60_000,
      period: period?.idx ?? null,
    };
  }

  if (user.role !== "teacher") {
    return { allowed: false, reason: "این نقش اجازهٔ ورود به کلاس زنده را ندارد." };
  }

  const { period, parts, grace } = await currentPeriod(env, user.school_id, now);
  if (period) {
    const own = await env.DB.prepare(
      `SELECT t.* FROM timetable t
       WHERE t.class_id = ? AND t.day = ? AND t.period_idx = ? AND t.teacher_id = ?
       LIMIT 1`,
    )
      .bind(cls.id, parts.day, period.idx, user.id)
      .first();
    if (own) {
      return {
        allowed: true,
        base: "timetable",
        timetableId: own.id,
        endsAt: now + (period.end_min + grace - parts.minutes) * 60_000,
        period: period.idx,
      };
    }

    // جانشین همان روز در همان زنگ
    const sub = await env.DB.prepare(
      `SELECT t.* FROM timetable t
       JOIN substitutions s ON s.timetable_id = t.id
       WHERE t.class_id = ? AND t.day = ? AND t.period_idx = ?
         AND s.date = ? AND s.teacher_id = ?
       LIMIT 1`,
    )
      .bind(cls.id, parts.day, period.idx, parts.dateStr, user.id)
      .first();
    if (sub) {
      return {
        allowed: true,
        base: "substitute",
        timetableId: sub.id,
        endsAt: now + (period.end_min + grace - parts.minutes) * 60_000,
        period: period.idx,
      };
    }
  }

  // مجوز موقت مدیر مدرسه
  const grant = await env.DB.prepare(
    `SELECT * FROM teacher_grants
     WHERE school_id = ? AND teacher_id = ? AND class_id = ? AND expires_at > ?
     ORDER BY expires_at DESC LIMIT 1`,
  )
    .bind(user.school_id, user.id, cls.id, now)
    .first();
  if (grant) {
    return { allowed: true, base: "grant", timetableId: null, endsAt: grant.expires_at };
  }

  const reason = period
    ? "الان زنگ شما در این کلاس نیست. برای ورود، از مدیر مدرسه اجازه بگیرید."
    : "اکنون در هیچ زنگی نیستید. ورود به کلاس فقط در زنگ خودتان یا با اجازهٔ مدیر ممکن است.";
  return { allowed: false, reason };
}

/** خلاصهٔ برنامهٔ امروز برای یک معلم (برای صفحهٔ اصلی پنل) */
export async function teacherToday(env, user, now = Date.now()) {
  const parts = tehranParts(now);
  const { results } = await env.DB.prepare(
    `SELECT t.*, c.name AS class_name, c.grade, s.name AS subject_name
     FROM timetable t
     JOIN classes c ON c.id = t.class_id
     JOIN subjects s ON s.id = t.subject_id
     LEFT JOIN substitutions sub ON sub.timetable_id = t.id AND sub.date = ?
     WHERE t.school_id = ? AND t.day = ?
       AND (t.teacher_id = ? OR sub.teacher_id = ?)
     ORDER BY t.period_idx`,
  )
    .bind(parts.dateStr, user.school_id, parts.day, user.id, user.id)
    .all();
  const periods = await getPeriods(env, user.school_id);
  return {
    parts,
    periods,
    slots: (results || []).map((row) => ({
      timetableId: row.id,
      classId: row.class_id,
      className: row.class_name,
      grade: row.grade,
      subject: row.subject_name,
      periodIdx: row.period_idx,
      start: periods.find((p) => p.idx === row.period_idx)?.start_min ?? null,
      end: periods.find((p) => p.idx === row.period_idx)?.end_min ?? null,
      substitute: row.teacher_id !== user.id,
    })),
  };
}
