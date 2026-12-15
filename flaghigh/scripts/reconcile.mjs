#!/usr/bin/env node
/**
 * Reconcile derived aggregates (city_stats, country_stats, user_stats, team_stats)
 * against the immutable participation_events ledger.
 *
 * Usage:
 *   node scripts/reconcile.mjs                 # dry-run report (no writes)
 *   node scripts/reconcile.mjs --apply         # repair mismatches
 *   node scripts/reconcile.mjs --db .data/dev.sqlite --json
 *
 * In production the same logic runs inside the Worker (POST /api/v1/admin/reconcile
 * and the hourly scheduled cron).
 */
import { existsSync } from 'node:fs';
import { resolve } from 'node:path';
import { createNodeDb } from '../apps/worker/src/db/adapter.ts';
import { reconcile } from '../apps/worker/src/services/reconcile.ts';

const args = process.argv.slice(2);
const apply = args.includes('--apply');
const asJson = args.includes('--json');
const dbIdx = args.indexOf('--db');
const dbPath = resolve(process.cwd(), dbIdx >= 0 && args[dbIdx + 1] ? args[dbIdx + 1] : (process.env.FLAGHIGH_DB || '.data/dev.sqlite'));

if (!existsSync(dbPath)) { console.error(`[flaghigh:reconcile] database not found: ${dbPath}`); process.exit(1); }

const { db } = await createNodeDb(dbPath);
const report = await reconcile(db, { repair: apply, nowMs: Date.now() });
if (asJson) {
  console.log(JSON.stringify(report, null, 2));
} else {
  console.log(`[flaghigh:reconcile] mode=${apply ? 'apply (repaired)' : 'dry-run'} ledgerEvents=${report.ledgerEvents}`);
  console.log(`  cities: ${report.city.mismatches} mismatch(es), ${report.city.repaired} repaired`);
  console.log(`  countries: ${report.country.mismatches} mismatch(es), ${report.country.repaired} repaired`);
  console.log(`  users: ${report.user.mismatches} mismatch(es), ${report.user.repaired} repaired`);
  console.log(`  teams: ${report.team.mismatches} mismatch(es), ${report.team.repaired} repaired`);
}
process.exit(0);
