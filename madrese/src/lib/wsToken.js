/**
 * توکن کوتاه‌عمر برای اتصال به اتاق کلاس.
 * Worker پس از بررسی نشست و زنگ، این توکن را می‌سازد و Durable Object
 * فقط امضا را بررسی می‌کند؛ پس کلاینت هرگز نمی‌تواند نقش یا کلاس خود را جعل کند.
 */
import { bytesToHex, safeEqual } from "./crypto.js";

const enc = new TextEncoder();

function b64url(bytes) {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromB64url(value) {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((value.length + 3) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function key(secret) {
  return crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
}

export function wsSecret(env) {
  const secret = env.WS_SECRET;
  return secret && String(secret).length >= 16 ? String(secret) : null;
}

export async function signWsToken(env, payload) {
  const secret = wsSecret(env);
  if (!secret) throw new Error("WS_SECRET_MISSING");
  const body = b64url(enc.encode(JSON.stringify(payload)));
  const sig = await crypto.subtle.sign("HMAC", await key(secret), enc.encode(body));
  return `${body}.${bytesToHex(new Uint8Array(sig))}`;
}

export async function verifyWsToken(env, token) {
  const secret = wsSecret(env);
  if (!secret || typeof token !== "string" || token.length > 2048) return null;
  const dot = token.lastIndexOf(".");
  if (dot < 10) return null;
  const body = token.slice(0, dot);
  const sig = token.slice(dot + 1);
  const expected = await crypto.subtle.sign("HMAC", await key(secret), enc.encode(body));
  if (!safeEqual(sig, bytesToHex(new Uint8Array(expected)))) return null;
  try {
    const payload = JSON.parse(new TextDecoder().decode(fromB64url(body)));
    if (!payload || typeof payload !== "object") return null;
    if (!payload.e || payload.e < Date.now()) return null;
    return payload;
  } catch {
    return null;
  }
}
