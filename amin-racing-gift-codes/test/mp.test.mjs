// Online multiplayer relay test against a local Worker (wrangler dev runs the Durable Objects locally).
//   BASE=http://127.0.0.1:8787 node test/mp.test.mjs
import WebSocket from 'ws';

const BASE = process.env.BASE || 'http://127.0.0.1:8787';
const WSBASE = BASE.replace(/^http/, 'ws');
let pass = 0, fail = 0;
const ok = (c, m) => { if (c) { pass++; console.log('  ✓ ' + m); } else { fail++; console.log('  ✗ ' + m); } };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function register() {
  const r = await fetch(BASE + '/v1/register', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ app: 'com.amin.racing3d', versionCode: 11 }) });
  const j = await r.json();
  return `${j.playerId}.${j.token}`;
}
async function api(method, path, auth, body) {
  const r = await fetch(BASE + path, { method, headers: { 'content-type': 'application/json', authorization: 'Bearer ' + auth, 'x-app-version': '11' }, body: body ? JSON.stringify(body) : undefined });
  return { status: r.status, j: await r.json().catch(() => ({})) };
}

/** opens a socket; resolves {ws, msgs, texts, closed} or rejects with the HTTP status */
function connect(code, role, auth) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${WSBASE}/v1/mp/ws?code=${code}&role=${role}`, { headers: { authorization: 'Bearer ' + auth } });
    const c = { ws, bin: [], texts: [], closed: null };
    ws.on('message', (d, isBin) => { if (isBin) c.bin.push(new Uint8Array(d)); else { const t = d.toString(); if (t === 'pong') c.pongs = (c.pongs || 0) + 1; else c.texts.push(JSON.parse(t)); } });
    ws.on('close', (code, why) => { c.closed = { code, why: why.toString() }; });
    ws.on('open', () => resolve(c));
    ws.on('unexpected-response', (req, res) => { let s = ''; res.on('data', (x) => (s += x)); res.on('end', () => reject(Object.assign(new Error('http ' + res.statusCode), { status: res.statusCode, body: s }))); });
    ws.on('error', (e) => reject(e));
  });
}
const closeCode = (c) => (c.closed ? c.closed.code : c.ws._closeFrameReceived ? c.ws._closeCode : null);
const waitFor = async (f, ms = 3000) => { const t = Date.now(); while (Date.now() - t < ms) { if (f()) return true; await sleep(20); } return false; };

console.log('online multiplayer relay');
const hostAuth = await register(), g1Auth = await register(), g2Auth = await register(), badAuth = 'p_aaaaaaaaaaaaaaaaaaaa.' + 'x'.repeat(40);

const health = await (await fetch(BASE + '/health')).json();
ok(health.mp === true && health.version === '3.0.0', 'health reports mp enabled, version 3.0.0');

ok((await api('GET', '/v1/mp/rooms', badAuth)).status === 401, 'room list needs a valid player token');
let r = await api('POST', '/v1/mp/create', hostAuth, { name: 'Golrokh <b>night</b> race and more text here', host: 'Amin', players: 1, max: 4, mode: 2, pw: false, pub: true, vc: 11 });
ok(r.status === 200 && /^[A-HJ-NP-Z2-9]{6}$/.test(r.j.code), 'create returns a 6-letter room code: ' + r.j.code);
const code = r.j.code;

// only the creator may host
let e = await connect(code, 'host', g1Auth).catch((x) => x);
ok(e.status === 403, 'another player cannot take the host seat (403)');
e = await connect(code, 'guest', g1Auth).catch((x) => x);
ok(e.status === 404, 'guests cannot enter before the host is connected (404)');
e = await connect('ZZZZZZ', 'guest', g1Auth).catch((x) => x);
ok(e.status === 404, 'unknown code → 404');

const host = await connect(code, 'host', hostAuth);
ok(!!host.ws, 'host connected');
await sleep(1700);
host.ws.send(JSON.stringify({ t: 'meta', name: 'Night race', host: 'Amin', players: 1, max: 4, mode: 2, inGame: false, pw: false, pub: true, vc: 11 }));
await sleep(300);
r = await api('GET', '/v1/mp/rooms?vc=11', g1Auth);
const listed = (r.j.rooms || []).find((x) => x.code === code);
ok(r.status === 200 && listed && listed.name === 'Night race' && listed.max === 4 && listed.mode === 2, 'public room appears in the room list with its info');
r = await api('POST', '/v1/mp/quick', g1Auth, { vc: 11 });
ok(r.j.code === code, 'quick match finds the open room');
r = await api('POST', '/v1/mp/quick', g1Auth, { vc: 99 });
ok(r.j.code === null, 'quick match ignores rooms of another game version');

const g1 = await connect(code, 'guest', g1Auth);
ok(await waitFor(() => host.texts.some((t) => t.t === 'join')), 'host is told a guest joined');
const id1 = host.texts.find((t) => t.t === 'join').c;
ok(Number.isInteger(id1) && id1 >= 1 && id1 <= 250, 'guest got a connection id ' + id1);
const g2 = await connect(code, 'guest', g2Auth);
ok(await waitFor(() => host.texts.filter((t) => t.t === 'join').length === 2), 'second guest joined');
const id2 = host.texts.filter((t) => t.t === 'join')[1].c;
ok(id2 !== id1, 'ids differ');

// guest → host gets the source id prefixed
g1.ws.send(Buffer.from([65, 82, 1, 2, 0, 0, 0, 0, 9, 9]));
ok(await waitFor(() => host.bin.length === 1), 'host receives the guest packet');
ok(host.bin[0][0] === id1 && host.bin[0][1] === 65 && host.bin[0].length === 11, 'packet arrives as [src][packet]');
// host → one guest
host.ws.send(Buffer.from([id2, 65, 82, 1, 3, 1, 2, 3, 4]));
ok(await waitFor(() => g2.bin.length === 1), 'targeted packet reaches guest 2');
await sleep(150);
ok(g1.bin.length === 0, '…and not guest 1');
ok(g2.bin[0].length === 8 && g2.bin[0][0] === 65, 'destination byte stripped');
// host → everyone
host.ws.send(Buffer.from([255, 65, 82, 1, 8, 0, 0, 0, 1]));
ok(await waitFor(() => g1.bin.length === 1 && g2.bin.length === 2), 'broadcast reaches both guests');
// oversize packets are dropped
host.ws.send(Buffer.alloc(1300, 1).fill(255, 0, 1));
await sleep(200);
ok(g1.bin.length === 1, 'packets over 1200 bytes are dropped');
// throttling: a flood is cut at ~60 per second
for (let i = 0; i < 150; i++) g1.ws.send(Buffer.from([65, 82, 1, 7, i]));
await sleep(500);
const got = host.bin.length - 1;
ok(got >= 50 && got <= 70, `flood of 150 msgs throttled (host got ${got})`);
// ping auto-response
g1.ws.send('ping');
ok(await waitFor(() => g1.pongs === 1), 'text "ping" gets the automatic "pong"');

// kick: the guest is disconnected with 4003 and cannot come back
host.ws.send(JSON.stringify({ t: 'kick', c: id2 }));
// (the game client treats the close frame as the end; local workerd can keep the TCP stream open a while)
ok(await waitFor(() => closeCode(g2) !== null), 'kicked guest disconnected');
ok(closeCode(g2) === 4003, 'close code 4003 (kicked)');
e = await connect(code, 'guest', g2Auth).catch((x) => x);
ok(e.status === 403, 'kicked player cannot rejoin (403)');

// a guest leaving tells the host
g1.ws.close();
ok(await waitFor(() => host.texts.some((t) => t.t === 'leave' && t.c === id1)), 'host is told the guest left');

// host reconnect within the grace period keeps the room
const g3 = await connect(code, 'guest', g1Auth);
host.ws.terminate();
await sleep(1500);
ok(closeCode(g3) === null, 'guests stay while the host reconnects');
const host2 = await connect(code, 'host', hostAuth);
ok(await waitFor(() => host2.texts.some((t) => t.t === 'join')), 'reconnected host learns about the waiting guest');
const id3 = host2.texts.find((t) => t.t === 'join').c;
g3.ws.send(Buffer.from([65, 82, 1, 13, 0, 0, 0, 0]));
ok(await waitFor(() => host2.bin.some((b) => b[0] === id3)), 'relay works after the host reconnects');

// host leaves for good: everyone is closed with 4000, the room disappears from the list
host2.ws.send(JSON.stringify({ t: 'bye' }));
ok(await waitFor(() => closeCode(g3) !== null), 'guests are closed when the host leaves');
ok(closeCode(g3) === 4000, 'close code 4000 (host left)');
await sleep(300);
r = await api('GET', '/v1/mp/rooms?vc=11', g1Auth);
ok(!(r.j.rooms || []).some((x) => x.code === code), 'closed room removed from the list');
e = await connect(code, 'host', hostAuth).catch((x) => x);
ok(e.status === 403, 'a closed room cannot be reopened');

// private rooms are not listed and not matched
r = await api('POST', '/v1/mp/create', hostAuth, { name: 'Friends', host: 'Amin', max: 2, mode: 0, pub: false, vc: 11 });
const pcode = r.j.code;
const ph = await connect(pcode, 'host', hostAuth);
await sleep(1700);
ph.ws.send(JSON.stringify({ t: 'meta', name: 'Friends', host: 'Amin', players: 1, max: 2, mode: 0, pub: false, vc: 11 }));
await sleep(300);
r = await api('GET', '/v1/mp/rooms?vc=11', g1Auth);
ok(!(r.j.rooms || []).some((x) => x.code === pcode), 'private room is not listed');
const pg = await connect(pcode.toLowerCase(), 'guest', g1Auth).catch((x) => x);
ok(pg && pg.ws, 'private room joinable by code (case-insensitive)');
ph.ws.send(JSON.stringify({ t: 'bye' }));
await sleep(200);

// a host that vanishes (phone off) closes the room after the 15 s grace period
r = await api('POST', '/v1/mp/create', hostAuth, { name: 'Gone', host: 'Amin', max: 4, mode: 0, pub: true, vc: 11 });
const gcode = r.j.code;
const gh = await connect(gcode, 'host', hostAuth);
const gg = await connect(gcode, 'guest', g1Auth);
gh.ws.terminate();
await sleep(4000);
ok(closeCode(gg) === null, 'guest still waiting 4 s after the host dropped');
ok(await waitFor(() => closeCode(gg) !== null, 16000), 'guest closed after the grace period');
ok(closeCode(gg) === 4000, 'close code 4000');

console.log(`\nmp: ${pass} passed, ${fail} failed`);
process.exit(fail ? 1 : 0);
