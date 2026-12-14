// Shared helpers of the AMIN RACING 3D service.
export const enc = new TextEncoder();
// ------------------------------------------------------------------ helpers
export const json = (data, status = 200, extra = {}) =>
  new Response(JSON.stringify(data), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', ...extra },
  });

export async function sha256Hex(s) {
  const d = await crypto.subtle.digest('SHA-256', enc.encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, '0')).join('');
}
export function randomToken(bytes = 32) {
  const b = new Uint8Array(bytes);
  crypto.getRandomValues(b);
  return btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
export function safeEqual(a, b) {
  const x = enc.encode(a), y = enc.encode(b);
  if (x.length !== y.length) return false;
  if (crypto.subtle.timingSafeEqual) return crypto.subtle.timingSafeEqual(x, y);
  let r = 0;
  for (let i = 0; i < x.length; i++) r |= x[i] ^ y[i];
  return r === 0;
}
export const clientIp = (req) => req.headers.get('cf-connecting-ip') || '0.0.0.0';
export const ipHash = async (req) => (await sha256Hex('ip:' + clientIp(req))).slice(0, 16);

export async function readJson(req, limit = 256 * 1024) {
  const len = Number(req.headers.get('content-length') || 0);
  if (len > limit) throw new HttpError(413, 'TOO_LARGE', 'request too large');
  const text = await req.text();
  if (text.length > limit) throw new HttpError(413, 'TOO_LARGE', 'request too large');
  try { return text ? JSON.parse(text) : {}; } catch { throw new HttpError(400, 'BAD_JSON', 'invalid JSON'); }
}
export class HttpError extends Error {
  constructor(status, code, message) { super(message); this.status = status; this.code = code; }
}

/** fixed-window counter; returns the count in the current window (after incrementing) */
export async function hit(env, bucket, windowMs, now = Date.now()) {
  const row = await env.DB.prepare(
    `INSERT INTO rate_limits (bucket, count, window_end) VALUES (?1, 1, ?2)
     ON CONFLICT(bucket) DO UPDATE SET
       count = CASE WHEN window_end < ?3 THEN 1 ELSE count + 1 END,
       window_end = CASE WHEN window_end < ?3 THEN ?2 ELSE window_end END
     RETURNING count`).bind(bucket, now + windowMs, now).first();
  return row ? row.count : 1;
}
export async function peek(env, bucket, now = Date.now()) {
  const row = await env.DB.prepare('SELECT count, window_end FROM rate_limits WHERE bucket = ?').bind(bucket).first();
  return row && row.window_end >= now ? row.count : 0;
}

export function parseTime(v, name) {
  if (v === null || v === undefined || v === '') return null;
  const t = typeof v === 'number' ? v : Date.parse(v);
  if (!Number.isFinite(t) || t < 0) throw new HttpError(400, 'BAD_FIELD', `${name} is not a valid date`);
  return Math.floor(t);
}
export const str = (v, max) => (typeof v === 'string' ? v.trim().slice(0, max) : '');

