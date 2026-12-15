#!/usr/bin/env node
/**
 * FlagHigh production build.
 *
 *  1. Builds the SPA with Vite (Tailwind v4 + MapLibre) → apps/web/dist
 *  2. Bundles the Worker with esbuild → dist/worker/index.js (ESM, Workers target)
 *  3. Emits dist/wrangler.jsonc-ready asset manifest info and validates output sizes.
 *
 * The Worker serves the SPA through the ASSETS binding (wrangler `assets.directory`).
 */
import { build } from 'esbuild';
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync, statSync, rmSync, writeFileSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const OUT = join(ROOT, 'dist');

function log(msg) { console.log(`[flaghigh:build] ${msg}`); }
function dirSize(dir) {
  let total = 0;
  if (!existsSync(dir)) return 0;
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    const st = statSync(p);
    total += st.isDirectory() ? dirSize(p) : st.size;
  }
  return total;
}

async function main() {
  const started = Date.now();
  // 1. Frontend
  log('building frontend (vite)…');
  const viteBin = join(ROOT, 'node_modules/vite/bin/vite.js');
  const vite = spawnSync(process.execPath, [viteBin, 'build', '--logLevel', 'warn'], { cwd: ROOT, stdio: 'inherit', env: { ...process.env, NODE_ENV: 'production' } });
  if (vite.status !== 0) { console.error('vite build failed'); process.exit(vite.status || 1); }
  const distIndex = join(ROOT, 'apps/web/dist/index.html');
  if (!existsSync(distIndex)) { console.error('frontend build produced no index.html'); process.exit(1); }
  log(`frontend built: ${(dirSize(join(ROOT, 'apps/web/dist')) / 1024 / 1024).toFixed(2)} MB`);

  // 2. Worker bundle
  log('bundling worker (esbuild)…');
  if (existsSync(OUT)) rmSync(OUT, { recursive: true, force: true });
  mkdirSync(join(OUT, 'worker'), { recursive: true });
  const result = await build({
    entryPoints: [join(ROOT, 'apps/worker/src/index.ts')],
    outfile: join(OUT, 'worker/index.js'),
    bundle: true,
    format: 'esm',
    target: 'es2022',
    platform: 'browser',
    conditions: ['workerd', 'worker', 'browser'],
    minify: true,
    sourcemap: false,
    legalComments: 'none',
    metafile: true,
    define: { 'process.env.NODE_ENV': '"production"' },
    external: [],
    logLevel: 'warning',
  });
  const workerBytes = statSync(join(OUT, 'worker/index.js')).size;
  log(`worker bundled: ${(workerBytes / 1024).toFixed(1)} KB`);
  if (workerBytes > 10 * 1024 * 1024) log('WARNING: worker bundle exceeds the 10MB compressed free-plan guidance');

  // 3. Build metadata
  const pkg = JSON.parse(readFileSync(join(ROOT, 'package.json'), 'utf8'));
  const meta = {
    name: 'flaghigh',
    version: pkg.version,
    builtAt: new Date().toISOString(),
    workerBytes,
    frontendBytes: dirSize(join(ROOT, 'apps/web/dist')),
    assetsDir: 'apps/web/dist',
    workerEntry: 'dist/worker/index.js',
  };
  writeFileSync(join(OUT, 'build-meta.json'), JSON.stringify(meta, null, 2));
  log(`done in ${((Date.now() - started) / 1000).toFixed(1)}s`);
  if (result.errors?.length) { console.error(result.errors); process.exit(1); }
}

main().catch((err) => { console.error(err); process.exit(1); });
