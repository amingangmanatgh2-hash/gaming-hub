/**
 * Auth + account routes:
 *   POST /api/v1/auth/start
 *   POST /api/v1/auth/verify
 *   POST /api/v1/auth/logout
 *   GET  /api/v1/me
 *   PATCH /api/v1/me
 *   GET  /api/v1/users/:username
 *   GET  /api/v1/users/:username/badges
 */
import { Hono } from 'hono';
import type { AppBindings } from '../utils.ts';
import { serializeCookie } from '../utils.ts';
import {
  SESSION_COOKIE, CSRF_COOKIE, CSRF_HEADER, resolveAuth, assertSameOriginAndCsrf, requireUser, dbOf,
} from '../middleware/context.ts';
import { authStartSchema, authVerifySchema, profilePatchSchema } from '../../../../packages/shared/schemas.ts';
import { SESSION_TTL_MS } from '../../../../packages/shared/constants.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { startOtp, verifyOtp, revokeSession, createSession, type AuthEnv } from '../services/auth.ts';
import { verifyTurnstile } from '../middleware/turnstile.ts';
import { getPublicProfile, requirePublicProfile, listCountries } from '../services/queries.ts';
import { listUserInvitations, currentMembership } from '../services/teams.ts';
import { randomHex } from '../../../../packages/shared/ids.ts';

export const authRoutes = new Hono<AppBindings>();

function secureCookie(c: { env: { APP_ENV?: string }; req: { url: string } }): boolean {
  if (c.env.APP_ENV === 'production') return true;
  try { return new URL(c.req.url).protocol === 'https:'; } catch { return false; }
}

authRoutes.post('/auth/start', async (c) => {
  const nowMs = c.get('nowMs');
  const body = authStartSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  // Turnstile is enforced whenever configured.
  const ts = await verifyTurnstile(c.env.TURNSTILE_SECRET_KEY, body.turnstileToken, c.get('ip') || undefined);
  if (ts.configured && !ts.success) throw new AppError(403, 'captcha_failed', 'Bot verification failed');
  // Same-origin check via Origin header (no CSRF cookie exists before login).
  const origin = c.req.header('origin');
  const selfOrigin = new URL(c.req.url).origin;
  if (origin && origin !== selfOrigin && origin !== c.env.APP_BASE_URL) throw new AppError(403, 'forbidden', 'Cross-origin request rejected');
  const result = await startOtp(db, c.env as unknown as AuthEnv, {
    email: body.email, purpose: 'login', nowMs, ipHmac: c.get('ipHmac') || '',
  });
  return c.json({ ok: true, ...result });
});

authRoutes.post('/auth/verify', async (c) => {
  const nowMs = c.get('nowMs');
  const body = authVerifySchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const origin = c.req.header('origin');
  const selfOrigin = new URL(c.req.url).origin;
  if (origin && origin !== selfOrigin && origin !== c.env.APP_BASE_URL) throw new AppError(403, 'forbidden', 'Cross-origin request rejected');
  const result = await verifyOtp(db, c.env as unknown as AuthEnv, {
    email: body.email, code: body.code, username: body.username, displayName: body.displayName,
    locale: body.locale, nowMs, ipHmac: c.get('ipHmac') || '', userAgent: c.req.header('user-agent') || '',
  });
  const secure = secureCookie(c);
  const maxAge = Math.floor(SESSION_TTL_MS / 1000);
  const csrf = randomHex(24);
  const headers = new Headers({ 'content-type': 'application/json' });
  headers.append('set-cookie', serializeCookie(SESSION_COOKIE, result.sessionToken, { maxAgeSeconds: maxAge, secure, sameSite: 'Lax' }));
  headers.append('set-cookie', serializeCookie(CSRF_COOKIE, csrf, { maxAgeSeconds: maxAge, httpOnly: false, secure, sameSite: 'Lax' }));
  return new Response(JSON.stringify({
    ok: true,
    user: {
      id: result.user.id, username: result.user.username, email: result.user.email,
      display_name: result.user.display_name, locale: result.user.locale, is_admin: !!result.user.is_admin,
      email_verified: !!result.user.email_verified,
    },
    isNewUser: result.isNewUser,
    csrf,
  }), { status: 200, headers });
});

authRoutes.post('/auth/logout', async (c) => {
  const auth = await resolveAuth(c);
  const origin = c.req.header('origin');
  const selfOrigin = new URL(c.req.url).origin;
  if (origin && origin !== selfOrigin && origin !== c.env.APP_BASE_URL) throw new AppError(403, 'forbidden', 'Cross-origin request rejected');
  // CSRF check if a session exists
  if (auth.csrfToken) {
    const headerToken = c.req.header(CSRF_HEADER);
    if (!headerToken || headerToken !== auth.csrfToken) throw new AppError(403, 'csrf_failed', 'Missing or invalid CSRF token');
  }
  if (auth.sessionToken) await revokeSession(dbOf(c), c.env as unknown as AuthEnv, auth.sessionToken, c.get('nowMs'));
  const secure = secureCookie(c);
  const headers = new Headers({ 'content-type': 'application/json' });
  headers.append('set-cookie', serializeCookie(SESSION_COOKIE, '', { maxAgeSeconds: 0, secure }));
  headers.append('set-cookie', serializeCookie(CSRF_COOKIE, '', { maxAgeSeconds: 0, httpOnly: false, secure }));
  return new Response(JSON.stringify({ ok: true }), { status: 200, headers });
});

authRoutes.get('/me', async (c) => {
  const auth = await resolveAuth(c);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  if (!auth.user) {
    const headers = new Headers({ 'content-type': 'application/json' });
    let csrf = auth.csrfToken || null;
    if (!csrf) {
      csrf = randomHex(24);
      headers.append('set-cookie', serializeCookie(CSRF_COOKIE, csrf, { maxAgeSeconds: 7 * 24 * 3600, httpOnly: false, secure: secureCookie(c), sameSite: 'Lax' }));
    }
    return new Response(JSON.stringify({
      authenticated: false,
      csrf,
      anonymousEnabled: await (await import('../services/flags.ts')).isFlagOn(db, 'anonymous_participation', false),
    }), { status: 200, headers });
  }
  const u = auth.user;
  const userRow = await db.prepare(
    `SELECT u.id, u.username, u.email, u.email_verified, u.display_name, u.bio, u.locale, u.is_public, u.show_activity,
            u.notify_email, u.is_admin, u.role, u.created_at, u.home_city_id,
            (SELECT slug FROM cities WHERE id = u.home_city_id) AS home_city_slug,
            (SELECT name FROM cities WHERE id = u.home_city_id) AS home_city_name,
            COALESCE(us.score, 0) AS score, us.last_event_at,
            (SELECT object_key FROM uploads WHERE id = u.avatar_upload_id AND status='approved') AS avatar_key
       FROM users u LEFT JOIN user_stats us ON us.user_id = u.id WHERE u.id = ?`
  ).bind(u.id).first<Record<string, unknown>>();
  const lastEvent = await db.prepare(
    `SELECT MAX(accepted_at) AS t FROM participation_events WHERE actor_kind='user' AND user_id = ?`
  ).bind(u.id).first<{ t: number | null }>();
  const cooldownMs = 4 * 3600 * 1000;
  const lastAt = lastEvent?.t ?? null;
  const nextEligibleAt = lastAt != null ? lastAt + cooldownMs : null;
  const team = await currentMembership(db, u.id);
  const invitations = await listUserInvitations(db, u.id, nowMs);
  const badges = await db.prepare(
    `SELECT b.code, b.name_en, b.name_fa, b.icon, ub.awarded_at FROM user_badges ub JOIN badges b ON b.id = ub.badge_id WHERE ub.user_id = ? ORDER BY ub.awarded_at DESC`
  ).bind(u.id).all<Record<string, unknown>>();
  const csrf = auth.csrfToken || null;
  const headers = new Headers({ 'content-type': 'application/json' });
  if (!auth.csrfToken) {
    // ensure a CSRF cookie exists for the authenticated session (e.g., after cookie expiry edge case)
    const newCsrf = randomHex(24);
    headers.append('set-cookie', serializeCookie(CSRF_COOKIE, newCsrf, { maxAgeSeconds: Math.floor(SESSION_TTL_MS / 1000), httpOnly: false, secure: secureCookie(c) }));
  }
  return new Response(JSON.stringify({
    authenticated: true,
    csrf,
    anonymousEnabled: await (await import('../services/flags.ts')).isFlagOn(db, 'anonymous_participation', false),
    user: {
      id: userRow?.id, username: userRow?.username, email: userRow?.email,
      email_verified: !!userRow?.email_verified, display_name: userRow?.display_name, bio: userRow?.bio,
      locale: userRow?.locale, is_public: !!userRow?.is_public, show_activity: !!userRow?.show_activity,
      notify_email: !!userRow?.notify_email, is_admin: !!userRow?.is_admin, role: userRow?.role,
      created_at: userRow?.created_at,
      home_city_slug: userRow?.home_city_slug ?? null, home_city_name: userRow?.home_city_name ?? null,
      score: userRow?.score ?? 0, last_event_at: lastAt,
      next_eligible_at: nextEligibleAt,
      remaining_seconds: nextEligibleAt != null ? Math.max(0, Math.ceil((nextEligibleAt - nowMs) / 1000)) : 0,
      avatar_url: userRow?.avatar_key ? `/media/${String(userRow.avatar_key)}` : null,
      team: team ? { slug: team.slug, name: team.name, role: team.role, joined_at: team.joined_at } : null,
      invitations: invitations.map((i) => ({ id: i.id, team_slug: i.team_slug, team_name: i.team_name, role: i.role, expires_at: i.expires_at })),
      badges: badges.results,
    },
  }), { status: 200, headers });
});

authRoutes.patch('/me', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const body = profilePatchSchema.parse(await c.req.json().catch(() => ({})));
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const sets: string[] = []; const params: unknown[] = [];
  if (body.displayName !== undefined) { sets.push('display_name = ?'); params.push(body.displayName); }
  if (body.bio !== undefined) { sets.push('bio = ?'); params.push(body.bio); }
  if (body.locale !== undefined) { sets.push('locale = ?'); params.push(body.locale); }
  if (body.isPublic !== undefined) { sets.push('is_public = ?'); params.push(body.isPublic ? 1 : 0); }
  if (body.showActivity !== undefined) { sets.push('show_activity = ?'); params.push(body.showActivity ? 1 : 0); }
  if (body.notifyEmail !== undefined) { sets.push('notify_email = ?'); params.push(body.notifyEmail ? 1 : 0); }
  if (body.homeCitySlug !== undefined) {
    let cityId: number | null = null;
    if (body.homeCitySlug) {
      const city = await db.prepare(`SELECT id FROM cities WHERE slug = ? AND enabled = 1 AND merged_into_id IS NULL`).bind(body.homeCitySlug).first<{ id: number }>();
      if (!city) throw new AppError(400, 'validation_error', 'Unknown city');
      cityId = city.id;
    }
    sets.push('home_city_id = ?'); params.push(cityId);
  }
  if (body.avatarUploadId !== undefined) {
    if (body.avatarUploadId != null) {
      const up = await db.prepare(`SELECT id, owner_id, status, kind FROM uploads WHERE id = ?`).bind(body.avatarUploadId).first<{ id: number; owner_id: number; status: string; kind: string }>();
      if (!up || up.status !== 'approved' || up.kind !== 'avatar') throw new AppError(400, 'validation_error', 'Invalid avatar upload');
      if (up.owner_id !== user.id) throw new AppError(403, 'forbidden', 'You can only use your own uploads');
    }
    sets.push('avatar_upload_id = ?'); params.push(body.avatarUploadId);
  }
  if (!sets.length) return c.json({ ok: true, unchanged: true });
  sets.push('updated_at = ?'); params.push(nowMs, user.id);
  await db.prepare(`UPDATE users SET ${sets.join(', ')} WHERE id = ?`).bind(...params).run();
  return c.json({ ok: true });
});

authRoutes.get('/users/:username', async (c) => {
  const db = dbOf(c);
  const username = c.req.param('username').toLowerCase();
  if (!/^[a-z0-9_]{3,24}$/.test(username)) throw new AppError(404, 'not_found', 'User not found');
  const profile = await requirePublicProfile(db, username);
  return c.json(profile);
});

authRoutes.get('/users/:username/badges', async (c) => {
  const db = dbOf(c);
  const username = c.req.param('username').toLowerCase();
  const profile = await getPublicProfile(db, username);
  if (!profile) throw new AppError(404, 'not_found', 'User not found');
  if (!profile.is_public) return c.json({ badges: [] });
  return c.json({ badges: profile.badges });
});

authRoutes.get('/geo/countries', async (c) => {
  const db = dbOf(c);
  return c.json({ countries: await listCountries(db) });
});
