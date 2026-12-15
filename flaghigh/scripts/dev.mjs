#!/usr/bin/env node
/**
 * FlagHigh local development runner.
 *
 * Starts:
 *   1. A local Worker-compatible API server (Hono app on Node, backed by
 *      node:sqlite through the D1 adapter) on 127.0.0.1:8787.
 *   2. Vite dev server on 0.0.0.0:5173, proxying /api and /media to the API.
 *
 * Usage: npm run dev [-- --api-only | --web-only] [-- --reset]
 * Env:   PORT (web, default 5173), API_PORT (default 8787), FLAGHIGH_DB (sqlite path)
 */
import { createServer } from 'node:http';
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = process.argv.slice(2);
const apiOnly = args.includes('--api-only');
const webOnly = args.includes('--web-only');
const reset = args.includes('--reset');
const API_PORT = Number(process.env.API_PORT || 8787);
const WEB_PORT = Number(process.env.PORT || 5173);
const DB_PATH = process.env.FLAGHIGH_DB || resolve(ROOT, '.data/dev.sqlite');

function log(msg) { process.stdout.write(`[flaghigh:dev] ${msg}\n`); }

async function startApi() {
  if (reset && existsSync(DB_PATH)) { rmSync(DB_PATH, { force: true }); log(`reset ${DB_PATH}`); }
  mkdirSync(dirname(DB_PATH), { recursive: true });
  // Apply migrations idempotently using the shared migrate helper.
  const { migrateDatabase } = await import('./lib/migrate-core.mjs');
  migrateDatabase(DB_PATH);
  log(`database ready: ${DB_PATH}`);

  const { createNodeDb } = await import('../apps/worker/src/db/adapter.ts');
  const { app } = await import('../apps/worker/src/app.ts');
  const { handleStaticLocal } = await import('./lib/static-server.mjs');
  const { db } = await createNodeDb(DB_PATH);

  // Minimal in-memory KV implementation for local cache behaviour.
  const kvStore = new Map();
  const CACHE = {
    async get(key) { const e = kvStore.get(key); if (!e) return null; if (e.exp && e.exp < Date.now()) { kvStore.delete(key); return null; } return e.value; },
    async put(key, value, opts = {}) { kvStore.set(key, { value, exp: opts.expirationTtl ? Date.now() + opts.expirationTtl * 1000 : 0 }); },
    async delete(key) { kvStore.delete(key); },
  };
  const env = {
    DB: db,
    CACHE,
    SESSION_SECRET: process.env.SESSION_SECRET || 'dev-session-secret-not-for-production-use-0123456789',
    ADMIN_BOOTSTRAP_SECRET: process.env.ADMIN_BOOTSTRAP_SECRET || 'dev-admin-bootstrap-secret-change-me',
    APP_ENV: process.env.APP_ENV || 'development',
    APP_BASE_URL: process.env.APP_BASE_URL || `http://127.0.0.1:${API_PORT}`,
    EMAIL_MODE: process.env.EMAIL_MODE || 'dev',
    RESEND_API_KEY: process.env.RESEND_API_KEY,
    EMAIL_FROM: process.env.EMAIL_FROM,
    TURNSTILE_SITE_KEY: process.env.TURNSTILE_SITE_KEY,
    TURNSTILE_SECRET_KEY: process.env.TURNSTILE_SECRET_KEY,
    TRUST_PROXY_IP: process.env.TRUST_PROXY_IP || '1',
  };

  const server = createServer(async (req, res) => {
    try {
      const host = req.headers.host || `127.0.0.1:${API_PORT}`;
      const url = new URL(req.url || '/', `http://${host}`);
      const isApi = url.pathname.startsWith('/api/') || url.pathname.startsWith('/media/');
      if (!isApi) {
        const handled = handleStaticLocal(req, res, url, ROOT);
        if (handled) return;
      }
      const headers = new Headers();
      for (const [k, v] of Object.entries(req.headers)) {
        if (Array.isArray(v)) headers.set(k, v.join(', '));
        else if (v !== undefined) headers.set(k, v);
      }
      // Trust-proxy local dev: allow x-forwarded-for / loopback as client IP.
      if (!headers.has('cf-connecting-ip')) {
        headers.set('cf-connecting-ip', String(req.headers['x-forwarded-for'] || req.socket.remoteAddress || '127.0.0.1').split(',')[0].trim());
      }
      let body;
      if (req.method !== 'GET' && req.method !== 'HEAD') {
        const chunks = [];
        for await (const c of req) chunks.push(c);
        body = Buffer.concat(chunks);
      }
      const request = new Request(url.toString(), { method: req.method, headers, body: body && body.length ? body : undefined });
      const ctx = { waitUntil: (p) => { Promise.resolve(p).catch(() => {}); }, passThroughOnException: () => {} };
      const response = await app.fetch(request, env, ctx);
      res.statusCode = response.status;
      response.headers.forEach((v, k) => {
        if (k.toLowerCase() === 'set-cookie') return;
        res.setHeader(k, v);
      });
      const cookies = typeof response.headers.getSetCookie === 'function' ? response.headers.getSetCookie() : [];
      if (cookies.length) res.setHeader('set-cookie', cookies);
      const buf = Buffer.from(await response.arrayBuffer());
      res.end(buf);
    } catch (err) {
      console.error('[flaghigh:dev] API error', err);
      if (!res.headersSent) res.statusCode = 500;
      res.end(JSON.stringify({ error: { code: 'server_error', message: 'Local dev server error' } }));
    }
  });
  await new Promise((resolveListen, reject) => {
    server.once('error', reject);
    server.listen(API_PORT, '0.0.0.0', resolveListen);
  });
  log(`API listening on http://0.0.0.0:${API_PORT} (also localhost)`);
  return server;
}

async function startWeb() {
  const viteBin = resolve(ROOT, 'node_modules/vite/bin/vite.js');
  const child = spawn(process.execPath, [viteBin, '--host', '0.0.0.0', '--port', String(WEB_PORT), '--strictPort'], {
    cwd: ROOT,
    stdio: 'inherit',
    env: { ...process.env, FLAGHIGH_WORKER_URL: `http://127.0.0.1:${API_PORT}` },
  });
  child.on('exit', (code) => { if (code) process.exitCode = code || 1; });
  return child;
}

async function main() {
  if (webOnly) { await startWeb(); return; }
  const api = await startApi();
  if (apiOnly) { log('API-only mode; press Ctrl+C to stop'); return; }
  const web = await startWeb();
  const shutdown = () => { try { web.kill('SIGTERM'); } catch {} try { api.close(); } catch {} process.exit(0); };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

main().catch((err) => { console.error(err); process.exit(1); });
