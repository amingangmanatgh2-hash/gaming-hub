// AMIN RACING 3D — online multiplayer over the internet.
//
// The game's multiplayer is host-authoritative (one phone runs the match: settings, clock,
// checkpoint validation, ranking). On a local network the phones talk UDP directly; online, the
// same packets travel through a room on Cloudflare:
//
//   phone (host)  ──WebSocket──►  MpRoom Durable Object  ◄──WebSocket──  phone (guest) ×3
//
// The room is a small, dumb relay: it never parses game packets, it only forwards them
//   host  → room : [dest][packet]   dest = guest connection id (1..250) or 255 = every guest
//   room  → host : [src][packet]    src  = guest connection id
//   guest ↔ room : [packet]         (always to / from the host)
// plus a few JSON text messages (join / leave notices, room info for the room list, kick).
// Packets are at most 1200 bytes; a socket sending more than ~60 messages a second is throttled.
//
// MpLobby is a single Durable Object that keeps the list of open public rooms in memory (rooms
// report themselves every few seconds; entries older than 45 s disappear). No D1 writes during play.

import { json, readJson, hit, str, HttpError } from './util.js';
import { authPlayerToken } from './accounts.js';

export const MP_MAX_PACKET = 1200;
const MAX_GUESTS = 6;          // the game allows 4 players; a little slack for reconnects
const HOST_GRACE_MS = 15_000;  // a host whose connection drops has this long to come back
const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no 0/O, 1/I
const CODE_RE = /^[A-HJ-NP-Z2-9]{6}$/;
const LIST_TTL_MS = 45_000;
const MSG_PER_SEC = 60;
const open = (ws) => ws.readyState === 1;

export const normCode = (c) => (typeof c === 'string' ? c.toUpperCase().replace(/[^A-Z0-9]/g, '') : '');

function randomCode() {
  const b = new Uint8Array(6);
  crypto.getRandomValues(b);
  let s = '';
  for (const x of b) s += CODE_ALPHABET[x % CODE_ALPHABET.length];
  return s;
}

const err = (status, code, fa, en, extra = {}) => json({ ok: false, error: code, message_fa: fa, message_en: en, ...extra }, status);

function cleanMeta(m, vcFallback) {
  m = m && typeof m === 'object' ? m : {};
  const int = (v, lo, hi, d) => (Number.isInteger(v) && v >= lo && v <= hi ? v : d);
  return {
    name: str(m.name, 24) || 'Room',
    host: str(m.host, 16) || 'Player',
    players: int(m.players, 0, 8, 1),
    max: int(m.max, 2, 4, 4),
    mode: int(m.mode, 0, 15, 0),
    inGame: !!m.inGame,
    pw: !!m.pw,
    pub: m.pub !== false,
    vc: int(m.vc, 0, 1_000_000, vcFallback || 0),
  };
}

async function lobby(env, path, body) {
  const stub = env.MP_LOBBY.get(env.MP_LOBBY.idFromName('lobby'));
  const r = await stub.fetch('https://lobby' + path, { method: 'POST', body: JSON.stringify(body || {}) });
  return r.json();
}

/** Worker routes under /v1/mp/ (all need the player's device token). Returns null when not an mp route. */
export async function mpRoutes(req, env, url) {
  const p = url.pathname;
  if (!p.startsWith('/v1/mp/')) return null;
  if (!env.MP_ROOM || !env.MP_LOBBY) return err(503, 'MP_DISABLED', 'بازی آنلاین روی سرور فعال نیست.', 'Online play is not enabled on the server.');
  const player = await authPlayerToken(req, env);
  if (!player) return err(401, 'UNAUTHORIZED', 'ورود لازم است؛ بازی را دوباره باز کن.', 'Not signed in; reopen the game.');
  if (player.banned) return err(403, 'BANNED', 'حساب شما مسدود است.', 'Your account is banned.');
  try {
    if (p === '/v1/mp/rooms' && req.method === 'GET') {
      const vc = Number(url.searchParams.get('vc')) || 0;
      const r = await lobby(env, '/list', { vc });
      return json({ ok: true, rooms: r.rooms || [], online: r.online || 0 });
    }
    if (p === '/v1/mp/create' && req.method === 'POST') {
      if ((await hit(env, 'mpcreate:' + player.id, 60_000)) > 12) return err(429, 'RATE_LIMITED', 'کمی صبر کن و دوباره بساز.', 'Too many rooms; wait a minute.');
      const b = await readJson(req, 4096);
      const meta = cleanMeta(b, Number(req.headers.get('x-app-version')) || 0);
      for (let i = 0; i < 6; i++) {
        const code = randomCode();
        const stub = env.MP_ROOM.get(env.MP_ROOM.idFromName(code));
        const r = await stub.fetch('https://room/init', { method: 'POST', body: JSON.stringify({ code, hostId: player.id, meta }) });
        if (r.status === 200) return json({ ok: true, code });
      }
      return err(503, 'BUSY', 'سرور شلوغ است؛ دوباره امتحان کن.', 'Server busy; try again.');
    }
    if (p === '/v1/mp/quick' && req.method === 'POST') {
      const b = await readJson(req, 1024);
      const vc = Number(b.vc) || Number(req.headers.get('x-app-version')) || 0;
      const r = await lobby(env, '/quick', { vc, mode: Number.isInteger(b.mode) ? b.mode : -1 });
      return json({ ok: true, code: r.code || null });
    }
    if (p === '/v1/mp/ws' && req.method === 'GET') {
      if ((req.headers.get('upgrade') || '').toLowerCase() !== 'websocket') return err(426, 'UPGRADE_REQUIRED', 'WebSocket لازم است.', 'Expected a WebSocket.');
      const code = normCode(url.searchParams.get('code'));
      const role = url.searchParams.get('role') === 'host' ? 'host' : 'guest';
      if (!CODE_RE.test(code)) return err(404, 'ROOM_NOT_FOUND', 'کد اتاق اشتباه است.', 'Wrong room code.');
      const stub = env.MP_ROOM.get(env.MP_ROOM.idFromName(code));
      const h = new Headers(req.headers);
      h.set('x-mp-player', player.id);
      h.set('x-mp-role', role);
      h.delete('authorization');
      return stub.fetch(new Request('https://room/ws', { headers: h }));
    }
    return err(404, 'NOT_FOUND', 'پیدا نشد.', 'Not found.');
  } catch (e) {
    if (e instanceof HttpError) throw e;
    // Durable Object quota (free plan) or a transient platform error
    console.error('mp', e && e.stack ? e.stack : e);
    return err(503, 'BUSY', 'سرور بازی آنلاین الان در دسترس نیست؛ کمی بعد امتحان کن.', 'The online server is unavailable right now; try again later.');
  }
}

// =====================================================================================
/** One online room (named by its 6-letter code). Uses the WebSocket Hibernation API. */
export class MpRoom {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.rate = new Map();       // ws -> {t, n}   (in memory; reset on hibernation, which is fine)
    this.lastReport = 0;
    try { ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong')); } catch { /* older runtimes */ }
  }

  // a socket that is closing is still returned by getWebSockets() inside its own close handler
  host() { return this.ctx.getWebSockets('h').find(open) || null; }
  guests() { return this.ctx.getWebSockets('g').filter(open); }
  guest(id) { return this.ctx.getWebSockets('g' + id).find(open) || null; }

  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname === '/init') {
      const b = await req.json();
      const info = await this.ctx.storage.get('info');
      // a code is reused only when its old room is gone (no host and older than 10 minutes)
      if (info && (this.host() || Date.now() - info.createdAt < 600_000)) return new Response('taken', { status: 409 });
      await this.ctx.storage.deleteAll();
      await this.ctx.storage.put('info', { code: b.code, hostId: b.hostId, createdAt: Date.now(), meta: b.meta, bans: [] });
      return new Response('ok');
    }
    if (url.pathname === '/ws') return this.accept(req);
    return new Response('not found', { status: 404 });
  }

  async accept(req) {
    const info = await this.ctx.storage.get('info');
    const pid = req.headers.get('x-mp-player') || '';
    const role = req.headers.get('x-mp-role');
    if (!info) return err(404, 'ROOM_NOT_FOUND', 'اتاقی با این کد پیدا نشد.', 'No room with this code.');
    if (role === 'host') {
      if (pid !== info.hostId) return err(403, 'NOT_HOST', 'این اتاق مال شما نیست.', 'This is not your room.');
      const pair = new WebSocketPair();
      const old = this.host();
      if (old) { try { old.close(4001, 'replaced'); } catch { /* */ } }
      this.ctx.acceptWebSocket(pair[1], ['h']);
      pair[1].serializeAttachment({ r: 'h', pid });
      if (info.lostAt) { delete info.lostAt; await this.ctx.storage.put('info', info); await this.ctx.storage.deleteAlarm(); }
      // tell the (re)connected host who is already here
      for (const g of this.guests()) { const a = g.deserializeAttachment(); if (a) this.text(pair[1], { t: 'join', c: a.id }); }
      this.report(info.meta, true);
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    if (!this.host() && !info.lostAt) return err(404, 'ROOM_CLOSED', 'این اتاق بسته شده است.', 'This room has closed.');
    if ((info.bans || []).includes(pid)) return err(403, 'KICKED', 'میزبان اجازه ورود به شما نمی‌دهد.', 'The host does not allow you in.');
    const guests = this.guests();
    if (guests.length >= MAX_GUESTS) return err(409, 'ROOM_FULL', 'اتاق پر است.', 'The room is full.');
    // connection ids rotate (1..250) so a kicked phone's id is not handed to the next player at once
    const used = new Set(guests.map((g) => (g.deserializeAttachment() || {}).id));
    let id = ((info.nextId || 0) % 250) + 1;
    for (let i = 0; i < 250 && used.has(id); i++) id = (id % 250) + 1;
    info.nextId = id;
    await this.ctx.storage.put('info', info);
    const pair = new WebSocketPair();
    this.ctx.acceptWebSocket(pair[1], ['g', 'g' + id]);
    pair[1].serializeAttachment({ r: 'g', id, pid });
    const h = this.host();
    if (h) this.text(h, { t: 'join', c: id });
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  text(ws, o) { try { ws.send(JSON.stringify(o)); } catch { /* closed */ } }

  throttled(ws) {
    const now = Date.now();
    let r = this.rate.get(ws);
    if (!r || now - r.t >= 1000) { r = { t: now, n: 0 }; this.rate.set(ws, r); }
    return ++r.n > MSG_PER_SEC;
  }

  async webSocketMessage(ws, msg) {
    const a = ws.deserializeAttachment() || {};
    if (typeof msg === 'string') {
      if (msg.length > 2048) return;
      let o; try { o = JSON.parse(msg); } catch { return; }
      if (a.r !== 'h' || !o || typeof o !== 'object') return;
      if (o.t === 'meta') {
        const info = await this.ctx.storage.get('info');
        if (!info) return;
        info.meta = cleanMeta(o, info.meta && info.meta.vc);
        // stored at most every 30 s (storage writes are metered); the list gets every change
        if (!info.metaSavedAt || Date.now() - info.metaSavedAt > 30_000) { info.metaSavedAt = Date.now(); await this.ctx.storage.put('info', info); }
        this.meta = info.meta;
        this.report(info.meta, true);
      } else if (o.t === 'kick' && Number.isInteger(o.c)) {
        const g = this.guest(o.c);
        if (!g) return;
        const ga = g.deserializeAttachment() || {};
        const info = await this.ctx.storage.get('info');
        if (info && ga.pid && !(info.bans || []).includes(ga.pid)) { info.bans = [...(info.bans || []), ga.pid].slice(-50); await this.ctx.storage.put('info', info); }
        try { g.close(4003, 'kicked'); } catch { /* */ }
      } else if (o.t === 'bye') {
        await this.shutdown(4000, 'host left');
      }
      return;
    }
    if (this.throttled(ws)) return;
    const data = new Uint8Array(msg);
    if (a.r === 'h') {
      if (data.length < 2 || data.length > MP_MAX_PACKET + 1) return;
      const dest = data[0];
      const pkt = data.subarray(1);
      if (dest === 255) { for (const g of this.guests()) { try { g.send(pkt); } catch { /* */ } } }
      else { const g = this.guest(dest); if (g) { try { g.send(pkt); } catch { /* */ } } }
      // keep the public room list fresh while the room is busy (no timers: they would block hibernation)
      if (Date.now() - this.lastReport > 15_000) {
        const m = this.meta || ((await this.ctx.storage.get('info')) || {}).meta;
        if (m) this.report(m, false);
      }
    } else if (a.r === 'g') {
      if (data.length < 1 || data.length > MP_MAX_PACKET) return;
      const h = this.host();
      if (!h) return;
      const out = new Uint8Array(data.length + 1);
      out[0] = a.id;
      out.set(data, 1);
      try { h.send(out); } catch { /* */ }
    }
  }

  async webSocketClose(ws, code) {
    const a = ws.deserializeAttachment() || {};
    this.rate.delete(ws);
    try { ws.close(code === 1005 || code === 1006 ? 1000 : code, 'bye'); } catch { /* already closed */ }
    if (a.r === 'h') {
      if (this.host()) return; // replaced by a newer host connection
      const info = await this.ctx.storage.get('info');
      if (!info) return;
      // give the host a few seconds to come back (mobile networks drop sockets) before closing the room
      info.lostAt = Date.now();
      await this.ctx.storage.put('info', info);
      await this.ctx.storage.setAlarm(Date.now() + HOST_GRACE_MS);
    } else if (a.r === 'g') {
      const h = this.host();
      if (h) this.text(h, { t: 'leave', c: a.id });
    }
  }

  async webSocketError(ws) { await this.webSocketClose(ws, 1006); }

  async alarm() {
    if (this.host()) return;
    await this.shutdown(4000, 'host left');
  }

  async shutdown(code, why) {
    for (const ws of this.ctx.getWebSockets()) { try { ws.close(code, why); } catch { /* */ } }
    const info = await this.ctx.storage.get('info');
    if (info) {
      try { await lobby(this.env, '/del', { code: info.code }); } catch { /* */ }
      info.hostId = '';           // nobody can reopen it; the code is free again after 10 minutes
      delete info.lostAt;
      await this.ctx.storage.put('info', info);
    }
  }

  report(meta, force) {
    const now = Date.now();
    if (!force && now - this.lastReport < 15_000) return;
    // (the game sends room info at most once a second, and only when it changed or every 10 s)
    if (force && now - this.lastReport < 300) return;
    this.lastReport = now;
    const self = this;
    const p = (async () => {
      const info = await self.ctx.storage.get('info');
      if (!info || !info.hostId) return;
      const guests = self.guests().length;
      await lobby(self.env, '/put', { code: info.code, meta, guests });
    })().catch(() => {});
    try { this.ctx.waitUntil(p); } catch { /* not available in every runtime */ }
  }
}

// =====================================================================================
/** The public room list (memory only). */
export class MpLobby {
  constructor(ctx, env) { this.ctx = ctx; this.env = env; this.rooms = new Map(); }

  prune() {
    const now = Date.now();
    for (const [k, v] of this.rooms) if (now - v.at > LIST_TTL_MS) this.rooms.delete(k);
  }

  async fetch(req) {
    const url = new URL(req.url);
    const b = await req.json().catch(() => ({}));
    this.prune();
    if (url.pathname === '/put') {
      if (typeof b.code !== 'string' || !CODE_RE.test(b.code)) return json({ ok: false });
      const meta = cleanMeta(b.meta);
      if (!meta.pub) { this.rooms.delete(b.code); return json({ ok: true }); }
      this.rooms.set(b.code, { ...meta, code: b.code, at: Date.now() });
      if (this.rooms.size > 500) { const oldest = [...this.rooms.entries()].sort((x, y) => x[1].at - y[1].at)[0]; if (oldest) this.rooms.delete(oldest[0]); }
      return json({ ok: true });
    }
    if (url.pathname === '/del') { this.rooms.delete(b.code); return json({ ok: true }); }
    const vc = Number(b.vc) || 0;
    const all = [...this.rooms.values()];
    if (url.pathname === '/list') {
      // same version first, then rooms with free seats, newest first
      const rooms = all.sort((x, y) => (y.vc === vc) - (x.vc === vc) || (x.players >= x.max) - (y.players >= y.max) || y.at - x.at)
        .slice(0, 40).map(({ at, pub, ...r }) => r);
      return json({ ok: true, rooms, online: all.reduce((s, r) => s + r.players, 0) });
    }
    if (url.pathname === '/quick') {
      const open = all.filter((r) => r.vc === vc && !r.pw && !r.inGame && r.players < r.max && (b.mode < 0 || r.mode === b.mode));
      // fullest room first so players meet each other instead of waiting alone
      open.sort((x, y) => y.players - x.players || y.at - x.at);
      return json({ ok: true, code: open.length ? open[0].code : null });
    }
    return json({ ok: false }, 404);
  }
}
