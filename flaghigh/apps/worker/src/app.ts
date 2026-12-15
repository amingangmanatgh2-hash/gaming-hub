/**
 * FlagHigh Worker — Hono application.
 *
 * Wires API routes, media serving, security headers, request IDs, structured
 * privacy-conscious logging, and the static-assets fallback for the SPA.
 */
import { Hono } from 'hono';
import type { AppBindings, Env } from './utils.ts';
import { requestId } from './utils.ts';
import { AppError } from '../../../packages/shared/errors.ts';
import { authRoutes } from './routes/auth.ts';
import { geoRoutes } from './routes/geography.ts';
import { participationRoutes } from './routes/participation.ts';
import { teamRoutes } from './routes/teams.ts';
import { challengeRoutes } from './routes/challenges.ts';
import { adminRoutes } from './routes/admin.ts';
import { uploadRoutes } from './routes/uploads.ts';
import { sweepChallenges } from './services/challenges.ts';
import { reconcile } from './services/reconcile.ts';
import { cleanupRateLimits, ipHmac, type AuthEnv } from './services/auth.ts';
import type { D1Database } from './db/adapter.ts';

export const app = new Hono<AppBindings>();

const SECURITY_HEADERS: Record<string, string> = {
  'x-content-type-options': 'nosniff',
  'referrer-policy': 'strict-origin-when-cross-origin',
  'x-frame-options': 'DENY',
  'permissions-policy': 'camera=(), microphone=(), geolocation=(), payment=()',
  'cross-origin-opener-policy': 'same-origin',
  'cross-origin-resource-policy': 'same-origin',
};

app.use('*', async (c, next) => {
  c.set('requestId', requestId());
  c.set('nowMs', Date.now());
  c.set('ip', c.req.header('cf-connecting-ip') || c.req.header('x-forwarded-for')?.split(',')[0]?.trim() || '');
  c.set('userAgent', c.req.header('user-agent') || '');
  // Keyed HMAC of the IP for abuse controls (never stores the raw address).
  const ipVal = c.get('ip');
  c.set('ipHmac', ipVal ? await ipHmac(c.env as unknown as AuthEnv, ipVal) : '');

  await next();

  for (const [k, v] of Object.entries(SECURITY_HEADERS)) {
    if (!c.res.headers.has(k)) c.res.headers.set(k, v);
  }
  c.res.headers.set('x-request-id', c.get('requestId'));
  if (c.req.path.startsWith('/api/')) {
    c.res.headers.set('cache-control', 'no-store');
  }
  // Structured, privacy-conscious access log (no cookies, no tokens, no emails).
  const ms = Date.now() - c.get('nowMs');
  console.log(JSON.stringify({
    t: new Date().toISOString(), rid: c.get('requestId'), method: c.req.method, path: c.req.path,
    status: c.res.status, ms, cfCountry: c.req.header('cf-ipcountry') || undefined,
  }));
});

app.onError((err, c) => {
  if (err instanceof AppError) {
    return c.json({
      error: { code: err.code, message: err.message, ...(err.details ? { details: err.details } : {}) },
      requestId: c.get('requestId'),
    }, err.status as 400);
  }
  // Zod validation errors
  const name = (err as { name?: string })?.name;
  if (name === 'ZodError') {
    const issues = (err as unknown as { issues?: { path: (string | number)[]; message: string; code: string }[] }).issues || [];
    return c.json({
      error: { code: 'validation_error', message: 'Invalid request', details: { fields: issues.map((i) => ({ path: i.path.join('.'), message: i.message, code: i.code })) } },
      requestId: c.get('requestId'),
    }, 400);
  }
  console.error(JSON.stringify({ t: new Date().toISOString(), rid: c.get('requestId'), error: String((err as Error)?.message || err), path: c.req.path }));
  return c.json({ error: { code: 'server_error', message: 'Unexpected server error' }, requestId: c.get('requestId') }, 500);
});

app.notFound((c) => {
  if (c.req.path.startsWith('/api/')) {
    return c.json({ error: { code: 'not_found', message: 'Endpoint not found' }, requestId: c.get('requestId') }, 404);
  }
  return c.text('Not Found', 404);
});

/* ------------------------------ API v1 ----------------------------------- */
const api = new Hono<AppBindings>();
api.get('/health', async (c) => {
  const db = c.env.DB as unknown as D1Database;
  try {
    await db.prepare('SELECT 1 AS ok').first();
    return c.json({ status: 'ok', time: new Date(c.get('nowMs')).toISOString(), version: 1 });
  } catch {
    return c.json({ status: 'degraded', time: new Date(c.get('nowMs')).toISOString() }, 503);
  }
});
api.get('/ready', async (c) => {
  const db = c.env.DB as unknown as D1Database;
  const row = await db.prepare(`SELECT COUNT(*) AS c FROM countries`).first<{ c: number }>();
  const ok = (row?.c ?? 0) > 0;
  return c.json({ status: ok ? 'ready' : 'not_ready', countries: row?.c ?? 0, anonymousEnabled: false, turnstileConfigured: !!c.env.TURNSTILE_SECRET_KEY, emailMode: c.env.EMAIL_MODE || (c.env.RESEND_API_KEY ? 'resend' : 'dev') }, ok ? 200 : 503);
});
/** Public runtime config for the SPA (never contains secrets). */
api.get('/config', async (c) => {
  const db = c.env.DB as unknown as D1Database;
  let anonymousEnabled = false;
  try {
    const row = await db.prepare(`SELECT value FROM feature_flags WHERE key = 'anonymous_participation'`).first<{ value: string }>();
    anonymousEnabled = row?.value === 'true';
  } catch { /* table may not exist yet */ }
  let demoSeed = false;
  try {
    const meta = await db.prepare(`SELECT value FROM schema_meta WHERE key = 'demo_seed'`).first<{ value: string }>();
    demoSeed = !!meta;
  } catch { /* not migrated yet */ }
  return c.json({
    appEnv: c.env.APP_ENV || 'development',
    demoSeed,
    turnstileSiteKey: c.env.TURNSTILE_SITE_KEY || '',
    turnstileConfigured: !!c.env.TURNSTILE_SECRET_KEY,
    anonymousEnabled,
    emailMode: c.env.EMAIL_MODE || (c.env.RESEND_API_KEY ? 'resend' : 'dev'),
    locales: ['fa', 'en', 'ar', 'es', 'fr', 'de', 'pt', 'tr', 'hi', 'zh', 'ja', 'ru'],
  });
});
api.route('/', authRoutes);
api.route('/', geoRoutes);
api.route('/', participationRoutes);
api.route('/', teamRoutes);
api.route('/', challengeRoutes);
api.route('/', uploadRoutes);
api.route('/', adminRoutes);
app.route('/api/v1', api);

/* ------------------------------ Media ------------------------------------ */
app.get('/media/:key{.+}', async (c) => {
  const db = c.env.DB as unknown as D1Database;
  const key = c.req.param('key');
  if (!/^u\/(avatar|team_logo)\/[a-f0-9]{32}\.(png|jpg|webp)$/.test(key)) return c.text('Not Found', 404);
  const up = await db.prepare(`SELECT id, mime, status FROM uploads WHERE object_key = ?`).bind(key).first<{ id: number; mime: string; status: string }>();
  if (!up || up.status !== 'approved') return c.text('Not Found', 404);
  const r2 = (c.env as unknown as { UPLOADS?: R2Bucket }).UPLOADS;
  let body: ArrayBuffer | Uint8Array | null = null;
  if (r2) {
    const obj = await r2.get(key);
    if (obj) body = await obj.arrayBuffer();
  }
  if (!body) {
    const blob = await db.prepare(`SELECT data FROM upload_blobs WHERE upload_id = ?`).bind(up.id).first<{ data: string }>();
    if (!blob) return c.text('Not Found', 404);
    const bin = atob(blob.data);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    body = bytes;
  }
  return new Response(body as BodyInit, {
    status: 200,
    headers: {
      'content-type': up.mime,
      'cache-control': 'public, max-age=86400, immutable',
      'x-content-type-options': 'nosniff',
      'content-security-policy': "default-src 'none'; sandbox",
    },
  });
});

/* ------------------------------ Scheduled --------------------------------- */
export async function runScheduled(env: Env, nowMs = Date.now()): Promise<void> {
  const db = env.DB as unknown as D1Database;
  try { await sweepChallenges(db, nowMs); } catch (e) { console.error('sweepChallenges failed', String(e)); }
  try { await cleanupRateLimits(db, nowMs); } catch { /* best effort */ }
  try { await reconcile(db, { repair: true, nowMs }); } catch (e) { console.error('reconcile failed', String(e)); }
}
