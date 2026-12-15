#!/usr/bin/env node
/**
 * FlagHigh repository lint — dependency-free static checks focused on the
 * project's invariants and security rules.
 *
 * Checks:
 *  - no `innerHTML` / `outerHTML` / `document.write` / `eval(` / `new Function` in app source
 *  - no localStorage storage of tokens/sessions in the web app (CSRF cookie only)
 *  - no hard-coded demo credentials or secrets in source
 *  - no fabricated country/city coordinates in the web map (data must come from /geo files)
 *  - migrations are numbered and contain no destructive DROP TABLE of core tables
 *  - no leftover TODO/FIXME markers in app source (warning)
 *  - JSON files parse, and public geo/flags assets exist
 *
 * Exit code 1 on any error. Warnings do not fail.
 */
import { readdirSync, readFileSync, statSync, existsSync } from 'node:fs';
import { join, relative, resolve, dirname, extname } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const SCAN_DIRS = ['apps/worker/src', 'apps/web/src', 'packages/shared', 'scripts'];
const SKIP = new Set(['node_modules', 'dist', '.data', '.tools', '.wrangler', 'public']);
const CODE_EXT = new Set(['.ts', '.js', '.mjs', '.html', '.css']);

const errors = [];
const warnings = [];
const rel = (p) => relative(ROOT, p).replace(/\\/g, '/');

function walk(dir, out = []) {
  if (!existsSync(dir)) return out;
  for (const name of readdirSync(dir)) {
    if (SKIP.has(name)) continue;
    const p = join(dir, name);
    const st = statSync(p);
    if (st.isDirectory()) walk(p, out);
    else if (CODE_EXT.has(extname(p))) out.push(p);
  }
  return out;
}

const files = [];
for (const d of SCAN_DIRS) walk(join(ROOT, d), files);

// Pattern rules: [regex, message, severity, allowFilePredicate?]
const RULES = [
  { re: /\b(innerHTML|outerHTML)\s*(\+?=)/, msg: 'DOM injection sink (innerHTML/outerHTML) — use textContent or DOM builders', sev: 'error' },
  { re: /\bdocument\.write\s*\(/, msg: 'document.write is forbidden', sev: 'error' },
  { re: /\beval\s*\(/, msg: 'eval() is forbidden', sev: 'error' },
  { re: /new\s+Function\s*\(/, msg: 'new Function() is forbidden', sev: 'error' },
  { re: /localStorage\.setItem\s*\(\s*['"][^'"]*(session|token|auth|jwt|csrf)/i, msg: 'Tokens/sessions must not be stored in localStorage', sev: 'error' },
  { re: /sk-[A-Za-z0-9]{20,}/, msg: 'Possible hard-coded API secret', sev: 'error' },
  { re: /TODO|FIXME|XXX/, msg: 'TODO/FIXME marker left in source', sev: 'warn' },
];

for (const f of files) {
  const text = readFileSync(f, 'utf8');
  const lines = text.split('\n');
  const isTestOrScript = rel(f).startsWith('scripts/');
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    for (const rule of RULES) {
      if (rule.re.test(line)) {
        // Allow the router/store comment references and lint script itself.
        if (rel(f).endsWith('scripts/lint.mjs')) continue;
        if (rule.sev === 'error') errors.push(`${rel(f)}:${i + 1}  ${rule.msg}  → ${line.trim().slice(0, 120)}`);
        else if (!isTestOrScript) warnings.push(`${rel(f)}:${i + 1}  ${rule.msg}`);
      }
    }
  }
}

// Frontend must not hard-code coordinates for countries/cities (real geo data only).
const WEB_SRC = join(ROOT, 'apps/web/src');
for (const f of walk(WEB_SRC)) {
  const text = readFileSync(f, 'utf8');
  // Look for object literals pairing latitude & longitude with numeric literals.
  const m = /\blatitude\s*:\s*-?\d+(\.\d+)?\s*,[\s\S]{0,40}\blongitude\s*:\s*-?\d+(\.\d+)?/.exec(text);
  if (m) errors.push(`${rel(f)}  hard-coded latitude/longitude literal found — geography must come from real data files`);
}

// Migrations: numbered, no destructive drops of core tables.
const migDir = join(ROOT, 'migrations');
if (!existsSync(migDir)) errors.push('migrations/ directory missing');
else {
  const migs = readdirSync(migDir).filter((f) => f.endsWith('.sql')).sort();
  migs.forEach((f, idx) => {
    if (!/^\d{4}_.+\.sql$/.test(f)) errors.push(`migrations/${f}  migration name must be NNNN_name.sql`);
    if (!f.startsWith(String((idx + 1) * 1).padStart(4, '0'))) warnings.push(`migrations/${f}  migration sequence gap`);
    const sql = readFileSync(join(migDir, f), 'utf8');
    if (/DROP\s+TABLE\s+(IF\s+EXISTS\s+)?(participation_events|users|countries|cities|teams|challenges)/i.test(sql)) {
      errors.push(`migrations/${f}  destructive DROP TABLE of a core table`);
    }
  });
}

// Schema invariants present in 0001_core.sql
const corePath = join(ROOT, 'migrations/0001_core.sql');
if (existsSync(corePath)) {
  const sql = readFileSync(corePath, 'utf8');
  const required = ['CREATE TABLE users', 'CREATE TABLE cities', 'CREATE TABLE countries', 'CREATE TABLE participation_events',
    'CREATE TABLE teams', 'CREATE TABLE challenges', 'CREATE TABLE admin_audit_logs', 'idempotency_key', 'trg_events_no_update', 'trg_events_no_delete', 'trg_events_user_cooldown'];
  for (const token of required) if (!sql.includes(token)) errors.push(`migrations/0001_core.sql  missing required schema element: ${token}`);
} else errors.push('migrations/0001_core.sql missing');

// Assets presence
for (const asset of ['apps/web/public/geo/countries-50m.topo.json', 'apps/web/public/geo/countries-meta.json', 'apps/web/public/fonts/Vazirmatn-Regular.woff2', 'apps/web/public/flags/ir.svg']) {
  if (!existsSync(join(ROOT, asset))) errors.push(`missing asset: ${asset}`);
}

// JSON validity for geo + package files
for (const jf of ['package.json', 'tsconfig.json', 'apps/web/tsconfig.json', 'geo-report.json', 'apps/web/public/geo/countries-meta.json', 'apps/web/public/geo/city-points.json']) {
  const p = join(ROOT, jf);
  if (!existsSync(p)) { errors.push(`missing JSON file: ${jf}`); continue; }
  try { JSON.parse(readFileSync(p, 'utf8')); } catch (e) { errors.push(`invalid JSON in ${jf}: ${e.message}`); }
}

// Summary
if (warnings.length) {
  console.log(`[flaghigh:lint] ${warnings.length} warning(s):`);
  for (const w of warnings.slice(0, 40)) console.log(`  ⚠ ${w}`);
}
if (errors.length) {
  console.error(`[flaghigh:lint] ${errors.length} error(s):`);
  for (const e of errors) console.error(`  ✗ ${e}`);
  process.exit(1);
}
console.log(`[flaghigh:lint] OK — ${files.length} files scanned, 0 errors, ${warnings.length} warnings`);
