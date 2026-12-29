/** ابزارهای مشترک کاربران و کدهای فعال‌سازی (بدون پیامک؛ تحویل حضوری کد) */
import { makeActivationCode, normalizeCode, sha256Hex } from "./crypto.js";
import { maskMobile } from "./validate.js";

export function serializeUser(row, { revealMobile = false } = {}) {
  if (!row) return null;
  return {
    id: row.id,
    schoolId: row.school_id ?? null,
    role: row.role,
    name: row.name,
    username: row.username,
    mobile: revealMobile ? row.mobile : maskMobile(row.mobile),
    email: row.email,
    status: row.status,
    mustSetPass: !!row.must_set_pass,
    createdAt: row.created_at,
  };
}

/**
 * ساخت کد فعال‌سازی یک‌بارمصرف. کد خام فقط یک‌بار به مدیر نمایش داده می‌شود؛
 * در پایگاه‌داده فقط هش آن ذخیره می‌گردد.
 */
export async function createActivation(env, { userId, schoolId, createdBy = null, ttlHours = 168 }) {
  const now = Date.now();
  await env.DB.prepare("UPDATE activation_codes SET used_at = ? WHERE user_id = ? AND used_at IS NULL")
    .bind(now, userId)
    .run();

  const code = makeActivationCode();
  const hash = await sha256Hex(normalizeCode(code));
  const expiresAt = now + Math.max(1, ttlHours) * 3600_000;
  await env.DB.prepare(
    `INSERT INTO activation_codes (code_hash, user_id, school_id, created_by, created_at, expires_at)
     VALUES (?, ?, ?, ?, ?, ?)`,
  )
    .bind(hash, userId, schoolId ?? null, createdBy, now, expiresAt)
    .run();
  return { code, expiresAt };
}

export async function findUserById(env, id) {
  return env.DB.prepare("SELECT * FROM users WHERE id = ? LIMIT 1").bind(id).first();
}

export async function findUserByUsername(env, username) {
  return env.DB.prepare("SELECT * FROM users WHERE username = ? LIMIT 1").bind(username).first();
}

export async function findUsersByMobile(env, mobile) {
  const { results } = await env.DB.prepare("SELECT * FROM users WHERE mobile = ? LIMIT 5").bind(mobile).all();
  return results || [];
}

export async function insertStaffUser(env, { schoolId, role, name, mobile, username, email }) {
  const now = Date.now();
  const res = await env.DB.prepare(
    `INSERT INTO users (school_id, role, name, mobile, username, email, status, must_set_pass, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, 'pending', 1, ?, ?)`,
  )
    .bind(schoolId ?? null, role, name, mobile, username, email ?? null, now, now)
    .run();
  return Number(res.meta?.last_row_id || 0);
}
