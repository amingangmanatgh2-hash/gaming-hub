// End-to-end API test. Runs against a live Worker:
//   BASE=http://127.0.0.1:8787 ADMIN_PASSWORD=... node test/api.test.mjs
// (local: `npm run migrate:local && npm run dev` with ADMIN_PASSWORD in .dev.vars)
// Creates test codes prefixed "T-"/"ZZ" and test players – use a local or staging database.

const BASE = process.env.BASE || 'http://127.0.0.1:8787';
const PW = process.env.ADMIN_PASSWORD || 'local-test-password-123';
let passed = 0, failed = 0;
const run = Date.now().toString(36).toUpperCase();

function check(cond, name, extra) {
  if (cond) { passed++; console.log('  ✓ ' + name); }
  else { failed++; console.log('  ✗ ' + name + (extra !== undefined ? '  -> ' + JSON.stringify(extra) : '')); }
}

let cookie = '';
async function req(method, path, body, headers = {}) {
  const h = { ...headers };
  if (body !== undefined) h['content-type'] = 'application/json';
  const r = await fetch(BASE + path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
  const sc = r.headers.get('set-cookie');
  const text = await r.text();
  let j; try { j = JSON.parse(text); } catch { j = text; }
  return { status: r.status, j, sc, text };
}
const admin = (method, path, body, extra = {}) => req(method, '/admin/api' + path, body, { cookie, 'x-admin-request': '1', ...extra });
const idem = () => crypto.randomUUID();

async function newPlayer() {
  const r = await req('POST', '/v1/register', { app: 'com.amin.racing3d', versionCode: 4 }, { 'cf-connecting-ip': '10.0.' + Math.floor(Math.random() * 250) + '.' + Math.floor(Math.random() * 250) });
  return { id: r.j.playerId, auth: 'Bearer ' + r.j.playerId + '.' + r.j.token };
}
const redeem = (p, code, key = idem(), ip) => req('POST', '/v1/redeem', { code }, { authorization: p.auth, 'idempotency-key': key, ...(ip ? { 'cf-connecting-ip': ip } : {}) });

console.log('health');
const h = await req('GET', '/health');
check(h.status === 200 && h.j.ok, 'health ok');

console.log('admin auth');
check((await req('POST', '/admin/api/login', { password: 'wrong-password-xx' }, { 'cf-connecting-ip': '10.9.9.' + (Date.now() % 200) })).status === 401, 'wrong password rejected');
check((await req('GET', '/admin/api/stats')).status === 401, 'stats need login');
const login = await req('POST', '/admin/api/login', { password: PW }, { 'cf-connecting-ip': '10.8.8.' + (Date.now() % 200) });
check(login.status === 200 && /HttpOnly/.test(login.sc) && /SameSite=Strict/.test(login.sc), 'login sets HttpOnly SameSite cookie', login.status);
cookie = (login.sc || '').split(';')[0];
check((await req('POST', '/admin/api/codes', { code: 'X1234' }, { cookie })).status === 403, 'CSRF header required for writes');
check((await admin('POST', '/codes', { code: 'X1234' }, { origin: 'https://evil.example' })).status === 403, 'cross-origin write rejected');
const page = await fetch(BASE + '/admin');
check(page.status === 200 && /nonce-/.test(page.headers.get('content-security-policy') || '') && page.headers.get('x-frame-options') === 'DENY', 'dashboard served with CSP + frame protection');

console.log('create / validation / duplicates');
const C1 = 'T-' + run + '-ONE';
const c1 = await admin('POST', '/codes', { code: C1.toLowerCase(), rewards: [{ type: 'money', amount: 5000 }, { type: 'vehicle', mode: 'specific', car: 3 }], maxUses: 2, campaign: 'test', description: '=cmd|test' });
check(c1.status === 200 && c1.j.item.code === C1 && c1.j.item.maxUses === 2, 'manual code created and upper-cased', c1.j);
const dup = await admin('POST', '/codes', { code: C1.replace(/-/g, ' ').toLowerCase(), rewards: [{ type: 'money', amount: 1 }] });
check(dup.status === 409 && dup.j.error === 'DUPLICATE', 'duplicate detected ignoring case/dashes/spaces', dup.j);
check((await admin('POST', '/codes', { code: 'T' + run + 'BAD', rewards: [{ type: 'nope' }] })).status === 400, 'unknown reward type rejected');
check((await admin('POST', '/codes', { code: 'T' + run + 'BAD', rewards: [{ type: 'money', amount: 3e9 }] })).status === 400, 'money overflow rejected');
check((await admin('POST', '/codes', { code: 'T' + run + 'BAD', rewards: [{ type: 'vehicle', mode: 'specific', car: 99 }] })).status === 400, 'non-existent car rejected');
check((await admin('POST', '/codes', { code: 'T' + run + 'BAD', rewards: [{ type: 'unlock', scope: 'mission', mission: 40 }] })).status === 400, 'non-existent mission rejected');
check((await admin('POST', '/codes', { code: 'AB', rewards: [{ type: 'money', amount: 1 }] })).status === 400, 'too-short code rejected');

console.log('player identity');
const p1 = await newPlayer(), p2 = await newPlayer(), p3 = await newPlayer();
check(/^p_[a-z0-9]{20}$/.test(p1.id), 'player registered', p1.id);
check((await redeem({ auth: 'Bearer ' + p1.id + '.' + 'x'.repeat(43) }, C1)).j.error === 'AUTH', 'forged token rejected');
check((await req('POST', '/v1/redeem', { code: C1 }, { authorization: p1.auth })).status === 400, 'Idempotency-Key required');

console.log('redeem');
const key1 = idem();
// Persian digits / lower case / spaces are normalised
const r1 = await redeem(p1, ' ' + C1.toLowerCase().replace(/-/g, ' ') + ' ', key1);
check(r1.status === 200 && r1.j.ok && !r1.j.replayed, 'redeem ok (normalised input)', r1.j);
check(JSON.stringify(r1.j.grants) === JSON.stringify([{ g: 'money', amount: 5000 }, { g: 'cars', ids: [3] }]), 'server-decided grants', r1.j.grants);
const r1b = await redeem(p1, C1, key1);
check(r1b.status === 200 && r1b.j.replayed && r1b.j.redemptionId === r1.j.redemptionId, 'same Idempotency-Key replays, no double reward', r1b.j);
check((await redeem(p1, 'T-' + run + '-OTHER', key1)).j.error === 'IDEMPOTENCY_CONFLICT', 'key reuse for another code rejected');
check((await redeem(p1, C1)).j.error === 'ALREADY_REDEEMED', 'one per player');
check((await redeem(p2, C1)).status === 200, 'second player ok');
const r3 = await redeem(p3, C1);
check(r3.j.error === 'MAX_USES' && r3.j.message_fa, 'max uses reached (with Persian message)', r3.j);

const CE = 'T' + run + 'EXP';
await admin('POST', '/codes', { code: CE, rewards: [{ type: 'money', amount: 1 }], startsAt: Date.now() - 100000, expiresAt: Date.now() - 1000 });
check((await redeem(p1, CE)).j.error === 'EXPIRED', 'expired');
const CS = 'T' + run + 'SOON';
await admin('POST', '/codes', { code: CS, rewards: [{ type: 'money', amount: 1 }], startsAt: Date.now() + 3600000 });
check((await redeem(p1, CS)).j.error === 'NOT_STARTED', 'not started yet');
const CD = 'T' + run + 'DIS';
await admin('POST', '/codes', { code: CD, rewards: [{ type: 'money', amount: 1 }], status: 'disabled' });
check((await redeem(p1, CD)).j.error === 'DISABLED', 'disabled');
check((await redeem(p1, 'T' + run + 'NOPE')).j.error === 'INVALID', 'unknown code invalid');
const CR = 'T' + run + 'VIP';
await admin('POST', '/codes', { code: CR, rewards: [{ type: 'everything_max' }], playerRestriction: p2.id });
check((await redeem(p1, CR)).j.error === 'NOT_ALLOWED', 'player restriction blocks others');
const rr = await redeem(p2, CR);
check(rr.status === 200 && rr.j.grants[0].g === 'everything_max', 'restricted player ok');

console.log('edit / disable / delete');
const CU = 'T' + run + 'UNL';
await admin('POST', '/codes', { code: CU, rewards: [{ type: 'money', unlimited: true }], onePerPlayer: false });
check((await redeem(p1, CU)).status === 200 && (await redeem(p1, CU)).status === 200, 'multi-use per player when allowed');
const ed = await admin('PUT', '/codes/' + CU, { status: 'disabled', description: 'edited' });
check(ed.status === 200 && ed.j.item.state === 'disabled' && ed.j.item.uses === 2, 'edit + disable', ed.j);
check((await redeem(p1, CU)).j.error === 'DISABLED', 'disabled after edit');
check((await admin('DELETE', '/codes/' + CU)).status === 200, 'delete');
check((await redeem(p1, CU)).j.error === 'INVALID', 'deleted code invalid');

console.log('concurrency (12 players race for 5 uses)');
const CC = 'T' + run + 'RACE';
await admin('POST', '/codes', { code: CC, rewards: [{ type: 'mythic', mode: 'random', min: 3, max: 7 }], maxUses: 5 });
const racers = await Promise.all(Array.from({ length: 12 }, () => newPlayer()));
const results = await Promise.all(racers.map((p) => redeem(p, CC)));
const ok = results.filter((r) => r.status === 200);
check(ok.length === 5, 'exactly 5 succeeded', results.map((r) => r.j.error || 'ok'));
check(results.filter((r) => r.j.error === 'MAX_USES').length === 7, 'the rest got MAX_USES');
check(ok.every((r) => r.j.grants[0].g === 'cars' && r.j.grants[0].mythic[0] >= 3 && r.j.grants[0].mythic[0] <= 7 && r.j.grants[0].ids[0] === 13 + r.j.grants[0].mythic[0]), 'random mythic resolved on server within range');
const cc = await admin('GET', '/codes/' + CC);
check(cc.j.item.uses === 5 && cc.j.redemptions.length === 5, 'uses counter consistent', cc.j.item);
// same player, same key, in parallel: still one redemption
const pp = await newPlayer();
const CP = 'T' + run + 'PAR';
await admin('POST', '/codes', { code: CP, rewards: [{ type: 'money', amount: 7 }], onePerPlayer: false });
const k = idem();
const par = await Promise.all(Array.from({ length: 6 }, () => redeem(pp, CP, k)));
const ids = new Set(par.filter((r) => r.status === 200).map((r) => r.j.redemptionId));
check(ids.size === 1, 'parallel retries with one key -> one redemption', par.map((r) => r.status));
check((await admin('GET', '/codes/' + CP)).j.item.uses === 1, 'counted once');

console.log('generate / export / bulk');
const g = await admin('POST', '/codes/generate', { count: 100, prefix: 'zz', rewards: [{ type: 'upgrade', car: 'selected', category: 'all', level: 'max' }, { type: 'unlock', scope: 'chapter', chapter: 1 }], maxUses: 1, campaign: 'gen-' + run });
check(g.status === 200 && g.j.count === 100 && new Set(g.j.codes).size === 100, '100 unique codes generated', g.j.count);
check(g.j.codes.every((c) => /^ZZ-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$/.test(c)), 'format ZZ-XXXX-XXXX-XXXX without ambiguous characters', g.j.codes[0]);
const g10 = await admin('POST', '/codes/generate', { count: 10, rewards: [{ type: 'money', amount: 100 }] });
check(g10.j.codes.every((c) => /^[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$/.test(c)), '10 codes like AR7K-X92P-MQ5L', g10.j.codes[0]);
const gr = await redeem(p1, g.j.codes[0]);
check(gr.status === 200 && JSON.stringify(gr.j.grants[1]) === JSON.stringify({ g: 'missions', ids: [4, 5, 6, 7] }), 'generated code redeemable, chapter resolved', gr.j.grants);
const csv = await fetch(BASE + '/admin/api/export?format=csv&batch=' + g.j.batch, { headers: { cookie } });
const csvText = await csv.text();
check(csv.status === 200 && g.j.codes.every((c) => csvText.includes(c)), 'CSV export contains the batch');
const txt = await (await fetch(BASE + '/admin/api/export?format=txt&batch=' + g.j.batch, { headers: { cookie } })).text();
check(txt.trim().split('\n').length === 100, 'TXT export: one code per line');
const allCsv = await (await fetch(BASE + '/admin/api/export?format=csv&campaign=test', { headers: { cookie } })).text();
check(allCsv.includes(`"'=cmd|test"`), 'CSV formula injection neutralised');
const bd = await admin('POST', '/codes/bulk', { action: 'disable', batch: g.j.batch });
check(bd.j.changed === 100, 'bulk disable batch', bd.j);
check((await redeem(p2, g.j.codes[1])).j.error === 'DISABLED', 'bulk-disabled code rejected');
const be = await admin('POST', '/codes/bulk', { action: 'enable', codes: g.j.codes.slice(1, 4) });
check(be.j.changed === 3, 'bulk enable selected');
check((await redeem(p2, g.j.codes[1])).status === 200, 'bulk-enabled code works');

console.log('history / stats / audit');
const hist = await req('GET', '/v1/history', undefined, { authorization: p1.auth });
check(hist.status === 200 && hist.j.items.length >= 2 && hist.j.items.every((i) => i.code && i.grants), 'player history', hist.j.items && hist.j.items.length);
const st = await admin('GET', '/stats');
check(st.status === 200 && st.j.stats.total > 0 && st.j.stats.redemptions > 0 && Array.isArray(st.j.stats.mostPopular), 'stats', st.j.stats && { total: st.j.stats.total, active: st.j.stats.active });
const au = await admin('GET', '/audit');
check(au.j.items.some((a) => a.action === 'generate') && au.j.items.some((a) => a.action === 'login_failed'), 'audit log records actions');

console.log('brute force protection');
const bf = await newPlayer();
const ip = '10.77.' + (Date.now() % 250) + '.1';
let limited = false;
for (let i = 0; i < 12; i++) { const r = await redeem(bf, 'T' + run + 'GUESS' + i, idem(), ip); if (r.j.error === 'RATE_LIMITED') { limited = true; break; } }
check(limited, 'repeated invalid guesses are rate limited');

console.log(`\n${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
