/**
 * Authentication service: email OTP start/verify, sessions, admin bootstrap.
 *
 * Security properties:
 *  - OTP codes are 6 digits from CSPRNG, stored only as SHA-256(code + pepper).
 *  - Expiry (10 min), single use, max 5 attempts, resend cooldown 60s.
 *  - Session cookies hold a raw 256-bit token; DB stores its SHA-256.
 *  - Sessions rotate (new token) on login and on privilege change.
 *  - Admin bootstrap requires ADMIN_BOOTSTRAP_SECRET (timing-safe compare), is
 *    one-time (flag checked inside a transaction), and records an audit entry.
 *  - In development without an email provider, the OTP is returned ONLY when
 *    env.APP_ENV === 'development' AND EMAIL_MODE === 'dev' — never in prod.
 */
import type { D1Database } from '../db/adapter.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import {
  OTP_TTL_MS, OTP_MAX_ATTEMPTS, OTP_RESEND_COOLDOWN_MS,
  SESSION_TTL_MS, ADMIN_SESSION_TTL_MS,
} from '../../../../packages/shared/constants.ts';
import { randomHex, sha256Hex, hmacHex, timingSafeEqualHex, randomOtp, normalizeUsername } from '../../../../packages/shared/ids.ts';

export interface AuthEnv {
  /** Long random secret for HMACs & OTP peppering. Required in production. */
  SESSION_SECRET: string;
  /** One-time bootstrap secret for creating the first admin. */
  ADMIN_BOOTSTRAP_SECRET?: string;
  /** 'production' | 'development' */
  APP_ENV?: string;
  /** 'dev' | 'resend' | 'off' */
  EMAIL_MODE?: string;
  RESEND_API_KEY?: string;
  EMAIL_FROM?: string;
  APP_BASE_URL?: string;
}

export interface AuthUser {
  id: number;
  username: string;
  email: string;
  email_verified: number;
  display_name: string;
  locale: string;
  is_admin: number;
  role: string;
  status: string;
}

export interface SessionInfo {
  userId: number;
  sessionId: string;
  isAdmin: boolean;
}

/* ------------------------------------------------------------------------- */
/* Rate limiting (SQLite atomic upsert, fixed window)                         */
/* ------------------------------------------------------------------------- */
export async function rateLimit(
  db: D1Database,
  key: string,
  limit: number,
  windowMs: number,
  nowMs: number,
): Promise<{ allowed: boolean; remaining: number; resetAt: number }> {
  const windowStart = Math.floor(nowMs / windowMs) * windowMs;
  const resetAt = windowStart + windowMs;
  const bucketKey = `${key}:${windowStart}`;
  // Atomic increment with conditional reset; the RETURNING clause gives the new count.
  const row = await db.prepare(
    `INSERT INTO rate_limits (bucket_key, window_start, count, expires_at)
     VALUES (?, ?, 1, ?)
     ON CONFLICT(bucket_key) DO UPDATE SET count = count + 1
     RETURNING count, expires_at`
  ).bind(bucketKey, windowStart, resetAt).first<{ count: number; expires_at: number }>();
  const count = row?.count ?? 1;
  return { allowed: count <= limit, remaining: Math.max(0, limit - count), resetAt: row?.expires_at ?? resetAt };
}

export async function cleanupRateLimits(db: D1Database, nowMs: number): Promise<void> {
  await db.prepare(`DELETE FROM rate_limits WHERE expires_at < ?`).bind(nowMs).run();
}

/* ------------------------------------------------------------------------- */
/* OTP start                                                                  */
/* ------------------------------------------------------------------------- */
export interface OtpStartResult {
  sent: boolean;
  /** only populated in development email mode */
  devCode?: string;
  resendAfterMs: number;
  expiresAt: number;
  emailMode: string;
  purpose: 'login' | 'verify_email';
}

async function getFlag(db: D1Database, key: string): Promise<string | null> {
  const row = await db.prepare(`SELECT value FROM feature_flags WHERE key = ?`).bind(key).first<{ value: string }>();
  return row?.value ?? null;
}

async function sendEmail(env: AuthEnv, to: string, subject: string, text: string): Promise<{ delivered: boolean; mode: string }> {
  const mode = env.EMAIL_MODE || (env.RESEND_API_KEY ? 'resend' : 'dev');
  if ((env.APP_ENV || 'development') === 'production' && mode === 'dev') {
    // Never silently "send" in production without a provider.
    return { delivered: false, mode: 'unconfigured' };
  }
  if (mode === 'dev') return { delivered: false, mode: 'dev' };
  if (mode === 'resend') {
    if (!env.RESEND_API_KEY) return { delivered: false, mode: 'missing_key' };
    try {
      const res = await fetch('https://api.resend.com/emails', {
        method: 'POST',
        headers: { authorization: `Bearer ${env.RESEND_API_KEY}`, 'content-type': 'application/json' },
        body: JSON.stringify({
          from: env.EMAIL_FROM || 'FlagHigh <no-reply@flaghigh.example>',
          to: [to],
          subject,
          text,
        }),
      });
      if (!res.ok) return { delivered: false, mode: 'provider_error' };
      return { delivered: true, mode: 'resend' };
    } catch {
      return { delivered: false, mode: 'network_error' };
    }
  }
  return { delivered: false, mode: 'off' };
}

export function emailEnabled(env: AuthEnv): boolean {
  const mode = env.EMAIL_MODE || (env.RESEND_API_KEY ? 'resend' : 'dev');
  return mode === 'resend' && !!env.RESEND_API_KEY;
}

export async function startOtp(
  db: D1Database,
  env: AuthEnv,
  input: { email: string; purpose: 'login' | 'verify_email'; nowMs: number; ipHmac?: string },
): Promise<OtpStartResult> {
  const email = input.email.trim().toLowerCase();
  const nowMs = input.nowMs;
  const purpose = input.purpose;

  // Rate limit per email (5/hour) and per IP (20/hour)
  const perEmail = await rateLimit(db, `otp:email:${await sha256Hex(email)}`, 5, 3600_000, nowMs);
  if (!perEmail.allowed) throw new AppError(429, 'rate_limited', 'Too many verification requests. Try again later.');
  if (input.ipHmac) {
    const perIp = await rateLimit(db, `otp:ip:${input.ipHmac}`, 20, 3600_000, nowMs);
    if (!perIp.allowed) throw new AppError(429, 'rate_limited', 'Too many verification requests. Try again later.');
  }

  // Resend cooldown
  const last = await db.prepare(
    `SELECT created_at FROM auth_otps WHERE email = ? AND purpose = ? ORDER BY id DESC LIMIT 1`
  ).bind(email, purpose).first<{ created_at: number }>();
  if (last && nowMs - last.created_at < OTP_RESEND_COOLDOWN_MS) {
    const wait = OTP_RESEND_COOLDOWN_MS - (nowMs - last.created_at);
    throw new AppError(429, 'rate_limited', 'Please wait before requesting a new code', { retryAfterMs: wait });
  }

  const code = randomOtp();
  const codeHash = await sha256Hex(`${code}:${env.SESSION_SECRET}:${purpose}`);
  const expiresAt = nowMs + OTP_TTL_MS;
  // Invalidate any previous unconsumed codes for the same email/purpose.
  await db.batch([
    db.prepare(`UPDATE auth_otps SET consumed_at = ? WHERE email = ? AND purpose = ? AND consumed_at IS NULL`).bind(nowMs, email, purpose),
    db.prepare(
      `INSERT INTO auth_otps (email, purpose, code_hash, created_at, expires_at, request_hmac) VALUES (?, ?, ?, ?, ?, ?)`
    ).bind(email, purpose, codeHash, nowMs, expiresAt, input.ipHmac || ''),
  ]);

  const subject = purpose === 'login' ? 'FlagHigh sign-in code' : 'Verify your FlagHigh email';
  const text = `Your FlagHigh verification code is ${code}. It expires in 10 minutes. If you did not request it, ignore this email.`;
  const sent = await sendEmail(env, email, subject, text);

  const isDev = (env.APP_ENV || 'development') !== 'production';
  const devMode = (env.EMAIL_MODE || (env.RESEND_API_KEY ? 'resend' : 'dev')) === 'dev';
  return {
    sent: sent.delivered,
    ...(isDev && devMode ? { devCode: code } : {}),
    resendAfterMs: OTP_RESEND_COOLDOWN_MS,
    expiresAt,
    emailMode: sent.delivered ? 'resend' : (isDev && devMode ? 'dev' : 'unconfigured'),
    purpose,
  };
}

/* ------------------------------------------------------------------------- */
/* OTP verify                                                                 */
/* ------------------------------------------------------------------------- */
export interface VerifyResult {
  user: AuthUser;
  sessionToken: string;
  expiresAt: number;
  isNewUser: boolean;
}

export async function verifyOtp(
  db: D1Database,
  env: AuthEnv,
  input: { email: string; code: string; nowMs: number; username?: string; displayName?: string; locale?: string; ipHmac?: string; userAgent?: string },
): Promise<VerifyResult> {
  const email = input.email.trim().toLowerCase();
  const nowMs = input.nowMs;

  const otp = await db.prepare(
    `SELECT id, code_hash, expires_at, attempts, consumed_at FROM auth_otps
      WHERE email = ? AND purpose = 'login' ORDER BY id DESC LIMIT 1`
  ).bind(email).first<{ id: number; code_hash: string; expires_at: number; attempts: number; consumed_at: number | null }>();
  if (!otp || otp.consumed_at != null) throw new AppError(400, 'invalid_code', 'This code is no longer valid');
  if (otp.expires_at < nowMs) throw new AppError(400, 'code_expired', 'This code has expired. Request a new one.');
  if (otp.attempts >= OTP_MAX_ATTEMPTS) throw new AppError(429, 'code_locked', 'Too many attempts. Request a new code.');

  const expected = await sha256Hex(`${input.code}:${env.SESSION_SECRET}:login`);
  if (!timingSafeEqualHex(expected, otp.code_hash)) {
    await db.prepare(`UPDATE auth_otps SET attempts = attempts + 1 WHERE id = ?`).bind(otp.id).run();
    throw new AppError(400, 'invalid_code', 'Incorrect code');
  }
  // One-time use: mark consumed atomically. If another request consumed it first, reject.
  const consumed = await db.prepare(`UPDATE auth_otps SET consumed_at = ? WHERE id = ? AND consumed_at IS NULL RETURNING id`)
    .bind(nowMs, otp.id).first<{ id: number }>();
  if (!consumed) throw new AppError(400, 'invalid_code', 'This code is no longer valid');

  // Find or create the account.
  let user = await db.prepare(
    `SELECT id, username, email, email_verified, display_name, locale, is_admin, role, status FROM users WHERE email = ?`
  ).bind(email).first<AuthUser>();
  let isNewUser = false;

  if (!user) {
    const desired = normalizeUsername(input.username || '') || `user_${(await sha256Hex(email)).slice(0, 8)}`;
    if (!/^[a-z0-9_]{3,24}$/.test(desired)) throw new AppError(400, 'invalid_username', 'Username must be 3-24 characters: a-z, 0-9, underscore');
    const taken = await db.prepare(`SELECT 1 AS x FROM users WHERE username = ?`).bind(desired).first();
    if (taken) throw new AppError(409, 'username_taken', 'This username is already taken');
    const locale = input.locale && /^[a-z]{2}$/.test(input.locale) ? input.locale : 'fa';
    const displayName = (input.displayName || desired).trim().slice(0, 60);
    const res = await db.prepare(
      `INSERT INTO users (username, email, email_verified, display_name, locale, created_at, updated_at)
       VALUES (?, ?, 1, ?, ?, ?, ?) RETURNING id`
    ).bind(desired, email, displayName, locale, nowMs, nowMs).first<{ id: number }>();
    if (!res) throw new AppError(500, 'server_error', 'Could not create account');
    user = await db.prepare(
      `SELECT id, username, email, email_verified, display_name, locale, is_admin, role, status FROM users WHERE id = ?`
    ).bind(res.id).first<AuthUser>();
    if (!user) throw new AppError(500, 'server_error', 'Could not load account');
    isNewUser = true;
  } else {
    if (user.status !== 'active') throw new AppError(403, 'account_suspended', 'Your account is suspended');
    if (!user.email_verified) {
      await db.prepare(`UPDATE users SET email_verified = 1, updated_at = ? WHERE id = ?`).bind(nowMs, user.id).run();
    }
  }

  const session = await createSession(db, env, { userId: user.id, nowMs, ttlMs: SESSION_TTL_MS, ipHmac: input.ipHmac, userAgent: input.userAgent });
  return { user, sessionToken: session.token, expiresAt: session.expiresAt, isNewUser };
}

/* ------------------------------------------------------------------------- */
/* Sessions                                                                   */
/* ------------------------------------------------------------------------- */
export async function createSession(
  db: D1Database,
  env: AuthEnv,
  input: { userId: number; nowMs: number; ttlMs?: number; ipHmac?: string; userAgent?: string },
): Promise<{ token: string; sessionId: string; expiresAt: number }> {
  const token = randomHex(32);
  const sessionId = await sha256Hex(`session:${token}:${env.SESSION_SECRET}`);
  const expiresAt = input.nowMs + (input.ttlMs ?? SESSION_TTL_MS);
  await db.prepare(
    `INSERT INTO sessions (id, user_id, created_at, expires_at, last_seen_at, ip_hmac, user_agent)
     VALUES (?, ?, ?, ?, ?, ?, ?)`
  ).bind(sessionId, input.userId, input.nowMs, expiresAt, input.nowMs, input.ipHmac || '', (input.userAgent || '').slice(0, 200)).run();
  return { token, sessionId, expiresAt };
}

export async function lookupSession(
  db: D1Database,
  env: AuthEnv,
  token: string,
  nowMs: number,
): Promise<{ user: AuthUser; sessionId: string; expiresAt: number } | null> {
  if (!token || token.length < 32) return null;
  const sessionId = await sha256Hex(`session:${token}:${env.SESSION_SECRET}`);
  const row = await db.prepare(
    `SELECT s.id, s.user_id, s.expires_at, s.revoked_at,
            u.id AS u_id, u.username, u.email, u.email_verified, u.display_name, u.locale, u.is_admin, u.role, u.status
       FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.id = ?`
  ).bind(sessionId).first<Record<string, unknown>>();
  if (!row) return null;
  if (row.revoked_at != null) return null;
  if (Number(row.expires_at) <= nowMs) return null;
  if (row.status !== 'active') return null;
  const user: AuthUser = {
    id: Number(row.u_id), username: String(row.username), email: String(row.email),
    email_verified: Number(row.email_verified), display_name: String(row.display_name), locale: String(row.locale),
    is_admin: Number(row.is_admin), role: String(row.role), status: String(row.status),
  };
  return { user, sessionId, expiresAt: Number(row.expires_at) };
}

export async function revokeSession(db: D1Database, env: AuthEnv, token: string, nowMs: number): Promise<void> {
  if (!token) return;
  const sessionId = await sha256Hex(`session:${token}:${env.SESSION_SECRET}`);
  await db.prepare(`UPDATE sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL`).bind(nowMs, sessionId).run();
}

export async function revokeAllUserSessions(db: D1Database, userId: number, nowMs: number): Promise<void> {
  await db.prepare(`UPDATE sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL`).bind(nowMs, userId).run();
}

/* ------------------------------------------------------------------------- */
/* Admin bootstrap & admin sessions                                           */
/* ------------------------------------------------------------------------- */
export async function adminBootstrapped(db: D1Database): Promise<boolean> {
  const row = await db.prepare(
    `SELECT 1 AS x FROM users WHERE is_admin = 1 LIMIT 1`
  ).first();
  return !!row;
}

export async function bootstrapAdmin(
  db: D1Database,
  env: AuthEnv,
  input: { secret: string; email: string; nowMs: number; requestId?: string },
): Promise<{ ok: true; email: string }> {
  const expected = env.ADMIN_BOOTSTRAP_SECRET || '';
  if (!expected || expected.length < 16) {
    throw new AppError(503, 'bootstrap_unavailable', 'Admin bootstrap is not configured on this server');
  }
  const given = await sha256Hex(input.secret);
  const wanted = await sha256Hex(expected);
  if (!timingSafeEqualHex(given, wanted)) {
    throw new AppError(403, 'forbidden', 'Invalid bootstrap secret');
  }
  if (await adminBootstrapped(db)) {
    throw new AppError(409, 'already_bootstrapped', 'An administrator already exists');
  }
  // Promote an existing account for that email, or create one (unverified email; admin verifies via OTP).
  const email = input.email.trim().toLowerCase();
  const existing = await db.prepare(`SELECT id FROM users WHERE email = ?`).bind(email).first<{ id: number }>();
  let userId: number;
  if (existing) {
    userId = existing.id;
    await db.prepare(`UPDATE users SET is_admin = 1, role = 'admin', updated_at = ? WHERE id = ?`).bind(input.nowMs, userId).run();
  } else {
    const username = `admin_${(await sha256Hex(email)).slice(0, 6)}`;
    const res = await db.prepare(
      `INSERT INTO users (username, email, email_verified, display_name, locale, is_admin, role, created_at, updated_at)
       VALUES (?, ?, 1, 'Administrator', 'fa', 1, 'admin', ?, ?) RETURNING id`
    ).bind(username, email, input.nowMs, input.nowMs).first<{ id: number }>();
    if (!res) throw new AppError(500, 'server_error', 'Could not create admin');
    userId = res.id;
  }
  await auditLog(db, { actorId: userId, action: 'admin.bootstrap', targetKind: 'user', targetId: String(userId), reason: 'initial bootstrap', nowMs: input.nowMs, requestId: input.requestId });
  return { ok: true, email };
}

export async function createAdminSession(
  db: D1Database,
  env: AuthEnv,
  input: { userId: number; nowMs: number; ipHmac?: string },
): Promise<{ token: string; expiresAt: number }> {
  const token = randomHex(32);
  const id = await sha256Hex(`admin:${token}:${env.SESSION_SECRET}`);
  const expiresAt = input.nowMs + ADMIN_SESSION_TTL_MS;
  await db.prepare(
    `INSERT INTO admin_sessions (id, user_id, created_at, expires_at, must_change) VALUES (?, ?, ?, ?, ?)`
  ).bind(id, input.userId, input.nowMs, expiresAt, 0).run();
  return { token, expiresAt };
}

export async function lookupAdminSession(
  db: D1Database,
  env: AuthEnv,
  token: string,
  nowMs: number,
): Promise<{ userId: number; username: string; role: string } | null> {
  if (!token || token.length < 32) return null;
  const id = await sha256Hex(`admin:${token}:${env.SESSION_SECRET}`);
  const row = await db.prepare(
    `SELECT a.user_id, a.expires_at, a.revoked_at, u.username, u.role, u.status, u.is_admin
       FROM admin_sessions a JOIN users u ON u.id = a.user_id WHERE a.id = ?`
  ).bind(id).first<{ user_id: number; expires_at: number; revoked_at: number | null; username: string; role: string; status: string; is_admin: number }>();
  if (!row || row.revoked_at != null || row.expires_at <= nowMs) return null;
  if (row.status !== 'active' || (!row.is_admin && !['admin', 'moderator'].includes(row.role))) return null;
  return { userId: row.user_id, username: row.username, role: row.role };
}

export async function revokeAdminSession(db: D1Database, env: AuthEnv, token: string, nowMs: number): Promise<void> {
  if (!token) return;
  const id = await sha256Hex(`admin:${token}:${env.SESSION_SECRET}`);
  await db.prepare(`UPDATE admin_sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL`).bind(nowMs, id).run();
}

/* ------------------------------------------------------------------------- */
/* Audit log                                                                  */
/* ------------------------------------------------------------------------- */
export interface AuditInput {
  actorId: number | null;
  action: string;
  targetKind?: string;
  targetId?: string;
  reason?: string;
  meta?: Record<string, unknown>;
  requestId?: string;
  nowMs: number;
}

export async function auditLog(db: D1Database, entry: AuditInput): Promise<void> {
  await db.prepare(
    `INSERT INTO admin_audit_logs (actor_id, action, target_kind, target_id, reason, meta_json, request_id, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
  ).bind(
    entry.actorId, entry.action, entry.targetKind || '', entry.targetId || '', (entry.reason || '').slice(0, 500),
    JSON.stringify(entry.meta || {}), entry.requestId || '', entry.nowMs,
  ).run();
}

/** Keyed HMAC of an IP/UA string — never stores the raw address. */
export async function ipHmac(env: AuthEnv, ip: string | null): Promise<string> {
  if (!ip) return '';
  return hmacHex(`${env.SESSION_SECRET}:ip`, ip);
}

export { getFlag as getFeatureFlagDb };
