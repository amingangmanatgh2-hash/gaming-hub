// Player accounts, cloud saves, inbox (admin gifts / messages / edits), bans, public config,
// the encrypted admin vault and the admin "god panel" endpoints.
//
// Security model
//  - Player passwords: PBKDF2-SHA256 with a per-user random salt. Nobody (not even the admin) can
//    read a password; the admin can only set a new one.
//  - E-mail / phone: encrypted to the admin VAULT public key (ECDH P-256 + HKDF + AES-GCM). The
//    vault private key is wrapped in the admin's browser with the second password (PBKDF2 600k)
//    and only the wrapped blob is stored here. The server can encrypt but never decrypt; reading
//    the data needs the dashboard + the second password, decryption happens in the browser.
//  - Lookup by e-mail uses a SHA-256 hash of the normalised address.

import { enc, json, sha256Hex, randomToken, safeEqual, ipHash, readJson, HttpError, hit, parseTime, str } from './util.js';
import { sendMail, sendMailVerbose, mailEnabled, mailProvider } from './mail.js';
import { CATALOG, RewardError, validateRewards, resolveRewards, describeReward } from './rewards.js';

export const PBKDF2_ITER = 20000;          // Workers CPU budget; plus rate limiting on login
const USERNAME_RE = /^[a-z0-9_]{3,20}$/;
const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,190}\.[^\s@]{2,24}$/;
const PHONE_RE = /^\+?[0-9]{7,15}$/;
const SAVE_MAX = 512 * 1024;
const HISTORY_KEEP = 20;

const b64 = (buf) => { const a = new Uint8Array(buf); let s = ''; for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]); return btoa(s); };
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const normEmail = (e) => String(e || '').trim().toLowerCase();
const normUser = (u) => String(u || '').trim().toLowerCase();
const faDigits = (s) => String(s || '').replace(/[۰-۹]/g, (d) => String('۰۱۲۳۴۵۶۷۸۹'.indexOf(d))).replace(/[٠-٩]/g, (d) => String('٠١٢٣٤٥٦٧٨٩'.indexOf(d)));

// ------------------------------------------------------------------ errors (player facing, fa + en)
const ERR = {
  AUTH: [401, 'شناسهٔ بازیکن نامعتبر است.', 'Invalid player identity.'],
  BANNED: [403, 'این حساب مسدود است.', 'This account is blocked.'],
  RATE_LIMITED: [429, 'تلاش‌های زیادی انجام شد؛ چند دقیقه بعد دوباره امتحان کن.', 'Too many attempts; try again in a few minutes.'],
  BAD_USERNAME: [400, 'نام کاربری باید ۳ تا ۲۰ حرف انگلیسی، عدد یا _ باشد.', 'Username: 3-20 letters, digits or _.'],
  USERNAME_TAKEN: [409, 'این نام کاربری قبلاً گرفته شده است.', 'This username is taken.'],
  BAD_NAME: [400, 'نام را وارد کن (حداکثر ۴۰ حرف).', 'Enter your name (max 40 characters).'],
  BAD_EMAIL: [400, 'ایمیل معتبر نیست.', 'Invalid e-mail address.'],
  EMAIL_TAKEN: [409, 'با این ایمیل قبلاً حساب ساخته شده است.', 'An account with this e-mail already exists.'],
  BAD_PHONE: [400, 'شمارهٔ موبایل معتبر نیست.', 'Invalid phone number.'],
  WEAK_PASSWORD: [400, 'رمز باید حداقل ۸ حرف باشد.', 'Password: at least 8 characters.'],
  ACCOUNT_EXISTS: [409, 'این دستگاه قبلاً حساب دارد؛ اول از حساب خارج شو.', 'This device already has an account; log out first.'],
  BAD_LOGIN: [401, 'نام کاربری/ایمیل یا رمز اشتباه است.', 'Wrong username/e-mail or password.'],
  NO_ACCOUNT: [403, 'برای این کار باید وارد حساب شوی.', 'You need to log in to an account for this.'],
  EMAIL_DISABLED: [503, 'ارسال ایمیل هنوز راه‌اندازی نشده است.', 'E-mail sending is not set up yet.'],
  EMAIL_MISMATCH: [400, 'این ایمیل با ایمیل حساب یکی نیست.', 'This is not the e-mail of the account.'],
  BAD_CODE: [400, 'کد تأیید اشتباه است یا منقضی شده.', 'Wrong or expired verification code.'],
  SAVE_CONFLICT: [409, 'نسخهٔ جدیدتری از ذخیره روی سرور هست.', 'A newer save exists on the server.'],
  SAVE_TOO_LARGE: [413, 'فایل ذخیره خیلی بزرگ است.', 'Save file too large.'],
  NOT_FOUND: [404, 'پیدا نشد.', 'Not found.'],
};
export function perr(code, extra = {}) {
  const [status, fa, en] = ERR[code] || [400, 'خطا', 'Error'];
  return json({ ok: false, error: code, message_fa: fa, message_en: en, ...extra }, status);
}

// ------------------------------------------------------------------ settings
export async function getSetting(env, key, fallback = null) {
  const r = await env.DB.prepare('SELECT value FROM settings WHERE key = ?').bind(key).first();
  if (!r) return fallback;
  try { return JSON.parse(r.value); } catch { return fallback; }
}
async function putSetting(env, key, value) {
  await env.DB.prepare('INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at')
    .bind(key, JSON.stringify(value), Date.now()).run();
}

// ------------------------------------------------------------------ crypto
export async function hashPassword(pw, saltB64, iter = PBKDF2_ITER) {
  const key = await crypto.subtle.importKey('raw', enc.encode(pw), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: unb64(saltB64), iterations: iter }, key, 256);
  return b64(bits);
}
async function newPasswordFields(pw) {
  const salt = b64(crypto.getRandomValues(new Uint8Array(16)));
  return { pass_salt: salt, pass_iter: PBKDF2_ITER, pass_hash: await hashPassword(pw, salt, PBKDF2_ITER) };
}
async function checkPassword(row, pw) {
  if (!row.pass_hash || !row.pass_salt) return false;
  return safeEqual(await hashPassword(pw, row.pass_salt, row.pass_iter || PBKDF2_ITER), row.pass_hash);
}
const emailHash = (e) => sha256Hex('email:' + normEmail(e));

/** Encrypts {email, phone} to the vault public key; null when the vault is not set up yet. */
export async function sealPii(env, obj) {
  const v = await getSetting(env, 'vault');
  if (!v || !v.publicJwk) return null;
  const pub = await crypto.subtle.importKey('jwk', { kty: 'EC', crv: 'P-256', x: v.publicJwk.x, y: v.publicJwk.y, ext: true }, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
  const eph = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({ name: 'ECDH', public: pub }, eph.privateKey, 256);
  const hk = await crypto.subtle.importKey('raw', bits, 'HKDF', false, ['deriveKey']);
  const key = await crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(16), info: enc.encode('amin-pii-v1') }, hk, { name: 'AES-GCM', length: 256 }, false, ['encrypt']);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, enc.encode(JSON.stringify(obj)));
  const epk = await crypto.subtle.exportKey('jwk', eph.publicKey);
  return JSON.stringify({ v: 1, kid: v.kid || '', epk: { x: epk.x, y: epk.y }, iv: b64(iv), ct: b64(ct) });
}

/**
 * Players who registered before the vault existed have no encrypted contact info. Whenever such a
 * player proves an e-mail address that matches their account (login with e-mail + password, reset
 * code, verification request) it is sealed into the vault then — never overwriting existing data.
 */
async function backfillPii(env, id, email) {
  try {
    const sealed = await sealPii(env, { email: normEmail(email), phone: '' });
    if (sealed) await env.DB.prepare('UPDATE players SET pii = ? WHERE id = ? AND pii IS NULL').bind(sealed, id).run();
  } catch { /* best effort: never blocks the login */ }
}

// ------------------------------------------------------------------ auth
/** Player from "Bearer p_id.token": the device token (players.token_hash) or a login token. */
export async function authPlayerToken(req, env) {
  const h = req.headers.get('authorization') || '';
  const m = /^Bearer (p_[A-Za-z0-9]{16,40})\.([A-Za-z0-9_-]{30,80})$/.exec(h);
  if (!m) return null;
  const row = await env.DB.prepare('SELECT * FROM players WHERE id = ?').bind(m[1]).first();
  if (!row) return null;
  const th = await sha256Hex(m[2]);
  let ok = safeEqual(row.token_hash, th);
  if (!ok) {
    const t = await env.DB.prepare('SELECT token_hash FROM player_tokens WHERE token_hash = ? AND player_id = ?').bind(th, row.id).first();
    ok = !!t;
    if (ok) await env.DB.prepare('UPDATE player_tokens SET last_used = ? WHERE token_hash = ?').bind(Date.now(), th).run();
  }
  if (!ok) return null;
  row.tokenHash = th;
  const now = Date.now();
  if (row.banned && row.ban_until && row.ban_until <= now) {
    await env.DB.prepare("UPDATE players SET banned = 0, ban_until = NULL, ban_reason = '' WHERE id = ?").bind(row.id).run();
    row.banned = 0; row.ban_until = null; row.ban_reason = '';
  }
  return row;
}
export const banInfo = (p) => (p.banned ? { banned: true, reason: p.ban_reason || '', until: p.ban_until || null } : { banned: false });
const bannedResp = (p) => perr('BANNED', { ban: banInfo(p) });

function profile(p) {
  return {
    playerId: p.id, username: p.username || null, name: p.display_name || '', hasAccount: !!p.username,
    emailVerified: !!p.email_verified, registeredAt: p.registered_at || null, createdAt: p.created_at, ban: banInfo(p),
  };
}

// ------------------------------------------------------------------ e-mail (optional: Gmail SMTP or Brevo, see mail.js)
async function issueEmailCode(env, playerId, purpose) {
  const n = new Uint32Array(1); crypto.getRandomValues(n);
  const code = String(100000 + (n[0] % 900000));
  await env.DB.prepare('INSERT INTO email_codes (player_id, purpose, code_hash, expires_at, tries) VALUES (?, ?, ?, ?, 0) ON CONFLICT(player_id, purpose) DO UPDATE SET code_hash = excluded.code_hash, expires_at = excluded.expires_at, tries = 0')
    .bind(playerId, purpose, await sha256Hex('ec:' + playerId + ':' + code), Date.now() + 15 * 60_000).run();
  return code;
}
async function useEmailCode(env, playerId, purpose, code) {
  const row = await env.DB.prepare('SELECT * FROM email_codes WHERE player_id = ? AND purpose = ?').bind(playerId, purpose).first();
  if (!row || row.expires_at < Date.now() || row.tries >= 5) return false;
  const ok = safeEqual(row.code_hash, await sha256Hex('ec:' + playerId + ':' + faDigits(code).trim()));
  if (!ok) { await env.DB.prepare('UPDATE email_codes SET tries = tries + 1 WHERE player_id = ? AND purpose = ?').bind(playerId, purpose).run(); return false; }
  await env.DB.prepare('DELETE FROM email_codes WHERE player_id = ? AND purpose = ?').bind(playerId, purpose).run();
  return true;
}

// ------------------------------------------------------------------ validation
function vUsername(u) { const x = normUser(u); return USERNAME_RE.test(x) ? x : null; }
function vName(n) { const x = str(n, 40); return x.length >= 1 ? x : null; }
function vEmail(e) { const x = normEmail(faDigits(e)); return EMAIL_RE.test(x) && x.length <= 254 ? x : null; }
function vPhone(p) { const x = faDigits(p).replace(/[\s()-]/g, ''); return x === '' ? '' : PHONE_RE.test(x) ? x : null; }
const vPassword = (p) => typeof p === 'string' && p.length >= 8 && p.length <= 128;

// ------------------------------------------------------------------ inbox (shared by admin + player)
const OPS = ['coins_set', 'coins_add', 'car_remove', 'reset_progress', 'reload_save'];
export function validateOps(list) {
  if (!Array.isArray(list) || !list.length || list.length > 20) throw new HttpError(400, 'BAD_OPS', 'ops: 1..20 items');
  return list.map((o) => {
    if (!o || !OPS.includes(o.op)) throw new HttpError(400, 'BAD_OPS', 'op must be one of ' + OPS.join(', '));
    if (o.op === 'coins_set') { const v = Number(o.value); if (!Number.isInteger(v) || v < 0 || v > CATALOG.maxMoney) throw new HttpError(400, 'BAD_OPS', 'coins_set.value 0..' + CATALOG.maxMoney); return { op: o.op, value: v }; }
    if (o.op === 'coins_add') { const v = Number(o.value); if (!Number.isInteger(v) || Math.abs(v) > CATALOG.maxMoney) throw new HttpError(400, 'BAD_OPS', 'coins_add.value'); return { op: o.op, value: v }; }
    if (o.op === 'car_remove') { const c = Number(o.car); if (!Number.isInteger(c) || c < 1 || c > 1000) throw new HttpError(400, 'BAD_OPS', 'car_remove.car (car 0 is the starter car and cannot be removed)'); return { op: o.op, car: c }; }
    return { op: o.op };
  });
}
const opText = (o, fa = true) => ({
  coins_set: fa ? `سکه = ${o.value?.toLocaleString?.('en-US')}` : `coins = ${o.value}`,
  coins_add: fa ? `سکه ${o.value >= 0 ? '+' : ''}${o.value?.toLocaleString?.('en-US')}` : `coins ${o.value >= 0 ? '+' : ''}${o.value}`,
  car_remove: fa ? `گرفتن ماشین #${o.car}` : `remove car #${o.car}`,
  reset_progress: fa ? 'ریست کامل پیشرفت' : 'reset progress',
  reload_save: fa ? 'بارگذاری ذخیرهٔ سرور' : 'reload cloud save',
}[o.op] || o.op);

/** Builds an inbox row from an admin request body (kind gift | message | op). */
function inboxFromBody(b) {
  const kind = b.kind;
  const title = str(b.title, 80); const body = str(b.body, 1000);
  const expires_at = parseTime(b.expiresAt, 'expiresAt');
  if (kind === 'message') { if (!title && !body) throw new HttpError(400, 'BAD_FIELD', 'title or body required'); return { kind, title, body, payload: '[]', expires_at, summary: title || body.slice(0, 60) }; }
  if (kind === 'gift') {
    let rewards;
    try { rewards = validateRewards(b.rewards); } catch (e) { throw new HttpError(400, 'BAD_REWARDS', e instanceof RewardError ? e.message : 'invalid rewards'); }
    return { kind, title, body, rewards, expires_at, summary: rewards.map((r) => describeReward(r, 'fa')).join(' + ') };
  }
  if (kind === 'op') { const ops = validateOps(b.ops); return { kind, title, body, payload: JSON.stringify(ops), expires_at, summary: ops.map((o) => opText(o)).join('، ') }; }
  throw new HttpError(400, 'BAD_FIELD', 'kind must be gift | message | op');
}

// ------------------------------------------------------------------ public config
export async function publicConfig(env) {
  const s = await getSetting(env, 'game', {});
  return json({
    ok: true,
    announcement: s.announcementFa || s.announcementEn ? { id: s.announcementId || 0, fa: s.announcementFa || '', en: s.announcementEn || '' } : null,
    maintenance: s.maintenanceOn ? { on: true, fa: s.maintenanceFa || 'سرور در حال به‌روزرسانی است.', en: s.maintenanceEn || 'Server maintenance.' } : { on: false },
    minVersion: s.minVersion || 0,
    accounts: true,
    email: mailEnabled(env),
  });
}

// ------------------------------------------------------------------ player routes (/v1/...)
export async function accountRoutes(req, env, url) {
  const p = url.pathname; const m = req.method; const now = Date.now();
  if (p === '/v1/config' && m === 'GET') return publicConfig(env);

  if (p === '/v1/account/login' && m === 'POST') {
    const ih = await ipHash(req);
    const b = await readJson(req, 4096);
    const login = normUser(faDigits(b.login));
    if ((await hit(env, 'alogin:ip:' + ih, 900_000)) > 30 || (await hit(env, 'alogin:u:' + login, 900_000)) > 10) return perr('RATE_LIMITED');
    const row = login.includes('@')
      ? await env.DB.prepare('SELECT * FROM players WHERE email_hash = ? AND username IS NOT NULL').bind(await emailHash(login)).first()
      : await env.DB.prepare('SELECT * FROM players WHERE username = ?').bind(login).first();
    if (!row || !(await checkPassword(row, String(b.password || '')))) return perr('BAD_LOGIN');
    if (row.banned && (!row.ban_until || row.ban_until > now)) return bannedResp(row);
    if (login.includes('@') && !row.pii) await backfillPii(env, row.id, login);
    const token = randomToken(32);
    await env.DB.batch([
      env.DB.prepare('INSERT INTO player_tokens (token_hash, player_id, created_at, last_used, device) VALUES (?, ?, ?, ?, ?)').bind(await sha256Hex(token), row.id, now, now, str(b.device, 60)),
      env.DB.prepare('UPDATE players SET last_seen = ? WHERE id = ?').bind(now, row.id),
    ]);
    const save = await env.DB.prepare('SELECT version, updated_at FROM saves WHERE player_id = ?').bind(row.id).first();
    return json({ ok: true, playerId: row.id, token, profile: profile(row), save: save ? { version: save.version, updatedAt: save.updated_at } : null });
  }

  if (p === '/v1/account/recover' && m === 'POST') {
    const ih = await ipHash(req);
    if ((await hit(env, 'recover:' + ih, 3600_000)) > 6) return perr('RATE_LIMITED');
    if (!mailEnabled(env)) return perr('EMAIL_DISABLED');
    const b = await readJson(req, 4096);
    const email = vEmail(b.email);
    if (!email) return perr('BAD_EMAIL');
    const row = await env.DB.prepare('SELECT id, username FROM players WHERE email_hash = ? AND username IS NOT NULL').bind(await emailHash(email)).first();
    // same answer whether or not the address exists (no account enumeration)
    if (row) {
      const code = await issueEmailCode(env, row.id, 'reset');
      await sendMail(env, email, 'AMIN RACING 3D – بازیابی رمز', `کد بازیابی رمز حساب «${row.username}»: ${code}\nاین کد ۱۵ دقیقه اعتبار دارد. اگر درخواست نکرده‌ای، این ایمیل را نادیده بگیر.\n\nPassword reset code for "${row.username}": ${code} (valid 15 minutes).`);
    }
    return json({ ok: true });
  }
  if (p === '/v1/account/reset' && m === 'POST') {
    const ih = await ipHash(req);
    if ((await hit(env, 'reset:' + ih, 3600_000)) > 20) return perr('RATE_LIMITED');
    const b = await readJson(req, 4096);
    const email = vEmail(b.email);
    if (!email) return perr('BAD_EMAIL');
    if (!vPassword(b.password)) return perr('WEAK_PASSWORD');
    const row = await env.DB.prepare('SELECT id, pii FROM players WHERE email_hash = ? AND username IS NOT NULL').bind(await emailHash(email)).first();
    if (!row || !(await useEmailCode(env, row.id, 'reset', String(b.code || '')))) return perr('BAD_CODE');
    if (!row.pii) await backfillPii(env, row.id, email);
    const f = await newPasswordFields(b.password);
    await env.DB.batch([
      env.DB.prepare('UPDATE players SET pass_hash = ?, pass_salt = ?, pass_iter = ?, email_verified = 1 WHERE id = ?').bind(f.pass_hash, f.pass_salt, f.pass_iter, row.id),
      env.DB.prepare('DELETE FROM player_tokens WHERE player_id = ?').bind(row.id),
    ]);
    return json({ ok: true });
  }

  // everything below needs a player identity
  if (!p.startsWith('/v1/account/') && !p.startsWith('/v1/save') && !p.startsWith('/v1/inbox')) return null;
  const me = await authPlayerToken(req, env);
  if (!me) return perr('AUTH');
  await env.DB.prepare('UPDATE players SET last_seen = ?, app_version = MAX(app_version, ?) WHERE id = ?').bind(now, Number(req.headers.get('x-app-version')) || 0, me.id).run();

  if (p === '/v1/account/me' && m === 'GET') {
    const n = await env.DB.prepare("SELECT COUNT(*) n FROM inbox i WHERE i.revoked = 0 AND (i.expires_at IS NULL OR i.expires_at > ?1) AND ((i.player_id = ?2 AND i.delivered_at IS NULL) OR (i.player_id = '*' AND ?3 >= 0 AND NOT EXISTS (SELECT 1 FROM inbox_claims c WHERE c.inbox_id = i.id AND c.player_id = ?2)))")
      .bind(now, me.id, me.created_at).first();
    return json({ ok: true, profile: profile(me), inbox: n ? n.n : 0 });
  }
  if (me.banned) return bannedResp(me);

  if (p === '/v1/account/register' && m === 'POST') {
    if ((await hit(env, 'areg:' + (await ipHash(req)), 3600_000)) > 10) return perr('RATE_LIMITED');
    if (me.username) return perr('ACCOUNT_EXISTS');
    const b = await readJson(req, 8192);
    const username = vUsername(b.username); if (!username) return perr('BAD_USERNAME');
    const name = vName(b.name); if (!name) return perr('BAD_NAME');
    const email = vEmail(b.email); if (!email) return perr('BAD_EMAIL');
    const phone = vPhone(b.phone ?? ''); if (phone === null) return perr('BAD_PHONE');
    if (!vPassword(b.password)) return perr('WEAK_PASSWORD');
    const eh = await emailHash(email);
    if (await env.DB.prepare('SELECT 1 FROM players WHERE username = ?').bind(username).first()) return perr('USERNAME_TAKEN');
    if (await env.DB.prepare('SELECT 1 FROM players WHERE email_hash = ? AND username IS NOT NULL').bind(eh).first()) return perr('EMAIL_TAKEN');
    const f = await newPasswordFields(b.password);
    const pii = await sealPii(env, { email, phone });
    try {
      await env.DB.prepare('UPDATE players SET username = ?, display_name = ?, email_hash = ?, pii = ?, email_verified = 0, pass_hash = ?, pass_salt = ?, pass_iter = ?, registered_at = ? WHERE id = ? AND username IS NULL')
        .bind(username, name, eh, pii, f.pass_hash, f.pass_salt, f.pass_iter, now, me.id).run();
    } catch { return perr('USERNAME_TAKEN'); }
    const row = await env.DB.prepare('SELECT * FROM players WHERE id = ?').bind(me.id).first();
    return json({ ok: true, profile: profile(row), emailEnabled: mailEnabled(env) });
  }

  if (!me.username && (p.startsWith('/v1/account/') || p.startsWith('/v1/save'))) return perr('NO_ACCOUNT');

  if (p === '/v1/account/profile' && m === 'PUT') {
    const b = await readJson(req, 8192);
    const sets = []; const args = [];
    if (b.name !== undefined) { const n = vName(b.name); if (!n) return perr('BAD_NAME'); sets.push('display_name = ?'); args.push(n); }
    if (b.email !== undefined || b.phone !== undefined) {
      // changing contact data needs the password again
      if (!(await checkPassword(me, String(b.password || '')))) return perr('BAD_LOGIN');
      const email = vEmail(b.email); if (!email) return perr('BAD_EMAIL');
      const phone = vPhone(b.phone ?? ''); if (phone === null) return perr('BAD_PHONE');
      const eh = await emailHash(email);
      const other = await env.DB.prepare('SELECT id FROM players WHERE email_hash = ? AND username IS NOT NULL AND id != ?').bind(eh, me.id).first();
      if (other) return perr('EMAIL_TAKEN');
      sets.push('email_hash = ?', 'pii = ?'); args.push(eh, await sealPii(env, { email, phone }));
      if (eh !== me.email_hash) sets.push('email_verified = 0');
    }
    if (sets.length) await env.DB.prepare(`UPDATE players SET ${sets.join(', ')} WHERE id = ?`).bind(...args, me.id).run();
    return json({ ok: true, profile: profile(await env.DB.prepare('SELECT * FROM players WHERE id = ?').bind(me.id).first()) });
  }
  if (p === '/v1/account/password' && m === 'POST') {
    if ((await hit(env, 'apw:' + me.id, 900_000)) > 10) return perr('RATE_LIMITED');
    const b = await readJson(req, 4096);
    if (!(await checkPassword(me, String(b.old || '')))) return perr('BAD_LOGIN');
    if (!vPassword(b.password)) return perr('WEAK_PASSWORD');
    const f = await newPasswordFields(b.password);
    await env.DB.batch([
      env.DB.prepare('UPDATE players SET pass_hash = ?, pass_salt = ?, pass_iter = ? WHERE id = ?').bind(f.pass_hash, f.pass_salt, f.pass_iter, me.id),
      env.DB.prepare('DELETE FROM player_tokens WHERE player_id = ? AND token_hash != ?').bind(me.id, me.tokenHash),
    ]);
    return json({ ok: true });
  }
  if (p === '/v1/account/logout' && m === 'POST') {
    await env.DB.prepare('DELETE FROM player_tokens WHERE token_hash = ?').bind(me.tokenHash).run();
    return json({ ok: true });
  }
  if (p === '/v1/account/email/send' && m === 'POST') {
    if (!mailEnabled(env)) return perr('EMAIL_DISABLED');
    if ((await hit(env, 'emsend:' + me.id, 3600_000)) > 5) return perr('RATE_LIMITED');
    const b = await readJson(req, 4096);
    const email = vEmail(b.email);
    if (!email || (await emailHash(email)) !== me.email_hash) return perr('EMAIL_MISMATCH');
    if (!me.pii) await backfillPii(env, me.id, email);
    const code = await issueEmailCode(env, me.id, 'verify');
    const sent = await sendMail(env, email, 'AMIN RACING 3D – کد تأیید', `کد تأیید ایمیل حساب «${me.username}»: ${code}\nاین کد ۱۵ دقیقه اعتبار دارد.\n\nVerification code for "${me.username}": ${code}`);
    return sent ? json({ ok: true }) : perr('EMAIL_DISABLED');
  }
  if (p === '/v1/account/email/verify' && m === 'POST') {
    const b = await readJson(req, 4096);
    if (!(await useEmailCode(env, me.id, 'verify', String(b.code || '')))) return perr('BAD_CODE');
    await env.DB.prepare('UPDATE players SET email_verified = 1 WHERE id = ?').bind(me.id).run();
    return json({ ok: true });
  }

  // ---- cloud save
  if (p === '/v1/save' && m === 'GET') {
    const s = await env.DB.prepare('SELECT data, version, updated_at FROM saves WHERE player_id = ?').bind(me.id).first();
    return json({ ok: true, save: s ? { data: s.data, version: s.version, updatedAt: s.updated_at } : null });
  }
  if (p === '/v1/save' && m === 'PUT') {
    if ((await hit(env, 'save:' + me.id, 600_000)) > 60) return perr('RATE_LIMITED');
    const b = await readJson(req, SAVE_MAX + 8192);
    if (typeof b.data !== 'string' || !b.data.length) throw new HttpError(400, 'BAD_FIELD', 'data (string) required');
    if (b.data.length > SAVE_MAX) return perr('SAVE_TOO_LARGE');
    const cur = await env.DB.prepare('SELECT version, data FROM saves WHERE player_id = ?').bind(me.id).first();
    const base = Number(b.baseVersion) || 0;
    if (cur && cur.version > base && b.force !== true) return perr('SAVE_CONFLICT', { server: { version: cur.version } });
    const version = (cur ? cur.version : 0) + 1;
    const sum = b.summary && typeof b.summary === 'object' ? b.summary : {};
    const coins = Math.max(0, Math.min(CATALOG.maxMoney, Number(sum.coins) || 0)) | 0;
    const cars = Math.max(0, Math.min(1000, Number(sum.cars) || 0)) | 0;
    const story = Math.max(0, Math.min(1000, Number(sum.story) || 0)) | 0;
    const stmts = [
      env.DB.prepare('INSERT INTO saves (player_id, data, version, updated_at, app_version) VALUES (?, ?, ?, ?, ?) ON CONFLICT(player_id) DO UPDATE SET data = excluded.data, version = excluded.version, updated_at = excluded.updated_at, app_version = excluded.app_version')
        .bind(me.id, b.data, version, now, Number(req.headers.get('x-app-version')) || 0),
      env.DB.prepare('UPDATE players SET coins = ?, cars_owned = ?, story_done = ? WHERE id = ?').bind(coins, cars, story, me.id),
    ];
    // keep a rolling history (at most one snapshot per 10 minutes, plus forced overwrites)
    const lastH = await env.DB.prepare('SELECT at FROM save_history WHERE player_id = ? ORDER BY id DESC LIMIT 1').bind(me.id).first();
    if (cur && (!lastH || now - lastH.at > 600_000 || b.force === true)) {
      stmts.push(env.DB.prepare('INSERT INTO save_history (player_id, data, version, at, reason) VALUES (?, ?, ?, ?, ?)').bind(me.id, cur.data, cur.version, now, b.force === true ? 'overwritten' : 'auto'));
      stmts.push(env.DB.prepare('DELETE FROM save_history WHERE player_id = ?1 AND id NOT IN (SELECT id FROM save_history WHERE player_id = ?1 ORDER BY id DESC LIMIT ?2)').bind(me.id, HISTORY_KEEP));
    }
    await env.DB.batch(stmts);
    return json({ ok: true, version, updatedAt: now });
  }

  // ---- inbox
  if (p === '/v1/inbox' && m === 'GET') {
    const rows = await env.DB.prepare("SELECT * FROM inbox i WHERE i.revoked = 0 AND (i.expires_at IS NULL OR i.expires_at > ?1) AND ((i.player_id = ?2 AND i.delivered_at IS NULL) OR (i.player_id = '*' AND ?3 >= 0 AND NOT EXISTS (SELECT 1 FROM inbox_claims c WHERE c.inbox_id = i.id AND c.player_id = ?2))) ORDER BY i.id LIMIT 50")
      .bind(now, me.id, me.created_at).all();
    return json({ ok: true, items: rows.results.map((r) => ({ id: r.id, kind: r.kind, title: r.title, body: r.body, payload: JSON.parse(r.payload || '[]'), at: r.created_at, broadcast: r.player_id === '*' })) });
  }
  if (p === '/v1/inbox/ack' && m === 'POST') {
    const b = await readJson(req, 16384);
    const ids = Array.isArray(b.ids) ? [...new Set(b.ids.map(Number).filter((x) => Number.isInteger(x) && x > 0))].slice(0, 100) : [];
    const stmts = [];
    for (const id of ids) {
      stmts.push(env.DB.prepare('UPDATE inbox SET delivered_at = ?1 WHERE id = ?2 AND player_id = ?3 AND delivered_at IS NULL').bind(now, id, me.id));
      stmts.push(env.DB.prepare("INSERT OR IGNORE INTO inbox_claims (inbox_id, player_id, at) SELECT id, ?2, ?3 FROM inbox WHERE id = ?1 AND player_id = '*'").bind(id, me.id, now));
    }
    if (stmts.length) await env.DB.batch(stmts);
    return json({ ok: true, acked: ids.length });
  }
  return perr('NOT_FOUND');
}

// ------------------------------------------------------------------ admin routes (/admin/api/...)
function playerListRow(p) {
  return {
    id: p.id, username: p.username, name: p.display_name, hasAccount: !!p.username, emailVerified: !!p.email_verified,
    createdAt: p.created_at, registeredAt: p.registered_at, lastSeen: p.last_seen, appVersion: p.app_version,
    banned: !!p.banned, banReason: p.ban_reason, banUntil: p.ban_until, coins: p.coins, cars: p.cars_owned, story: p.story_done,
    note: p.admin_note, hasPii: !!p.pii,
  };
}

export async function adminPlayerRoutes(req, env, url, path, audit) {
  const m = req.method; const now = Date.now();
  const one = (id) => env.DB.prepare('SELECT * FROM players WHERE id = ?').bind(id).first();

  if (path === '/overview' && m === 'GET') {
    const q = (sql, ...a) => env.DB.prepare(sql).bind(...a).first().then((r) => (r ? r.n : 0));
    const [players, accounts, banned, d1, d7, saves, pending, verified] = await Promise.all([
      q('SELECT COUNT(*) n FROM players'), q('SELECT COUNT(*) n FROM players WHERE username IS NOT NULL'), q('SELECT COUNT(*) n FROM players WHERE banned = 1'),
      q('SELECT COUNT(*) n FROM players WHERE last_seen > ?', now - 86400_000), q('SELECT COUNT(*) n FROM players WHERE last_seen > ?', now - 7 * 86400_000),
      q('SELECT COUNT(*) n FROM saves'), q('SELECT COUNT(*) n FROM inbox WHERE player_id != \'*\' AND delivered_at IS NULL AND revoked = 0'),
      q('SELECT COUNT(*) n FROM players WHERE email_verified = 1'),
    ]);
    const versions = await env.DB.prepare('SELECT app_version v, COUNT(*) n FROM players WHERE last_seen > ? GROUP BY app_version ORDER BY app_version DESC LIMIT 10').bind(now - 30 * 86400_000).all();
    const vault = await getSetting(env, 'vault');
    return json({ ok: true, overview: { players, accounts, banned, active24h: d1, active7d: d7, saves, pendingInbox: pending, verified, versions: versions.results, vault: !!vault, email: mailEnabled(env), mailProvider: mailProvider(env), mailFrom: env.SMTP_USER || env.MAIL_FROM || null } });
  }

  if (path === '/players' && m === 'GET') {
    const sp = url.searchParams; const where = []; const args = [];
    const q = str(sp.get('q') || '', 60).toLowerCase();
    if (q) {
      if (q.includes('@')) { where.push('email_hash = ?'); args.push(await emailHash(q)); }
      else { where.push('(id LIKE ? OR username LIKE ? OR LOWER(display_name) LIKE ?)'); args.push(`%${q}%`, `%${q}%`, `%${q}%`); }
    }
    const f = sp.get('filter');
    if (f === 'accounts') where.push('username IS NOT NULL');
    if (f === 'guests') where.push('username IS NULL');
    if (f === 'banned') where.push('banned = 1');
    if (f === 'online') { where.push('last_seen > ?'); args.push(now - 15 * 60_000); }
    if (f === 'today') { where.push('last_seen > ?'); args.push(now - 86400_000); }
    const sort = { seen: 'last_seen DESC', created: 'created_at DESC', coins: 'coins DESC', name: 'username ASC' }[sp.get('sort')] || 'last_seen DESC';
    const sql = where.length ? ' WHERE ' + where.join(' AND ') : '';
    const limit = Math.min(200, Math.max(1, Number(sp.get('limit') || 50)));
    const offset = Math.max(0, Number(sp.get('offset') || 0));
    const total = await env.DB.prepare('SELECT COUNT(*) n FROM players' + sql).bind(...args).first();
    const rows = await env.DB.prepare(`SELECT * FROM players${sql} ORDER BY ${sort} LIMIT ? OFFSET ?`).bind(...args, limit, offset).all();
    return json({ ok: true, total: total.n, items: rows.results.map(playerListRow) });
  }

  if (path === '/broadcasts' && m === 'GET') {
    const rows = await env.DB.prepare("SELECT i.*, (SELECT COUNT(*) FROM inbox_claims c WHERE c.inbox_id = i.id) claims FROM inbox i WHERE player_id = '*' ORDER BY id DESC LIMIT 100").all();
    return json({ ok: true, items: rows.results.map((r) => ({ id: r.id, kind: r.kind, title: r.title, body: r.body, payload: JSON.parse(r.payload), createdAt: r.created_at, expiresAt: r.expires_at, revoked: !!r.revoked, claims: r.claims })) });
  }
  if (path === '/broadcasts' && m === 'POST') {
    const b = await readJson(req);
    if (b.kind === 'op') throw new HttpError(400, 'BAD_FIELD', 'edits cannot be broadcast; send them to one player');
    const it = inboxFromBody(b);
    // gifts to everyone: random rewards are resolved once (same for everybody)
    const payload = it.kind === 'gift' ? JSON.stringify(resolveRewards(it.rewards)) : it.payload;
    const r = await env.DB.prepare('INSERT INTO inbox (player_id, kind, title, body, payload, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)').bind('*', it.kind, it.title, it.body, payload, now, it.expires_at).run();
    await audit('broadcast', it.title || it.kind, it.summary);
    return json({ ok: true, id: r.meta.last_row_id });
  }
  const bc = /^\/broadcasts\/(\d+)$/.exec(path);
  if (bc && m === 'DELETE') {
    await env.DB.prepare("UPDATE inbox SET revoked = 1 WHERE id = ? AND player_id = '*'").bind(Number(bc[1])).run();
    await audit('broadcast_revoke', bc[1]);
    return json({ ok: true });
  }

  if (path === '/settings' && m === 'GET') return json({ ok: true, settings: await getSetting(env, 'game', {}) });
  if (path === '/settings' && m === 'PUT') {
    const b = await readJson(req, 16384); const cur = await getSetting(env, 'game', {});
    const next = { ...cur };
    for (const k of ['announcementFa', 'announcementEn', 'maintenanceFa', 'maintenanceEn']) if (b[k] !== undefined) next[k] = str(b[k], 600);
    if (b.maintenanceOn !== undefined) next.maintenanceOn = !!b.maintenanceOn;
    if (b.minVersion !== undefined) { const v = Number(b.minVersion); if (!Number.isInteger(v) || v < 0 || v > 100000) throw new HttpError(400, 'BAD_FIELD', 'minVersion'); next.minVersion = v; }
    if ((next.announcementFa || '') !== (cur.announcementFa || '') || (next.announcementEn || '') !== (cur.announcementEn || '')) next.announcementId = now;
    await putSetting(env, 'game', next);
    await audit('settings', '', next);
    return json({ ok: true, settings: next });
  }

  // ---- e-mail: send a test message to check the Gmail / Brevo setup
  if (path === '/mail/test' && m === 'POST') {
    const b = await readJson(req, 2048);
    const to = vEmail(b.to);
    if (!to) throw new HttpError(400, 'BAD_EMAIL', 'valid e-mail address required');
    if ((await hit(env, 'mailtest', 3600_000)) > 20) throw new HttpError(429, 'RATE_LIMITED', 'too many test mails, try again later');
    const r = await sendMailVerbose(env, to, 'AMIN RACING 3D – ایمیل آزمایشی', 'سلام! اگر این را می‌بینی، ارسال ایمیل سرور AMIN RACING 3D درست کار می‌کند و کدهای تأیید و بازیابی رمز به بازیکن‌ها می‌رسد.\n\nHello! E-mail sending from the AMIN RACING 3D server works.');
    await audit('mail_test', (r.provider || 'none') + (r.ok ? ' ok' : ' failed'));
    return json({ ok: r.ok, provider: r.provider, error: r.error || null });
  }

  // ---- vault (second password). Only wrapped key material reaches the server.
  if (path === '/vault' && m === 'GET') {
    const [sealed, missing] = await Promise.all([
      env.DB.prepare('SELECT COUNT(*) n FROM players WHERE username IS NOT NULL AND pii IS NOT NULL').first(),
      env.DB.prepare('SELECT COUNT(*) n FROM players WHERE username IS NOT NULL AND pii IS NULL').first(),
    ]);
    return json({ ok: true, vault: await getSetting(env, 'vault'), sealed: sealed ? sealed.n : 0, missing: missing ? missing.n : 0 });
  }
  if (path === '/vault' && m === 'POST') {
    const b = await readJson(req, 32768); const cur = await getSetting(env, 'vault');
    const pj = b.publicJwk || {};
    if (typeof pj.x !== 'string' || typeof pj.y !== 'string' || !b.wrapped || typeof b.wrapped.ct !== 'string' || typeof b.wrapped.iv !== 'string' || typeof b.salt !== 'string') throw new HttpError(400, 'BAD_FIELD', 'publicJwk {x,y}, wrapped {iv,ct}, salt required');
    const iter = Number(b.iter); if (!Number.isInteger(iter) || iter < 100000 || iter > 5000000) throw new HttpError(400, 'BAD_FIELD', 'iter 100000..5000000');
    if (cur && (cur.publicJwk.x !== pj.x || cur.publicJwk.y !== pj.y)) {
      // a NEW key pair makes existing encrypted data unreadable: only on explicit request
      if (b.replaceKey !== true) throw new HttpError(409, 'VAULT_EXISTS', 'vault already set; change the second password instead (same key), or send replaceKey: true');
    }
    const v = { publicJwk: { x: pj.x, y: pj.y }, wrapped: { iv: b.wrapped.iv, ct: b.wrapped.ct }, salt: b.salt, iter, kid: cur && cur.publicJwk.x === pj.x ? cur.kid : 'k' + now.toString(36), updatedAt: now };
    await putSetting(env, 'vault', v);
    await audit(cur ? (b.replaceKey ? 'vault_replace_key' : 'vault_change_password') : 'vault_setup', v.kid);
    return json({ ok: true, vault: v });
  }

  // ---- forgotten second password: start a new vault. The old key cannot be recovered without
  // its password, so encrypted contact info is archived (pii_old + settings 'vault_old'), never
  // shown, and refilled automatically as players sign in with their e-mail again. Needs the panel
  // password typed again plus the word RESET; rate limited and written to the audit log.
  if (path === '/vault/reset' && m === 'POST') {
    if ((await hit(env, 'vaultreset:' + (await ipHash(req)), 900_000)) > 5) throw new HttpError(429, 'RATE_LIMITED', 'too many attempts; wait 15 minutes');
    const b = await readJson(req, 4096);
    if (b.confirm !== 'RESET') throw new HttpError(400, 'CONFIRM_REQUIRED', 'type RESET to confirm');
    const pwOk = !!env.ADMIN_PASSWORD && safeEqual(await sha256Hex('pw:' + String(b.password || '')), await sha256Hex('pw:' + env.ADMIN_PASSWORD));
    // 403, not 401: a 401 would log the admin out of the panel
    if (!pwOk) { await audit('vault_reset_failed'); throw new HttpError(403, 'BAD_PASSWORD', 'wrong panel password'); }
    const cur = await getSetting(env, 'vault');
    if (!cur) throw new HttpError(409, 'NO_VAULT', 'there is no vault to reset');
    const cnt = await env.DB.prepare('SELECT COUNT(*) n FROM players WHERE pii IS NOT NULL').first();
    await env.DB.batch([
      env.DB.prepare('UPDATE players SET pii_old = pii, pii = NULL WHERE pii IS NOT NULL'),
      env.DB.prepare('INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at')
        .bind('vault_old', JSON.stringify({ ...cur, resetAt: now }), now),
      env.DB.prepare("DELETE FROM settings WHERE key = 'vault'"),
    ]);
    const archived = cnt ? cnt.n : 0;
    await audit('vault_reset', cur.kid || '', 'archived ' + archived);
    return json({ ok: true, archived });
  }

  const pm = /^\/players\/(p_[a-z0-9]{16,40})(\/[a-z_/0-9-]*)?$/.exec(path);
  if (!pm) return null;
  const id = pm[1]; const sub = pm[2] || '';
  const p = await one(id);
  if (!p) throw new HttpError(404, 'NOT_FOUND', 'player not found');

  if (sub === '' && m === 'GET') {
    const [save, hist, reds, inbox, tokens] = await Promise.all([
      env.DB.prepare('SELECT version, updated_at, app_version, LENGTH(data) size FROM saves WHERE player_id = ?').bind(id).first(),
      env.DB.prepare('SELECT id, version, at, reason, LENGTH(data) size FROM save_history WHERE player_id = ? ORDER BY id DESC LIMIT 20').bind(id).all(),
      env.DB.prepare('SELECT id, code_display, grants, created_at FROM redemptions WHERE player_id = ? ORDER BY id DESC LIMIT 100').bind(id).all(),
      env.DB.prepare('SELECT * FROM inbox WHERE player_id = ? ORDER BY id DESC LIMIT 50').bind(id).all(),
      env.DB.prepare('SELECT COUNT(*) n, MAX(last_used) last FROM player_tokens WHERE player_id = ?').bind(id).first(),
    ]);
    return json({
      ok: true, player: playerListRow(p), pii: p.pii ? JSON.parse(p.pii) : null,
      save: save || null, history: hist.results,
      redemptions: reds.results.map((r) => ({ ...r, grants: JSON.parse(r.grants) })),
      inbox: inbox.results.map((r) => ({ id: r.id, kind: r.kind, title: r.title, body: r.body, payload: JSON.parse(r.payload), createdAt: r.created_at, deliveredAt: r.delivered_at, revoked: !!r.revoked })),
      sessions: tokens ? tokens.n : 0, lastLogin: tokens ? tokens.last : null,
    });
  }
  if (sub === '' && m === 'PUT') {
    const b = await readJson(req, 8192); const sets = []; const args = [];
    if (b.name !== undefined) { const n = vName(b.name); if (!n) throw new HttpError(400, 'BAD_FIELD', 'name 1..40 chars'); sets.push('display_name = ?'); args.push(n); }
    if (b.username !== undefined) {
      if (!p.username) throw new HttpError(400, 'BAD_FIELD', 'guest players have no username');
      const u = vUsername(b.username); if (!u) throw new HttpError(400, 'BAD_FIELD', 'username: 3-20 of a-z 0-9 _');
      const other = await env.DB.prepare('SELECT 1 FROM players WHERE username = ? AND id != ?').bind(u, id).first();
      if (other) throw new HttpError(409, 'USERNAME_TAKEN', 'username taken');
      sets.push('username = ?'); args.push(u);
    }
    if (b.note !== undefined) { sets.push('admin_note = ?'); args.push(str(b.note, 1000)); }
    if (b.emailVerified !== undefined) { sets.push('email_verified = ?'); args.push(b.emailVerified ? 1 : 0); }
    if (b.email !== undefined || b.phone !== undefined) {
      if (!p.username) throw new HttpError(400, 'BAD_FIELD', 'guest players have no contact data');
      const email = vEmail(b.email); if (!email) throw new HttpError(400, 'BAD_FIELD', 'email (full address) required with phone');
      const phone = vPhone(b.phone ?? ''); if (phone === null) throw new HttpError(400, 'BAD_FIELD', 'phone');
      sets.push('email_hash = ?', 'pii = ?'); args.push(await emailHash(email), await sealPii(env, { email, phone }));
    }
    if (!sets.length) throw new HttpError(400, 'BAD_FIELD', 'nothing to change');
    await env.DB.prepare(`UPDATE players SET ${sets.join(', ')} WHERE id = ?`).bind(...args, id).run();
    await audit('player_edit', id, Object.keys(b).filter((k) => k !== 'email' && k !== 'phone').join(',') + (b.email !== undefined ? ',contact' : ''));
    return json({ ok: true, player: playerListRow(await one(id)) });
  }
  if (sub === '' && m === 'DELETE') {
    await env.DB.batch([
      env.DB.prepare('DELETE FROM players WHERE id = ?').bind(id),
      env.DB.prepare('DELETE FROM player_tokens WHERE player_id = ?').bind(id),
      env.DB.prepare('DELETE FROM saves WHERE player_id = ?').bind(id),
      env.DB.prepare('DELETE FROM save_history WHERE player_id = ?').bind(id),
      env.DB.prepare('DELETE FROM inbox WHERE player_id = ?').bind(id),
      env.DB.prepare('DELETE FROM email_codes WHERE player_id = ?').bind(id),
    ]);
    await audit('player_delete', id, p.username || '');
    return json({ ok: true });
  }
  if (sub === '/ban' && m === 'POST') {
    const b = await readJson(req, 4096);
    const days = b.days === null || b.days === undefined || b.days === '' ? null : Number(b.days);
    if (days !== null && (!Number.isFinite(days) || days <= 0 || days > 3650)) throw new HttpError(400, 'BAD_FIELD', 'days 0..3650 or null (permanent)');
    const until = days === null ? null : now + Math.round(days * 86400_000);
    await env.DB.prepare('UPDATE players SET banned = 1, ban_reason = ?, ban_until = ? WHERE id = ?').bind(str(b.reason, 300), until, id).run();
    await audit('ban', id, { reason: str(b.reason, 300), until });
    return json({ ok: true, player: playerListRow(await one(id)) });
  }
  if (sub === '/unban' && m === 'POST') {
    await env.DB.prepare("UPDATE players SET banned = 0, ban_reason = '', ban_until = NULL WHERE id = ?").bind(id).run();
    await audit('unban', id);
    return json({ ok: true, player: playerListRow(await one(id)) });
  }
  if (sub === '/password' && m === 'POST') {
    if (!p.username) throw new HttpError(400, 'BAD_FIELD', 'guest players have no password');
    const b = await readJson(req, 4096);
    if (!vPassword(b.password)) throw new HttpError(400, 'BAD_FIELD', 'password: 8..128 characters');
    const f = await newPasswordFields(b.password);
    await env.DB.batch([
      env.DB.prepare('UPDATE players SET pass_hash = ?, pass_salt = ?, pass_iter = ? WHERE id = ?').bind(f.pass_hash, f.pass_salt, f.pass_iter, id),
      ...(b.logoutAll ? [env.DB.prepare('DELETE FROM player_tokens WHERE player_id = ?').bind(id)] : []),
    ]);
    await audit('password_set', id, b.logoutAll ? 'logout all' : '');
    return json({ ok: true });
  }
  if (sub === '/logout' && m === 'POST') {
    const r = await env.DB.prepare('DELETE FROM player_tokens WHERE player_id = ?').bind(id).run();
    await audit('logout_all', id, { sessions: r.meta.changes });
    return json({ ok: true, sessions: r.meta.changes });
  }
  if (sub === '/inbox' && m === 'POST') {
    const it = inboxFromBody(await readJson(req));
    const payload = it.kind === 'gift' ? JSON.stringify(resolveRewards(it.rewards)) : it.payload;
    const r = await env.DB.prepare('INSERT INTO inbox (player_id, kind, title, body, payload, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)').bind(id, it.kind, it.title, it.body, payload, now, it.expires_at).run();
    await audit('inbox_' + it.kind, id, it.summary);
    return json({ ok: true, id: r.meta.last_row_id });
  }
  const ib = /^\/inbox\/(\d+)$/.exec(sub);
  if (ib && m === 'DELETE') {
    const r = await env.DB.prepare('UPDATE inbox SET revoked = 1 WHERE id = ? AND player_id = ? AND delivered_at IS NULL').bind(Number(ib[1]), id).run();
    await audit('inbox_revoke', id, ib[1]);
    return json({ ok: true, revoked: r.meta.changes });
  }
  if (sub === '/save' && m === 'GET') {
    const s = await env.DB.prepare('SELECT * FROM saves WHERE player_id = ?').bind(id).first();
    await audit('save_view', id);
    return json({ ok: true, save: s || null });
  }
  const hs = /^\/save\/history\/(\d+)$/.exec(sub);
  if (hs && m === 'GET') {
    const s = await env.DB.prepare('SELECT * FROM save_history WHERE id = ? AND player_id = ?').bind(Number(hs[1]), id).first();
    if (!s) throw new HttpError(404, 'NOT_FOUND', 'no such snapshot');
    return json({ ok: true, snapshot: s });
  }
  if (sub === '/save/restore' && m === 'POST') {
    const b = await readJson(req, 4096);
    const s = await env.DB.prepare('SELECT * FROM save_history WHERE id = ? AND player_id = ?').bind(Number(b.historyId), id).first();
    if (!s) throw new HttpError(404, 'NOT_FOUND', 'no such snapshot');
    const cur = await env.DB.prepare('SELECT * FROM saves WHERE player_id = ?').bind(id).first();
    const version = (cur ? cur.version : 0) + 1;
    const stmts = [
      env.DB.prepare('INSERT INTO saves (player_id, data, version, updated_at, app_version) VALUES (?, ?, ?, ?, 0) ON CONFLICT(player_id) DO UPDATE SET data = excluded.data, version = excluded.version, updated_at = excluded.updated_at').bind(id, s.data, version, now),
      env.DB.prepare('INSERT INTO inbox (player_id, kind, title, body, payload, created_at) VALUES (?, ?, ?, ?, ?, ?)').bind(id, 'op', 'بازگردانی ذخیره', 'ذخیرهٔ بازی‌ات توسط مدیر بازگردانی شد.', JSON.stringify([{ op: 'reload_save' }]), now),
    ];
    if (cur) stmts.push(env.DB.prepare('INSERT INTO save_history (player_id, data, version, at, reason) VALUES (?, ?, ?, ?, ?)').bind(id, cur.data, cur.version, now, 'before restore'));
    await env.DB.batch(stmts);
    await audit('save_restore', id, { from: s.id, version });
    return json({ ok: true, version });
  }
  throw new HttpError(404, 'NOT_FOUND', 'unknown player endpoint');
}
