/** ثبت رویدادهای امنیتی و مدیریتی (بدون دادهٔ حساس مثل رمز یا کد فعال‌سازی) */
export async function audit(env, { schoolId = null, actor = null, action, target = null, meta = null, ip = null }) {
  try {
    await env.DB.prepare(
      `INSERT INTO audit_log (school_id, actor_id, actor_role, action, target, meta, ip, at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    )
      .bind(
        schoolId ?? actor?.school_id ?? null,
        actor?.id ?? null,
        actor?.role ?? null,
        String(action).slice(0, 60),
        target ? String(target).slice(0, 80) : null,
        meta ? JSON.stringify(meta).slice(0, 500) : null,
        ip ? String(ip).slice(0, 60) : null,
        Date.now(),
      )
      .run();
  } catch {
    // ثبت لاگ نباید عملیات اصلی را متوقف کند.
  }
}
