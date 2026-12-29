#!/usr/bin/env node
/**
 * استقرار «مدرسه» روی Cloudflare.
 *
 * قاعده‌های امنیتی این اسکریپت:
 *  - توکن و شناسهٔ حساب فقط از متغیر محیطی خوانده می‌شوند و هرگز چاپ نمی‌شوند.
 *  - فقط منابعی با نام «madrese» ساخته یا تغییر داده می‌شوند؛ هیچ پروژهٔ دیگری لمس نمی‌شود.
 *  - هیچ منبع پولی فعال نمی‌شود (نه R2، نه پلن پرداختی).
 *
 * پیش‌نیاز: CF_API_TOKEN و CF_ACCOUNT_ID در محیط
 * (نام‌های CLOUDFLARE_API_TOKEN و CLOUDFLARE_ACCOUNT_ID هم پذیرفته می‌شوند).
 * اجرا:  node scripts/deploy.mjs
 */
import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { appendFileSync, existsSync, readFileSync, writeFileSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { SCHEMA_SQL } from "../src/schema.js";

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const WORKER_NAME = "madrese";
const DB_NAME = "madrese-db";
const configPath = join(root, "wrangler.jsonc");
const deployConfig = join(root, "wrangler.deploy.jsonc");
const schemaFile = join(root, ".schema.generated.sql");

function log(message) {
  console.log(`[madrese] ${message}`);
}

/** حذف نویسه‌های خارج از محدودهٔ BMP (ایموجی‌های خروجی wrangler لاگ گیت‌هاب را می‌شکنند) */
function sanitize(text) {
  return String(text || "")
    .replace(/[\u0000-\u0008\u000b-\u001f]/g, " ")
    .replace(/[\u{10000}-\u{10FFFF}]/gu, "")
    .replace(/\s+/g, " ")
    .trim();
}

function fail(message, hint) {
  // ::error:: یک «annotation» در GitHub Actions می‌سازد تا پیام خطا حتی وقتی
  // دسترسی به فایل لاگ نیست، از طریق API خوانده شود.
  const text = sanitize(`[madrese] ${message}${hint ? " — " + hint : ""}`).slice(0, 900);
  console.error(`[madrese] ✖ ${message}`);
  if (hint) console.error(`[madrese]   ${hint}`);
  console.error(`::error::${text}`);
  process.exit(1);
}

/** پاک‌سازی مقدار Secret: فاصله/خط جدید، گیومه و پیشوند «NAME=» را حذف می‌کند */
function normalizeCredential(value) {
  let v = String(value || "").trim();
  v = v.replace(/^[A-Za-z_][A-Za-z0-9_]*\s*=\s*/, "");
  v = v.replace(/^["'`]+|["'`]+$/g, "");
  return v.replace(/\s+/g, "");
}

const apiToken = normalizeCredential(process.env.CF_API_TOKEN || process.env.CLOUDFLARE_API_TOKEN);
const accountId = normalizeCredential(process.env.CF_ACCOUNT_ID || process.env.CLOUDFLARE_ACCOUNT_ID);

if (!apiToken || !accountId) {
  fail(
    "CF_API_TOKEN و CF_ACCOUNT_ID در محیط تنظیم نشده‌اند.",
    "این‌ها را به‌صورت Secret در GitHub Actions یا متغیر محیطی روی دستگاه خود قرار دهید (هرگز در فایل مخزن ننویسید).",
  );
}

// اعتبارسنجی بدون افشای مقدار: فقط طول و نویسه‌های غیرمجاز گزارش می‌شود.
if (!/^[0-9a-f]{32}$/i.test(accountId)) {
  const bad = [...new Set(accountId.replace(/[0-9a-f]/gi, "").split(""))].join("");
  fail(
    "CF_ACCOUNT_ID معتبر نیست.",
    `باید ۳۲ نویسهٔ هگز باشد؛ طول فعلی ${accountId.length}` +
      (bad ? ` و نویسه‌های غیرمجاز: ${sanitize(bad).slice(0, 20)}` : ""),
  );
}
if (apiToken.length < 30 || !/^[A-Za-z0-9_-]+$/.test(apiToken)) {
  fail(
    "CF_API_TOKEN معتبر نیست.",
    `طول فعلی ${apiToken.length}؛ توکن Cloudflare باید بیش از ۳۰ نویسه و فقط حرف/عدد/-/_ باشد.`,
  );
}

// Wrangler همین دو متغیر را می‌شناسد؛ نام‌های کوتاه را به آن‌ها نگاشت می‌کنیم.
process.env.CLOUDFLARE_API_TOKEN = apiToken;
process.env.CLOUDFLARE_ACCOUNT_ID = accountId;

function wrangler(args, { allowFail = false } = {}) {
  try {
    const out = execFileSync("npx", ["wrangler", ...args], {
      cwd: root,
      encoding: "utf8",
      env: process.env,
      stdio: ["ignore", "pipe", "pipe"],
    });
    return out;
  } catch (err) {
    if (allowFail) return err.stdout?.toString() || "";
    const stderr = sanitize(err.stderr?.toString() || err.message);
    // هرگز خروجی حاوی توکن را کامل چاپ نمی‌کنیم؛ فقط خط پیام.
    fail(`دستور wrangler ${args[0]} شکست خورد.`, stderr.split("\n").slice(0, 6).join("\n"));
  }
}

/** فهرست پایگاه‌داده‌ها را از خروجی wrangler (JSON یا جدول متنی) بیرون می‌کشد */
function parseDatabaseList(raw) {
  const text = String(raw || "");
  const start = text.indexOf("[");
  const end = text.lastIndexOf("]");
  if (start >= 0 && end > start) {
    try {
      const parsed = JSON.parse(text.slice(start, end + 1));
      const list = Array.isArray(parsed) ? parsed : parsed?.result || [];
      if (Array.isArray(list)) return list;
    } catch {
      /* به سراغ جدول متنی می‌رویم */
    }
  }
  const found = [];
  const uuidRe = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
  for (const line of text.split("\n")) {
    const match = line.match(uuidRe);
    if (!match) continue;
    const uuid = match[0];
    const rest = line.slice(line.indexOf(uuid) + uuid.length);
    const nameMatch = rest.match(/([A-Za-z0-9._-]{3,})/);
    if (nameMatch) found.push({ uuid, id: uuid, name: nameMatch[1] });
  }
  return found;
}

function listDatabases() {
  try {
    return { raw: wrangler(["d1", "list", "--json"]), error: null };
  } catch (err) {
    const raw = `${err?.stdout || ""}\n${err?.stderr || ""}`;
    return { raw, error: raw };
  }
}

/** پیدا کردن شناسهٔ پایگاه‌دادهٔ madrese-db، یا ساخت آن در صورت نبود */
function ensureDatabase() {
  log("بررسی پایگاه‌دادهٔ D1 …");
  const { raw, error } = listDatabases();
  let databases = parseDatabaseList(raw);

  if (!databases.length) {
    // تلاش دوم بدون --json (ممکن است نسخهٔ wrangler خروجی متفاوت بدهد)
    try {
      const text = wrangler(["d1", "list"]);
      databases = parseDatabaseList(text);
      if (!databases.length) {
        fail(
          "فهرست پایگاه‌داده‌های D1 خوانده نشد.",
          `خروجی ابزار: ${sanitize(error || text).slice(0, 280)}`,
        );
      }
    } catch (err) {
      fail(
        "دسترسی به D1 برقرار نشد.",
        `${sanitize(err?.stderr || err?.message || err).slice(0, 260)}`,
      );
    }
  }

  const found = databases.find((db) => db.name === DB_NAME);
  if (found) {
    log(`پایگاه‌دادهٔ موجود پیدا شد: ${DB_NAME}`);
    return found.uuid || found.id;
  }

  log(`پایگاه‌دادهٔ ${DB_NAME} وجود ندارد؛ ساخته می‌شود (پلن رایگان).`);
  const created = wrangler(["d1", "create", DB_NAME]);
  const match = created.match(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i);
  if (!match) fail("ساخت پایگاه‌داده انجام نشد.", created.slice(0, 300));
  return match[0];
}

function writeDeployConfig(databaseId) {
  const raw = readFileSync(configPath, "utf8");
  const patched = raw.replace(
    /"database_id":\s*"[^"]*"/,
    `"database_id": "${databaseId}"`,
  );
  writeFileSync(deployConfig, patched);
  log("پیکربندی استقرار ساخته شد (database_id واقعی جای‌گذاری شد).");
}

function applySchema() {
  log("اعمال طرح پایگاه‌داده (idempotent) …");
  writeFileSync(schemaFile, SCHEMA_SQL);
  try {
    // --config لازم است؛ وگرنه wrangler از شناسهٔ موقت داخل wrangler.jsonc استفاده می‌کند.
    wrangler([
      "d1",
      "execute",
      DB_NAME,
      "--remote",
      "--yes",
      "--config",
      "wrangler.deploy.jsonc",
      `--file=${schemaFile}`,
    ]);
  } finally {
    rmSync(schemaFile, { force: true });
  }
  log("طرح پایگاه‌داده به‌روز شد.");
}

function deployWorker() {
  log("انتشار Worker، Durable Objects و دارایی‌های استاتیک …");
  const out = wrangler(["deploy", "--config", "wrangler.deploy.jsonc"]);
  const url = out.match(/https:\/\/[a-z0-9.-]+\.workers\.dev/i)?.[0] || "";
  return { out, url };
}

async function verify(url) {
  if (!url) {
    log("نشانی workers.dev در خروجی پیدا نشد؛ بررسی سلامت انجام نشد.");
    return;
  }
  for (let attempt = 1; attempt <= 8; attempt++) {
    try {
      const res = await fetch(`${url}/api/health`);
      if (res.ok) {
        const data = await res.json();
        log(`✔ سلامت تأیید شد: ${url} (setupDone=${data.setupDone})`);
        // نشانی عمومی را به‌صورت annotation و خروجی مرحله منتشر می‌کنیم
        console.log(`::notice title=نشانی مدرسه::${url}`);
        if (process.env.GITHUB_OUTPUT) {
          appendFileSync(process.env.GITHUB_OUTPUT, `url=${url}\n`);
        }
        if (process.env.GITHUB_STEP_SUMMARY) {
          appendFileSync(
            process.env.GITHUB_STEP_SUMMARY,
            `\n- نشانی: ${url}\n- صفحهٔ راه‌اندازی: ${url}/setup (اولین ثبت‌نام مدیر کل می‌شود)\n`,
          );
        }
        return;
      }
    } catch {
      /* شاید انتشار جهانی چند ثانیه طول بکشد */
    }
    await new Promise((resolve) => setTimeout(resolve, 3000));
  }
  log(`⚠ بررسی سلامت ${url}/api/health موفق نشد؛ بعداً دستی بررسی کنید.`);
}

const databaseId = ensureDatabase();
if (!/^[0-9a-f-]{32,40}$/i.test(String(databaseId))) {
  fail("شناسهٔ پایگاه‌داده معتبر نیست.", String(databaseId));
}
writeDeployConfig(databaseId);
applySchema();
function ensureWsSecret() {
  const list = wrangler(["secret", "list", "--config", "wrangler.deploy.jsonc"], { allowFail: true });
  if (/WS_SECRET/.test(list)) {
    log("کلید WS_SECRET موجود است.");
    return;
  }
  const generated = randomBytes(32).toString("base64url");
  execFileSync("npx", ["wrangler", "secret", "put", "WS_SECRET", "--config", "wrangler.deploy.jsonc"], {
    cwd: root,
    input: generated,
    stdio: ["pipe", "inherit", "inherit"],
    env: process.env,
  });
  log("کلید WS_SECRET به‌صورت تصادفی ساخته و ثبت شد (مقدار چاپ نمی‌شود).");
}

const { url } = deployWorker();
ensureWsSecret();
await verify(url);

log("پایان. اگر دامنهٔ اختصاصی دارید، بخش routes در wrangler.jsonc را طبق README پر کنید.");
if (url) {
  log(`گام بعد: ${url}/setup را باز کنید. اولین ثبت‌نام در همان صفحه مدیر کل می‌شود و سپس مسیر برای همیشه بسته می‌شود.`);
} else {
  log("گام بعد: صفحهٔ /setup را باز کنید؛ اولین ثبت‌نام مدیر کل می‌شود. راه بازیابی: گردش‌کار «Madrese — بازیابی مدیر کل».");
}
