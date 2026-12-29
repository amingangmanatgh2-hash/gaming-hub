/**
 * لایهٔ HTTP: پاسخ JSON، کوکی، محدودیت حجم بدنه و بررسی Origin.
 * همهٔ پاسخ‌های API هدرهای امنیتی و «no-store» می‌گیرند.
 */

const MAX_BODY_BYTES = 96 * 1024; // ورودی‌های API در فاز ۱ کوچک‌اند؛ آپلودها مسیر جدا دارند.

export class HttpError extends Error {
  constructor(status, code, message, extra = undefined) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
  }
}

export function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      ...extraHeaders,
    },
  });
}

export function errorResponse(status, code, message, extra) {
  return json({ ok: false, error: { code, message, ...(extra ? { details: extra } : {}) } }, status);
}

export function badRequest(message, extra) {
  return errorResponse(400, "bad_request", message, extra);
}

export function parseCookies(request) {
  const header = request.headers.get("cookie") || "";
  const out = Object.create(null);
  for (const part of header.split(";")) {
    const idx = part.indexOf("=");
    if (idx < 1) continue;
    const name = part.slice(0, idx).trim();
    const value = part.slice(idx + 1).trim();
    if (!name) continue;
    try {
      out[name] = decodeURIComponent(value);
    } catch {
      out[name] = value;
    }
  }
  return out;
}

export function serializeCookie(name, value, opts = {}) {
  const parts = [`${name}=${encodeURIComponent(value)}`];
  if (opts.maxAge !== undefined) parts.push(`Max-Age=${Math.floor(opts.maxAge)}`);
  parts.push(`Path=${opts.path || "/"}`);
  if (opts.httpOnly !== false) parts.push("HttpOnly");
  if (opts.secure) parts.push("Secure");
  parts.push(`SameSite=${opts.sameSite || "Lax"}`);
  return parts.join("; ");
}

export function isSecureRequest(request) {
  try {
    const url = new URL(request.url);
    if (url.protocol === "https:") return true;
    // پشت پروکسی Cloudflare همیشه https است؛ برای توسعهٔ محلی روی localhost خاموش می‌ماند.
    return false;
  } catch {
    return true;
  }
}

export async function readJson(request) {
  const ctype = request.headers.get("content-type") || "";
  if (!ctype.includes("application/json")) {
    throw new HttpError(415, "unsupported_media", "بدنهٔ درخواست باید JSON باشد.");
  }
  const declared = Number(request.headers.get("content-length") || 0);
  if (declared && declared > MAX_BODY_BYTES) {
    throw new HttpError(413, "too_large", "حجم درخواست بیش از حد مجاز است.");
  }
  const text = await request.text();
  if (text.length > MAX_BODY_BYTES) {
    throw new HttpError(413, "too_large", "حجم درخواست بیش از حد مجاز است.");
  }
  if (!text) return {};
  try {
    const parsed = JSON.parse(text);
    if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("not an object");
    }
    return parsed;
  } catch {
    throw new HttpError(400, "invalid_json", "ساختار JSON درست نیست.");
  }
}

export function clientIp(request) {
  return (
    request.headers.get("cf-connecting-ip") ||
    request.headers.get("x-real-ip") ||
    "0.0.0.0"
  );
}

/**
 * بررسی Origin برای درخواست‌های تغییردهنده.
 * همراه با SameSite=Lax و توکن CSRF سه لایه محافظت ایجاد می‌کند.
 */
export function sameOrigin(request) {
  const origin = request.headers.get("origin");
  if (!origin) {
    // مرورگرهای قدیمی ممکن است Origin نفرستند؛ هدر Sec-Fetch-Site جایگزین است.
    const site = request.headers.get("sec-fetch-site");
    return site === null || site === "same-origin" || site === "none";
  }
  try {
    return new URL(origin).host === new URL(request.url).host;
  } catch {
    return false;
  }
}

export function methodNotAllowed(allow) {
  return json({ ok: false, error: { code: "method_not_allowed", message: "این روش پشتیبانی نمی‌شود." } }, 405, {
    allow: allow.join(", "),
  });
}
