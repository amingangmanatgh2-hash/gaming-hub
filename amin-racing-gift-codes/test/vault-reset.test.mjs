// Vault reset (forgotten second password). Run LAST: it replaces the vault of the test database.
//   BASE=http://127.0.0.1:8787 ADMIN_PASSWORD=... node test/vault-reset.test.mjs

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

async function newVault(pass) {
  const kp = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
  const pubJ = await crypto.subtle.exportKey('jwk', kp.publicKey); const privJ = await crypto.subtle.exportKey('jwk', kp.privateKey);
  const salt = crypto.getRandomValues(new Uint8Array(16)); const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await wrapKey(pass, salt, 200000), te.encode(JSON.stringify(privJ)));
  const r = await admin('POST', '/vault', { publicJwk: { x: pubJ.x, y: pubJ.y }, wrapped: { iv: b64(iv), ct: b64(ct) }, salt: b64(salt), iter: 200000 });
  return { r, priv: await crypto.subtle.importKey('jwk', privJ, { name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']) };
}

console.log('vault reset');
const login = await req('POST', '/admin/api/login', { password: PW });
cookie = (login.sc || '').split(';')[0];
check(login.status === 200, 'admin login');
check((await req('POST', '/admin/api/vault/reset', { password: PW, confirm: 'RESET' })).status === 401, 'reset needs an admin session');

let old = (await admin('GET', '/vault')).j.vault;
if (!old) { const v = await newVault('forgotten-pass-' + run); check(v.r.status === 200, 'old vault created'); old = v.r.j.vault; }

// a player whose e-mail is sealed to the OLD key
const d = await device(); const user = ('rst_' + run).slice(0, 20); const email = `Reset.${run}@Example.com`;
check((await as(d, 'POST', '/v1/account/register', { username: user, name: 'ریست', email, password: 'pass-' + run })).status === 200, 'account registered');
const before = (await admin('GET', '/players/' + d.id)).j;
check(!!before.pii, 'e-mail sealed to the old key');

const bad = await admin('POST', '/vault/reset', { password: 'wrong-panel-password', confirm: 'RESET' });
check(bad.status === 403 && bad.j.error === 'BAD_PASSWORD', 'wrong panel password refused with 403 (does not log the admin out)', bad);
check((await admin('GET', '/vault')).status === 200, 'admin session still valid after the wrong password');
check((await admin('POST', '/vault/reset', { password: PW, confirm: 'yes' })).status === 400, 'RESET confirmation required');
check(!!(await admin('GET', '/vault')).j.vault, 'vault untouched by refused attempts');

const ok = await admin('POST', '/vault/reset', { password: PW, confirm: 'RESET' });
check(ok.status === 200 && ok.j.archived >= 1, 'reset done, sealed e-mails archived', ok.j);
const after = await admin('GET', '/vault');
check(after.j.vault === null && after.j.sealed === 0, 'no vault after the reset; nothing left sealed to the old key', after.j);
check(!(await admin('GET', '/players/' + d.id)).j.pii, 'player shows no contact info until re-filled');
check((await admin('POST', '/vault/reset', { password: PW, confirm: 'RESET' })).status === 409, 'second reset without a vault: 409');

// player side keeps working
check((await req('POST', '/v1/account/login', { login: user, password: 'pass-' + run })).status === 200, 'player can still log in by username');

// new vault with a new second password, then the e-mail refills on the next e-mail login
const nv = await newVault('brand-new-second-pass-' + run);
check(nv.r.status === 200 && nv.r.j.vault.kid !== old.kid, 'new vault created with a new key');
check((await req('POST', '/v1/account/login', { login: email.toUpperCase(), password: 'pass-' + run })).status === 200, 'player logs in with e-mail');
const refilled = (await admin('GET', '/players/' + d.id)).j;
check(!!refilled.pii, 'e-mail sealed again automatically');
if (refilled.pii) { const p = await openPii(nv.priv, refilled.pii); check(p.email === email.toLowerCase(), 'refilled e-mail opens with the NEW second password', p); }

const aud = JSON.stringify((await admin('GET', '/audit')).j);
check(aud.includes('vault_reset') && aud.includes('vault_reset_failed') && !aud.includes(PW), 'audit log records the reset and the failed try, never the password');

console.log(`\n${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
