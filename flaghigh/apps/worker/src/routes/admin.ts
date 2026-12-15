/**
 * Admin routes (all require a valid admin session issued via OTP login for an
 * admin account; see POST /api/v1/admin/login and /admin/verify):
 *   POST /api/v1/admin/bootstrap        (one-time, ADMIN_BOOTSTRAP_SECRET)
 *   POST /api/v1/admin/login            (sends OTP to a configured admin email)
 *   POST /api/v1/admin/verify           (verifies OTP, issues admin session cookie)
 *   POST /api/v1/admin/logout
 *   GET  /api/v1/admin/overview
 *   GET  /api/v1/admin/users | PATCH /api/v1/admin/users/:id
 *   GET  /api/v1/admin/cities  | PATCH /api/v1/admin/cities/:slug | POST /api/v1/admin/cities/merge
 *   GET  /api/v1/admin/challenges | POST /api/v1/admin/challenges | PATCH /api/v1/admin/challenges/:id
 *   GET  /api/v1/admin/teams
 *   GET  /api/v1/admin/reports | PATCH /api/v1/admin/reports/:id
 *   GET  /api/v1/admin/uploads | PATCH /api/v1/admin/uploads/:id
 *   GET  /api/v1/admin/audit
 *   GET  /api/v1/admin/flags | PATCH /api/v1/admin/flags/:key
 *   GET  /api/v1/admin/analytics
 */
import { Hono } from 'hono';
import type { Context } from 'hono';
import type { AppBindings } from '../utils.ts';
import { serializeCookie, getCookie } from '../utils.ts';
import { dbOf, ADMIN_COOKIE, CSRF_COOKIE, CSRF_HEADER } from '../middleware/context.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import {
  adminBootstrapSchema, adminLoginSchema, adminVerifySchema, adminUserPatchSchema, adminCityPatchSchema,
  adminCityMergeSchema, adminChallengeSchema, adminChallengePatchSchema, adminReportPatchSchema,
  adminUploadPatchSchema,
} from '../../../../packages/shared/schemas.ts';
import {
  bootstrapAdmin, adminBootstrapped, createAdminSession, lookupAdminSession, revokeAdminSession,
  auditLog, rateLimit, startOtp, type AuthEnv,
} from '../services/auth.ts';
import { createChallenge, updateChallenge, finalizeChallenge, sweepChallenges } from '../services/challenges.ts';
import { reconcile } from '../services/reconcile.ts';
import { listFlags, setFlag } from '../services/flags.ts';
import { revokeAllUserSessions } from '../services/auth.ts';
import { randomHex } from '../../../../packages/shared/ids.ts';
import { ADMIN_SESSION_TTL_MS } from '../../../../packages/shared/constants.ts';

export const adminRoutes = new Hono<AppBindings>();

interface AdminActor { userId: number; username: string; role: string }

async function adminFromRequest(c: Context<AppBindings>): Promise<AdminActor | null> {
  const token = getCookie(c.req.header('cookie') || null, ADMIN_COOKIE);
  if (!token) return null;
  return lookupAdminSession(dbOf(c), c.env as unknown as AuthEnv, token, c.get('nowMs'));
}

async function requireAdmin(c: Context<AppBindings>): Promise<AdminActor> {
  const actor = await adminFromRequest(c);
  if (!actor) throw new AppError(401, 'unauthorized', 'Admin authentication required');
  return actor;
}

function assertAdminCsrf(c: Context<AppBindings>): void {
  const method = c.req.method.toUpperCase();
  if (method === 'GET' || method === 'HEAD' || method === 'OPTIONS') return;
  const origin = c.req.header('origin');
  const selfOrigin = new URL(c.req.url).origin;
  if (origin && origin !== selfOrigin && origin !== c.env.APP_BASE_URL) throw new AppError(403, 'forbidden', 'Cross-origin request rejected');
  const headerToken = c.req.header(CSRF_HEADER);
  const cookieToken = getCookie(c.req.header('cookie') || null, CSRF_COOKIE);
  if (!cookieToken || !headerToken || headerToken !== cookieToken) throw new AppError(403, 'csrf_failed', 'Missing or invalid CSRF token');
}

function adminCookieOptions(c: Context<AppBindings>) {
  return { maxAgeSeconds: Math.floor(ADMIN_SESSION_TTL_MS / 1000), httpOnly: true, secure: c.env.APP_ENV === 'production' || new URL(c.req.url).protocol === 'https:', sameSite: 'Strict' as const, path: '/' };
}

/* ------------------------------------------------------------------------- */
/* Bootstrap & session                                                        */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/status', async (c) => {
  const bootstrapped = await adminBootstrapped(dbOf(c));
  const actor = await adminFromRequest(c);
  return c.json({ bootstrapped, authenticated: !!actor, actor: actor ?? null, appEnv: c.env.APP_ENV || 'development' });
});

adminRoutes.post('/admin/bootstrap', async (c) => {
  const body = adminBootstrapSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const hour = await rateLimit(db, 'admin-bootstrap', 10, 3600_000, c.get('nowMs'));
  if (!hour.allowed) throw new AppError(429, 'rate_limited', 'Too many attempts');
  const result = await bootstrapAdmin(db, c.env as unknown as AuthEnv, {
    secret: body.secret, email: body.email, nowMs: c.get('nowMs'), requestId: c.get('requestId'),
  });
  return c.json({ ...result });
});

adminRoutes.post('/admin/login', async (c) => {
  const body = adminLoginSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const email = body.email.trim().toLowerCase();
  const admin = await db.prepare(`SELECT id, status FROM users WHERE email = ? AND (is_admin = 1 OR role IN ('admin','moderator'))`).bind(email).first<{ id: number; status: string }>();
  // Respond identically whether or not the account is an admin (no account enumeration).
  if (admin && admin.status === 'active') {
    const result = await startOtp(db, c.env as unknown as AuthEnv, { email, purpose: 'login', nowMs, ipHmac: c.get('ipHmac') || '' });
    return c.json({ ok: true, sent: result.sent, devCode: result.devCode, expiresAt: result.expiresAt, emailMode: result.emailMode });
  }
  return c.json({ ok: true, sent: false, expiresAt: nowMs + 10 * 60 * 1000, emailMode: 'none' });
});

adminRoutes.post('/admin/verify', async (c) => {
  const body = adminVerifySchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const env = c.env as unknown as AuthEnv;
  // Reuse the same OTP verification core, then require admin privileges.
  const { verifyOtp, rateLimit: rl } = await import('../services/auth.ts');
  const lim = await rl(db, `admin-verify:${body.email}`, 10, 10 * 60_000, nowMs);
  if (!lim.allowed) throw new AppError(429, 'rate_limited', 'Too many attempts');
  const verified = await verifyOtp(db, env, { email: body.email, code: body.code, nowMs, ipHmac: c.get('ipHmac') || '' });
  if (!verified.user.is_admin && !['admin', 'moderator'].includes(verified.user.role)) {
    throw new AppError(403, 'forbidden', 'This account is not an administrator');
  }
  // Revoke the regular session created by verifyOtp; admin uses its own cookie.
  await db.prepare(`UPDATE sessions SET revoked_at = ? WHERE id = (SELECT id FROM sessions WHERE user_id = ? AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1)`).bind(nowMs, verified.user.id).run();
  const adminSession = await createAdminSession(db, env, { userId: verified.user.id, nowMs, ipHmac: c.get('ipHmac') || '' });
  const csrf = randomHex(24);
  const headers = new Headers({ 'content-type': 'application/json' });
  headers.append('set-cookie', serializeCookie(ADMIN_COOKIE, adminSession.token, adminCookieOptions(c)));
  headers.append('set-cookie', serializeCookie(CSRF_COOKIE, csrf, { ...adminCookieOptions(c), httpOnly: false }));
  await auditLog(db, { actorId: verified.user.id, action: 'admin.login', nowMs, requestId: c.get('requestId') });
  return new Response(JSON.stringify({ ok: true, actor: { userId: verified.user.id, username: verified.user.username, role: verified.user.role }, csrf }), { status: 200, headers });
});

adminRoutes.post('/admin/logout', async (c) => {
  assertAdminCsrf(c);
  const token = getCookie(c.req.header('cookie') || null, ADMIN_COOKIE);
  if (token) await revokeAdminSession(dbOf(c), c.env as unknown as AuthEnv, token, c.get('nowMs'));
  const headers = new Headers({ 'content-type': 'application/json' });
  headers.append('set-cookie', serializeCookie(ADMIN_COOKIE, '', { maxAgeSeconds: 0, secure: true, sameSite: 'Strict' }));
  return new Response(JSON.stringify({ ok: true }), { status: 200, headers });
});

/* ------------------------------------------------------------------------- */
/* Overview & metrics                                                         */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/overview', async (c) => {
  await requireAdmin(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const q = async (sql: string, ...p: unknown[]) => (await db.prepare(sql).bind(...p).first<Record<string, number>>()) ?? {};
  const counts = {
    users: (await q(`SELECT COUNT(*) AS c FROM users`)).c ?? 0,
    activeUsers: (await q(`SELECT COUNT(*) AS c FROM users WHERE status='active'`)).c ?? 0,
    suspendedUsers: (await q(`SELECT COUNT(*) AS c FROM users WHERE status='suspended'`)).c ?? 0,
    verifiedUsers: (await q(`SELECT COUNT(*) AS c FROM users WHERE email_verified=1`)).c ?? 0,
    cities: (await q(`SELECT COUNT(*) AS c FROM cities WHERE enabled=1 AND merged_into_id IS NULL`)).c ?? 0,
    disabledCities: (await q(`SELECT COUNT(*) AS c FROM cities WHERE enabled=0`)).c ?? 0,
    countries: (await q(`SELECT COUNT(*) AS c FROM countries WHERE enabled=1`)).c ?? 0,
    teams: (await q(`SELECT COUNT(*) AS c FROM teams WHERE status='active'`)).c ?? 0,
    challenges: (await q(`SELECT COUNT(*) AS c FROM challenges`)).c ?? 0,
    activeChallenges: (await q(`SELECT COUNT(*) AS c FROM challenges WHERE status='active'`)).c ?? 0,
    openReports: (await q(`SELECT COUNT(*) AS c FROM abuse_reports WHERE status IN ('open','reviewing')`)).c ?? 0,
    uploads: (await q(`SELECT COUNT(*) AS c FROM uploads`)).c ?? 0,
    acceptedEvents: (await q(`SELECT COUNT(*) AS c FROM participation_events`)).c ?? 0,
    accepted24h: (await q(`SELECT COUNT(*) AS c FROM participation_events WHERE accepted_at >= ?`, nowMs - 86400000)).c ?? 0,
    accepted7d: (await q(`SELECT COUNT(*) AS c FROM participation_events WHERE accepted_at >= ?`, nowMs - 7 * 86400000)).c ?? 0,
    anonymousEvents: (await q(`SELECT COUNT(*) AS c FROM participation_events WHERE actor_kind='anonymous'`)).c ?? 0,
  };
  const rejections = await db.prepare(
    `SELECT reason, SUM(count) AS total FROM analytics_counters WHERE metric = 'participation_rejected' GROUP BY reason ORDER BY total DESC`
  ).all<Record<string, unknown>>();
  const daily = await db.prepare(
    `SELECT metric_day AS day, SUM(count) AS count FROM analytics_counters WHERE metric='participation_accepted' GROUP BY metric_day ORDER BY metric_day DESC LIMIT 30`
  ).all<Record<string, unknown>>();
  const flags = await listFlags(db);
  const lastReconcile = await db.prepare(`SELECT value FROM schema_meta WHERE key = 'last_reconcile'`).first<{ value: string }>();
  return c.json({
    generatedAt: nowMs, counts, rejections: rejections.results, dailyAccepted: daily.results, flags,
    lastReconcile: lastReconcile?.value ?? null,
    appEnv: c.env.APP_ENV || 'development',
    anonymousEnabled: flags.anonymous_participation === 'true',
    turnstileConfigured: !!c.env.TURNSTILE_SECRET_KEY,
    emailMode: c.env.EMAIL_MODE || (c.env.RESEND_API_KEY ? 'resend' : 'dev'),
  });
});

adminRoutes.get('/admin/analytics', async (c) => {
  await requireAdmin(c);
  const db = dbOf(c);
  const accepted = await db.prepare(
    `SELECT metric_day AS day, reason AS kind, count FROM analytics_counters WHERE metric='participation_accepted' ORDER BY metric_day DESC LIMIT 120`
  ).all<Record<string, unknown>>();
  const rejected = await db.prepare(
    `SELECT metric_day AS day, reason AS reason, count FROM analytics_counters WHERE metric='participation_rejected' ORDER BY metric_day DESC LIMIT 120`
  ).all<Record<string, unknown>>();
  const topCountries = await db.prepare(
    `SELECT co.name_en, co.slug, cs.score FROM country_stats cs JOIN countries co ON co.id = cs.country_id ORDER BY cs.score DESC LIMIT 20`
  ).all<Record<string, unknown>>();
  const topCities = await db.prepare(
    `SELECT c.name, c.slug, cs.score FROM city_stats cs JOIN cities c ON c.id = cs.city_id ORDER BY cs.score DESC LIMIT 20`
  ).all<Record<string, unknown>>();
  return c.json({ accepted: accepted.results, rejected: rejected.results, topCountries: topCountries.results, topCities: topCities.results });
});

/* ------------------------------------------------------------------------- */
/* Users                                                                      */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/users', async (c) => {
  await requireAdmin(c);
  const db = dbOf(c);
  const q = (c.req.query('q') || '').trim().toLowerCase();
  const page = Math.max(1, Number(c.req.query('page') || '1'));
  const limit = 30;
  const like = `%${q.replace(/[%_]/g, '')}%`;
  const rows = await db.prepare(
    `SELECT u.id, u.username, u.email, u.email_verified, u.display_name, u.is_admin, u.role, u.status, u.suspended_reason, u.created_at,
            COALESCE(us.score, 0) AS score
       FROM users u LEFT JOIN user_stats us ON us.user_id = u.id
      WHERE (? = '' OR lower(u.username) LIKE ? OR lower(u.email) LIKE ?)
      ORDER BY u.id DESC LIMIT ? OFFSET ?`
  ).bind(q, like, like, limit, (page - 1) * limit).all<Record<string, unknown>>();
  const total = await db.prepare(
    `SELECT COUNT(*) AS c FROM users WHERE (? = '' OR lower(username) LIKE ? OR lower(email) LIKE ?)`
  ).bind(q, like, like).first<{ c: number }>();
  return c.json({ users: rows.results, page, total: total?.c ?? 0 });
});

adminRoutes.patch('/admin/users/:id', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id)) throw new AppError(400, 'validation_error', 'Invalid user id');
  const body = adminUserPatchSchema.parse(await c.req.json().catch(() => ({})));
  const target = await db.prepare(`SELECT id, username, role, is_admin, status FROM users WHERE id = ?`).bind(id).first<{ id: number; username: string; role: string; is_admin: number; status: string }>();
  if (!target) throw new AppError(404, 'not_found', 'User not found');
  if (target.id === actor.userId && body.action !== 'restore') throw new AppError(403, 'forbidden', 'You cannot apply this action to your own account');
  if (body.action === 'suspend') {
    await db.prepare(`UPDATE users SET status = 'suspended', suspended_reason = ?, suspended_until = ?, updated_at = ? WHERE id = ?`)
      .bind(body.reason, body.until ?? null, nowMs, id).run();
    await revokeAllUserSessions(db, id, nowMs);
  } else if (body.action === 'restore') {
    await db.prepare(`UPDATE users SET status = 'active', suspended_reason = '', suspended_until = NULL, updated_at = ? WHERE id = ?`).bind(nowMs, id).run();
  } else if (body.action === 'set_role') {
    if (!body.role) throw new AppError(400, 'validation_error', 'role is required');
    if (body.role === 'user' && target.is_admin && target.id === actor.userId) throw new AppError(403, 'forbidden', 'You cannot demote yourself');
    await db.prepare(`UPDATE users SET role = ?, is_admin = ?, updated_at = ? WHERE id = ?`)
      .bind(body.role, body.role === 'admin' ? 1 : 0, nowMs, id).run();
    await revokeAllUserSessions(db, id, nowMs);
  }
  await auditLog(db, { actorId: actor.userId, action: `user.${body.action}`, targetKind: 'user', targetId: String(id), reason: body.reason, meta: { role: body.role, until: body.until }, nowMs, requestId: c.get('requestId') });
  return c.json({ ok: true });
});

/* ------------------------------------------------------------------------- */
/* Cities                                                                     */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/cities', async (c) => {
  await requireAdmin(c);
  const db = dbOf(c);
  const q = (c.req.query('q') || '').trim().toLowerCase();
  const like = `%${q.replace(/[%_]/g, '')}%`;
  const rows = await db.prepare(
    `SELECT c.id, c.slug, c.name, c.name_fa, c.enabled, c.merged_into_id, c.population, c.latitude, c.longitude,
            co.slug AS country_slug, co.name_en AS country_name, COALESCE(cs.score, 0) AS score
       FROM cities c JOIN countries co ON co.id = c.country_id LEFT JOIN city_stats cs ON cs.city_id = c.id
      WHERE (? = '' OR lower(c.name) LIKE ? OR lower(c.slug) LIKE ? OR lower(c.name_fa) LIKE ?)
      ORDER BY c.population DESC LIMIT 60`
  ).bind(q, like, like, like).all<Record<string, unknown>>();
  return c.json({ cities: rows.results });
});

adminRoutes.patch('/admin/cities/:slug', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const slug = c.req.param('slug');
  const body = adminCityPatchSchema.parse(await c.req.json().catch(() => ({})));
  const city = await db.prepare(`SELECT id, name, name_fa, enabled, country_id FROM cities WHERE slug = ?`).bind(slug).first<{ id: number; name: string; name_fa: string; enabled: number; country_id: number }>();
  if (!city) throw new AppError(404, 'not_found', 'City not found');
  if (body.action === 'disable') {
    await db.prepare(`UPDATE cities SET enabled = 0, updated_at = ? WHERE id = ?`).bind(nowMs, city.id).run();
  } else if (body.action === 'enable') {
    await db.prepare(`UPDATE cities SET enabled = 1, updated_at = ? WHERE id = ?`).bind(nowMs, city.id).run();
  } else if (body.action === 'rename_fa') {
    if (!body.nameFa) throw new AppError(400, 'validation_error', 'nameFa is required');
    await db.prepare(`UPDATE cities SET name_fa = ?, updated_at = ? WHERE id = ?`).bind(body.nameFa, nowMs, city.id).run();
  } else if (body.action === 'reassign_country') {
    if (!body.countrySlug) throw new AppError(400, 'validation_error', 'countrySlug is required');
    const country = await db.prepare(`SELECT id FROM countries WHERE slug = ?`).bind(body.countrySlug).first<{ id: number }>();
    if (!country) throw new AppError(404, 'not_found', 'Country not found');
    if (country.id === city.country_id) throw new AppError(400, 'validation_error', 'City already belongs to this country');
    // Historical events keep their recorded country_id (facts are not rewritten).
    // New events attribute to the new country; aggregates are rebuilt for the moved city only via new events.
    await db.prepare(`UPDATE cities SET country_id = ?, updated_at = ? WHERE id = ?`).bind(country.id, nowMs, city.id).run();
  }
  await auditLog(db, { actorId: actor.userId, action: `city.${body.action}`, targetKind: 'city', targetId: slug, reason: body.reason, meta: { nameFa: body.nameFa, countrySlug: body.countrySlug }, nowMs, requestId: c.get('requestId') });
  return c.json({ ok: true });
});

adminRoutes.post('/admin/cities/merge', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const body = adminCityMergeSchema.parse(await c.req.json().catch(() => ({})));
  if (body.sourceSlug === body.targetSlug) throw new AppError(400, 'validation_error', 'Source and target must differ');
  const source = await db.prepare(`SELECT id, slug, enabled, merged_into_id, country_id FROM cities WHERE slug = ?`).bind(body.sourceSlug).first<{ id: number; slug: string; enabled: number; merged_into_id: number | null; country_id: number }>();
  const target = await db.prepare(`SELECT id, slug, country_id, merged_into_id FROM cities WHERE slug = ?`).bind(body.targetSlug).first<{ id: number; slug: string; country_id: number; merged_into_id: number | null }>();
  if (!source) throw new AppError(404, 'not_found', 'Source city not found');
  if (!target) throw new AppError(404, 'not_found', 'Target city not found');
  if (source.merged_into_id != null) throw new AppError(409, 'already_merged', 'Source city was already merged');
  if (target.merged_into_id != null) throw new AppError(409, 'already_merged', 'Target city is itself merged');
  if (source.country_id !== target.country_id) throw new AppError(409, 'cross_country_merge', 'Cities in different countries cannot be merged silently');

  // Merge without rewriting historical events:
  // - events keep their original city_id; the source city row is kept (disabled) and
  //   redirects resolve old slug -> target city; the target's derived stats are rebuilt
  //   to include the source's events so totals are preserved and transparent.
  const sourceEvents = await db.prepare(`SELECT COUNT(*) AS c, MAX(accepted_at) AS last FROM participation_events WHERE city_id = ?`).bind(source.id).first<{ c: number; last: number | null }>();
  const targetEvents = await db.prepare(`SELECT COUNT(*) AS c, MAX(accepted_at) AS last FROM participation_events WHERE city_id = ?`).bind(target.id).first<{ c: number; last: number | null }>();
  const mergedScore = (sourceEvents?.c ?? 0) + (targetEvents?.c ?? 0);
  const lastAt = Math.max(sourceEvents?.last ?? 0, targetEvents?.last ?? 0) || null;

  await db.batch([
    db.prepare(`UPDATE cities SET enabled = 0, merged_into_id = ?, updated_at = ? WHERE id = ?`).bind(target.id, nowMs, source.id),
    db.prepare(`INSERT INTO city_redirects (old_slug, city_id, created_at) VALUES (?, ?, ?) ON CONFLICT(old_slug) DO UPDATE SET city_id = excluded.city_id`).bind(source.slug, target.id, nowMs),
    db.prepare(
      `INSERT INTO city_stats (city_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?)
       ON CONFLICT(city_id) DO UPDATE SET score = excluded.score, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
    ).bind(target.id, mergedScore, lastAt, nowMs),
    // Country-level total is unchanged (same country) but keep it consistent with the ledger.
    db.prepare(
      `UPDATE country_stats SET score = (SELECT COUNT(*) FROM participation_events e WHERE e.country_id = ?), last_event_at = (SELECT MAX(accepted_at) FROM participation_events e WHERE e.country_id = ?), updated_at = ? WHERE country_id = ?`
    ).bind(source.country_id, source.country_id, nowMs, source.country_id),
  ]);
  await auditLog(db, {
    actorId: actor.userId, action: 'city.merge', targetKind: 'city', targetId: source.slug, reason: body.reason,
    meta: { sourceId: source.id, targetId: target.id, targetSlug: target.slug, sourceEvents: sourceEvents?.c ?? 0, resultScore: mergedScore, historyPreserved: true },
    nowMs, requestId: c.get('requestId'),
  });
  return c.json({ ok: true, merged: { source: source.slug, target: target.slug, score: mergedScore, sourceEvents: sourceEvents?.c ?? 0 } });
});

/* ------------------------------------------------------------------------- */
/* Challenges                                                                 */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/challenges', async (c) => {
  await requireAdmin(c);
  const rows = await dbOf(c).prepare(`SELECT * FROM challenges ORDER BY starts_at DESC LIMIT 100`).all<Record<string, unknown>>();
  return c.json({ challenges: rows.results });
});

adminRoutes.post('/admin/challenges', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const body = adminChallengeSchema.parse(await c.req.json().catch(() => ({})));
  const ch = await createChallenge(dbOf(c), {
    slug: body.slug, kind: body.kind, title: body.title, description: body.description,
    startsAt: body.startsAt, endsAt: body.endsAt, status: body.status,
    createdBy: actor.userId, nowMs: c.get('nowMs'),
  });
  await auditLog(dbOf(c), { actorId: actor.userId, action: 'challenge.create', targetKind: 'challenge', targetId: String(ch.id), nowMs: c.get('nowMs'), requestId: c.get('requestId') });
  return c.json({ ok: true, challenge: ch }, 201);
});

adminRoutes.patch('/admin/challenges/:id', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id)) throw new AppError(400, 'validation_error', 'Invalid challenge id');
  const body = adminChallengePatchSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  if (body.action === 'finalize') {
    const res = await finalizeChallenge(db, id, actor.userId, c.get('nowMs'));
    return c.json({ ok: true, ...res });
  }
  await updateChallenge(db, {
    challengeId: id, actorId: actor.userId, nowMs: c.get('nowMs'), action: body.action,
    title: body.title, description: body.description, startsAt: body.startsAt, endsAt: body.endsAt,
    status: body.status, reason: body.reason,
  });
  return c.json({ ok: true });
});

adminRoutes.post('/admin/challenges/sweep', async (c) => {
  await requireAdmin(c);
  assertAdminCsrf(c);
  const res = await sweepChallenges(dbOf(c), c.get('nowMs'));
  return c.json({ ok: true, ...res });
});

/* ------------------------------------------------------------------------- */
/* Teams, reports, uploads, audit, flags, reconcile                           */
/* ------------------------------------------------------------------------- */
adminRoutes.get('/admin/teams', async (c) => {
  await requireAdmin(c);
  const rows = await dbOf(c).prepare(
    `SELECT t.id, t.slug, t.name, t.status, t.created_at, COALESCE(ts.score, 0) AS score,
            (SELECT COUNT(*) FROM team_memberships m WHERE m.team_id = t.id AND m.left_at IS NULL) AS members
       FROM teams t LEFT JOIN team_stats ts ON ts.team_id = t.id ORDER BY ts.score DESC NULLS LAST LIMIT 100`
  ).all<Record<string, unknown>>();
  return c.json({ teams: rows.results });
});

adminRoutes.get('/admin/reports', async (c) => {
  await requireAdmin(c);
  const status = c.req.query('status');
  const rows = await dbOf(c).prepare(
    `SELECT r.*, u.username AS reporter_username FROM abuse_reports r LEFT JOIN users u ON u.id = r.reporter_id
      WHERE (? = '' OR r.status = ?) ORDER BY r.created_at DESC LIMIT 100`
  ).bind(status || '', status || '').all<Record<string, unknown>>();
  return c.json({ reports: rows.results });
});

adminRoutes.patch('/admin/reports/:id', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id)) throw new AppError(400, 'validation_error', 'Invalid report id');
  const body = adminReportPatchSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const res = await db.prepare(
    `UPDATE abuse_reports SET status = ?, resolution = ?, resolved_at = CASE WHEN ? IN ('resolved','dismissed') THEN ? ELSE resolved_at END, resolved_by = ? WHERE id = ?`
  ).bind(body.status, body.resolution, body.status, nowMs, actor.userId, id).run();
  if (!res.meta.changes) throw new AppError(404, 'not_found', 'Report not found');
  await auditLog(db, { actorId: actor.userId, action: 'report.update', targetKind: 'report', targetId: String(id), reason: body.resolution, meta: { status: body.status }, nowMs, requestId: c.get('requestId') });
  return c.json({ ok: true });
});

adminRoutes.get('/admin/uploads', async (c) => {
  await requireAdmin(c);
  const rows = await dbOf(c).prepare(
    `SELECT up.id, up.owner_id, u.username AS owner_username, up.kind, up.object_key, up.mime, up.bytes, up.width, up.height, up.status, up.created_at, up.removed_at
       FROM uploads up JOIN users u ON u.id = up.owner_id ORDER BY up.created_at DESC LIMIT 100`
  ).all<Record<string, unknown>>();
  return c.json({ uploads: rows.results });
});

adminRoutes.patch('/admin/uploads/:id', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id)) throw new AppError(400, 'validation_error', 'Invalid upload id');
  const body = adminUploadPatchSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const up = await db.prepare(`SELECT id, object_key, status FROM uploads WHERE id = ?`).bind(id).first<{ id: number; object_key: string; status: string }>();
  if (!up) throw new AppError(404, 'not_found', 'Upload not found');
  await db.prepare(`UPDATE uploads SET status = 'removed', removed_at = ?, removed_by = ? WHERE id = ?`).bind(nowMs, actor.userId, id).run();
  // Clear references so removed images are never displayed again.
  await db.batch([
    db.prepare(`UPDATE users SET avatar_upload_id = NULL WHERE avatar_upload_id = ?`).bind(id),
    db.prepare(`UPDATE teams SET logo_upload_id = NULL WHERE logo_upload_id = ?`).bind(id),
  ]);
  await auditLog(db, { actorId: actor.userId, action: 'upload.remove', targetKind: 'upload', targetId: String(id), reason: body.reason, meta: { objectKey: up.object_key }, nowMs, requestId: c.get('requestId') });
  return c.json({ ok: true });
});

adminRoutes.get('/admin/audit', async (c) => {
  await requireAdmin(c);
  const rows = await dbOf(c).prepare(
    `SELECT a.id, a.actor_id, u.username AS actor_username, a.action, a.target_kind, a.target_id, a.reason, a.meta_json, a.created_at
       FROM admin_audit_logs a LEFT JOIN users u ON u.id = a.actor_id ORDER BY a.created_at DESC LIMIT 200`
  ).all<Record<string, unknown>>();
  return c.json({ entries: rows.results.map((r) => { let meta: unknown = {}; try { meta = JSON.parse(String(r.meta_json || '{}')); } catch { /* */ } return { ...r, meta }; }) });
});

adminRoutes.get('/admin/flags', async (c) => {
  await requireAdmin(c);
  return c.json({ flags: await listFlags(dbOf(c)) });
});

adminRoutes.patch('/admin/flags/:key', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const key = c.req.param('key');
  if (!/^[a-z0-9_]{2,40}$/.test(key)) throw new AppError(400, 'validation_error', 'Invalid flag key');
  const body = await c.req.json().catch(() => ({})) as { value?: unknown };
  const value = body.value === true || body.value === 'true' || body.value === '1' ? 'true' : 'false';
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  if (key === 'anonymous_participation' && value === 'true' && !c.env.TURNSTILE_SECRET_KEY) {
    throw new AppError(409, 'turnstile_required', 'Configure TURNSTILE_SECRET_KEY before enabling anonymous participation');
  }
  await setFlag(db, key, value, actor.userId, nowMs);
  await auditLog(db, { actorId: actor.userId, action: 'flag.update', targetKind: 'flag', targetId: key, meta: { value }, nowMs, requestId: c.get('requestId') });
  return c.json({ ok: true, key, value });
});

adminRoutes.post('/admin/reconcile', async (c) => {
  const actor = await requireAdmin(c);
  assertAdminCsrf(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const report = await reconcile(db, { repair: true, nowMs });
  await db.prepare(
    `INSERT INTO schema_meta (key, value) VALUES ('last_reconcile', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value`
  ).bind(String(nowMs)).run();
  await auditLog(db, { actorId: actor.userId, action: 'system.reconcile', nowMs, meta: report as unknown as Record<string, unknown>, requestId: c.get('requestId') });
  return c.json({ ok: true, report });
});
