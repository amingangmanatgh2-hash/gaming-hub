#!/usr/bin/env node
/**
 * بازپس‌گیری حساب مدیر کل — مسیر امن از طریق GitHub.
 *
 * چه کاری می‌کند؟
 *  ۱) یک توکن تصادفی یک‌بارمصرف می‌سازد (۶۰ دقیقه اعتبار) و فقط هش آن را در D1 ذخیره می‌کند.
 *  ۲) نشانی «/setup?k=توکن» را در خلاصهٔ اجرای GitHub Actions چاپ می‌کند.
 *  ۳) صاحب سامانه با آن نشانی یک‌بار می‌تواند حساب مدیر کل را بازسازد؛ در همان لحظه،
 *     حساب مدیر قبلی (که ممکن است غریبه ساخته باشد) حذف می‌شود.
 *
 * نکته‌های امنیتی:
 *  - تا وقتی کسی از این توکن استفاده نکند، هیچ حسابی حذف نمی‌شود.
 *  - توکن فقط یک‌بار و فقط تا ۶۰ دقیقه کار می‌کند.
 *  - اجرای این اسکریپت نیازمند دسترسی نوشتن به مخزن (برای اجرای Actions) و
 *    Secretهای Cloudflare است؛ پس همان سطح دسترسی حساب Cloudflare را دارد.
 *  - توکن و شناسهٔ حساب هرگز چاپ نمی‌شوند (فقط نشانی یک‌بارمصرف در خلاصهٔ اجرا).
 */
import { execFileSync } from "node:child_process";
import { createHash, randomBytes } from "node:crypto";
import { appendFileSync, readFileSync, writeFileSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { SCHEMA_SQL } from "../src/schema.js";

const root = dirname(dirname(fileURLToPath(import.meta.url)));
const DB_NAME = "madrese-db";

const apiToken = process.env.CF_API_TOKEN || process.env.CLOUDFLARE_API_TOKEN;
const accountId = process.env.CF_ACCOUNT_ID || process.env.CLOUDFLARE_ACCOUNT_ID;

function log(message) {
  console.log(`[madrese-reset] ${message}`);
}

function fail(message) {
  console.error(`[madrese-reset] ✖ ${message}`);
  process.exit(1);
}

if (!apiToken || !accountId) {
  fail("CF_API_TOKEN و CF_ACCOUNT_ID (یا CLOUDFLARE_API_TOKEN و CLOUDFLARE_ACCOUNT_ID) تنظیم نشده‌اند.");
}

const env = { ...process.env, CLOUDFLARE_API_TOKEN: apiToken, CLOUDFLARE_ACCOUNT_ID: accountId };

function wrangler(args) {
  return execFileSync("npx", ["wrangler", ...args], {
    cwd: root,
    encoding: "utf8",
    env,
    stdio: ["ignore", "pipe", "pipe"],
  });
}

// ۰) شناسهٔ واقعی پایگاه‌داده را پیدا و پیکربندی استقرار را بساز
//    (وگرنه wrangler از شناسهٔ موقت wrangler.jsonc استفاده می‌کند و خطا می‌دهد)
function resolveDatabaseId() {
  const raw = wrangler(["d1", "list", "--json"]);
  const start = raw.indexOf("[");
  const end = raw.lastIndexOf("]");
  if (start < 0 || end <= start) fail("فهرست D1 خوانده نشد.");
  const list = JSON.parse(raw.slice(start, end + 1));
  const found = (Array.isArray(list) ? list : list.result || []).find((db) => db.name === DB_NAME);
  if (!found) fail(`پایگاه‌دادهٔ ${DB_NAME} پیدا نشد؛ اول Worker را یک‌بار منتشر کنید.`);
  const id = found.uuid || found.id;
  if (!/^[0-9a-f-]{32,40}$/i.test(String(id))) fail("شناسهٔ پایگاه‌داده معتبر نیست.");
  const configPath = join(root, "wrangler.jsonc");
  const deployConfig = join(root, "wrangler.deploy.jsonc");
  const patched = readFileSync(configPath, "utf8").replace(/"database_id":\s*"[^"]*"/, `"database_id": "${id}"`);
  writeFileSync(deployConfig, patched);
  return id;
}

resolveDatabaseId();

// ۱) مطمئن شویم جدول‌های لازم (از جمله setup_recovery) روی پایگاه‌دادهٔ واقعی وجود دارند.
const schemaFile = join(root, ".schema.reset.sql");
writeFileSync(schemaFile, SCHEMA_SQL);
try {
  wrangler(["d1", "execute", DB_NAME, "--remote", "--yes", "--config", "wrangler.deploy.jsonc", `--file=${schemaFile}`]);
} finally {
  rmSync(schemaFile, { force: true });
}
log("طرح پایگاه‌داده بررسی/به‌روزرسانی شد.");

// ۲) توکن یک‌بارمصرف
const token = randomBytes(32).toString("base64url");
const tokenHash = createHash("sha256").update(token).digest("hex");
const now = Date.now();
const expiresAt = now + 60 * 60 * 1000;

wrangler([
  "d1",
  "execute",
  DB_NAME,
  "--remote",
  "--yes",
  "--config",
  "wrangler.deploy.jsonc",
  "--command",
  `INSERT INTO setup_recovery (token_hash, created_at, expires_at) VALUES ('${tokenHash}', ${now}, ${expiresAt});`,
]);
log("توکن بازیابی یک‌بارمصرف صادر شد (هش در D1، اعتبار ۶۰ دقیقه).");

// پاک‌سازی توکن‌های کهنه
try {
  wrangler([
    "d1",
    "execute",
    DB_NAME,
    "--remote",
    "--yes",
    "--config",
    "wrangler.deploy.jsonc",
    "--command",
    `DELETE FROM setup_recovery WHERE used_at IS NOT NULL OR expires_at < ${now - 86400000};`,
  ]);
} catch {
  /* پاک‌سازی اختیاری است */
}

// ۳) نشانی برای صاحب سامانه
const rawOrigin = (process.env.MADRESE_ORIGIN || process.env.WORKER_ORIGIN || "").trim();
const origin = rawOrigin.replace(/\/+$/, "");
if (!origin) log("⚠ MADRESE_ORIGIN تنظیم نشده؛ نشانی زیر را با دامنهٔ Worker خودتان کامل کنید.");

const url = `${origin || "https://<آدرس-Worker>شما"}/setup?k=${token}`;
const summary = [
  "## بازیابی حساب مدیر کل",
  "",
  "این نشانی را **فقط خودتان** باز کنید. یک‌بار کار می‌کند و تا ۶۰ دقیقه معتبر است:",
  "",
  `\`${url}\``,
  "",
  "با ثبت فرم، حساب مدیر کل قبلی حذف و حساب شما ساخته می‌شود. اگر از این توکن استفاده نکنید، هیچ تغییری رخ نمی‌دهد.",
  "",
].join("\n");

if (process.env.GITHUB_STEP_SUMMARY) {
  appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary + "\n");
  log("نشانی بازیابی در «خلاصهٔ اجرا» (Job Summary) نوشته شد.");
} else {
  console.log("\n" + summary + "\n");
}
