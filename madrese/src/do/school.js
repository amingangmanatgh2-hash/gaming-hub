/**
 * SchoolDO — یک Durable Object برای هر مدرسه (و یک نمونهٔ «platform» برای مدیر کل).
 *
 * سه مسئولیت:
 *  ۱) رمزنگاری رمز عبور: سقف CPU پلن رایگان Workers برای هر درخواست ۱۰ms است،
 *     ولی Durable Object تا ۳۰ ثانیه CPU دارد. PBKDF2 با ۱۰۰٬۰۰۰ دور ~۲۰ms می‌برد.
 *  ۲) محدودیت نرخ اتمی برای هر مدرسه.
 *  ۳) اتاق کلاس زنده با WebSocket Hibernation: وقتی کلاس ساکت است، Object از حافظه
 *     خارج می‌شود و هزینهٔ مدت‌زمان پرداخت نمی‌شود؛ پیام‌ها در SQLite همین Object می‌مانند.
 *
 * هر پیام سوکت دوباره سمت سرور بررسی می‌شود: نقش از attachment امضاشدهٔ Worker می‌آید،
 * وضعیت اتاق (قفل چت، حالت آهسته، پایان کلاس) از SQLite خوانده می‌شود و برای
 * اقدام‌های مدیریتی، دسترسی با D1 بازبینی می‌شود.
 */
import { bytesToHex, hexToBytes, safeEqual, sha256Hex } from "../lib/crypto.js";
import { verifyWsToken } from "../lib/wsToken.js";

const enc = new TextEncoder();
const MIN_ITER = 50_000;
const MAX_ITER = 300_000;
const MAX_MSG_LEN = 500;
const MAX_HISTORY = 200;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

async function pbkdf2Hex(password, saltHex, iterations) {
  const iter = Math.min(MAX_ITER, Math.max(MIN_ITER, Math.floor(iterations) || MIN_ITER));
  const key = await crypto.subtle.importKey("raw", enc.encode(String(password)), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt: hexToBytes(saltHex), iterations: iter },
    key,
    256,
  );
  return { hash: bytesToHex(new Uint8Array(bits)), iter };
}

function cleanMessage(value) {
  return String(value ?? "")
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, "")
    .trim()
    .slice(0, MAX_MSG_LEN);
}

export class SchoolDO {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.sql = ctx.storage.sql;
    ctx.blockConcurrencyWhile(async () => this.migrate());
  }

  migrate() {
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS rate (
         k TEXT PRIMARY KEY, win INTEGER NOT NULL, c INTEGER NOT NULL, updated INTEGER NOT NULL)`,
    );
    // فاز ۳: فایل‌های تکه‌ای در SQLite همین Object (بدون نیاز به کارت بانکی R2)
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS media (
         id TEXT PRIMARY KEY, owner_id INTEGER NOT NULL, school_id INTEGER, name TEXT NOT NULL,
         mime TEXT NOT NULL, size INTEGER NOT NULL, chunks INTEGER NOT NULL DEFAULT 0,
         created_at INTEGER NOT NULL, expires_at INTEGER, meta TEXT)`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS media_chunks (
         media_id TEXT NOT NULL, idx INTEGER NOT NULL, bytes BLOB NOT NULL, PRIMARY KEY (media_id, idx))`,
    );

    // فاز ۲: اتاق کلاس زنده
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS room_state (
         class_id INTEGER PRIMARY KEY,
         session_id INTEGER,
         teacher_id INTEGER,
         school_id INTEGER,
         started_at INTEGER,
         ends_at INTEGER,
         chat_locked INTEGER NOT NULL DEFAULT 0,
         slow_seconds INTEGER NOT NULL DEFAULT 0,
         ended INTEGER NOT NULL DEFAULT 0)`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS room_msgs (
         id INTEGER PRIMARY KEY AUTOINCREMENT,
         class_id INTEGER NOT NULL,
         session_id INTEGER,
         user_id INTEGER,
         name TEXT,
         role TEXT,
         kind TEXT NOT NULL DEFAULT 'text',
         text TEXT NOT NULL,
         pinned INTEGER NOT NULL DEFAULT 0,
         deleted INTEGER NOT NULL DEFAULT 0,
         reply_to INTEGER,
         at INTEGER NOT NULL)`,
    );
    this.sql.exec(`CREATE INDEX IF NOT EXISTS idx_room_msgs ON room_msgs(class_id, id)`);
    try {
      // پایگاه‌داده‌های ساخته‌شده پیش از فاز ۲ ستون پاسخ را ندارند
      this.sql.exec(`ALTER TABLE room_msgs ADD COLUMN reply_to INTEGER`);
    } catch {
      /* ستون از قبل هست */
    }
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS room_mutes (
         class_id INTEGER NOT NULL, user_id INTEGER NOT NULL, until INTEGER NOT NULL,
         PRIMARY KEY (class_id, user_id))`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS room_hands (
         class_id INTEGER NOT NULL, user_id INTEGER NOT NULL, name TEXT, at INTEGER NOT NULL,
         PRIMARY KEY (class_id, user_id))`,
    );
  }

  one(query, ...binds) {
    const rows = this.sql.exec(query, ...binds).toArray();
    return rows.length ? rows[0] : null;
  }

  async fetch(request) {
    const url = new URL(request.url);
    const path = url.pathname;
    try {
      /* ── کارهای داخلی احراز هویت ── */
      if (request.method === "POST" && path === "/internal/hash") {
        const body = await request.json();
        const salt = bytesToHex(crypto.getRandomValues(new Uint8Array(16)));
        const { hash, iter } = await pbkdf2Hex(body.password ?? "", salt, body.iter);
        return json({ salt, hash, iter });
      }
      if (request.method === "POST" && path === "/internal/verify") {
        const body = await request.json();
        if (!body.salt || !body.hash) return json({ ok: false });
        const { hash } = await pbkdf2Hex(body.password ?? "", body.salt, body.iter);
        return json({ ok: safeEqual(hash, body.hash) });
      }
      if (request.method === "POST" && path === "/internal/claim-setup") {
        return json(await this.claimSetup(await request.json()));
      }

      if (request.method === "POST" && path === "/internal/rate") {
        const body = await request.json();
        return json(this.rate(body));
      }
      if (request.method === "GET" && path === "/internal/health") {
        return json({ ok: true, name: this.ctx.id.toString() });
      }

      /* ── اتاق کلاس ── */
      if (path === "/room/ws") return this.handleSocket(request);
      if (request.method === "POST" && path === "/room/open") return json(await this.openRoom(await request.json()));
      if (request.method === "POST" && path === "/room/state") return this.roomStateResponse(await request.json());
      if (request.method === "POST" && path === "/room/poll") return this.pollResponse(await request.json());
      if (request.method === "POST" && path === "/room/send") return this.sendResponse(await request.json());
      if (request.method === "POST" && path === "/room/act") return this.actResponse(await request.json());

      return json({ ok: false, error: "not_found" }, 404);
    } catch (err) {
      return json({ ok: false, error: "internal_error", message: String(err?.message || err) }, 500);
    }
  }

  /* ───────────────────────── محدودیت نرخ ───────────────────────── */

  /**
   * ثبت‌نام مدیر کل — اتمیک.
   *
   * تمام این تابع داخل یک Durable Object اجرا می‌شود؛ Durable Object برای هر نام
   * تنها یک نمونهٔ فعال دارد و درخواست‌ها در آن سریالی می‌شوند. پس دو نفر که
   * هم‌زمان /setup را پر کنند، نمی‌توانند هر دو مدیر شوند.
   * لایهٔ دوم: ایندکس یکتای جزئی «idx_one_super_admin» در D1 که در هر حالتی
   * بیش از یک رکورد super_admin را در سطح پایگاه‌داده رد می‌کند.
   */
  async claimSetup(input = {}) {
    const db = this.env.DB;
    if (!db) return { ok: false, error: "db_unavailable" };

    const lockRow = await db.prepare("SELECT v FROM meta WHERE k = 'setup' LIMIT 1").first();
    const setupDone = lockRow?.v === "1";

    let recovery = null;
    if (input.recoveryToken) {
      const tokenHash = await sha256Hex(String(input.recoveryToken));
      recovery = await db
        .prepare("SELECT * FROM setup_recovery WHERE token_hash = ? LIMIT 1")
        .bind(tokenHash)
        .first();
      if (!recovery) return { ok: false, error: "bad_recovery" };
      if (recovery.used_at) return { ok: false, error: "used_recovery" };
      if (Number(recovery.expires_at) <= Date.now()) return { ok: false, error: "expired_recovery" };
    }

    if (setupDone && !recovery) return { ok: false, error: "setup_closed" };

    const salt = bytesToHex(crypto.getRandomValues(new Uint8Array(16)));
    const { hash, iter } = await pbkdf2Hex(String(input.password || ""), salt, input.iter);
    const now = Date.now();

    const statements = [];
    if (recovery) {
      // جایگزینی مدیر قبلی (مثلاً حسابی که غریبه ساخته است)
      statements.push(
        db.prepare("DELETE FROM sessions WHERE user_id IN (SELECT id FROM users WHERE role = 'super_admin')"),
      );
      statements.push(db.prepare("DELETE FROM activation_codes WHERE user_id IN (SELECT id FROM users WHERE role = 'super_admin')"));
      statements.push(db.prepare("DELETE FROM users WHERE role = 'super_admin'"));
    }
    statements.push(
      db.prepare(
        `INSERT INTO users (school_id, role, name, mobile, username, email, pass_hash, pass_salt, pass_iter,
                            status, must_set_pass, created_at, updated_at)
         VALUES (NULL, 'super_admin', ?, ?, ?, ?, ?, ?, ?, 'active', 0, ?, ?)`,
      ).bind(input.name, input.mobile, input.username, input.email, hash, salt, iter, now, now),
    );
    statements.push(
      db.prepare("INSERT INTO meta (k, v) VALUES ('setup', '1') ON CONFLICT(k) DO UPDATE SET v = excluded.v"),
    );
    statements.push(
      db
        .prepare("INSERT INTO meta (k, v) VALUES ('setup_at', ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")
        .bind(String(now)),
    );
    if (recovery) {
      statements.push(db.prepare("UPDATE setup_recovery SET used_at = ? WHERE id = ?").bind(now, recovery.id));
    }

    try {
      await db.batch(statements);
    } catch (err) {
      const message = String(err?.message || err);
      if (/UNIQUE constraint failed: users\.username/i.test(message)) return { ok: false, error: "username_taken" };
      if (/UNIQUE constraint failed: users\.role/i.test(message)) return { ok: false, error: "already_setup" };
      return { ok: false, error: "db_error", message };
    }

    const user = await db
      .prepare("SELECT id, name, username, email, mobile, role, school_id FROM users WHERE role = 'super_admin' LIMIT 1")
      .first();
    return { ok: true, user, recovered: Boolean(recovery) };
  }

  rate({ k, limit = 10, win = 60 }) {
    const key = String(k || "anon").slice(0, 120);
    const windowSec = Math.max(1, Math.min(86400, Number(win) || 60));
    const max = Math.max(1, Math.min(100000, Number(limit) || 10));
    const now = Date.now();
    const bucket = Math.floor(now / (windowSec * 1000));

    this.sql.exec(
      `INSERT INTO rate (k, win, c, updated) VALUES (?, ?, 1, ?)
       ON CONFLICT(k) DO UPDATE SET
         c = CASE WHEN rate.win = excluded.win THEN rate.c + 1 ELSE 1 END,
         win = excluded.win, updated = excluded.updated`,
      key,
      bucket,
      now,
    );
    const row = this.one(`SELECT c FROM rate WHERE k = ?`, key);
    const count = Number(row?.c || 0);
    const resetAt = (bucket + 1) * windowSec * 1000;
    if (Math.random() < 0.02) this.sql.exec(`DELETE FROM rate WHERE updated < ?`, now - 7 * 86400_000);
    return { ok: count <= max, count, limit: max, retryAfter: Math.ceil((resetAt - now) / 1000) };
  }

  /* ───────────────────────── اتاق: وضعیت ───────────────────────── */

  stateOf(classId) {
    return this.one(`SELECT * FROM room_state WHERE class_id = ?`, Number(classId));
  }

  async openRoom({ classId, sessionId, teacherId, schoolId, endsAt }) {
    const id = Number(classId);
    const now = Date.now();
    const exists = this.stateOf(id);
    if (!exists) {
      this.sql.exec(
        `INSERT INTO room_state (class_id, session_id, teacher_id, school_id, started_at, ends_at, chat_locked, slow_seconds, ended)
         VALUES (?, ?, ?, ?, ?, ?, 0, 0, 0)`,
        id,
        sessionId ?? null,
        teacherId ?? null,
        schoolId ?? null,
        now,
        Number(endsAt) || now + 45 * 60_000,
      );
    } else {
      const fresh = Number(sessionId || 0) !== Number(exists.session_id || 0);
      this.sql.exec(
        `UPDATE room_state SET session_id = ?, teacher_id = COALESCE(?, teacher_id), ends_at = ?, ended = 0 WHERE class_id = ?`,
        sessionId ?? exists.session_id ?? null,
        teacherId ?? null,
        fresh ? Number(endsAt) || now + 45 * 60_000 : Math.max(Number(endsAt) || 0, Number(exists.ends_at) || 0),
        id,
      );
      if (fresh) {
        // کلاس تازه: قفل چت، حالت آهسته و دست‌های بالا از نشست قبل پاک می‌شود.
        this.sql.exec(`UPDATE room_state SET chat_locked = 0, slow_seconds = 0 WHERE class_id = ?`, id);
        this.sql.exec(`DELETE FROM room_hands WHERE class_id = ?`, id);
      }
    }
    const state = this.stateOf(id);
    await this.ctx.storage.setAlarm(Number(state.ends_at));
    return { ok: true, state: this.publicState(state) };
  }

  publicState(state) {
    if (!state) return { ended: true, chatLocked: true, slowSeconds: 0, endsAt: 0 };
    return {
      ended: !!state.ended || Number(state.ends_at) <= Date.now(),
      chatLocked: !!state.chat_locked,
      slowSeconds: Number(state.slow_seconds || 0),
      endsAt: Number(state.ends_at || 0),
      sessionId: state.session_id ?? null,
    };
  }

  messagesOf(classId, cursor = 0, limit = 80) {
    const rows = this.sql
      .exec(
        `SELECT id, user_id, name, role, kind, text, pinned, deleted, reply_to, at
         FROM room_msgs WHERE class_id = ? AND id > ? ORDER BY id LIMIT ?`,
        Number(classId),
        Number(cursor) || 0,
        Math.min(200, Math.max(1, Number(limit) || 80)),
      )
      .toArray();
    return rows.map((m) => ({
      id: m.id,
      userId: m.user_id,
      name: m.name,
      role: m.role,
      kind: m.kind,
      text: m.deleted ? "" : m.text,
      pinned: !!m.pinned,
      deleted: !!m.deleted,
      replyTo: m.reply_to ? { id: m.reply_to, ...this.replyPreview(classId, m.reply_to) } : null,
      at: m.at,
    }));
  }

  /** خلاصهٔ پیامی که به آن پاسخ داده شده (بدون افشای پیام حذف‌شده) */
  replyPreview(classId, id) {
    const row = this.one(
      `SELECT name, text, deleted FROM room_msgs WHERE id = ? AND class_id = ?`,
      Number(id),
      Number(classId),
    );
    if (!row || row.deleted) return { name: "", text: "" };
    return { name: row.name || "", text: String(row.text).slice(0, 80) };
  }

  handsOf(classId) {
    return this.sql
      .exec(`SELECT user_id, name, at FROM room_hands WHERE class_id = ? ORDER BY at`, Number(classId))
      .toArray()
      .map((h) => ({ userId: h.user_id, name: h.name, at: h.at }));
  }

  presenceOf(classId) {
    const seen = new Map();
    for (const ws of this.ctx.getWebSockets(`class:${classId}`)) {
      const info = ws.deserializeAttachment?.();
      if (info?.userId) seen.set(info.userId, { userId: info.userId, name: info.name, role: info.role });
    }
    return [...seen.values()];
  }

  /* ───────────────────────── WebSocket ───────────────────────── */

  async handleSocket(request) {
    const upgrade = (request.headers.get("upgrade") || "").toLowerCase();
    if (upgrade !== "websocket") return json({ ok: false, error: "upgrade_required" }, 426);

    const url = new URL(request.url);
    const token = url.searchParams.get("t") || request.headers.get("x-ws-token") || "";
    const payload = await verifyWsToken(this.env, token);
    if (!payload) return json({ ok: false, error: "bad_token" }, 403);

    const classId = Number(payload.c);
    const state = this.stateOf(classId);
    if (!state || state.ended) return json({ ok: false, error: "class_closed" }, 409);

    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server, [`class:${classId}`, `user:${payload.u}`]);
    server.serializeAttachment({
      userId: Number(payload.u),
      role: String(payload.r),
      name: String(payload.n || ""),
      classId,
      sessionId: payload.s ? Number(payload.s) : null,
      schoolId: payload.k ? Number(payload.k) : null,
      verifiedAt: Date.now(),
    });

    server.send(
      JSON.stringify({
        t: "hello",
        you: { userId: Number(payload.u), role: String(payload.r), name: String(payload.n || "") },
        state: this.publicState(state),
        messages: this.messagesOf(classId),
        hands: this.handsOf(classId),
        presence: this.presenceOf(classId),
        serverTime: Date.now(),
      }),
    );
    this.broadcast(classId, { t: "presence", list: this.presenceOf(classId) });
    return new Response(null, { status: 101, webSocket: client });
  }

  broadcast(classId, payload, skip) {
    const text = JSON.stringify(payload);
    for (const ws of this.ctx.getWebSockets(`class:${classId}`)) {
      if (ws === skip) continue;
      try {
        ws.send(text);
      } catch {
        /* سوکت بسته شده */
      }
    }
  }

  async webSocketMessage(ws, raw) {
    const info = ws.deserializeAttachment?.();
    if (!info) {
      ws.close(1008, "no_session");
      return;
    }
    if (typeof raw !== "string" || raw.length > 4000) return;
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch {
      return;
    }
    const state = this.stateOf(info.classId);
    if (!state || state.ended || Number(state.ends_at) <= Date.now()) {
      ws.send(JSON.stringify({ t: "ended" }));
      ws.close(1000, "ended");
      return;
    }

    try {
      switch (msg.t) {
        case "msg":
        case "say":
          await this.handleChat(ws, info, state, msg.text, msg.replyTo);
          break;
        case "hand":
          await this.handleHand(ws, info);
          break;
        case "lower":
          this.sql.exec(`DELETE FROM room_hands WHERE class_id = ? AND user_id = ?`, info.classId, info.userId);
          this.broadcast(info.classId, { t: "hands", list: this.handsOf(info.classId) });
          break;
        case "sync":
          ws.send(
            JSON.stringify({
              t: "sync",
              state: this.publicState(state),
              messages: this.messagesOf(info.classId, Number(msg.cursor) || 0),
              hands: this.handsOf(info.classId),
              presence: this.presenceOf(info.classId),
            }),
          );
          break;
        case "act":
          await this.handleAction(ws, info, msg);
          break;
        default:
          ws.send(JSON.stringify({ t: "error", message: "نوع پیام پشتیبانی نمی‌شود." }));
      }
    } catch (err) {
      ws.send(JSON.stringify({ t: "error", message: String(err?.message || "خطای سرور") }));
    }
  }

  async webSocketClose(ws) {
    const info = ws.deserializeAttachment?.();
    if (info?.classId) {
      this.broadcast(info.classId, { t: "presence", list: this.presenceOf(info.classId) });
    }
  }

  async webSocketError(ws) {
    try {
      ws.close(1011, "error");
    } catch {
      /* نادیده */
    }
  }

  async alarm() {
    const now = Date.now();
    const rows = this.sql.exec(`SELECT class_id, ends_at FROM room_state WHERE ended = 0`).toArray();
    let next = null;
    for (const row of rows) {
      if (Number(row.ends_at) <= now) {
        await this.endRoom(row.class_id, "زمان کلاس تمام شد.");
      } else if (!next || Number(row.ends_at) < next) {
        next = Number(row.ends_at);
      }
    }
    if (next) await this.ctx.storage.setAlarm(next);
  }

  async endRoom(classId, reason) {
    this.sql.exec(`UPDATE room_state SET ended = 1 WHERE class_id = ?`, Number(classId));
    this.sql.exec(`DELETE FROM room_hands WHERE class_id = ?`, Number(classId));
    this.broadcast(Number(classId), { t: "ended", reason });
    for (const ws of this.ctx.getWebSockets(`class:${classId}`)) {
      try {
        ws.close(1000, "ended");
      } catch {
        /* نادیده */
      }
    }
    // نشست زنده در D1 هم بسته می‌شود تا ورود بعدی، کلاس تازه بسازد نه کلاس تمام‌شده.
    await this.closeSessionInDb(Number(classId));
  }

  /** بستن نشست زنده در D1 (بی‌صدا؛ اگر D1 در دسترس نبود اتاق همان‌جا بسته می‌ماند). */
  async closeSessionInDb(classId) {
    const db = this.env?.DB;
    if (!db) return;
    try {
      await db
        .prepare(`UPDATE live_sessions SET status = 'ended', ended_at = ? WHERE class_id = ? AND status = 'live'`)
        .bind(Date.now(), classId)
        .run();
    } catch {
      /* نادیده */
    }
  }

  /* ───────────────────────── قواعد چت ───────────────────────── */

  async handleChat(ws, info, state, rawText, rawReply = null) {
    if (state.chat_locked && info.role === "student") {
      ws.send(JSON.stringify({ t: "error", message: "چت توسط معلم قفل شده است." }));
      return;
    }
    const text = cleanMessage(rawText);
    if (!text) return;

    const now = Date.now();
    const mute = this.one(`SELECT until FROM room_mutes WHERE class_id = ? AND user_id = ?`, info.classId, info.userId);
    if (mute && Number(mute.until) > now) {
      ws.send(JSON.stringify({ t: "muted", until: Number(mute.until) }));
      return;
    }

    const minGap = Math.max(1200, Number(state.slow_seconds || 0) * 1000);
    const last = this.one(
      `SELECT at FROM room_msgs WHERE class_id = ? AND user_id = ? ORDER BY id DESC LIMIT 1`,
      info.classId,
      info.userId,
    );
    if (last && now - Number(last.at) < minGap) {
      ws.send(
        JSON.stringify({
          t: "error",
          message: minGap > 1200 ? `حالت آهسته فعال است؛ هر ${minGap / 1000} ثانیه یک پیام.` : "کمی صبر کنید.",
        }),
      );
      return;
    }

    const replyTo = Number.isFinite(Number(rawReply)) && Number(rawReply) > 0 ? Number(rawReply) : null;
    const message = this.insertMessage(info.classId, info, text, "text", replyTo);
    this.broadcast(info.classId, { t: "msg", m: message });
  }

  insertMessage(classId, info, text, kind, replyTo = null) {
    const now = Date.now();
    this.sql.exec(
      `INSERT INTO room_msgs (class_id, session_id, user_id, name, role, kind, text, reply_to, at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      Number(classId),
      info.sessionId ?? null,
      info.userId,
      info.name,
      info.role,
      kind,
      text,
      replyTo,
      now,
    );
    const id = Number(this.one(`SELECT last_insert_rowid() AS id`)?.id || 0);
    this.sql.exec(
      `DELETE FROM room_msgs WHERE class_id = ? AND id <= (SELECT MAX(id) FROM room_msgs WHERE class_id = ?) - ?`,
      Number(classId),
      Number(classId),
      MAX_HISTORY,
    );
    return {
      id,
      userId: info.userId,
      name: info.name,
      role: info.role,
      kind,
      text,
      pinned: false,
      deleted: false,
      replyTo: replyTo ? { id: replyTo, ...this.replyPreview(classId, replyTo) } : null,
      at: now,
    };
  }

  async handleHand(ws, info) {
    if (info.role !== "student") return;
    this.sql.exec(
      `INSERT INTO room_hands (class_id, user_id, name, at) VALUES (?, ?, ?, ?)
       ON CONFLICT(class_id, user_id) DO UPDATE SET at = excluded.at`,
      info.classId,
      info.userId,
      info.name,
      Date.now(),
    );
    this.broadcast(info.classId, { t: "hands", list: this.handsOf(info.classId) });
  }

  /** اقدام‌های مدیریتی: هر بار نقش و دسترسی از D1 بازبینی می‌شود */
  async handleAction(ws, info, msg) {
    const managerRoles = new Set(["teacher", "manager"]);
    if (!managerRoles.has(info.role)) {
      ws.send(JSON.stringify({ t: "error", message: "این کار فقط برای معلم و مدیر است." }));
      return;
    }
    // بازبینی دوره‌ای دسترسی (فقط اگر بیش از ۲ دقیقه از تأیید گذشته باشد)
    if (Date.now() - Number(info.verifiedAt || 0) > 120_000) {
      const ok = await this.revalidate(info);
      if (!ok) {
        ws.send(JSON.stringify({ t: "error", message: "دسترسی شما به این کلاس تأیید نشد." }));
        ws.close(1008, "forbidden");
        return;
      }
      info.verifiedAt = Date.now();
      ws.serializeAttachment(info);
    }

    const state = this.stateOf(info.classId);
    switch (msg.action) {
      case "pin": {
        const row = this.one(`SELECT pinned FROM room_msgs WHERE id = ? AND class_id = ?`, Number(msg.id), info.classId);
        if (!row) break;
        const next = row.pinned ? 0 : 1;
        this.sql.exec(`UPDATE room_msgs SET pinned = ? WHERE id = ? AND class_id = ?`, next, Number(msg.id), info.classId);
        this.broadcast(info.classId, { t: "pin", id: Number(msg.id), pinned: !!next });
        break;
      }
      case "del": {
        this.sql.exec(`UPDATE room_msgs SET deleted = 1, text = '' WHERE id = ? AND class_id = ?`, Number(msg.id), info.classId);
        this.broadcast(info.classId, { t: "del", id: Number(msg.id) });
        break;
      }
      case "lock": {
        const on = msg.value ? 1 : 0;
        this.sql.exec(`UPDATE room_state SET chat_locked = ? WHERE class_id = ?`, on, info.classId);
        this.broadcast(info.classId, { t: "lock", on: !!on });
        break;
      }
      case "slow": {
        const seconds = [0, 5, 10, 30].includes(Number(msg.value)) ? Number(msg.value) : 0;
        this.sql.exec(`UPDATE room_state SET slow_seconds = ? WHERE class_id = ?`, seconds, info.classId);
        this.broadcast(info.classId, { t: "slow", seconds });
        break;
      }
      case "mute": {
        const minutes = Math.min(120, Math.max(1, Number(msg.minutes) || 5));
        const until = Date.now() + minutes * 60_000;
        this.sql.exec(
          `INSERT INTO room_mutes (class_id, user_id, until) VALUES (?, ?, ?)
           ON CONFLICT(class_id, user_id) DO UPDATE SET until = excluded.until`,
          info.classId,
          Number(msg.id),
          until,
        );
        this.notifyUser(info.classId, Number(msg.id), { t: "muted", until });
        this.broadcast(info.classId, { t: "notice", message: "یک دانش‌آموز ساکت شد." });
        break;
      }
      case "kick": {
        this.sql.exec(
          `INSERT INTO room_mutes (class_id, user_id, until) VALUES (?, ?, ?)
           ON CONFLICT(class_id, user_id) DO UPDATE SET until = excluded.until`,
          info.classId,
          Number(msg.id),
          Date.now() + 5 * 60_000,
        );
        this.notifyUser(info.classId, Number(msg.id), { t: "kicked", message: "معلم شما را از کلاس بیرون کرد." });
        for (const other of this.ctx.getWebSockets(`user:${Number(msg.id)}`)) {
          try {
            other.close(1000, "kicked");
          } catch {
            /* نادیده */
          }
        }
        this.broadcast(info.classId, { t: "presence", list: this.presenceOf(info.classId) });
        break;
      }
      case "end": {
        await this.endRoom(info.classId, "کلاس توسط معلم پایان یافت.");
        break;
      }
      case "lower": {
        this.sql.exec(`DELETE FROM room_hands WHERE class_id = ? AND user_id = ?`, info.classId, Number(msg.id));
        this.broadcast(info.classId, { t: "hands", list: this.handsOf(info.classId) });
        break;
      }
      case "clearHands": {
        this.sql.exec(`DELETE FROM room_hands WHERE class_id = ?`, info.classId);
        this.broadcast(info.classId, { t: "hands", list: [] });
        break;
      }
      default:
        ws.send(JSON.stringify({ t: "error", message: "اقدام ناشناخته." }));
    }
    void state;
  }

  notifyUser(classId, userId, payload) {
    for (const ws of this.ctx.getWebSockets(`user:${userId}`)) {
      try {
        ws.send(JSON.stringify(payload));
      } catch {
        /* نادیده */
      }
    }
  }

  /** بازبینی دسترسی با D1: معلم باید همچنان زنگ/مجوز داشته باشد */
  async revalidate(info) {
    try {
      const db = this.env.DB;
      if (!db) return true;
      const user = await db.prepare("SELECT id, role, school_id, status FROM users WHERE id = ? LIMIT 1")
        .bind(info.userId)
        .first();
      if (!user || user.status !== "active") return false;
      if (info.role === "manager") return user.role === "manager";
      if (user.role !== "teacher") return false;
      const session = await db.prepare(
        `SELECT id FROM live_sessions WHERE class_id = ? AND status = 'live' AND ends_at > ? LIMIT 1`,
      )
        .bind(info.classId, Date.now())
        .first();
      return Boolean(session);
    } catch {
      return true;
    }
  }

  /* ───────────────────────── نسخهٔ HTTP (پشتیبان) ───────────────────────── */

  async roomStateResponse(body) {
    const payload = await verifyWsToken(this.env, body.t);
    if (!payload) return json({ ok: false, error: "bad_token" }, 403);
    const state = this.stateOf(Number(payload.c));
    if (!state) return json({ ok: false, error: "class_closed" }, 409);
    return json({
      ok: true,
      state: this.publicState(state),
      messages: this.messagesOf(Number(payload.c)),
      hands: this.handsOf(Number(payload.c)),
      presence: this.presenceOf(Number(payload.c)),
      serverTime: Date.now(),
    });
  }

  async pollResponse(body) {
    const payload = await verifyWsToken(this.env, body.t);
    if (!payload) return json({ ok: false, error: "bad_token" }, 403);
    const classId = Number(payload.c);
    const state = this.stateOf(classId);
    if (!state) return json({ ok: false, error: "class_closed" }, 409);
    return json({
      ok: true,
      state: this.publicState(state),
      messages: this.messagesOf(classId, Number(body.cursor) || 0),
      hands: this.handsOf(classId),
      presence: this.presenceOf(classId),
      serverTime: Date.now(),
    });
  }

  async sendResponse(body) {
    const payload = await verifyWsToken(this.env, body.t);
    if (!payload) return json({ ok: false, error: "bad_token" }, 403);
    const classId = Number(payload.c);
    const state = this.stateOf(classId);
    if (!state || state.ended) return json({ ok: false, error: "class_closed" }, 409);
    const info = {
      userId: Number(payload.u),
      role: String(payload.r),
      name: String(payload.n || ""),
      classId,
      sessionId: payload.s ? Number(payload.s) : null,
    };
    if (state.chat_locked && info.role === "student") {
      return json({ ok: false, error: "chat_locked" }, 403);
    }
    const now = Date.now();
    const mute = this.one(`SELECT until FROM room_mutes WHERE class_id = ? AND user_id = ?`, classId, info.userId);
    if (mute && Number(mute.until) > now) return json({ ok: false, error: "muted" }, 403);
    const text = cleanMessage(body.text);
    if (!text) return json({ ok: false, error: "empty" }, 400);
    const minGap = Math.max(3000, Number(state.slow_seconds || 0) * 1000);
    const last = this.one(
      `SELECT at FROM room_msgs WHERE class_id = ? AND user_id = ? ORDER BY id DESC LIMIT 1`,
      classId,
      info.userId,
    );
    if (last && now - Number(last.at) < minGap) {
      return json({ ok: false, error: "slow_mode", retryAfter: Math.ceil((minGap - (now - Number(last.at))) / 1000) }, 429);
    }
    const replyTo = Number.isFinite(Number(body.replyTo)) && Number(body.replyTo) > 0 ? Number(body.replyTo) : null;
    const message = this.insertMessage(classId, info, text, "text", replyTo);
    this.broadcast(classId, { t: "msg", m: message });
    return json({ ok: true, message });
  }

  async actResponse(body) {
    const payload = await verifyWsToken(this.env, body.t);
    if (!payload) return json({ ok: false, error: "bad_token" }, 403);
    const info = {
      userId: Number(payload.u),
      role: String(payload.r),
      name: String(payload.n || ""),
      classId: Number(payload.c),
      sessionId: payload.s ? Number(payload.s) : null,
      verifiedAt: 0,
    };
    const fake = {
      send: () => {},
      close: () => {},
      serializeAttachment: () => {},
      deserializeAttachment: () => info,
    };
    await this.handleAction(fake, info, body);
    return json({ ok: true });
  }
}
