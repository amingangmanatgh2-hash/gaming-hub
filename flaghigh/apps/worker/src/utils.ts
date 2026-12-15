/**
 * Worker runtime types, env parsing and small HTTP helpers.
 */
export interface Env {
  DB: D1Database;
  ASSETS?: { fetch: (req: Request) => Promise<Response> | Response };
  /** KV cache for leaderboard/map responses (disposable; never authoritative). */
  CACHE?: KVNamespace;
  SESSION_SECRET: string;
  ADMIN_BOOTSTRAP_SECRET?: string;
  APP_ENV?: string;
  APP_BASE_URL?: string;
  EMAIL_MODE?: string;
  RESEND_API_KEY?: string;
  EMAIL_FROM?: string;
  TURNSTILE_SITE_KEY?: string;
  TURNSTILE_SECRET_KEY?: string;
  /** Set to '1' to trust the CF-Connecting-IP header in local dev/tests. */
  TRUST_PROXY_IP?: string;
}

export interface Variables {
  requestId: string;
  nowMs: number;
  ip: string;
  userAgent: string;
  ipHmac: string;
}

export interface AppBindings {
  Bindings: Env;
  Variables: Variables;
}

export function requestId(): string {
  return crypto.randomUUID();
}

export function getCookie(cookieHeader: string | null, name: string): string {
  if (!cookieHeader) return '';
  for (const part of cookieHeader.split(';')) {
    const idx = part.indexOf('=');
    if (idx < 0) continue;
    const k = part.slice(0, idx).trim();
    if (k === name) return decodeURIComponent(part.slice(idx + 1).trim());
  }
  return '';
}

export function serializeCookie(name: string, value: string, opts: {
  maxAgeSeconds?: number; httpOnly?: boolean; secure?: boolean; sameSite?: 'Strict' | 'Lax' | 'None'; path?: string;
} = {}): string {
  const parts = [`${name}=${encodeURIComponent(value)}`];
  parts.push(`Path=${opts.path ?? '/'}`);
  if (opts.maxAgeSeconds != null) {
    parts.push(`Max-Age=${Math.max(0, Math.floor(opts.maxAgeSeconds))}`);
    if (opts.maxAgeSeconds <= 0) parts.push('Expires=Thu, 01 Jan 1970 00:00:00 GMT');
  }
  if (opts.httpOnly !== false) parts.push('HttpOnly');
  if (opts.secure) parts.push('Secure');
  parts.push(`SameSite=${opts.sameSite ?? 'Lax'}`);
  return parts.join('; ');
}
