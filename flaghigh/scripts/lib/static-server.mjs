/**
 * Local static file server for API-only dev mode (`npm run dev -- --api-only`),
 * serving the built SPA from apps/web/dist with SPA fallback. In the default
 * dev mode Vite serves the frontend and proxies /api + /media here.
 */
import { createReadStream, existsSync, statSync } from 'node:fs';
import { extname, join, normalize, resolve } from 'node:path';

const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.webp': 'image/webp', '.ico': 'image/x-icon',
  '.woff2': 'font/woff2', '.woff': 'font/woff', '.txt': 'text/plain; charset=utf-8', '.map': 'application/json',
  '.webmanifest': 'application/manifest+json',
};

/**
 * Returns true if the request was handled (static file or SPA fallback), false
 * when there is no built frontend available.
 */
export function handleStaticLocal(req, res, url, root) {
  const dist = resolve(root, 'apps/web/dist');
  if (!existsSync(join(dist, 'index.html'))) return false;

  const rel = normalize(decodeURIComponent(url.pathname)).replace(/^([/\\])+/, '');
  if (rel.includes('..')) { res.statusCode = 400; res.end('Bad Request'); return true; }
  let filePath = join(dist, rel);
  const hasExt = /\.[a-zA-Z0-9]{1,8}$/.test(url.pathname);
  if (!rel || !existsSync(filePath) || statSync(filePath).isDirectory()) {
    if (hasExt && rel.startsWith('assets/')) { res.statusCode = 404; res.end('Not Found'); return true; }
    filePath = join(dist, 'index.html'); // SPA fallback
  }
  const ext = extname(filePath).toLowerCase();
  const stat = statSync(filePath);
  res.statusCode = 200;
  res.setHeader('content-type', MIME[ext] || 'application/octet-stream');
  res.setHeader('content-length', String(stat.size));
  if (rel.startsWith('assets/')) res.setHeader('cache-control', 'public, max-age=31536000, immutable');
  else res.setHeader('cache-control', 'no-cache');
  if (req.method === 'HEAD') { res.end(); return true; }
  createReadStream(filePath).pipe(res);
  return true;
}
