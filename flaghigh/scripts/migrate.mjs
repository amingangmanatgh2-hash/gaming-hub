#!/usr/bin/env node
/**
 * Apply FlagHigh migrations.
 *
 * Local SQLite (default):
 *   node scripts/migrate.mjs [--db .data/dev.sqlite] [--verbose]
 * Remote Cloudflare D1 (requires wrangler auth):
 *   node scripts/migrate.mjs --remote [--database flaghigh-db] [--env production]
 *   (runs `wrangler d1 migrations apply <db> --remote`)
 *
 * The remote path uses D1's native migrations journal, which expects files
 * under migrations/ named NNNN_name.sql — identical to this repository's layout.
 */
import { spawnSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { migrateDatabase } from './lib/migrate-core.mjs';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = process.argv.slice(2);
const getArg = (name, fallback) => {
  const i = args.indexOf(`--${name}`);
  return i >= 0 && args[i + 1] && !args[i + 1].startsWith('--') ? args[i + 1] : fallback;
};
const flag = (name) => args.includes(`--${name}`);

if (flag('remote')) {
  const dbName = getArg('database', 'flaghigh-db');
  const env = getArg('env', '');
  const wrangler = join(ROOT, 'node_modules/.bin/wrangler');
  const cmdArgs = ['d1', 'migrations', 'apply', dbName, '--remote'];
  if (env) cmdArgs.push('--env', env);
  console.log(`[flaghigh:migrate] wrangler ${cmdArgs.join(' ')}`);
  const res = spawnSync(wrangler, cmdArgs, { cwd: ROOT, stdio: 'inherit' });
  process.exit(res.status ?? 1);
}

const dbPath = resolve(ROOT, getArg('db', process.env.FLAGHIGH_DB || '.data/dev.sqlite'));
mkdirSync(dirname(dbPath), { recursive: true });
const result = migrateDatabase(dbPath, { verbose: flag('verbose') || true });
console.log(`[flaghigh:migrate] ${result.applied.length} applied of ${result.total} migrations → ${dbPath}`);
for (const f of result.applied) console.log(`  + ${f}`);
