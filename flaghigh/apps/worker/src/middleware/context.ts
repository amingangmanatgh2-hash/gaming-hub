/**
 * Request context helpers: auth resolution, CSRF/origin checks, error responses.
 */
import type { Context } from 'hono';
import type { AppBindings } from '../utils.ts';
import { getCookie } from '../utils.ts';
import { lookupSession, ipHmac, type AuthUser, type AuthEnv } from '../services/auth.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import type { D1Database } from '../db/adapter.ts';

export const SESSION_COOKIE = 'fh_session';
export const ADMIN_COOKIE = 'fh_admin';
export const ANON_COOKIE = 'fh_anon';
export const CSRF_COOKIE = 'fh_csrf';
export const CSRF_HEADER = 'x-csrf-token';

export interface RequestAuth {
  user: AuthUser | null;
  sessionToken: string;
  csrfToken: string;
  ipHmac: string;
}

export async function resolveAuth(c: Context<AppBindings>): Promise<RequestAuth> {
  const env = c.env;
  const nowMs = c.get('nowMs');
  const cookieHeader = c.req.header('cookie') || null;
  const token = getCookie(cookieHeader, SESSION_COOKIE);
  const csrfToken = getCookie(cookieHeader, CSRF_COOKIE);
  let user: AuthUser | null = null;
  if (token) {
    const session = await lookupSession(c.env.DB as unknown as D1Database, env as unknown as AuthEnv, token, nowMs);
    user = session?.user ?? null;
  }
  const iph = await ipHmac(env as unknown as AuthEnv, c.get('ip') || null);
  return { user, sessionToken: token, csrfToken, ipHmac: iph };
}

/** Validate same-origin + CSRF token for state-changing requests. */
export function assertSameOriginAndCsrf(c: Context<AppBindings>, auth: RequestAuth): void {
  const method = c.req.method.toUpperCase();
  if (method === 'GET' || method === 'HEAD' || method === 'OPTIONS') return;
  const origin = c.req.header('origin');
  const selfOrigin = new URL(c.req.url).origin;
  if (origin && origin !== selfOrigin && origin !== c.env.APP_BASE_URL) {
    throw new AppError(403, 'forbidden', 'Cross-origin request rejected');
  }
  const contentType = c.req.header('content-type') || '';
  if (!contentType.includes('application/json')) {
    throw new AppError(415, 'unsupported_media_type', 'Content-Type must be application/json');
  }
  const headerToken = c.req.header(CSRF_HEADER);
  const cookieToken = auth.csrfToken;
  if (!cookieToken || !headerToken || headerToken !== cookieToken) {
    throw new AppError(403, 'csrf_failed', 'Missing or invalid CSRF token');
  }
}

export function requireUser(auth: RequestAuth): AuthUser {
  if (!auth.user) throw new AppError(401, 'unauthorized', 'Authentication required');
  return auth.user;
}

export function requireVerified(auth: RequestAuth): AuthUser {
  const u = requireUser(auth);
  if (!u.email_verified) throw new AppError(403, 'email_not_verified', 'Verify your email first');
  return u;
}

export function clientIp(c: Context<AppBindings>, trustProxy: boolean): string {
  if (!trustProxy) return '';
  const cf = c.req.header('cf-connecting-ip');
  if (cf) return cf;
  const xff = c.req.header('x-forwarded-for');
  if (xff) return xff.split(',')[0].trim();
  return '';
}

export function dbOf(c: Context<AppBindings>): D1Database {
  return c.env.DB as unknown as D1Database;
}
