/**
 * SchoolDO — یک Durable Object برای هر مدرسه (و یک نمونهٔ «platform» برای مدیر کل).
 *
 * چرا کار رمزنگاری این‌جاست؟ سهمیهٔ CPU پلن رایگان Workers برای هر درخواست
 * ۱۰ میلی‌ثانیه است، ولی Durable Object تا ۳۰ ثانیه CPU برای هر فراخوانی دارد.
 * PBKDF2 با ۱۰۰٬۰۰۰ دور حدود ۲۰ میلی‌ثانیه طول می‌کشد، پس هش رمز در Worker
 * خطای ۱۱۰۲ می‌داد. این‌جا هم محدودیت نرخ هر مدرسه به‌صورت اتمی نگه داشته می‌شود.
 *
 * این کلاس در فازهای بعد مسئول کلاس زنده (WebSocket Hibernation) و
 * ذخیرهٔ فایل‌های تکه‌ای در SQLite همین Object خواهد بود.
 */
import { bytesToHex, hexToBytes, safeEqual } from "../lib/crypto.js";

const enc = new TextEncoder();
const MIN_ITER = 50_000;
const MAX_ITER = 300_000;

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
         k TEXT PRIMARY KEY,
         win INTEGER NOT NULL,
         c INTEGER NOT NULL,
         updated INTEGER NOT NULL
       )`,
    );
    // آماده‌سازی فاز ۳ (فایل‌های تکه‌ای در SQLite همین Object؛ بدون نیاز به کارت بانکی R2)
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS media (
         id TEXT PRIMARY KEY,
         owner_id INTEGER NOT NULL,
         school_id INTEGER,
         name TEXT NOT NULL,
         mime TEXT NOT NULL,
         size INTEGER NOT NULL,
         chunks INTEGER NOT NULL DEFAULT 0,
         created_at INTEGER NOT NULL,
         expires_at INTEGER,
         meta TEXT
       )`,
    );
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS media_chunks (
         media_id TEXT NOT NULL,
         idx INTEGER NOT NULL,
         bytes BLOB NOT NULL,
         PRIMARY KEY (media_id, idx)
       )`,
    );
  }

  async fetch(request) {
    const url = new URL(request.url);
    const path = url.pathname;
    try {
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

      if (request.method === "POST" && path === "/internal/rate") {
        const body = await request.json();
        return json(this.#rate(body));
      }

      if (request.method === "GET" && path === "/internal/health") {
        return json({ ok: true, name: this.ctx.id.toString() });
      }

      return json({ ok: false, error: "not_found" }, 404);
    } catch (err) {
      return json({ ok: false, error: "internal_error", message: String(err?.message || err) }, 500);
    }
  }

  #rate({ k, limit = 10, win = 60 }) {
    const key = String(k || "anon").slice(0, 120);
    const windowSec = Math.max(1, Math.min(86400, Number(win) || 60));
    const max = Math.max(1, Math.min(100000, Number(limit) || 10));
    const now = Date.now();
    const bucket = Math.floor(now / (windowSec * 1000));

    this.sql.exec(
      `INSERT INTO rate (k, win, c, updated) VALUES (?, ?, 1, ?)
       ON CONFLICT(k) DO UPDATE SET
         c = CASE WHEN rate.win = excluded.win THEN rate.c + 1 ELSE 1 END,
         win = excluded.win,
         updated = excluded.updated`,
      key,
      bucket,
      now,
    );
    const row = this.sql.exec(`SELECT c, win FROM rate WHERE k = ?`, key).one();
    const count = Number(row?.c || 0);
    const resetAt = (bucket + 1) * windowSec * 1000;
    // پاک‌سازی تنبل رکوردهای کهنه تا جدول رشد نکند
    if (Math.random() < 0.02) {
      this.sql.exec(`DELETE FROM rate WHERE updated < ?`, now - 7 * 86400_000);
    }
    return { ok: count <= max, count, limit: max, retryAfter: Math.ceil((resetAt - now) / 1000) };
  }
}
