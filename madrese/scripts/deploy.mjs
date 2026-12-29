#!/usr/bin/env node
/**
 * استقرار «مدرسه» روی Cloudflare.
 *
 * قاعده‌های امنیتی این اسکریپت:
 *  - توکن و شناسهٔ حساب فقط از متغیر محیطی خوانده می‌شوند و هرگز چاپ نمی‌شوند.
 *  - فقط منابعی با نام «madrese» ساخته یا تغییر داده می‌شوند؛ هیچ پروژهٔ دیگری لمس نمی‌شود.
 *  - هیچ منبع پولی فعال نمی‌شود (نه R2، نه پلن پرداختی).
 *
 * پیش‌نیاز: CLOUDFLARE_API_TOKEN و CLOUDFLARE_ACCOUNT_ID در محیط.
 * اجرا:  node scripts/deploy.mjs
 */
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, writeFileSync, rmSync } from "node:fs";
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

function fail(message, hint) {
  console.error(`[madrese] ✖ ${message}`);
  if (hint) console.error(`[madrese]   ${hint}`);
  process.exit(1);
}

if (!process.env.CLOUDFLARE_API_TOKEN || !process.env.CLOUDFLARE_ACCOUNT_ID) {
  fail(
    "CLOUDFLARE_API_TOKEN و CLOUDFLARE_ACCOUNT_ID در محیط تنظیم نشده‌اند.",
    "این‌ها را به‌صورت Secret در GitHub Actions یا متغیر محیطی روی دستگاه خود قرار دهید (هرگز در فایل مخزن ننویسید).",
  );
}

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
    const stderr = err.stderr?.toString() || err.message;
    // هرگز خروجی حاوی توکن را کامل چاپ نمی‌کنیم؛ فقط خط پیام.
    fail(`دستور wrangler ${args[0]} شکست خورد.`, stderr.split("\n").slice(0, 6).join("\n"));
  }
}

/** پیدا کردن شناسهٔ پایگاه‌دادهٔ madrese-db، یا ساخت آن در صورت نبود */
function ensureDatabase() {
  log("بررسی پایگاه‌دادهٔ D1 …");
  let databases = [];
  const raw = wrangler(["d1", "list", "--json"], { allowFail: true });
  try {
    const parsed = JSON.parse(raw);
    databases = Array.isArray(parsed) ? parsed : parsed?.result || [];
  } catch {
    fail("خواندن فهرست D1 ناموفق بود. توکن باید دسترسی «D1: Edit» داشته باشد.");
  }

  const found = databases.find((db) => db.name === DB_NAME);
  if (found) {
    log(`پایگاه‌دادهٔ موجود پیدا شد: ${DB_NAME}`);
    return found.uuid || found.id;
  }

  log(`پایگاه‌دادهٔ ${DB_NAME} وجود ندارد؛ ساخته می‌شود (پلن رایگان).`);
  const created = wrangler(["d1", "create", DB_NAME]);
  const match = created.match(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i);
  if (!match) fail("ساخت پایگاه‌داده انجام نشد.", created.slice(0, 400));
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
    wrangler(["d1", "execute", DB_NAME, "--remote", "--yes", `--file=${schemaFile}`]);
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
        return;
      }
    } catch {
      /* شاید انتشار جهانی چند ثانیه طول بکشد */
    }
    await new Promise((resolve) => setTimeout(resolve, 3000));
  }
  log(`⚠ بررسی سلامت ${url}/api/health موفق نشد؛ بعداً دستی بررسی کنید.`);
}

function checkSetupSecret() {
  const list = wrangler(["secret", "list", "--config", "wrangler.deploy.jsonc"], { allowFail: true });
  const hasSetup = /SETUP_CODE/.test(list);
  if (hasSetup) {
    log("Secret مربوط به SETUP_CODE موجود است.");
    return;
  }
  if (process.env.MADRESE_SETUP_CODE) {
    log("ثبت SETUP_CODE از متغیر محیطی (مقدار چاپ نمی‌شود) …");
    execFileSync("npx", ["wrangler", "secret", "put", "SETUP_CODE", "--config", "wrangler.deploy.jsonc"], {
      cwd: root,
      input: process.env.MADRESE_SETUP_CODE,
      stdio: ["pipe", "inherit", "inherit"],
      env: process.env,
    });
    log("SETUP_CODE ثبت شد.");
  } else {
    log("⚠ SETUP_CODE تنظیم نشده است: قبل از /setup دستور زیر را اجرا کنید:");
    log("    npx wrangler secret put SETUP_CODE --config wrangler.deploy.jsonc");
  }
}

const databaseId = ensureDatabase();
if (!/^[0-9a-f-]{32,40}$/i.test(String(databaseId))) {
  fail("شناسهٔ پایگاه‌داده معتبر نیست.", String(databaseId));
}
writeDeployConfig(databaseId);
applySchema();
const { url } = deployWorker();
checkSetupSecret();
await verify(url);

log("پایان. اگر دامنهٔ اختصاصی دارید، بخش routes در wrangler.jsonc را طبق README پر کنید.");
log("گام بعد: باز کردن /setup و وارد کردن SETUP_CODE برای ساخت حساب مدیر کل.");
