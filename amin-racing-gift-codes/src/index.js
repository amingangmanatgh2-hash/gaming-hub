// AMIN RACING 3D – online gift codes (Cloudflare Worker + D1).
//
// Player API (used by the game, JSON):
//   POST /v1/register                       -> { playerId, token }   (anonymous, authenticated identity)
//   POST /v1/redeem   {code}  Idempotency-Key -> rewards decided by the server
//   GET  /v1/history                        -> the player's redemptions
// Admin dashboard: GET /admin  (password login, session cookie, audit log)
// Nothing here exposes the list of codes to players.

import { CATALOG, RewardError, validateRewards, resolveRewards, describeReward } from './rewards.js';
import { canonical, displayForm, validManual, randomCode } from './codes.js';
import ADMIN_HTML from './admin.html';

const VERSION = '1.0.0';
const SESSION_MS = 12 * 3600 * 1000;
const enc = new TextEncoder();

// ------------------------------------------------------------------ helpers
const json = (data, status = 200, extra = {}) =>
  new Response(JSON.stringify(data), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', ...extra },
  });

async function sha256Hex(s) {
  const d = await crypto.subtle.digest('SHA-256', enc.encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, '0')).join('');
}
function randomToken(bytes = 32) {
  const b = new Uint8Array(bytes);
  crypto.getRandomValues(b);
  return btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function safeEqual(a, b) {
  const x = enc.encode(a), y = enc.encode(b);
  if (x.length !== y.length) return false;
  if (crypto.subtle.timingSafeEqual) return crypto.subtle.timingSafeEqual(x, y);
  let r = 0;
  for (let i = 0; i < x.length; i++) r |= x[i] ^ y[i];
  return r === 0;
}
const clientIp = (req) => req.headers.get('cf-connecting-ip') || '0.0.0.0';
const ipHash = async (req) => (await sha256Hex('ip:' + clientIp(req))).slice(0, 16);

async function readJson(req, limit = 256 * 1024) {
  const len = Number(req.headers.get('content-length') || 0);
  if (len > limit) throw new HttpError(413, 'TOO_LARGE', 'request too large');
  const text = await req.text();
  if (text.length > limit) throw new HttpError(413, 'TOO_LARGE', 'request too large');
  try { return text ? JSON.parse(text) : {}; } catch { throw new HttpError(400, 'BAD_JSON', 'invalid JSON'); }
}
class HttpError extends Error {
  constructor(status, code, message) { super(message); this.status = status; this.code = code; }
}

/** fixed-window counter; returns the count in the current window (after incrementing) */
async function hit(env, bucket, windowMs, now = Date.now()) {
  const row = await env.DB.prepare(
    `INSERT INTO rate_limits (bucket, count, window_end) VALUES (?1, 1, ?2)
     ON CONFLICT(bucket) DO UPDATE SET
       count = CASE WHEN window_end < ?3 THEN 1 ELSE count + 1 END,
       window_end = CASE WHEN window_end < ?3 THEN ?2 ELSE window_end END
     RETURNING count`).bind(bucket, now + windowMs, now).first();
  return row ? row.count : 1;
}
async function peek(env, bucket, now = Date.now()) {
  const row = await env.DB.prepare('SELECT count, window_end FROM rate_limits WHERE bucket = ?').bind(bucket).first();
  return row && row.window_end >= now ? row.count : 0;
}

function parseTime(v, name) {
  if (v === null || v === undefined || v === '') return null;
  const t = typeof v === 'number' ? v : Date.parse(v);
  if (!Number.isFinite(t) || t < 0) throw new HttpError(400, 'BAD_FIELD', `${name} is not a valid date`);
  return Math.floor(t);
}
const str = (v, max) => (typeof v === 'string' ? v.trim().slice(0, max) : '');

// ------------------------------------------------------------------ player API
const PLAYER_ERRORS = {
  INVALID: [404, 'این کد معتبر نیست.', 'This code is not valid.'],
  EXPIRED: [410, 'مهلت استفاده از این کد تمام شده است.', 'This code has expired.'],
  NOT_STARTED: [409, 'این کد هنوز فعال نشده است.', 'This code is not active yet.'],
  ALREADY_REDEEMED: [409, 'این کد را قبلاً استفاده کرده‌ای.', 'You have already redeemed this code.'],
  DISABLED: [410, 'این کد غیرفعال شده است.', 'This code has been disabled.'],
  MAX_USES: [410, 'ظرفیت استفاده از این کد تمام شده است.', 'This code has reached its maximum number of uses.'],
  NOT_ALLOWED: [403, 'این کد برای حساب شما نیست.', 'This code is not for your account.'],
  RATE_LIMITED: [429, 'تلاش‌های زیادی انجام شد؛ چند دقیقه بعد دوباره امتحان کن.', 'Too many attempts; try again in a few minutes.'],
  AUTH: [401, 'شناسهٔ بازیکن نامعتبر است.', 'Invalid player identity.'],
  BANNED: [403, 'این حساب مسدود است.', 'This account is blocked.'],
  IDEMPOTENCY_CONFLICT: [409, 'درخواست تکراری نامعتبر.', 'Conflicting repeated request.'],
};
const playerError = (code) => {
  const [status, fa, en] = PLAYER_ERRORS[code] || [400, 'خطا', 'Error'];
  return json({ ok: false, error: code, message_fa: fa, message_en: en }, status);
};

async function authPlayer(req, env) {
  const h = req.headers.get('authorization') || '';
  const m = /^Bearer (p_[A-Za-z0-9]{16,40})\.([A-Za-z0-9_-]{30,80})$/.exec(h);
  if (!m) return null;
  const row = await env.DB.prepare('SELECT id, token_hash, banned FROM players WHERE id = ?').bind(m[1]).first();
  if (!row) return null;
  if (!safeEqual(row.token_hash, await sha256Hex(m[2]))) return null;
  return row;
}

async function register(req, env) {
  const ih = await ipHash(req);
  if ((await hit(env, 'reg:' + ih, 3600_000)) > 20) return playerError('RATE_LIMITED');
  const body = await readJson(req, 4096);
  if (body.app && body.app !== 'com.amin.racing3d' && body.app !== 'com.amin.racing3d.debug') throw new HttpError(400, 'BAD_APP', 'unknown app');
  const id = 'p_' + randomCode(5).replace(/-/g, '').toLowerCase();
  const token = randomToken(32);
  const now = Date.now();
  await env.DB.prepare('INSERT INTO players (id, token_hash, created_at, last_seen, app_version) VALUES (?, ?, ?, ?, ?)')
    .bind(id, await sha256Hex(token), now, now, Number.isInteger(body.versionCode) ? body.versionCode : 0).run();
  return json({ ok: true, playerId: id, token });
}

/** Why a code cannot be redeemed by this player right now (null = it can). */
async function denyReason(env, code, playerId, now) {
  if (!code) return 'INVALID';
  if (code.status !== 'active') return 'DISABLED';
  if (code.starts_at && code.starts_at > now) return 'NOT_STARTED';
  if (code.expires_at && code.expires_at <= now) return 'EXPIRED';
  if (code.player_restriction && code.player_restriction !== playerId) return 'NOT_ALLOWED';
  if (code.one_per_player) {
    const r = await env.DB.prepare('SELECT 1 FROM redemptions WHERE code_id = ? AND player_id = ? LIMIT 1').bind(code.id, playerId).first();
    if (r) return 'ALREADY_REDEEMED';
  }
  if (code.max_uses !== null && code.uses >= code.max_uses) return 'MAX_USES';
  return null;
}

function redemptionResponse(row, replayed) {
  const grants = JSON.parse(row.grants);
  return json({ ok: true, replayed, redemptionId: row.id, code: row.code_display, at: row.created_at, grants });
}

async function redeem(req, env) {
  const player = await authPlayer(req, env);
  if (!player) return playerError('AUTH');
  if (player.banned) return playerError('BANNED');
  const idem = req.headers.get('idempotency-key') || '';
  if (!/^[A-Za-z0-9-]{8,64}$/.test(idem)) throw new HttpError(400, 'BAD_IDEMPOTENCY_KEY', 'Idempotency-Key header (8-64 chars) is required');
  const body = await readJson(req, 4096);
  const canon = canonical(body.code);
  const now = Date.now();
  const ih = await ipHash(req);

  // a retried request (same key) returns the stored result instead of redeeming twice
  const prev = await env.DB.prepare('SELECT r.*, c.canonical AS canon FROM redemptions r LEFT JOIN codes c ON c.id = r.code_id WHERE r.player_id = ? AND r.idem_key = ?')
    .bind(player.id, idem).first();
  if (prev) return prev.canon === canon || canonical(prev.code_display) === canon ? redemptionResponse(prev, true) : playerError('IDEMPOTENCY_CONFLICT');

  // brute-force protection: failed attempts per player and per IP
  if ((await peek(env, 'fail:p:' + player.id, now)) >= 10 || (await peek(env, 'fail:ip:' + ih, now)) >= 40) return playerError('RATE_LIMITED');
  if ((await hit(env, 'try:p:' + player.id, 600_000, now)) > 60) return playerError('RATE_LIMITED');
  const failed = async (reason) => {
    if (reason === 'INVALID') { await hit(env, 'fail:p:' + player.id, 600_000, now); await hit(env, 'fail:ip:' + ih, 600_000, now); }
    return playerError(reason);
  };
  if (canon.length < 4 || canon.length > 32) return failed('INVALID');

  const code = await env.DB.prepare('SELECT * FROM codes WHERE canonical = ?').bind(canon).first();
  const reason = await denyReason(env, code, player.id, now);
  if (reason) return failed(reason);

  const rewards = JSON.parse(code.rewards);
  const grants = resolveRewards(rewards);
  const playerKey = code.one_per_player ? player.id : player.id + ':' + idem;
  // Atomic: a D1 batch is one transaction. The insert only happens when the code is still
  // valid and below its limit; the unique keys stop double redemption under concurrency;
  // `uses` is recomputed from the redemption rows so it can never drift.
  const results = await env.DB.batch([
    env.DB.prepare(
      `INSERT OR IGNORE INTO redemptions (code_id, code_display, player_id, player_key, idem_key, grants, created_at, ip_hash)
       SELECT id, display, ?1, ?2, ?3, ?4, ?5, ?6 FROM codes
       WHERE id = ?7 AND status = 'active'
         AND (expires_at IS NULL OR expires_at > ?5) AND (starts_at IS NULL OR starts_at <= ?5)
         AND (player_restriction IS NULL OR player_restriction = ?1)
         AND (max_uses IS NULL OR (SELECT COUNT(*) FROM redemptions WHERE code_id = ?7) < max_uses)`)
      .bind(player.id, playerKey, idem, JSON.stringify(grants), now, ih, code.id),
    env.DB.prepare('UPDATE codes SET uses = (SELECT COUNT(*) FROM redemptions WHERE code_id = ?1) WHERE id = ?1').bind(code.id),
    env.DB.prepare('UPDATE players SET last_seen = ? WHERE id = ?').bind(now, player.id),
    env.DB.prepare('SELECT * FROM redemptions WHERE player_id = ? AND idem_key = ?').bind(player.id, idem),
  ]);
  const row = results[3].results && results[3].results[0];
  if (row && row.code_id === code.id) return redemptionResponse(row, false);
  // lost a race: report the real reason
  const fresh = await env.DB.prepare('SELECT * FROM codes WHERE id = ?').bind(code.id).first();
  return playerError((await denyReason(env, fresh, player.id, Date.now())) || 'MAX_USES');
}

async function history(req, env) {
  const player = await authPlayer(req, env);
  if (!player) return playerError('AUTH');
  const rows = await env.DB.prepare('SELECT id, code_display, grants, created_at FROM redemptions WHERE player_id = ? ORDER BY created_at DESC LIMIT 100')
    .bind(player.id).all();
  return json({ ok: true, items: rows.results.map((r) => ({ id: r.id, code: r.code_display, at: r.created_at, grants: JSON.parse(r.grants) })) });
}

// ------------------------------------------------------------------ admin
const COOKIE = 'ar_admin';

async function adminSession(req, env) {
  const c = req.headers.get('cookie') || '';
  const m = new RegExp('(?:^|;\\s*)' + COOKIE + '=([A-Za-z0-9_-]{20,100})').exec(c);
  if (!m) return null;
  const row = await env.DB.prepare('SELECT * FROM admin_sessions WHERE token_hash = ?').bind(await sha256Hex(m[1])).first();
  if (!row || row.expires_at < Date.now()) return null;
  return { ...row, raw: m[1] };
}

async function audit(env, req, action, target = '', details = '') {
  await env.DB.prepare('INSERT INTO audit_log (at, actor, action, target, details, ip_hash) VALUES (?, ?, ?, ?, ?, ?)')
    .bind(Date.now(), 'admin', action, String(target).slice(0, 200), typeof details === 'string' ? details.slice(0, 2000) : JSON.stringify(details).slice(0, 2000), await ipHash(req)).run();
}

async function adminLogin(req, env) {
  if (!env.ADMIN_PASSWORD || env.ADMIN_PASSWORD.length < 12) throw new HttpError(503, 'ADMIN_NOT_CONFIGURED', 'Set the ADMIN_PASSWORD secret (12+ characters) first');
  const ih = await ipHash(req);
  if ((await hit(env, 'login:' + ih, 900_000)) > 5) throw new HttpError(429, 'RATE_LIMITED', 'Too many login attempts; wait 15 minutes');
  const body = await readJson(req, 4096);
  const ok = safeEqual(await sha256Hex('pw:' + String(body.password || '')), await sha256Hex('pw:' + env.ADMIN_PASSWORD));
  if (!ok) { await audit(env, req, 'login_failed'); throw new HttpError(401, 'BAD_PASSWORD', 'Wrong password'); }
  const token = randomToken(32);
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare('DELETE FROM admin_sessions WHERE expires_at < ?').bind(now),
    env.DB.prepare('INSERT INTO admin_sessions (token_hash, created_at, expires_at, ip_hash) VALUES (?, ?, ?, ?)').bind(await sha256Hex(token), now, now + SESSION_MS, ih),
  ]);
  await audit(env, req, 'login');
  return json({ ok: true }, 200, { 'set-cookie': `${COOKIE}=${token}; HttpOnly; Secure; SameSite=Strict; Path=/admin; Max-Age=${SESSION_MS / 1000}` });
}

function codeRow(c, now = Date.now()) {
  const state = c.status === 'disabled' ? 'disabled' : c.expires_at && c.expires_at <= now ? 'expired' : c.max_uses !== null && c.uses >= c.max_uses ? 'exhausted' : c.starts_at && c.starts_at > now ? 'scheduled' : 'active';
  const rewards = JSON.parse(c.rewards);
  return {
    code: c.display, canonical: c.canonical, status: c.status, state, rewards,
    summary_fa: rewards.map((r) => describeReward(r, 'fa')).join(' + '),
    summary_en: rewards.map((r) => describeReward(r, 'en')).join(' + '),
    createdAt: c.created_at, updatedAt: c.updated_at, startsAt: c.starts_at, expiresAt: c.expires_at,
    maxUses: c.max_uses, uses: c.uses, remaining: c.max_uses === null ? null : Math.max(0, c.max_uses - c.uses),
    onePerPlayer: !!c.one_per_player, playerRestriction: c.player_restriction, description: c.description, campaign: c.campaign, batch: c.batch_id,
  };
}

/** Common code fields from a create/update body; `partial` keeps missing fields undefined. */
function codeFields(b, partial) {
  const f = {};
  if (!partial || b.rewards !== undefined) {
    try { f.rewards = JSON.stringify(validateRewards(b.rewards)); } catch (e) { throw new HttpError(400, 'BAD_REWARDS', e instanceof RewardError ? e.message : 'invalid rewards'); }
  }
  if (!partial || b.expiresAt !== undefined) f.expires_at = parseTime(b.expiresAt, 'expiresAt');
  if (!partial || b.startsAt !== undefined) f.starts_at = parseTime(b.startsAt, 'startsAt');
  if (!partial || b.maxUses !== undefined) {
    if (b.maxUses === null || b.maxUses === undefined || b.maxUses === '' || b.maxUses === 'unlimited') f.max_uses = null;
    else {
      const n = Number(b.maxUses);
      if (!Number.isInteger(n) || n < 1 || n > 100000000) throw new HttpError(400, 'BAD_FIELD', 'maxUses must be 1..100000000 or null (unlimited)');
      f.max_uses = n;
    }
  }
  if (!partial || b.onePerPlayer !== undefined) f.one_per_player = b.onePerPlayer === false ? 0 : 1;
  if (!partial || b.playerRestriction !== undefined) {
    const p = str(b.playerRestriction, 64);
    if (p && !/^p_[a-z0-9]{16,40}$/.test(p)) throw new HttpError(400, 'BAD_FIELD', 'playerRestriction must be a player id (p_…)');
    f.player_restriction = p || null;
  }
  if (!partial || b.description !== undefined) f.description = str(b.description, 500);
  if (!partial || b.campaign !== undefined) f.campaign = str(b.campaign, 80);
  if (!partial || b.status !== undefined) {
    const s = b.status ?? 'active';
    if (s !== 'active' && s !== 'disabled') throw new HttpError(400, 'BAD_FIELD', 'status must be active or disabled');
    f.status = s;
  }
  if (f.expires_at && f.starts_at && f.expires_at <= f.starts_at) throw new HttpError(400, 'BAD_FIELD', 'expiresAt must be after startsAt');
  return f;
}

function insertStmt(env, canon, display, f, batch, now) {
  return env.DB.prepare(
    `INSERT OR IGNORE INTO codes (canonical, display, rewards, status, created_at, updated_at, starts_at, expires_at, max_uses, one_per_player, player_restriction, description, campaign, batch_id)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
    .bind(canon, display, f.rewards, f.status, now, now, f.starts_at, f.expires_at, f.max_uses, f.one_per_player, f.player_restriction, f.description, f.campaign, batch);
}

async function stats(env) {
  const now = Date.now();
  const q = (sql, ...a) => env.DB.prepare(sql).bind(...a).first();
  const [total, disabled, expired, exhausted, active, red, red24, players, remaining, unlimited] = await Promise.all([
    q('SELECT COUNT(*) n FROM codes'),
    q("SELECT COUNT(*) n FROM codes WHERE status = 'disabled'"),
    q("SELECT COUNT(*) n FROM codes WHERE status = 'active' AND expires_at IS NOT NULL AND expires_at <= ?", now),
    q("SELECT COUNT(*) n FROM codes WHERE status = 'active' AND (expires_at IS NULL OR expires_at > ?) AND max_uses IS NOT NULL AND uses >= max_uses", now),
    q("SELECT COUNT(*) n FROM codes WHERE status = 'active' AND (expires_at IS NULL OR expires_at > ?) AND (max_uses IS NULL OR uses < max_uses)", now),
    q('SELECT COUNT(*) n FROM redemptions'),
    q('SELECT COUNT(*) n FROM redemptions WHERE created_at > ?', now - 86400_000),
    q('SELECT COUNT(*) n FROM players'),
    q("SELECT COALESCE(SUM(max_uses - uses), 0) n FROM codes WHERE status = 'active' AND (expires_at IS NULL OR expires_at > ?) AND max_uses IS NOT NULL AND uses < max_uses", now),
    q("SELECT COUNT(*) n FROM codes WHERE status = 'active' AND (expires_at IS NULL OR expires_at > ?) AND max_uses IS NULL", now),
  ]);
  const top = await env.DB.prepare('SELECT * FROM codes WHERE uses > 0 ORDER BY uses DESC LIMIT 10').all();
  const campaigns = await env.DB.prepare("SELECT campaign, COUNT(*) codes, SUM(uses) uses FROM codes GROUP BY campaign ORDER BY uses DESC LIMIT 20").all();
  return {
    total: total.n, active: active.n, expired: expired.n, disabled: disabled.n, exhausted: exhausted.n,
    redemptions: red.n, redemptions24h: red24.n, players: players.n,
    remainingUses: remaining.n, unlimitedActive: unlimited.n,
    mostPopular: top.results.map((c) => codeRow(c, now)), campaigns: campaigns.results,
  };
}

function listWhere(url, now) {
  const where = [], args = [];
  const qs = canonical(url.searchParams.get('q') || '');
  if (qs) { where.push('canonical LIKE ?'); args.push('%' + qs + '%'); }
  const st = url.searchParams.get('state');
  if (st === 'disabled') where.push("status = 'disabled'");
  else if (st === 'expired') { where.push("status = 'active' AND expires_at IS NOT NULL AND expires_at <= ?"); args.push(now); }
  else if (st === 'exhausted') { where.push("status = 'active' AND max_uses IS NOT NULL AND uses >= max_uses"); }
  else if (st === 'active') { where.push("status = 'active' AND (expires_at IS NULL OR expires_at > ?) AND (max_uses IS NULL OR uses < max_uses)"); args.push(now); }
  const camp = url.searchParams.get('campaign');
  if (camp) { where.push('campaign = ?'); args.push(camp); }
  const batch = url.searchParams.get('batch');
  if (batch) { where.push('batch_id = ?'); args.push(batch); }
  return { sql: where.length ? ' WHERE ' + where.join(' AND ') : '', args };
}

async function adminApi(req, env, url) {
  const path = url.pathname.slice('/admin/api'.length);
  if (path === '/login' && req.method === 'POST') return adminLogin(req, env);
  const session = await adminSession(req, env);
  if (!session) throw new HttpError(401, 'NOT_LOGGED_IN', 'Please log in');
  if (req.method !== 'GET') {
    // CSRF: the dashboard always sends this header; cross-site forms cannot.
    if (req.headers.get('x-admin-request') !== '1') throw new HttpError(403, 'CSRF', 'missing X-Admin-Request header');
    const origin = req.headers.get('origin');
    if (origin && origin !== url.origin) throw new HttpError(403, 'CSRF', 'cross-origin request');
  }
  const now = Date.now();

  if (path === '/logout' && req.method === 'POST') {
    await env.DB.prepare('DELETE FROM admin_sessions WHERE token_hash = ?').bind(session.token_hash).run();
    await audit(env, req, 'logout');
    return json({ ok: true }, 200, { 'set-cookie': `${COOKIE}=; HttpOnly; Secure; SameSite=Strict; Path=/admin; Max-Age=0` });
  }
  if (path === '/catalog') return json({ ok: true, catalog: CATALOG });
  if (path === '/stats') return json({ ok: true, stats: await stats(env) });

  if (path === '/codes' && req.method === 'GET') {
    const { sql, args } = listWhere(url, now);
    const limit = Math.min(200, Math.max(1, Number(url.searchParams.get('limit') || 50)));
    const offset = Math.max(0, Number(url.searchParams.get('offset') || 0));
    const total = await env.DB.prepare('SELECT COUNT(*) n FROM codes' + sql).bind(...args).first();
    const rows = await env.DB.prepare('SELECT * FROM codes' + sql + ' ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?').bind(...args, limit, offset).all();
    return json({ ok: true, total: total.n, items: rows.results.map((c) => codeRow(c, now)) });
  }

  if (path === '/codes' && req.method === 'POST') {
    const b = await readJson(req);
    if (!validManual(b.code)) throw new HttpError(400, 'BAD_CODE', 'code must have 4-32 letters/digits');
    const f = codeFields(b, false);
    const canon = canonical(b.code);
    const r = await insertStmt(env, canon, displayForm(b.code), f, null, now).run();
    if (!r.meta.changes) throw new HttpError(409, 'DUPLICATE', 'a code with the same letters/digits already exists (case and dashes are ignored)');
    await audit(env, req, 'create', displayForm(b.code), f.rewards);
    return json({ ok: true, item: codeRow(await env.DB.prepare('SELECT * FROM codes WHERE canonical = ?').bind(canon).first(), now) });
  }

  if (path === '/codes/generate' && req.method === 'POST') {
    const b = await readJson(req);
    const count = Number(b.count);
    if (!Number.isInteger(count) || count < 1 || count > 500) throw new HttpError(400, 'BAD_FIELD', 'count must be 1..500');
    const groups = b.groups === 4 ? 4 : 3;
    const prefix = displayForm(str(b.prefix || '', 8));
    const f = codeFields(b, false);
    const batch = 'b_' + now.toString(36) + '_' + randomCode(1).replace(/-/g, '').toLowerCase();
    const created = [];
    for (let round = 0; round < 5 && created.length < count; round++) {
      const want = count - created.length;
      const fresh = new Set();
      while (fresh.size < want) fresh.add(randomCode(groups, prefix));
      const list = [...fresh];
      for (let i = 0; i < list.length; i += 100) {
        const part = list.slice(i, i + 100);
        const res = await env.DB.batch(part.map((d) => insertStmt(env, canonical(d), d, f, batch, now)));
        res.forEach((r, k) => { if (r.meta.changes) created.push(part[k]); });
      }
    }
    await audit(env, req, 'generate', batch, { count: created.length, prefix, rewards: JSON.parse(f.rewards), campaign: f.campaign });
    return json({ ok: true, batch, count: created.length, codes: created });
  }

  if (path === '/codes/bulk' && req.method === 'POST') {
    const b = await readJson(req, 1024 * 1024);
    const action = b.action;
    if (!['enable', 'disable', 'delete'].includes(action)) throw new HttpError(400, 'BAD_FIELD', 'action must be enable | disable | delete');
    let where, args;
    if (Array.isArray(b.codes) && b.codes.length) {
      const canons = [...new Set(b.codes.map(canonical).filter(Boolean))].slice(0, 2000);
      where = `canonical IN (${canons.map(() => '?').join(',')})`; args = canons;
    } else if (b.batch) { where = 'batch_id = ?'; args = [String(b.batch)]; }
    else if (b.campaign) { where = 'campaign = ?'; args = [String(b.campaign)]; }
    else throw new HttpError(400, 'BAD_FIELD', 'give codes, batch or campaign');
    const sql = action === 'delete' ? `DELETE FROM codes WHERE ${where}` : `UPDATE codes SET status = ?, updated_at = ? WHERE ${where}`;
    const bind = action === 'delete' ? args : [action === 'enable' ? 'active' : 'disabled', now, ...args];
    const r = await env.DB.prepare(sql).bind(...bind).run();
    await audit(env, req, 'bulk_' + action, b.batch || b.campaign || `${args.length} codes`, { changed: r.meta.changes });
    return json({ ok: true, changed: r.meta.changes });
  }

  const one = /^\/codes\/([A-Za-z0-9-]{4,64})$/.exec(path);
  if (one) {
    const canon = canonical(one[1]);
    const cur = await env.DB.prepare('SELECT * FROM codes WHERE canonical = ?').bind(canon).first();
    if (!cur) throw new HttpError(404, 'NOT_FOUND', 'code not found');
    if (req.method === 'GET') {
      const reds = await env.DB.prepare('SELECT id, player_id, grants, created_at FROM redemptions WHERE code_id = ? ORDER BY created_at DESC LIMIT 200').bind(cur.id).all();
      return json({ ok: true, item: codeRow(cur, now), redemptions: reds.results.map((r) => ({ ...r, grants: JSON.parse(r.grants) })) });
    }
    if (req.method === 'PUT') {
      const b = await readJson(req);
      const f = codeFields(b, true);
      const merged = { starts_at: cur.starts_at, expires_at: cur.expires_at, ...f };
      if (merged.expires_at && merged.starts_at && merged.expires_at <= merged.starts_at) throw new HttpError(400, 'BAD_FIELD', 'expiresAt must be after startsAt');
      const keys = Object.keys(f);
      if (keys.length) {
        await env.DB.prepare(`UPDATE codes SET ${keys.map((k) => k + ' = ?').join(', ')}, updated_at = ? WHERE id = ?`).bind(...keys.map((k) => f[k]), now, cur.id).run();
        await audit(env, req, 'update', cur.display, f);
      }
      return json({ ok: true, item: codeRow(await env.DB.prepare('SELECT * FROM codes WHERE id = ?').bind(cur.id).first(), now) });
    }
    if (req.method === 'DELETE') {
      await env.DB.prepare('DELETE FROM codes WHERE id = ?').bind(cur.id).run();
      await audit(env, req, 'delete', cur.display, { uses: cur.uses });
      return json({ ok: true });
    }
  }

  if (path === '/export' && req.method === 'GET') {
    const { sql, args } = listWhere(url, now);
    const rows = await env.DB.prepare('SELECT * FROM codes' + sql + ' ORDER BY id LIMIT 20000').bind(...args).all();
    const fmt = url.searchParams.get('format') === 'txt' ? 'txt' : 'csv';
    await audit(env, req, 'export', fmt, { count: rows.results.length });
    if (fmt === 'txt') return new Response(rows.results.map((c) => c.display).join('\n') + '\n', { headers: { 'content-type': 'text/plain; charset=utf-8', 'content-disposition': 'attachment; filename="gift-codes.txt"', 'cache-control': 'no-store' } });
    const esc = (v) => { const s = v === null || v === undefined ? '' : String(v); return /[",\n]/.test(s) || /^[=+\-@]/.test(s) ? '"' + s.replace(/"/g, '""').replace(/^([=+\-@])/, "'$1") + '"' : s; };
    const head = ['code', 'state', 'rewards', 'uses', 'max_uses', 'expires_at', 'campaign', 'description', 'batch', 'created_at'];
    const lines = rows.results.map((c) => { const r = codeRow(c, now); return [r.code, r.state, r.summary_en, r.uses, r.maxUses ?? 'unlimited', r.expiresAt ? new Date(r.expiresAt).toISOString() : '', r.campaign, r.description, r.batch || '', new Date(r.createdAt).toISOString()].map(esc).join(','); });
    return new Response('\ufeff' + head.join(',') + '\n' + lines.join('\n') + '\n', { headers: { 'content-type': 'text/csv; charset=utf-8', 'content-disposition': 'attachment; filename="gift-codes.csv"', 'cache-control': 'no-store' } });
  }

  if (path === '/audit' && req.method === 'GET') {
    const rows = await env.DB.prepare('SELECT * FROM audit_log ORDER BY id DESC LIMIT ?').bind(Math.min(500, Number(url.searchParams.get('limit') || 200))).all();
    return json({ ok: true, items: rows.results });
  }

  if (path === '/redemptions' && req.method === 'GET') {
    const player = url.searchParams.get('player');
    const rows = player
      ? await env.DB.prepare('SELECT * FROM redemptions WHERE player_id = ? ORDER BY id DESC LIMIT 200').bind(player).all()
      : await env.DB.prepare('SELECT * FROM redemptions ORDER BY id DESC LIMIT 200').all();
    return json({ ok: true, items: rows.results.map((r) => ({ ...r, grants: JSON.parse(r.grants) })) });
  }

  throw new HttpError(404, 'NOT_FOUND', 'unknown admin endpoint');
}

function adminPage() {
  const nonce = randomToken(16);
  return new Response(ADMIN_HTML.replaceAll('__NONCE__', nonce), {
    headers: {
      'content-type': 'text/html; charset=utf-8',
      'cache-control': 'no-store',
      'content-security-policy': `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`,
      'x-frame-options': 'DENY',
      'referrer-policy': 'no-referrer',
      'x-content-type-options': 'nosniff',
    },
  });
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    try {
      if (url.pathname === '/' || url.pathname === '/health') return json({ ok: true, service: 'amin-racing-gift-codes', version: VERSION, time: Date.now() });
      if (url.pathname === '/v1/register' && req.method === 'POST') return await register(req, env);
      if (url.pathname === '/v1/redeem' && req.method === 'POST') return await redeem(req, env);
      if (url.pathname === '/v1/history' && req.method === 'GET') return await history(req, env);
      if (url.pathname === '/admin' || url.pathname === '/admin/') return adminPage();
      if (url.pathname.startsWith('/admin/api/')) return await adminApi(req, env, url);
      return json({ ok: false, error: 'NOT_FOUND' }, 404);
    } catch (e) {
      if (e instanceof HttpError) return json({ ok: false, error: e.code, message: e.message }, e.status);
      console.error(e && e.stack ? e.stack : e);
      return json({ ok: false, error: 'SERVER_ERROR', message_fa: 'خطای سرور؛ کمی بعد دوباره امتحان کن.', message_en: 'Server error; please try again later.' }, 500);
    }
  },
};
