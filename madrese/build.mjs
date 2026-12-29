/**
 * ساخت دارایی‌های استاتیک مدرسه.
 * هیچ درخواستی به بیرون لازم نیست: JS/CSS با esbuild بسته‌بندی و فونت وزیرمتن از
 * node_modules کپی می‌شود، پس سایت روی اینترنت ضعیف ایران هم سریع بالا می‌آید.
 */
import { build } from "esbuild";
import { createHash } from "node:crypto";
import { appendFileSync, cpSync, mkdirSync, readFileSync, rmSync, writeFileSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = dirname(fileURLToPath(import.meta.url));
const pub = join(root, "public");
const assets = join(pub, "assets");
const fontsDir = join(assets, "fonts");

function kb(bytes) {
  return `${(bytes / 1024).toFixed(1)} KB`;
}

function report(file) {
  const { size } = statSync(file);
  console.log(`  ${file.replace(root + "/", "")} — ${kb(size)}`);
  return size;
}

rmSync(assets, { recursive: true, force: true });
mkdirSync(fontsDir, { recursive: true });

const common = {
  bundle: true,
  minify: true,
  format: "iife",
  target: ["es2019"],
  legalComments: "none",
  logLevel: "silent",
};

await build({
  ...common,
  entryPoints: [join(root, "src/client/main.js")],
  outfile: join(assets, "app.js"),
});

await build({
  ...common,
  entryPoints: [join(root, "src/client/app.css")],
  outfile: join(assets, "app.css"),
});
// قواعد @font-face جداگانه تزریق می‌شود تا esbuild مسیر مطلق فونت را بازنویسی نکند
appendFileSync(join(assets, "app.css"), "\n" + readFileSync(join(root, "src/client/fonts.css"), "utf8"));

const fontFiles = [
  "vazirmatn-arabic-400-normal.woff2",
  "vazirmatn-arabic-600-normal.woff2",
  "vazirmatn-latin-400-normal.woff2",
  "vazirmatn-latin-600-normal.woff2",
];
for (const font of fontFiles) {
  cpSync(join(root, "node_modules/@fontsource/vazirmatn/files", font), join(fontsDir, font.replace("vazirmatn-", "")));
}

// آیکون PWA (SVG مینیمال، بدون درخواست بیرونی)
cpSync(join(root, "src/client/icon.svg"), join(assets, "icon.svg"));

// نسخهٔ کش سرویس‌ورکر بر پایهٔ محتوای فایل‌های ساخته‌شده
const hash = createHash("sha256");
for (const file of ["app.js", "app.css"]) hash.update(readFileSync(join(assets, file)));
const version = hash.digest("hex").slice(0, 10);

const swTemplate = readFileSync(join(root, "src/client/sw.js"), "utf8");
writeFileSync(join(pub, "sw.js"), swTemplate.replaceAll("__VERSION__", version));

let total = 0;
for (const file of ["app.js", "app.css"]) total += report(join(assets, file));
for (const font of fontFiles) total += report(join(fontsDir, font.replace("vazirmatn-", "")));
report(join(pub, "sw.js"));
console.log(`  جمع دارایی‌های اصلی: ${kb(total)} · نسخه: ${version}`);
