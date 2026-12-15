/**
 * Participation routes:
 *   POST /api/v1/participations                (registered user or anonymous if enabled)
 *   GET  /api/v1/participations/me             (personal history)
 *   POST /api/v1/anonymous/session             (create anonymous session cookie when enabled)
 */
import { Hono } from 'hono';
import type { AppBindings } from '../utils.ts';
import { serializeCookie } from '../utils.ts';
import { resolveAuth, assertSameOriginAndCsrf, dbOf, ANON_COOKIE } from '../middleware/context.ts';
import { participationSchema } from '../../../../packages/shared/schemas.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { acceptParticipation } from '../services/participation.ts';
import { isFlagOn } from '../services/flags.ts';
import { verifyTurnstile } from '../middleware/turnstile.ts';
import { rateLimit, ipHmac, type AuthEnv } from '../services/auth.ts';
import { randomHex, hmacHex } from '../../../../packages/shared/ids.ts';
import { getCookie } from '../utils.ts';
import { COOLDOWN_MS, ANON_COOLDOWN_MS } from '../../../../packages/shared/constants.ts';

export const participationRoutes = new Hono<AppBindings>();

async function rejectAnalytics(db: ReturnType<typeof dbOf>, reason: string, day: string): Promise<void> {
  try {
    await db.prepare(
      `INSERT INTO analytics_counters (metric, reason, metric_day, count) VALUES ('participation_rejected', ?, ?, 1)
       ON CONFLICT(metric, reason, metric_day) DO UPDATE SET count = count + 1`
    ).bind(reason, day).run();
  } catch { /* analytics are best-effort */ }
}

participationRoutes.post('/participations', async (c) => {
  const auth = await resolveAuth(c);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const body = participationSchema.parse(await c.req.json().catch(() => ({})));
  const env = c.env as unknown as AuthEnv;
  const day = new Date(nowMs).toISOString().slice(0, 10);

  try {
    if (auth.user) {
      // Rate limit abusive bursts per account (defence in depth on top of DB cooldown).
      const burst = await rateLimit(db, `participate:user:${auth.user.id}`, 10, 10 * 60_000, nowMs);
      if (!burst.allowed) throw new AppError(429, 'rate_limited', 'Too many requests. Slow down.');
      // Turnstile on participation only if configured (optional for registered users).
      if (c.env.TURNSTILE_SECRET_KEY) {
        const ts = await verifyTurnstile(c.env.TURNSTILE_SECRET_KEY, body.turnstileToken, c.get('ip') || undefined);
        if (!ts.success) throw new AppError(403, 'captcha_failed', 'Bot verification failed');
      }
      const result = await acceptParticipation(db, {
        actor: { kind: 'user', userId: auth.user.id, requestId: c.get('requestId') },
        citySlug: body.citySlug, idempotencyKey: body.idempotencyKey, nowMs,
      });
      return c.json(result, 201);
    }

    // Anonymous flow — disabled by default; requires flag + Turnstile secret configured.
    const anonEnabled = await isFlagOn(db, 'anonymous_participation', false);
    if (!anonEnabled) throw new AppError(403, 'anonymous_disabled', 'Anonymous participation is disabled. Sign in to participate.');
    if (!c.env.TURNSTILE_SECRET_KEY) throw new AppError(503, 'anonymous_disabled', 'Anonymous participation requires Turnstile configuration');
    const ts = await verifyTurnstile(c.env.TURNSTILE_SECRET_KEY, body.turnstileToken, c.get('ip') || undefined);
    if (!ts.success) throw new AppError(403, 'captcha_failed', 'Bot verification failed');

    const cookieHeader = c.req.header('cookie') || null;
    let anonId = getCookie(cookieHeader, ANON_COOKIE);
    let setCookie: string | null = null;
    if (!/^[a-f0-9]{32,64}$/.test(anonId)) {
      anonId = randomHex(24);
      setCookie = serializeCookie(ANON_COOKIE, anonId, { maxAgeSeconds: 180 * 24 * 3600, secure: c.env.APP_ENV === 'production', sameSite: 'Lax' });
    }
    const anonHmac = await hmacHex(`${env.SESSION_SECRET}:anon`, anonId);
    // IP-derived keyed HMAC rate limit (rotatable secret; never stores raw IP).
    const ipKey = await ipHmac(env, c.get('ip') || 'unknown');
    const ipLimit = await rateLimit(db, `participate:anon-ip:${ipKey}`, 6, 24 * 3600_000, nowMs);
    if (!ipLimit.allowed) throw new AppError(429, 'rate_limited', 'Too many anonymous participations from this network');

    const result = await acceptParticipation(db, {
      actor: { kind: 'anonymous', anonSessionHmac: anonHmac, requestId: c.get('requestId') },
      citySlug: body.citySlug, idempotencyKey: body.idempotencyKey, nowMs,
    });
    const headers = new Headers({ 'content-type': 'application/json' });
    if (setCookie) headers.append('set-cookie', setCookie);
    return new Response(JSON.stringify({ ...result, anonymous: true }), { status: 201, headers });
  } catch (err) {
    if (err instanceof AppError) {
      if (err.code === 'cooldown_active' || err.code === 'rate_limited') await rejectAnalytics(db, err.code, day);
      const retryAfter = err.details?.remainingSeconds ?? (err.code === 'rate_limited' ? 60 : undefined);
      const headers: Record<string, string> = {};
      if (retryAfter != null) headers['retry-after'] = String(Math.min(86400, Math.max(1, Number(retryAfter))));
      return c.json({
        error: { code: err.code, message: err.message, ...(err.details ? { details: err.details } : {}) },
        ...(err.details ?? {}),
      }, err.status as 400, headers);
    }
    throw err;
  }
});

participationRoutes.get('/participations/me', async (c) => {
  const auth = await resolveAuth(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  if (!auth.user) throw new AppError(401, 'unauthorized', 'Authentication required');
  const limit = Math.min(100, Math.max(1, Number(c.req.query('limit') || '50')));
  const page = Math.max(1, Number(c.req.query('page') || '1'));
  const offset = (page - 1) * limit;
  const rows = await db.prepare(
    `SELECT e.id, e.accepted_at, e.city_id, c.slug AS city_slug, c.name AS city_name, c.name_fa AS city_name_fa,
            co.slug AS country_slug, co.name_en AS country_name, co.flag_emoji AS country_flag,
            e.team_id, t.slug AS team_slug, t.name AS team_name
       FROM participation_events e
       JOIN cities c ON c.id = e.city_id JOIN countries co ON co.id = e.country_id
       LEFT JOIN teams t ON t.id = e.team_id
      WHERE e.actor_kind = 'user' AND e.user_id = ?
      ORDER BY e.accepted_at DESC LIMIT ? OFFSET ?`
  ).bind(auth.user.id, limit, offset).all<Record<string, unknown>>();
  const total = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events WHERE actor_kind='user' AND user_id = ?`).bind(auth.user.id).first<{ c: number }>();
  const last = await db.prepare(`SELECT MAX(accepted_at) AS t FROM participation_events WHERE actor_kind='user' AND user_id = ?`).bind(auth.user.id).first<{ t: number | null }>();
  const nextEligibleAt = last?.t != null ? last.t + COOLDOWN_MS : null;
  return c.json({
    events: rows.results,
    page, limit, total: total?.c ?? 0,
    nextEligibleAt,
    remainingSeconds: nextEligibleAt != null ? Math.max(0, Math.ceil((nextEligibleAt - nowMs) / 1000)) : 0,
    cooldownSeconds: COOLDOWN_MS / 1000,
    anonymousCooldownSeconds: ANON_COOLDOWN_MS / 1000,
  });
});

/** Anonymous session bootstrap (only when enabled). */
participationRoutes.post('/anonymous/session', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const anonEnabled = await isFlagOn(db, 'anonymous_participation', false);
  if (!anonEnabled) throw new AppError(403, 'anonymous_disabled', 'Anonymous participation is disabled');
  if (!c.env.TURNSTILE_SECRET_KEY) throw new AppError(503, 'anonymous_disabled', 'Turnstile is not configured');
  const body = await c.req.json().catch(() => ({})) as { turnstileToken?: string };
  const ts = await verifyTurnstile(c.env.TURNSTILE_SECRET_KEY, body.turnstileToken, c.get('ip') || undefined);
  if (!ts.success) throw new AppError(403, 'captcha_failed', 'Bot verification failed');
  const ipKey = await ipHmac(c.env as unknown as AuthEnv, c.get('ip') || 'unknown');
  const lim = await rateLimit(db, `anon-session:ip:${ipKey}`, 10, 3600_000, nowMs);
  if (!lim.allowed) throw new AppError(429, 'rate_limited', 'Too many sessions');
  const anonId = randomHex(24);
  const cookie = serializeCookie(ANON_COOKIE, anonId, { maxAgeSeconds: 180 * 24 * 3600, secure: c.env.APP_ENV === 'production', sameSite: 'Lax' });
  const headers = new Headers({ 'content-type': 'application/json' });
  headers.append('set-cookie', cookie);
  return new Response(JSON.stringify({ ok: true }), { status: 200, headers });
});
