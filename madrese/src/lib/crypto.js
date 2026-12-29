/**
 * ابزارهای رمزنگاری — فقط از WebCrypto خود Workers استفاده می‌شود
 * (بدون هیچ کتابخانهٔ بیرونی و بدون درخواست به اینترنت).
 */

const enc = new TextEncoder();

export function bytesToHex(bytes) {
  let out = "";
  for (const b of bytes) out += b.toString(16).padStart(2, "0");
  return out;
}

export function hexToBytes(hex) {
  const clean = hex.length % 2 ? "0" + hex : hex;
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  return out;
}

/** توکن تصادفی امن (base64url) */
export function randomToken(bytes = 32) {
  const buf = crypto.getRandomValues(new Uint8Array(bytes));
  let bin = "";
  for (const b of buf) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export async function sha256Hex(value) {
  const buf = await crypto.subtle.digest("SHA-256", enc.encode(value));
  return bytesToHex(new Uint8Array(buf));
}

/** مقایسهٔ زمان‌ثابت برای جلوگیری از حملات زمانی */
export function safeEqual(a, b) {
  const x = String(a ?? "");
  const y = String(b ?? "");
  if (x.length !== y.length) return false;
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x.charCodeAt(i) ^ y.charCodeAt(i);
  return diff === 0;
}

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

/** کد فعال‌سازی یک‌بارمصرف به شکل XXXX-XXXX-XXXX */
export function makeActivationCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  let raw = "";
  for (const b of bytes) raw += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return `${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}`;
}

/**
 * نرمال‌سازی کدی که کاربر تایپ کرده: حذف فاصله/خط تیره، بزرگ‌کردن حروف.
 * حروف مبهم (O/0/I/L) در الفبا وجود ندارند تا اشتباه تایپ رخ ندهد.
 */
export function normalizeCode(code) {
  return String(code || "")
    .replace(/[^A-Za-z0-9]/g, "")
    .toUpperCase();
}
