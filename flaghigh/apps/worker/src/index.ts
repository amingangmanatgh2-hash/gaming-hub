/**
 * Worker entrypoint. Exports fetch (Hono app + static asset SPA fallback) and
 * scheduled (cron sweep/finalize/reconcile).
 */
import { app, runScheduled } from './app.ts';
import type { Env } from './utils.ts';

const APP_SHELL_CSP = [
  "default-src 'self'",
  "script-src 'self' https://challenges.cloudflare.com",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob:",
  "font-src 'self'",
  "connect-src 'self' https://challenges.cloudflare.com",
  "worker-src 'self' blob:",
  "frame-src 'self' https://challenges.cloudflare.com",
  "frame-ancestors 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "object-src 'none'",
].join('; ');

const API_PREFIXES = ['/api/', '/media/'];

async function handleStatic(request: Request, env: Env): Promise<Response> {
  if (!env.ASSETS) return new Response('Static assets binding is not configured', { status: 500 });
  const url = new URL(request.url);
  // SPA routes: anything without a file extension and not an API/media path
  const hasExt = /\.[a-zA-Z0-9]{1,8}$/.test(url.pathname);
  if (!hasExt || url.pathname === '/' ) {
    // Try exact asset first (e.g. /index.html, /manifest.webmanifest has ext)
    const assetRes = await env.ASSETS.fetch(request);
    if (assetRes.status !== 404) return assetRes;
    // SPA fallback
    const indexUrl = new URL(url);
    indexUrl.pathname = '/index.html';
    indexUrl.search = '';
    const res = await env.ASSETS.fetch(new Request(indexUrl.toString(), { headers: request.headers }));
    return decorateHtml(res);
  }
  const res = await env.ASSETS.fetch(request);
  if (res.status === 404) {
    const indexUrl = new URL(url);
    indexUrl.pathname = '/index.html';
    const fallback = await env.ASSETS.fetch(new Request(indexUrl.toString(), { headers: request.headers }));
    return decorateHtml(fallback);
  }
  return res;
}

function decorateHtml(res: Response): Response {
  const headers = new Headers(res.headers);
  headers.set('content-type', 'text/html; charset=utf-8');
  headers.set('cache-control', 'no-cache');
  headers.set('content-security-policy', APP_SHELL_CSP);
  headers.set('x-content-type-options', 'nosniff');
  headers.set('referrer-policy', 'strict-origin-when-cross-origin');
  headers.set('x-frame-options', 'DENY');
  headers.set('permissions-policy', 'camera=(), microphone=(), geolocation=(), payment=()');
  return new Response(res.body, { status: res.status, headers });
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);
    const isApi = API_PREFIXES.some((p) => url.pathname.startsWith(p));
    if (isApi) {
      return app.fetch(request, env, ctx);
    }
    // Static / SPA
    return handleStatic(request, env);
  },
  async scheduled(_event: ScheduledEvent, env: Env, _ctx: ExecutionContext): Promise<void> {
    await runScheduled(env, Date.now());
  },
};
