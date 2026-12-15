// End-to-end test of accounts, cloud saves, inbox, bans, vault and the admin player panel.
//   BASE=http://127.0.0.1:8787 ADMIN_PASSWORD=... node test/accounts.test.mjs
// Uses a local / staging database (creates test players).

const BASE = process.env.BASE || 'http://127.0.0.1:8787';
const PW = process.env.ADMIN_PASSWORD || 'local-test-password-123';
let passed = 0, failed = 0;
const run = Date.now().toString(36);
function check(cond, name, extra) {
  if (cond) { passed++; console.log('  ✓ ' + name); }
  else { failed++; console.log('  ✗ ' + name + (extra !== undefined ? '  -> ' + JSON.stringify(extra).slice(0, 400) : '')); }
}
const ip = () => '10.' + (1 + Math.floor(Math.random() * 200)) + '.' + Math.floor(Math.random() * 250) + '.' + Math.floor(Math.random() * 250);
let cookie = '';
async function req(method, path, body, headers = {}) {
  const h = { 'cf-connecting-ip': ip(), ...headers };
  if (body !== undefined) h['content-type'] = 'application/json';
  const r = await fetch(BASE + path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text(); let j; try { j = JSON.parse(text); } catch { j = text; }
  return { status: r.status, j, sc: r.headers.get('set-cookie') };
}
const admin = (m, p, b) => req(m, '/admin/api' + p, b, { cookie, 'x-admin-request': '1' });
async function device() {
  const r = await req('POST', '/v1/register', { app: 'com.amin.racing3d', versionCode: 7 });
  return { id: r.j.playerId, auth: 'Bearer ' + r.j.playerId + '.' + r.j.token };
}
const as = (p, m, path, b, extra = {}) => req(m, path, b, { authorization: p.auth, 'x-app-version': '7', ...extra });

// ---- browser-side vault crypto (same algorithms as admin.html)
const te = new TextEncoder();
const b64 = (u) => Buffer.from(new Uint8Array(u)).toString('base64');
const unb64 = (s) => new Uint8Array(Buffer.from(s, 'base64'));
async function wrapKey(pass, salt, iter) {
  const k = await crypto.subtle.importKey('raw', te.encode(pass), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: iter }, k, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
}
async function openPii(privKey, env) {
  const e = JSON.parse(typeof env === 'string' ? env : JSON.stringify(env));
  const epk = await crypto.subtle.importKey('jwk', { kty: 'EC', crv: 'P-256', x: e.epk.x, y: e.epk.y, ext: true }, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
  const bits = await crypto.subtle.deriveBits({ name: 'ECDH', public: epk }, privKey, 256);
  const hk = await crypto.subtle.importKey('raw', bits, 'HKDF', false, ['deriveKey']);
  const key = await crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(16), info: te.encode('amin-pii-v1') }, hk, { name: 'AES-GCM', length: 256 }, false, ['decrypt']);
  return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(e.iv) }, key, unb64(e.ct))));
}

console.log('admin login + vault');
const login = await req('POST', '/admin/api/login', { password: PW });
cookie = (login.sc || '').split(';')[0];
check(login.status === 200, 'admin login');
check((await req('GET', '/admin/api/players')).status === 401, 'player list needs admin login');
let vault = (await admin('GET', '/vault')).j.vault;
const VPASS = 'second-vault-pass-' + run;
let priv;
// an account created BEFORE the vault exists has no stored contact info (legacy players)
let legacy = null;
if (!vault) {
  const ld = await device(); const lu = ('old_' + run).slice(0, 20); const le = `Old.${run}@Example.com`;
  const lr = await as(ld, 'POST', '/v1/account/register', { username: lu, name: 'قدیمی', email: le, password: 'pass-' + run });
  check(lr.status === 200, 'legacy account registered before the vault exists');
  legacy = { id: ld.id, user: lu, email: le };
}
if (!vault) {
  const kp = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
  const pubJ = await crypto.subtle.exportKey('jwk', kp.publicKey);
  const privJ = await crypto.subtle.exportKey('jwk', kp.privateKey);
  const salt = crypto.getRandomValues(new Uint8Array(16)); const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await wrapKey(VPASS, salt, 200000), te.encode(JSON.stringify(privJ)));
  const r = await admin('POST', '/vault', { publicJwk: { x: pubJ.x, y: pubJ.y }, wrapped: { iv: b64(iv), ct: b64(ct) }, salt: b64(salt), iter: 200000 });
  check(r.status === 200 && r.j.vault.kid, 'vault set up (only the wrapped key is stored)', r.j);
  vault = r.j.vault;
  check(!JSON.stringify(vault).includes(privJ.d), 'server never receives the raw private key');
  const r2 = await admin('POST', '/vault', { publicJwk: { x: 'AAAA', y: 'BBBB' }, wrapped: { iv: 'a', ct: 'b' }, salt: 'c', iter: 200000 });
  check(r2.status === 409, 'a second key pair is refused without replaceKey');
}
{
  // unlock exactly like the dashboard: derive from the second password and unwrap
  try {
    const k = await wrapKey(VPASS, unb64(vault.salt), vault.iter);
    const privJ = JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(vault.wrapped.iv) }, k, unb64(vault.wrapped.ct))));
    priv = await crypto.subtle.importKey('jwk', privJ, { name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']);
    check(true, 'vault unlocks with the second password');
  } catch { check(false, 'vault unlocks with the second password (re-run on a fresh DB)'); }
  let wrongOk = true;
  try { const k = await wrapKey('wrong-pass', unb64(vault.salt), vault.iter); await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(vault.wrapped.iv) }, k, unb64(vault.wrapped.ct)); } catch { wrongOk = false; }
  check(!wrongOk, 'wrong second password cannot open the vault');
}

if (legacy) {
  check(!(await admin('GET', '/players/' + legacy.id)).j.pii, 'legacy account starts without contact info');
  const v0 = (await admin('GET', '/vault')).j;
  check(v0.missing >= 1 && typeof v0.sealed === 'number', 'vault reports sealed / missing counts', v0);
  check((await req('POST', '/v1/account/login', { login: legacy.user, password: 'pass-' + run })).status === 200, 'legacy login by username');
  check(!(await admin('GET', '/players/' + legacy.id)).j.pii, 'username login cannot backfill (e-mail unknown)');
  check((await req('POST', '/v1/account/login', { login: legacy.email.toUpperCase(), password: 'wrong-pass' })).j.error === 'BAD_LOGIN', 'wrong password never backfills');
  check(!(await admin('GET', '/players/' + legacy.id)).j.pii, 'still empty after a failed login');
  check((await req('POST', '/v1/account/login', { login: legacy.email.toUpperCase(), password: 'pass-' + run })).status === 200, 'legacy login by e-mail');
  const ld = await admin('GET', '/players/' + legacy.id);
  check(ld.j.pii && !JSON.stringify(ld.j).includes(legacy.email.toLowerCase()), 'e-mail login backfills the vault (encrypted)');
  if (priv && ld.j.pii) { const lp = await openPii(priv, ld.j.pii); check(lp.email === legacy.email.toLowerCase(), 'backfilled e-mail decrypts', lp); }
  const v1 = (await admin('GET', '/vault')).j;
  check(v1.missing === v0.missing - 1 && v1.sealed === v0.sealed + 1, 'counts move after the backfill', { v0, v1 });
}

console.log('accounts');
const d1 = await device();
const user = ('amin_' + run).slice(0, 20);
const email = `Amin.${run}@Example.com`;
check((await as(d1, 'GET', '/v1/save')).status === 403, 'cloud save needs an account');
check((await as(d1, 'POST', '/v1/account/register', { username: 'ab', name: 'A', email, password: '12345678' })).j.error === 'BAD_USERNAME', 'short username rejected');
check((await as(d1, 'POST', '/v1/account/register', { username: user, name: 'امین', email: 'bad', password: '12345678' })).j.error === 'BAD_EMAIL', 'bad e-mail rejected');
check((await as(d1, 'POST', '/v1/account/register', { username: user, name: 'امین', email, password: '123' })).j.error === 'WEAK_PASSWORD', 'weak password rejected');
check((await as(d1, 'POST', '/v1/account/register', { username: user, name: 'امین', email, password: 'pass-' + run, phone: '۰۹۱۲۳۴۵۶۷۸۹' })).status === 200, 'register account (Persian digits in phone accepted)');
check((await as(d1, 'POST', '/v1/account/register', { username: user + 'x', name: 'x', email: 'x' + email, password: 'pass-' + run })).j.error === 'ACCOUNT_EXISTS', 'one account per device identity');
const d2 = await device();
check((await as(d2, 'POST', '/v1/account/register', { username: user.toUpperCase(), name: 'x', email: 'y@z.com', password: 'pass-' + run })).j.error === 'USERNAME_TAKEN', 'username unique (case-insensitive)');
check((await as(d2, 'POST', '/v1/account/register', { username: user.slice(0, 18) + 'q2', name: 'x', email: email.toLowerCase(), password: 'pass-' + run })).j.error === 'EMAIL_TAKEN', 'e-mail unique (case-insensitive)');
const me = await as(d1, 'GET', '/v1/account/me');
check(me.j.profile.username === user && me.j.profile.name === 'امین', 'me returns the profile', me.j);
check((await req('POST', '/v1/account/login', { login: user, password: 'wrong-pass' })).j.error === 'BAD_LOGIN', 'wrong password rejected');

console.log('cloud save + login on another phone');
const s1 = await as(d1, 'PUT', '/v1/save', { data: '{"coins":5000}', baseVersion: 0, summary: { coins: 5000, cars: 3, story: 2 } });
check(s1.status === 200 && s1.j.version === 1, 'upload save v1', s1.j);
const s2 = await as(d1, 'PUT', '/v1/save', { data: '{"coins":6000}', baseVersion: 1, summary: { coins: 6000, cars: 3, story: 2 } });
check(s2.j.version === 2, 'upload save v2');
check((await as(d1, 'PUT', '/v1/save', { data: '{"coins":1}', baseVersion: 1 })).j.error === 'SAVE_CONFLICT', 'stale upload is refused (no silent overwrite)');
const lg = await req('POST', '/v1/account/login', { login: email.toUpperCase(), password: 'pass-' + run, device: 'test phone' });
check(lg.status === 200 && lg.j.playerId === d1.id && lg.j.save.version === 2, 'login with e-mail on a new phone finds the save', lg.j);
const phone2 = { id: lg.j.playerId, auth: 'Bearer ' + lg.j.playerId + '.' + lg.j.token };
const dl = await as(phone2, 'GET', '/v1/save');
check(dl.j.save && dl.j.save.data === '{"coins":6000}', 'download the save on the new phone');

console.log('admin god panel');
const list = await admin('GET', '/players?q=' + encodeURIComponent(user));
check(list.j.items?.length === 1 && list.j.items[0].coins === 6000 && list.j.items[0].cars === 3, 'search player by username', list.j);
check((await admin('GET', '/players?q=' + encodeURIComponent(email))).j.items?.[0]?.id === d1.id, 'search player by e-mail');
check((await admin('GET', '/players?q=' + encodeURIComponent('امین'))).j.items.some((x) => x.id === d1.id), 'search player by display name');
const det = await admin('GET', '/players/' + d1.id);
check(det.status === 200 && det.j.save.version === 2 && det.j.sessions >= 1, 'player detail', det.j);
check(det.j.pii && !JSON.stringify(det.j).includes(email.toLowerCase()), 'contact data is encrypted at rest');
if (priv && det.j.pii) {
  const pii = await openPii(priv, det.j.pii);
  check(pii.email === email.toLowerCase() && pii.phone === '09123456789', 'vault decrypts e-mail + phone', pii);
}
check(!JSON.stringify(det.j).includes('pass_hash') && !JSON.stringify(list.j).includes('pass'), 'password hashes never leave the server');
check((await admin('PUT', '/players/' + d1.id, { name: 'Amin K', note: 'VIP' })).j.player?.name === 'Amin K', 'admin renames player + note');
check((await admin('POST', '/players/' + d1.id + '/inbox', { kind: 'op', ops: [{ op: 'coins_set', value: 999999 }, { op: 'car_remove', car: 3 }], title: 'edit' })).status === 200, 'queue edits (coins / remove car)');
check((await admin('POST', '/players/' + d1.id + '/inbox', { kind: 'op', ops: [{ op: 'car_remove', car: 0 }] })).status === 400, 'starter car cannot be removed');
check((await admin('POST', '/players/' + d1.id + '/inbox', { kind: 'gift', title: 'هدیه', rewards: [{ type: 'money', amount: 1000 }, { type: 'mythic', mode: 'specific', level: 15 }] })).status === 200, 'send a personal gift');
check((await admin('POST', '/players/' + d1.id + '/inbox', { kind: 'message', title: 'سلام', body: 'خوش آمدی' })).status === 200, 'send a personal message');
const bc = await admin('POST', '/broadcasts', { kind: 'gift', title: 'Event ' + run, rewards: [{ type: 'money', amount: 77 }] });
check(bc.status === 200, 'broadcast a gift to everyone');
check((await admin('POST', '/broadcasts', { kind: 'op', ops: [{ op: 'reset_progress' }] })).status === 400, 'edits can never be broadcast');
const ib = await as(phone2, 'GET', '/v1/inbox');
const kinds = ib.j.items?.map((x) => x.kind) || [];
check(kinds.includes('op') && kinds.includes('gift') && kinds.includes('message') && ib.j.items.some((x) => x.id === bc.j.id), 'player inbox has edits, gift, message and broadcast', ib.j);
const gift = ib.j.items.find((x) => x.kind === 'gift' && !x.broadcast);
check(gift && gift.payload.some((g) => g.g === 'cars' && g.ids[0] === 28), 'gift resolved server-side (mythic 15 = car 28)', gift);
const ack = await as(phone2, 'POST', '/v1/inbox/ack', { ids: ib.j.items.map((x) => x.id) });
check(ack.j.acked === ib.j.items.length, 'ack inbox');
check((await as(phone2, 'GET', '/v1/inbox')).j.items.length === 0, 'acked items are not delivered twice');
const other = await device();
check((await as(other, 'GET', '/v1/inbox')).j.items.some((x) => x.id === bc.j.id), 'broadcast reaches other players');
check((await admin('DELETE', '/broadcasts/' + bc.j.id)).status === 200 && !(await as(await device(), 'GET', '/v1/inbox')).j.items.some((x) => x.id === bc.j.id), 'revoked broadcast disappears');

console.log('password reset by admin + ban');
check((await admin('POST', '/players/' + d1.id + '/password', { password: 'new-pass-' + run, logoutAll: true })).status === 200, 'admin sets a new password');
check((await as(phone2, 'GET', '/v1/save')).status === 401, 'old login tokens revoked');
check((await req('POST', '/v1/account/login', { login: user, password: 'pass-' + run })).j.error === 'BAD_LOGIN', 'old password no longer works');
const lg2 = await req('POST', '/v1/account/login', { login: user, password: 'new-pass-' + run });
check(lg2.status === 200, 'new password works');
const phone3 = { auth: 'Bearer ' + lg2.j.playerId + '.' + lg2.j.token };
const ban = await admin('POST', '/players/' + d1.id + '/ban', { reason: 'cheating', days: 2 });
check(ban.j.player?.banned && ban.j.player.banUntil > Date.now(), 'temporary ban');
const bm = await as(phone3, 'GET', '/v1/account/me');
check(bm.status === 200 && bm.j.profile.ban.banned && bm.j.profile.ban.reason === 'cheating', 'banned player sees the reason');
check((await as(phone3, 'PUT', '/v1/save', { data: 'x', baseVersion: 9 })).j.error === 'BANNED', 'banned player cannot upload');
check((await req('POST', '/v1/account/login', { login: user, password: 'new-pass-' + run })).j.error === 'BANNED', 'banned player cannot log in');
check((await admin('GET', '/players?filter=banned')).j.items.some((x) => x.id === d1.id), 'banned filter');
check((await admin('POST', '/players/' + d1.id + '/unban')).j.player?.banned === false, 'unban');
check((await as(phone3, 'PUT', '/v1/save', { data: '{"coins":7}', baseVersion: 2 })).status === 200, 'unbanned player can play again');

console.log('save history / restore');
const det2 = await admin('GET', '/players/' + d1.id);
check(det2.j.history.length >= 1, 'save history kept', det2.j.history);
const rs = await admin('POST', '/players/' + d1.id + '/save/restore', { historyId: det2.j.history[det2.j.history.length - 1].id });
check(rs.status === 200, 'restore an old save');
const ib2 = await as(phone3, 'GET', '/v1/inbox');
check(ib2.j.items.some((x) => x.kind === 'op' && x.payload[0].op === 'reload_save'), 'restore tells the game to reload');

console.log('settings / config / fancy codes');
check((await admin('PUT', '/settings', { announcementFa: 'سلام ' + run, maintenanceOn: false, minVersion: 6 })).status === 200, 'save game settings');
const cfg = await req('GET', '/v1/config');
check(cfg.j.announcement?.fa === 'سلام ' + run && cfg.j.minVersion === 6 && cfg.j.accounts === true, 'public config', cfg.j);
const mcode = 'MB' + run.toUpperCase().slice(-6);
const mc = await admin('POST', '/codes', { code: mcode, title: 'Lucky box', rewards: [{ type: 'mystery', title: 'شانس', options: [{ weight: 1, label: 'A', rewards: [{ type: 'money', amount: 10 }] }, { weight: 3, label: 'B', rewards: [{ type: 'vehicle', mode: 'specific', car: 29 }] }] }] });
check(mc.status === 200 || mc.status === 201, 'create mystery-box code (Iranian car 29 known)', mc.j);
const mr = await req('POST', '/v1/redeem', { code: mcode }, { authorization: d2.auth, 'idempotency-key': crypto.randomUUID() });
check(mr.j.ok && mr.j.grants[0].g === 'mystery' && mr.j.grants.length === 2 && mr.j.title === 'Lucky box', 'mystery box resolves to exactly one option', mr.j);
const acode = 'AC' + run.toUpperCase().slice(-6);
await admin('POST', '/codes', { code: acode, accountsOnly: true, rewards: [{ type: 'money', amount: 5 }] });
check((await req('POST', '/v1/redeem', { code: acode }, { authorization: other.auth, 'idempotency-key': crypto.randomUUID() })).j.error === 'ACCOUNT_REQUIRED', 'accounts-only code needs an account');
check((await req('POST', '/v1/redeem', { code: acode }, { authorization: phone3.auth, 'idempotency-key': crypto.randomUUID() })).j.ok, 'accounts-only code works for an account');
const ov = await admin('GET', '/overview');
check(ov.j.overview.accounts >= 1 && ov.j.overview.vault === true, 'overview stats', ov.j);
const aud = await admin('GET', '/audit');
check(JSON.stringify(aud.j).includes('ban') && JSON.stringify(aud.j).includes('password_set') && !JSON.stringify(aud.j).includes('new-pass-'), 'audit records actions without secrets');

console.log(`\n${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
